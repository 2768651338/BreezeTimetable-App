package com.yunshu.time.edu.campus

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** Localized text used by the v2 catalogue and pack metadata. */
data class CampusLocalizedText(val values: Map<String, String>) {
    fun resolve(languageTag: String = "zh-CN"): String {
        values[languageTag]?.takeIf(String::isNotBlank)?.let { return it }
        val language = languageTag.substringBefore('-').lowercase()
        values.entries.firstOrNull { it.key.substringBefore('-').lowercase() == language && it.value.isNotBlank() }
            ?.let { return it.value }
        values["zh-CN"]?.takeIf(String::isNotBlank)?.let { return it }
        values["en"]?.takeIf(String::isNotBlank)?.let { return it }
        return values.values.firstOrNull(String::isNotBlank).orEmpty()
    }
}

enum class CampusFieldKind { TEXT, SECRET, URL }

data class CampusPackField(
    val key: String,
    val label: CampusLocalizedText,
    val kind: CampusFieldKind,
    val required: Boolean,
    val defaultValue: String,
)

data class CampusPackSummary(
    val id: String,
    val name: CampusLocalizedText,
    val description: CampusLocalizedText,
    val version: String,
    val category: String,
    val capabilities: List<String>,
    val path: String,
)

data class CampusPackCatalogue(val protocolVersion: Int, val packs: List<CampusPackSummary>)

data class CampusRequestSpec(
    val method: String,
    val url: CampusExpression,
    val contentType: String,
    val vars: List<Pair<String, CampusExpression>>,
    val body: List<Pair<String, CampusExpression>>,
    val headers: List<Pair<String, CampusExpression>>,
    val raw: Boolean,
)

data class CampusStep(
    val request: CampusRequestSpec,
    val outputs: List<Pair<String, CampusExpression>>,
    val check: CampusExpression?,
)

data class CampusLoginSpec(
    val attempts: Int,
    val steps: List<CampusStep>,
    val success: CampusExpression,
)

data class CampusTimetableRowSpec(
    val name: CampusExpression,
    val code: CampusExpression,
    val teacher: CampusExpression,
    val room: CampusExpression,
    val sections: CampusExpression,
    val note: CampusExpression,
    val day: CampusExpression?,
    val weeks: CampusExpression?,
)

data class CampusTimetableSpec(
    val request: CampusRequestSpec,
    val once: Boolean,
    val totalWeeks: CampusExpression?,
    val weekNumber: CampusExpression?,
    val term: CampusExpression,
    val maxSections: CampusExpression,
    val days: List<String>,
    val rows: CampusExpression?,
    val row: CampusTimetableRowSpec,
    val mergeAdjacent: Boolean,
)

data class CampusPack(
    val id: String,
    val name: CampusLocalizedText,
    val description: CampusLocalizedText,
    val version: String,
    val category: String,
    val fields: List<CampusPackField>,
    val defs: Map<String, CampusExpression>,
    val login: CampusLoginSpec?,
    val prepare: List<CampusStep>,
    val timetable: CampusTimetableSpec,
)

data class CampusTimetableResult(
    val courses: List<com.yunshu.time.data.model.Course>,
    val totalWeeks: Int,
    val term: String,
)

internal fun JsonElement.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.string(key: String, default: String = ""): String =
    this[key]?.asStringOrNull() ?: default

internal fun JsonObject.bool(key: String, default: Boolean = false): Boolean =
    this[key]?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: default

internal fun JsonObject.int(key: String, default: Int): Int =
    this[key]?.let { (it as? JsonPrimitive)?.intOrNull } ?: default
