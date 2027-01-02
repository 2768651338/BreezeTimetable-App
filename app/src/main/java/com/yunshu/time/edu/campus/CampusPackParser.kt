package com.yunshu.time.edu.campus

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Parser for the Android-supported, declarative part of Campus Packs protocol v2. */
object CampusPackParser {
    const val PROTOCOL_VERSION = 2
    private val idPattern = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
    private val fieldPattern = Regex("^[A-Za-z_][A-Za-z0-9_]{0,31}$")
    private val defPattern = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")
    private val methodNames = setOf("GET", "POST", "PUT", "DELETE")
    private const val MAX_PACK_JSON_BYTES = 4 * 1024 * 1024
    private const val MAX_CATALOGUE_JSON_BYTES = 1024 * 1024
    private const val MAX_JSON_DEPTH = 64
    private const val MAX_CATALOGUE_ENTRIES = 500
    private const val MAX_PAIRS = 128

    fun isValidId(value: String): Boolean = idPattern.matches(value)

    fun expectedPath(id: String): String = "packs/$id.json"

    fun parseCatalogue(text: String): CampusPackCatalogue {
        val root = parseObject(text, MAX_CATALOGUE_JSON_BYTES)
        val protocol = root.int("protocol_version", -1)
        if (protocol != PROTOCOL_VERSION) return CampusPackCatalogue(protocol, emptyList())
        val entries = root["packs"]?.let { it as? JsonArray }.orEmpty()
        require(entries.size <= MAX_CATALOGUE_ENTRIES) { "功能包目录条目过多" }
        val packs = entries.mapNotNull { item ->
            runCatching { parseSummary(item) }.getOrNull()
        }.distinctBy { it.id }
        return CampusPackCatalogue(protocol, packs)
    }

    fun parsePack(text: String): CampusPack {
        val root = parseObject(text, MAX_PACK_JSON_BYTES)
        val protocol = root.int("protocol_version", -1)
        require(protocol == PROTOCOL_VERSION) { "仅支持 Campus Pack 协议版本 $PROTOCOL_VERSION" }
        val id = root.string("id").trim()
        require(isValidId(id)) { "功能包 id 不合法" }
        val version = root.string("version").trim()
        require(version.isNotBlank()) { "功能包缺少版本号" }
        val category = root.string("category", "school").trim().lowercase()
        require(category == "school" || category == "tool") { "功能包分类不合法" }
        val fields = root["fields"]?.let { it as? JsonArray }.orEmpty().map(::parseField)
        require(fields.size <= 32 && fields.map { it.key }.toSet().size == fields.size) { "功能包字段重复或过多" }
        require(fields.count { it.kind == CampusFieldKind.URL } == 1) { "功能包必须恰好声明一个 URL 锚点字段" }
        val defs = root["defs"]?.let { it as? JsonObject }?.mapNotNull { (name, value) ->
            if (!defPattern.matches(name)) return@mapNotNull null
            val source = value.asStringOrNull() ?: return@mapNotNull null
            name to CampusExpression.parse(source)
        }?.toMap().orEmpty()
        require(defs.size <= 128) { "功能包 defs 数量过多" }
        val prepare = parseSteps(root["prepare"], "prepare")
        val login = root["login"]?.let { parseLogin(it) }
        val capabilities = root["capabilities"]?.let { it as? JsonArray }.orEmpty()
        require(capabilities.size <= 32) { "功能包能力条目过多" }
        val timetable = capabilities.mapNotNull { item ->
            val obj = item as? JsonObject ?: throw IllegalArgumentException("能力描述必须是对象")
            val kind = obj.string("kind").trim()
            if (kind == "timetable" && obj.string("id").trim() == "timetable") parseTimetable(obj) else null
        }
        require(timetable.size == 1) {
            if (timetable.isEmpty()) "功能包必须声明一个 id=timetable、kind=timetable 能力"
            else "当前 Android 仅支持一个 timetable 能力"
        }
        // records/grades/exams/classrooms and other capabilities remain metadata only;
        // Android never parses or executes them. A usable timetable capability is enough.
        return CampusPack(
            id = id,
            name = root.localized("name") ?: CampusLocalizedText(mapOf("zh-CN" to id)),
            description = root.localized("description") ?: CampusLocalizedText(emptyMap()),
            version = version,
            category = category,
            fields = fields,
            defs = defs,
            login = login,
            prepare = prepare,
            timetable = timetable.single(),
        )
    }

