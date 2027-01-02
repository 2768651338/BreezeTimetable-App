package com.yunshu.time.edu.campus

import com.yunshu.time.data.model.Course
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Headers
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.net.Proxy
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/** Executes the Android-safe subset of a Campus Pack and normalizes timetable rows. */
class CampusPackRuntime(
    client: OkHttpClient = defaultClient(),
) {
    private val safeClient = client.newBuilder()
        .dns(CampusPackPublicDns)
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(MAX_IMPORT_DURATION_MS, TimeUnit.MILLISECONDS)
        .build()
    /** Fixture-friendly normalization entry point; it performs no network request. */
    internal fun normalizeTimetable(
        pack: CampusPack,
        responseBody: Any?,
        environment: Map<String, Any?> = emptyMap(),
    ): CampusTimetableResult = mapTimetable(
        pack = pack,
        response = Executed(responseBody, "fixture://campus-pack", 200),
        baseEnv = environment.toMutableMap(),
        runBudget = CampusPackExecutionBudget(),
    )

    suspend fun importTimetable(pack: CampusPack, credentials: Map<String, String>): CampusTimetableResult =
        runInterruptible(Dispatchers.IO) {
            val env = credentials.toMutableMap<String, Any?>()
            val originBinding = CampusPackOriginBinding(CampusPackOriginPolicy.anchor(pack, credentials))
            val cookies = CampusPackCookieJar()
            val runBudget = CampusPackExecutionBudget()
            try {
                runLogin(pack, env, cookies, originBinding, runBudget)
                runSteps(pack.prepare, pack, env, cookies, originBinding, runBudget)
                val response = execute(pack.timetable.request, pack, env, cookies, originBinding, runBudget)
                mapTimetable(pack, response, env, runBudget)
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                // OkHttp exceptions can include the full request URL. Do not surface
                // or retain that string, since pack URLs may carry session material.
                throw IllegalStateException("教务请求失败，请检查网络和功能包兼容性后重试")
            } finally {
                env.clear()
                cookies.clear()
            }
        }

    private fun runLogin(
        pack: CampusPack,
        env: MutableMap<String, Any?>,
        cookies: CampusPackCookieJar,
        originBinding: CampusPackOriginBinding,
        runBudget: CampusPackExecutionBudget,
    ) {
        val login = pack.login ?: return
        var lastMessage = "登录失败，请检查账号配置"
        repeat(login.attempts) {
            cookies.clear()
            val attemptEnv = env.toMutableMap()
            try {
                var lastResponse: Executed? = null
                for (step in login.steps) {
                val response = execute(step.request, pack, attemptEnv, cookies, originBinding, runBudget)
                    lastResponse = response
                    val stepEnv = attemptEnv.withResponse(response)
                    if (step.check != null && !truthy(step.check.eval(stepEnv, pack.defs, runBudget.expressionBudget))) {
                        lastMessage = "登录响应未通过校验"
                        throw LoginAttemptFailed()
                    }
                    for ((key, expression) in step.outputs) attemptEnv[key] = expression.eval(stepEnv, pack.defs, runBudget.expressionBudget)
                }
                val final = lastResponse ?: throw LoginAttemptFailed()
                if (truthy(login.success.eval(attemptEnv.withResponse(final), pack.defs, runBudget.expressionBudget))) {
                    env.putAll(attemptEnv)
                    return
                }
                lastMessage = "登录响应未通过校验"
            } catch (_: LoginAttemptFailed) {
                // Retry from a clean in-memory cookie jar, bounded by attempts.
            } catch (error: CancellationException) {
                cookies.clear()
                throw error
            } catch (error: Exception) {
                if (Thread.currentThread().isInterrupted) {
                    cookies.clear()
                    throw CancellationException("Campus Pack request cancelled", error)
                }
                // Never surface a transport exception that may contain the URL,
                // query parameters, or server-provided credential material.
                lastMessage = "登录请求失败，请确认网络、账号和功能包兼容性"
            }
        }
        cookies.clear()
        throw IllegalStateException(lastMessage)
    }

    private fun runSteps(
        steps: List<CampusStep>,
        pack: CampusPack,
        env: MutableMap<String, Any?>,
        cookies: CampusPackCookieJar,
        originBinding: CampusPackOriginBinding,
        runBudget: CampusPackExecutionBudget,
    ) {
        for (step in steps) {
            val response = execute(step.request, pack, env, cookies, originBinding, runBudget)
            val stepEnv = env.withResponse(response)
            if (step.check != null && !truthy(step.check.eval(stepEnv, pack.defs, runBudget.expressionBudget))) {
                throw IllegalStateException("教务响应未通过校验")
            }
            for ((key, expression) in step.outputs) env[key] = expression.eval(stepEnv, pack.defs, runBudget.expressionBudget)
        }
    }

    private fun execute(
        spec: CampusRequestSpec,
        pack: CampusPack,
        baseEnv: Map<String, Any?>,
        cookies: CampusPackCookieJar,
        originBinding: CampusPackOriginBinding,
        runBudget: CampusPackExecutionBudget,
    ): Executed {
        runBudget.remainingMillis()
        val env = baseEnv.toMutableMap()
        for ((key, expression) in spec.vars) env[key] = expression.eval(env, pack.defs, runBudget.expressionBudget)
        val rawUrl = toText(spec.url.eval(env, pack.defs, runBudget.expressionBudget)).trim()
        var url = CampusPackUrlPolicy.validate(rawUrl) ?: throw SecurityException("功能包请求地址必须是安全 HTTPS 地址")
        val requestOrigin = CampusPackOriginPolicy.from(url)
        originBinding.bind(requestOrigin)
        val cookieHeader = cookies.header(url)
        if (cookieHeader.isNotBlank()) env["cookies"] = cookieHeader
        require(spec.headers.size <= MAX_PAIRS) { "请求头数量过多" }
        val headers = Headers.Builder().apply {
            for ((key, expression) in spec.headers) {
                require(key.length in 1..64 && key.none { it == '\r' || it == '\n' }) { "请求头名称不合法" }
                require(key.lowercase() !in FORBIDDEN_HEADERS) { "功能包不能覆盖受保护的传输请求头" }
                val value = toText(expression.eval(env, pack.defs, runBudget.expressionBudget))
                require(value.length <= MAX_HEADER_VALUE && value.none { it == '\r' || it == '\n' }) { "请求头值无效或过长" }
                add(key, value)
            }
            if (cookieHeader.isNotBlank() && spec.headers.none { it.first.equals("Cookie", true) }) add("Cookie", cookieHeader)
            add("Accept", "application/json,text/plain;q=0.9")
        }.build()
        val pairs = spec.body.map { it.first to toText(it.second.eval(env, pack.defs, runBudget.expressionBudget)) }
        require(pairs.size <= MAX_PAIRS) { "请求参数过多" }
        val method = spec.method.uppercase()
        val body = if (method == "GET" || method == "DELETE") null else encodeRequestBody(pairs, spec.contentType)
        if (method == "GET" && pairs.isNotEmpty()) {
            val builder = url.newBuilder()
            pairs.forEach { (key, value) -> builder.addQueryParameter(key, value) }
            url = CampusPackUrlPolicy.validate(builder.build().toString()) ?: throw SecurityException("功能包查询地址不安全")
        }
        var currentMethod = method
        var currentBody = body
        currentBody?.let { require(it.toByteArray(Charsets.UTF_8).size <= MAX_REQUEST_BODY_BYTES) { "请求体过大" } }
        repeat(MAX_REDIRECTS + 1) { hop ->
            runBudget.remainingMillis()
            runBudget.request()
            val request = Request.Builder().url(url).headers(headers).method(
                currentMethod,
                currentBody?.toRequestBody(spec.contentType.toMediaType())
            ).build()
            val remaining = runBudget.remainingMillis()
            safeClient.newBuilder().callTimeout(remaining, TimeUnit.MILLISECONDS).build()
                .newCall(request).execute().use { response ->
                cookies.absorb(url, response)
                if (response.isRedirect) {
                    if (hop >= MAX_REDIRECTS) throw IOException("重定向次数过多")
                    val location = response.header("Location") ?: throw IOException("重定向缺少地址")
                    val next = url.resolve(location) ?: throw SecurityException("重定向地址无效")
                    val validated = CampusPackUrlPolicy.validate(next.toString()) ?: throw SecurityException("重定向地址不安全")
                    if (CampusPackOriginPolicy.from(validated) != requestOrigin) throw SecurityException("禁止跨 origin 重定向")
                    url = validated
                    if (response.code in 301..303) {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    return@use
                }
                if (!response.isSuccessful) throw IOException("教务请求失败（${response.code}）")
                val bytes = readBounded(response, MAX_RESPONSE_BYTES)
                runBudget.response(bytes.size)
                val text = bytes.toString(Charsets.UTF_8)
                val value = if (spec.raw) text else parseJson(text)
                return Executed(value, url.toString(), response.code)
            }
        }
        error("请求未完成")
    }

    private fun mapTimetable(pack: CampusPack, response: Executed, baseEnv: MutableMap<String, Any?>, runBudget: CampusPackExecutionBudget): CampusTimetableResult {
        val env = baseEnv.toMutableMap().apply {
            put("body", response.body)
            put("finalUrl", response.finalUrl)
            put("httpStatus", response.status.toLong())
        }
        val spec = pack.timetable
        val totalWeeks = spec.totalWeeks?.eval(env, pack.defs, runBudget.expressionBudget)?.let(::number)?.toInt()?.coerceIn(1, MAX_WEEKS)
            ?: inferWeeks(spec, env, pack, runBudget)
        val term = toText(spec.term.eval(env, pack.defs, runBudget.expressionBudget)).take(MAX_TEXT)
        val sourceRows = if (spec.rows != null) {
            (spec.rows.eval(env, pack.defs, runBudget.expressionBudget) as? List<*>)?.map { it to null } ?: emptyList()
        } else {
            val bodyMap = response.body as? Map<*, *> ?: emptyMap<Any?, Any?>()
            spec.days.flatMapIndexed { dayIndex, key ->
                val items = bodyMap[key] as? List<*> ?: emptyList<Any?>()
                items.map { it to dayIndex }
            }
        }
        require(sourceRows.size <= MAX_ROWS) { "课表课程数量过多" }
        runBudget.rows(sourceRows.size)
        val courses = sourceRows.mapNotNull { (row, bucketDay) ->
            val rowEnv = env.toMutableMap().apply { put("row", row) }
            val day = (spec.row.day?.eval(rowEnv, pack.defs, runBudget.expressionBudget)?.let(::number)?.toInt()?.minus(1) ?: bucketDay)
                ?.takeIf { it in 0..6 } ?: return@mapNotNull null
            val sections = parseSections(spec.row.sections.eval(rowEnv, pack.defs, runBudget.expressionBudget), spec.maxSections.eval(env, pack.defs, runBudget.expressionBudget))
                ?: return@mapNotNull null
            val weeks = if (spec.once) {
                parseWeeks(spec.row.weeks?.eval(rowEnv, pack.defs, runBudget.expressionBudget))
            } else {
                spec.weekNumber?.eval(rowEnv, pack.defs, runBudget.expressionBudget)?.let { listOf(number(it).toInt()) }
                    ?: (1..totalWeeks).toList()
            }
            if (weeks.isEmpty()) return@mapNotNull null
            Course(
                name = toText(spec.row.name.eval(rowEnv, pack.defs, runBudget.expressionBudget)).trim().take(MAX_TEXT),
                location = toText(spec.row.room.eval(rowEnv, pack.defs, runBudget.expressionBudget)).trim().take(MAX_TEXT),
                teacher = toText(spec.row.teacher.eval(rowEnv, pack.defs, runBudget.expressionBudget)).trim().take(MAX_TEXT),
                remark = listOf(
                    toText(spec.row.code.eval(rowEnv, pack.defs, runBudget.expressionBudget)).trim(),
                    toText(spec.row.note.eval(rowEnv, pack.defs, runBudget.expressionBudget)).trim(),
                ).filter(String::isNotBlank).joinToString(" · ").take(MAX_TEXT),
                dayIndex = day,
                startSection = sections.first,
                endSection = sections.second,
                weeks = weeks.distinct().filter { it in 1..MAX_WEEKS },
            ).takeIf { it.name.isNotBlank() && it.weeks.isNotEmpty() }
        }
        val normalized = if (spec.mergeAdjacent) mergeAdjacent(courses) else courses
        return CampusTimetableResult(normalized, totalWeeks, term)
    }

    private fun inferWeeks(spec: CampusTimetableSpec, env: Map<String, Any?>, pack: CampusPack, runBudget: CampusPackExecutionBudget): Int {
        if (!spec.once) return 1
        val rows = spec.rows?.eval(env, pack.defs, runBudget.expressionBudget) as? List<*> ?: return 1
        return rows.asSequence().mapNotNull { row ->
            val rowEnv = env.toMutableMap().apply { put("row", row) }
            parseWeeks(spec.row.weeks?.eval(rowEnv, pack.defs, runBudget.expressionBudget)).maxOrNull()
        }.maxOrNull()?.coerceIn(1, MAX_WEEKS) ?: 1
    }

    private fun parseSections(value: Any?, maxValue: Any?): Pair<Int, Int>? {
        val max = runCatching { number(maxValue).toInt() }.getOrDefault(30).coerceIn(1, 30)
        val pair = when (value) {
            is List<*> -> if (value.size >= 2) number(value[0]).toInt() to number(value[1]).toInt() else return null
            is Number, is String -> number(value).toInt() to number(value).toInt()
            else -> return null
        }
        return pair.takeIf { it.first in 1..max && it.second in it.first..max }
    }

    private fun parseWeeks(value: Any?): List<Int> = when (value) {
        is List<*> -> value.mapNotNull { runCatching { number(it).toInt() }.getOrNull() }.filter { it in 1..MAX_WEEKS }
        is Number, is String -> listOf(runCatching { number(value).toInt() }.getOrDefault(0)).filter { it in 1..MAX_WEEKS }
        else -> emptyList()
    }

    private fun mergeAdjacent(input: List<Course>): List<Course> {
        val grouped = input.groupBy { listOf(it.name, it.location, it.teacher, it.remark, it.dayIndex, it.weeks).joinToString("\u0000") }
        return grouped.values.flatMap { courses ->
            courses.sortedBy { it.startSection }.fold(mutableListOf<Course>()) { result, course ->
                val previous = result.lastOrNull()
                if (previous != null && previous.endSection + 1 == course.startSection) {
                    result[result.lastIndex] = previous.copy(endSection = course.endSection)
                } else result += course
                result
            }
        }.sortedWith(compareBy<Course> { it.dayIndex }.thenBy { it.startSection }.thenBy { it.name })
    }

    private fun encodeRequestBody(pairs: List<Pair<String, String>>, contentType: String): String {
        if (pairs.isEmpty()) return ""
        return if (contentType.contains("json", true)) {
            JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) }).toString()
        } else {
            pairs.joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, StandardCharsets.UTF_8)}=${URLEncoder.encode(value, StandardCharsets.UTF_8)}"
            }
        }
    }

    private fun parseJson(text: String): Any? = runCatching { jsonToValue(Json.parseToJsonElement(text)) }.getOrElse {
        throw IOException("教务响应不是可解析的 JSON")
    }

    private fun jsonToValue(element: JsonElement, depth: Int = 0, budget: JsonShapeBudget = JsonShapeBudget()): Any? {
        budget.visit(depth)
        return when (element) {
            JsonNull -> null
            is JsonObject -> {
                require(element.size <= MAX_JSON_CONTAINER_ITEMS) { "教务 JSON 对象字段过多" }
                element.mapValues { jsonToValue(it.value, depth + 1, budget) }
            }
            is JsonArray -> {
                require(element.size <= MAX_JSON_CONTAINER_ITEMS) { "教务 JSON 数组过长" }
                element.map { jsonToValue(it, depth + 1, budget) }
            }
            is JsonPrimitive -> element.contentOrNull ?: element.toString()
        }
    }

    private fun readBounded(response: Response, maxBytes: Long): ByteArray {
        val body = response.body ?: throw IOException("响应为空")
        if (body.contentLength() > maxBytes) throw IOException("响应内容过大")
        body.byteStream().use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) throw IOException("响应内容过大")
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
    }

    private class JsonShapeBudget {
        private var nodes = 0
        fun visit(depth: Int) {
            if (depth > MAX_JSON_DEPTH) throw IOException("教务 JSON 嵌套过深")
            if (++nodes > MAX_JSON_NODES) throw IOException("教务 JSON 节点过多")
        }
    }

    private fun Map<String, Any?>.withResponse(response: Executed): MutableMap<String, Any?> = toMutableMap().apply {
        put("body", response.body)
        put("finalUrl", response.finalUrl)
        put("httpStatus", response.status.toLong())
    }

    private fun truthy(value: Any?): Boolean = when (value) {
        null, false -> false
        is Number -> value.toLong() != 0L
        is String -> value.isNotBlank()
        is List<*> -> value.isNotEmpty()
        else -> true
    }

    private fun number(value: Any?): Long = when (value) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull() ?: throw IllegalArgumentException("不是整数")
        else -> throw IllegalArgumentException("不是整数")
    }

    private fun toText(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        else -> value.toString()
    }

    private data class Executed(val body: Any?, val finalUrl: String, val status: Int)
    private class LoginAttemptFailed : Exception()

    /** Exact origin binding for one package execution. It prevents SSO redirects or
     * expression-controlled URLs from moving credentials/cookies to another origin. */
    private class CampusPackOriginBinding(initial: CampusPackOrigin?) {
        private var origin: CampusPackOrigin? = initial

        fun bind(candidate: CampusPackOrigin) {
            val current = origin
            if (current == null) {
                origin = candidate
            } else if (current != candidate) {
                CampusPackOriginPolicy.requireSame(current, candidate)
            }
        }
    }

    /** In-memory cookie scope keyed by exact scheme/host/port origin. */
    internal class CampusPackCookieJar {
        private val cookies = LinkedHashMap<CampusPackOrigin, LinkedHashMap<String, StoredCookie>>()

        fun header(url: HttpUrl): String {
            val origin = CampusPackOriginPolicy.from(url)
            val path = url.encodedPath.ifEmpty { "/" }
            return cookies[origin].orEmpty().values
                .filter { cookie ->
                    (cookie.hostOnly && url.host.equals(cookie.domain, true) ||
                        !cookie.hostOnly && (url.host.equals(cookie.domain, true) || url.host.endsWith(".${cookie.domain}", true))) &&
                        (path == cookie.path || path.startsWith(cookie.path.trimEnd('/') + "/")) &&
                        (!cookie.secure || url.isHttps)
                }
                .joinToString("; ") { "${it.name}=${it.value}" }
        }

        internal fun put(origin: CampusPackOrigin, name: String, value: String) {
            cookies.getOrPut(origin) { LinkedHashMap() }[name] = StoredCookie(name, value, origin.host, "/", true, false)
        }

        fun clear() = cookies.clear()

        fun absorb(url: HttpUrl, response: Response) {
            val origin = CampusPackOriginPolicy.from(url)
            val scoped = cookies.getOrPut(origin) { LinkedHashMap() }
            response.headers("Set-Cookie").forEach { raw ->
                val cookie = Cookie.parse(url, raw) ?: return@forEach
                val key = "${cookie.name}\u0000${cookie.domain}\u0000${cookie.path}"
                if (cookie.value.isEmpty()) scoped.remove(key) else scoped[key] = StoredCookie(
                    cookie.name, cookie.value, cookie.domain, cookie.path, cookie.hostOnly, cookie.secure
                )
            }
        }

        private data class StoredCookie(
            val name: String,
            val value: String,
            val domain: String,
            val path: String,
            val hostOnly: Boolean,
            val secure: Boolean,
        )
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
        private const val MAX_REDIRECTS = 3
        private const val MAX_ROWS = 1_000
        private const val MAX_WEEKS = 52
        private const val MAX_TEXT = 512
        private const val MAX_HEADER_VALUE = 4_096
        private const val MAX_REQUEST_BODY_BYTES = 256 * 1024
        private const val MAX_IMPORT_DURATION_MS = 120_000L
        private const val MAX_PAIRS = 128
        private const val MAX_JSON_CONTAINER_ITEMS = 20_000
        private const val MAX_JSON_DEPTH = 32
        private const val MAX_JSON_NODES = 100_000
        private val FORBIDDEN_HEADERS = setOf(
            "host", "content-length", "transfer-encoding", "connection", "proxy-connection",
            "keep-alive", "upgrade", "te", "trailer", "expect",
        )

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(CampusPackPublicDns)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}