    private fun parseSummary(element: JsonElement): CampusPackSummary {
        val obj = element as? JsonObject ?: error("索引条目必须是对象")
        val id = obj.string("id").trim()
        require(isValidId(id)) { "id 不合法" }
        val path = obj.string("path").trim()
        require(path == expectedPath(id)) { "路径不合法" }
        val version = obj.string("version").trim()
        require(version.isNotBlank()) { "缺少版本号" }
        val category = obj.string("category", "school").trim().lowercase()
        require(category == "school" || category == "tool") { "分类不合法" }
        val capabilities = obj["capabilities"]?.let { it as? JsonArray }.orEmpty().mapNotNull { item ->
            (item as? JsonObject)?.string("id")?.trim()?.takeIf(String::isNotBlank)
        }.distinct()
        return CampusPackSummary(
            id = id,
            name = obj.localized("name") ?: CampusLocalizedText(mapOf("zh-CN" to id)),
            description = obj.localized("description") ?: CampusLocalizedText(emptyMap()),
            version = version,
            category = category,
            capabilities = capabilities,
            path = path,
        )
    }

    private fun parseField(element: JsonElement): CampusPackField {
        val obj = element as? JsonObject ?: error("字段描述必须是对象")
        val key = obj.string("key").trim()
        require(fieldPattern.matches(key)) { "字段 key 不合法" }
        val declaredKind = obj.string("kind").trim().lowercase()
        val normalizedKey = key.replace(Regex("([a-z0-9])([A-Z])"), "\$1_\$2").lowercase()
        val kind = when {
            declaredKind == "secret" || isSensitiveFieldKey(key) -> CampusFieldKind.SECRET
            declaredKind == "url" || normalizedKey.split(Regex("[^a-z0-9]+")).any { it == "url" } -> CampusFieldKind.URL
            else -> CampusFieldKind.TEXT
        }
        val defaultValue = obj.string("default")
        require(defaultValue.length <= 512) { "字段默认值过长" }
        return CampusPackField(
            key = key,
            label = obj.localized("label") ?: CampusLocalizedText(mapOf("zh-CN" to key)),
            kind = kind,
            required = obj.bool("required", true),
            defaultValue = defaultValue,
        )
    }

    private fun parseLogin(element: JsonElement): CampusLoginSpec {
        val obj = element as? JsonObject ?: error("login 必须是对象")
        val steps = parseSteps(obj["steps"], "login")
        require(steps.isNotEmpty()) { "login 步骤不能为空" }
        val success = obj.string("success").trim()
        require(success.isNotBlank()) { "login 缺少 success" }
        require(obj.string("message").isBlank() || obj.string("message").length <= 512) { "login message 过长" }
        require(obj.string("stop").isBlank()) { "Android 暂不支持 login.stop" }
        require(obj.string("sessionExpired").isBlank()) { "Android 暂不支持 login.sessionExpired" }
        return CampusLoginSpec(
            attempts = obj.int("attempts", 3).coerceIn(1, 3),
            steps = steps,
            success = CampusExpression.parse(success),
        )
    }

    private fun parseSteps(element: JsonElement?, owner: String): List<CampusStep> {
        val array = element as? JsonArray ?: return emptyList()
        require(array.size <= 8) { "$owner 步骤过多" }
        return array.map { item ->
            val obj = item as? JsonObject ?: error("$owner 步骤必须是对象")
            val request = parseRequest(obj["request"] as? JsonObject ?: error("$owner 缺少 request"))
            val outputs = parsePairs(obj["outputs"])
            val check = obj.string("check").trim().takeIf(String::isNotBlank)?.let(CampusExpression::parse)
            require(check != null || outputs.isNotEmpty()) { "$owner 步骤没有输出也没有校验" }
            CampusStep(request, outputs, check)
        }
    }

    private fun parseTimetable(obj: JsonObject): CampusTimetableSpec {
        val days = obj["days"]?.let { it as? JsonArray }.orEmpty().mapNotNull { it.asStringOrNull()?.trim() }
            .filter(String::isNotBlank)
        require(days.size <= 7) { "days 不能超过 7 项" }
        val rows = obj.string("rows").trim().takeIf(String::isNotBlank)?.let(CampusExpression::parse)
        require((days.isNotEmpty()) xor (rows != null)) { "timetable 需要 days 或 rows 之一" }
        val once = obj.bool("once", false)
        val totalWeeks = obj.string("totalWeeks").trim().takeIf(String::isNotBlank)?.let(CampusExpression::parse)
        require(once || totalWeeks != null) { "非 once 模式需要 totalWeeks" }
        val rowObject = obj["row"] as? JsonObject ?: error("timetable 缺少 row")
        val rowWeeks = rowObject.string("weeks").trim().takeIf(String::isNotBlank)?.let(CampusExpression::parse)
        val rowDay = rowObject.string("day").trim().takeIf(String::isNotBlank)?.let(CampusExpression::parse)
        require(rows == null || rowDay != null) { "平铺模式需要 row.day" }
        require(!once || (rows != null && rowWeeks != null)) { "once 模式需要 rows 与 row.weeks" }
        val request = parseRequest(obj["request"] as? JsonObject ?: error("timetable 缺少 request"))
        return CampusTimetableSpec(
            request = request,
            once = once,
            totalWeeks = totalWeeks,
            weekNumber = obj.string("weekNumber").trim().takeIf(String::isNotBlank)?.let(CampusExpression::parse),
            term = expression(obj.string("term"), "term"),
            maxSections = expression(obj.string("maxSections"), "maxSections"),
            days = days,
            rows = rows,
            row = CampusTimetableRowSpec(
                name = expression(rowObject.string("name"), "row.name"),
                code = expression(rowObject.string("code", "\"\""), "row.code"),
                teacher = expression(rowObject.string("teacher", "\"\""), "row.teacher"),
                room = expression(rowObject.string("room", "\"\""), "row.room"),
                sections = expression(rowObject.string("sections"), "row.sections"),
                note = expression(rowObject.string("note", "\"\""), "row.note"),
                day = rowDay,
                weeks = rowWeeks,
            ),
            mergeAdjacent = obj.bool("mergeAdjacent", false),
        )
    }

    private fun parseRequest(obj: JsonObject): CampusRequestSpec {
        val method = obj.string("method", "GET").trim().uppercase()
        require(method in methodNames) { "不支持的请求方法：$method" }
        require(obj["bodyJson"] == null) { "Android 暂不支持 bodyJson" }
        require(!obj.bool("binary") && !obj.bool("manualRedirect") && !obj.bool("acceptHttpError")) {
            "Android 暂不支持 binary/manualRedirect/acceptHttpError" }
        val charset = obj.string("charset").trim().lowercase()
        require(charset.isBlank() || charset == "utf-8" || charset == "utf8") { "Android 仅支持 UTF-8 响应" }
        return CampusRequestSpec(
            method = method,
            url = expression(obj.string("url"), "request.url"),
            contentType = obj.string("contentType", "application/x-www-form-urlencoded").trim(),
            vars = parsePairs(obj["vars"]),
            body = parsePairs(obj["body"]),
            headers = parsePairs(obj["headers"]),
            raw = obj.bool("raw"),
        )
    }

    private fun parsePairs(element: JsonElement?): List<Pair<String, CampusExpression>> {
        if (element is JsonArray) {
            require(element.size <= MAX_PAIRS) { "请求键值对过多" }
            return element.map { pairElement ->
                val pair = pairElement as? JsonArray ?: error("请求参数必须是键值数组")
                val key = pair.getOrNull(0)?.asStringOrNull()?.trim().orEmpty()
                val source = pair.getOrNull(1)?.asStringOrNull().orEmpty()
                require(key.matches(Regex("^[A-Za-z0-9_.-]{1,64}$")) && source.isNotBlank()) { "请求参数无效" }
                key to CampusExpression.parse(source)
            }
        }
        if (element is JsonObject) {
            require(element.size <= MAX_PAIRS) { "请求键值对过多" }
            return element.map { (key, value) ->
                val source = value.asStringOrNull().orEmpty()
                require(key.matches(Regex("^[A-Za-z0-9_.-]{1,64}$")) && source.isNotBlank()) { "请求参数无效" }
                key to CampusExpression.parse(source)
            }
        }
        return emptyList()
    }

    private fun expression(source: String, field: String): CampusExpression {
        require(source.isNotBlank()) { "缺少表达式：$field" }
        return CampusExpression.parse(source)
    }

    private fun parseObject(text: String, maxBytes: Int): JsonObject {
        require(text.toByteArray(Charsets.UTF_8).size <= maxBytes) { "Campus Pack JSON 超过大小上限" }
        var depth = 0
        var inString = false
        var escaped = false
        for (char in text) {
            if (inString) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') inString = false
            } else when (char) {
                '"' -> inString = true
                '{', '[' -> {
                    depth += 1
                    require(depth <= MAX_JSON_DEPTH) { "Campus Pack JSON 嵌套超过 $MAX_JSON_DEPTH 层" }
                }
                '}', ']' -> depth = (depth - 1).coerceAtLeast(0)
            }
        }
        return Json.parseToJsonElement(text).jsonObject
    }

    private fun isSensitiveFieldKey(key: String): Boolean {
        val normalized = key.replace(Regex("([a-z0-9])([A-Z])"), "\$1_\$2").lowercase()
        val tokens = normalized.split(Regex("[^a-z0-9]+"))
        return tokens.any { it in setOf(
            "password", "passwd", "pwd", "cookie", "cookies", "token", "secret", "key",
            "session", "authorization", "auth", "credential", "csrf", "ticket", "nonce",
        ) } || normalized.endsWith("key")
    }

    private fun JsonObject.localized(key: String): CampusLocalizedText? {
        val value = this[key] ?: return null
        return when (value) {
            is JsonPrimitive -> value.contentOrNull?.let { CampusLocalizedText(mapOf("zh-CN" to it)) }
            is JsonObject -> {
                val entries = value.mapNotNull { (language, text) ->
                    text.asStringOrNull()?.let { language to it }
                }.toMap()
                entries.takeIf { it.isNotEmpty() }?.let(::CampusLocalizedText)
            }
            else -> null
        }
    }
}