internal class CampusPackExecutionBudget {
    val expressionBudget = CampusExpressionBudget(maxSteps = 120_000, maxRegexCalls = 2_048)
    private var requestCount = 0
    private var responseBytes = 0L
    private var rowCount = 0
    private val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(120_000L)

    fun remainingMillis(): Long {
        val remaining = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()).coerceAtLeast(0L)
        if (remaining == 0L) throw CampusExpressionException("单次导入总耗时超过 120 秒")
        return remaining
    }

    fun request() {
        if (++requestCount > 96) throw CampusExpressionException("单次导入网络请求次数超限")
    }

    fun response(byteCount: Int) {
        responseBytes += byteCount
        if (responseBytes > MAX_RESPONSE_BYTES) throw CampusExpressionException("单次导入累计响应超限")
    }

    fun rows(count: Int) {
        rowCount += count
        if (rowCount > MAX_ROWS) throw CampusExpressionException("单次导入累计课表行数超限")
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 16L * 1024 * 1024
        const val MAX_ROWS = 2_000
    }
}

/** A normalized HTTPS origin used for package request and cookie boundaries. */
internal data class CampusPackOrigin(val scheme: String, val host: String, val port: Int)

internal object CampusPackOriginPolicy {
    fun from(url: HttpUrl): CampusPackOrigin = CampusPackOrigin(url.scheme, url.host.lowercase(), url.port)

    internal fun requireSame(expected: CampusPackOrigin, candidate: CampusPackOrigin) {
        if (expected != candidate) throw SecurityException("功能包请求超出已绑定的教务 origin")
    }

    fun anchor(pack: CampusPack, credentials: Map<String, String>): CampusPackOrigin? {
        val anchors = pack.fields.filter { it.kind == CampusFieldKind.URL }
            .mapNotNull { field ->
                val raw = credentials[field.key].orEmpty().trim()
                if (raw.isBlank()) null else CampusPackUrlPolicy.validate(raw)?.let(::from)
                    ?: throw SecurityException("${field.label.resolve()} 必须是安全 HTTPS 地址")
            }.distinct()
        require(anchors.size <= 1) { "功能包只能绑定一个教务 origin" }
        val hasSecrets = pack.fields.any { it.kind == CampusFieldKind.SECRET }
        if (hasSecrets && anchors.size != 1) {
            throw SecurityException("包含账号字段的功能包必须提供唯一的 URL 锚点")
        }
        return anchors.singleOrNull()
    }
}
