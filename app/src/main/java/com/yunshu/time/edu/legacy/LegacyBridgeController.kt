package com.yunshu.time.edu.legacy

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

internal sealed interface LegacyDialogRequest {
    val id: String
    data class Alert(override val id: String, val title: String, val message: String, val button: String) : LegacyDialogRequest
    data class SingleChoice(override val id: String, val title: String, val options: List<String>, val defaultIndex: Int) : LegacyDialogRequest
    data class Prompt(
        override val id: String,
        val title: String,
        val message: String,
        val defaultValue: String,
        val validatorName: String,
    ) : LegacyDialogRequest
}

internal sealed interface LegacyBridgeEvent {
    data class Progress(val courseCount: Int, val hasConfig: Boolean, val slotCount: Int) : LegacyBridgeEvent
    data class Dialog(val request: LegacyDialogRequest) : LegacyBridgeEvent
    data class DismissDialog(val id: String) : LegacyBridgeEvent
    data class Toast(val message: String) : LegacyBridgeEvent
    data class Completed(val bundle: LegacyImportBundle) : LegacyBridgeEvent
    data class Failed(val message: String, val unsupported: Boolean = false) : LegacyBridgeEvent
    data object Reset : LegacyBridgeEvent
}

/**
 * The JS side of the adapter bridge. This is our own thin Promise adapter over
 * the Android @JavascriptInterface object; it is not copied from the reference
 * app. Both documented names and the names used by current public adapters are
 * published. Dialog/save completions are delivered from Kotlin to the page.
 */
internal object LegacyBridgeScript {
    val shim: String = """
        (function () {
          if (window.__nexioLegacyShimReady) return;
          var native = window.NexioLegacyNative;
          if (!native) return;
          var pending = {};
          var sequence = 0;
          window.__nexioLegacyResolve = function (id, value) {
            if (!Object.prototype.hasOwnProperty.call(pending, id)) return;
            var entry = pending[id];
            delete pending[id];
            entry.resolve(value);
          };
          window.__nexioLegacyReject = function (id, message) {
            if (!Object.prototype.hasOwnProperty.call(pending, id)) return;
            var entry = pending[id];
            delete pending[id];
            entry.reject(new Error(String(message || '适配器请求未被允许')));
          };
          window.__nexioLegacyCallValidator = function (name, value) {
            try {
              var validators = window.__nexioLegacyValidators || {};
              var validator = validators[name];
              if (typeof validator !== 'function') {
                try { validator = window[name]; } catch (_) { validator = null; }
              }
              if (typeof validator !== 'function') {
                return JSON.stringify({ ok: false, error: '适配器的输入校验函数不可用，请重新加载后再试' });
              }
              var error = validator(value);
              if (error === undefined || error === null || error === false || error === '') {
                return JSON.stringify({ ok: true, error: '' });
              }
              return JSON.stringify({ ok: false, error: String(error) });
            } catch (error) {
              return JSON.stringify({ ok: false, error: String(error && error.message || error || '输入格式不正确') });
            }
          };
          function request(method, args) {
            return new Promise(function (resolve, reject) {
              var id = 'n' + (++sequence) + '_' + Date.now();
              pending[id] = { resolve: resolve, reject: reject };
              try { native.invoke(method, id, JSON.stringify(args === undefined ? [] : args)); }
              catch (error) { delete pending[id]; reject(error); }
            });
          }
          function sync(method, args) {
            try { native.notify(method, JSON.stringify(args === undefined ? [] : args)); }
            catch (_) {}
            return true;
          }
          var promiseBridge = {
            saveImportedCourses: function (json) { return request('saveImportedCourses', [json]); },
            saveCourseConfig: function (json) { return request('saveCourseConfig', [json]); },
            savePresetTimeSlots: function (json) { return request('savePresetTimeSlots', [json]); },
            showSingleSelection: function (title, items, selected) { return request('showSingleSelection', [title, items, selected]); },
            showAlert: function (title, message, button) { return request('showAlert', [title, message, button]); },
            showPrompt: function (title, message, defaultValue, validator) { return request('showPrompt', [title, message, defaultValue, validator]); },
            saveComboSchedule: function (json) { return request('saveComboSchedule', [json]); },
            showToast: function (message) { return request('showToast', [message]); },
            notifyTaskCompletion: function () { return request('notifyTaskCompletion', []); }
          };
          var syncBridge = {
            saveImportedCourses: function (json) { return sync('saveImportedCourses', [json]); },
            saveCourseConfig: function (json) { return sync('saveCourseConfig', [json]); },
            savePresetTimeSlots: function (json) { return sync('savePresetTimeSlots', [json]); },
            showToast: function (message) { return sync('showToast', [message]); },
            notifyTaskCompletion: function () { return sync('notifyTaskCompletion', []); },
            showAlert: function (title, message, button) { return sync('showAlert', [title, message, button]); },
            showSingleSelection: function (title, items, selected) { return sync('showSingleSelection', [title, items, selected]); },
            showPrompt: function (title, message, defaultValue, validator) { return request('showPrompt', [title, message, defaultValue, validator]); },
            saveComboSchedule: function (json) { return request('saveComboSchedule', [json]); }
          };
          window.shiguangBridgePromise = promiseBridge;
          window.AndroidBridgePromise = promiseBridge;
          window.shiguangBridge = syncBridge;
          window.AndroidBridge = syncBridge;
          window.__nexioLegacyShimReady = true;
          window.addEventListener('unhandledrejection', function (event) {
            try { native.notify('__adapterError', JSON.stringify([String(event.reason && (event.reason.stack || event.reason.message) || event.reason)])); } catch (_) {}
          });
        })();
    """.trimIndent()

    private val validatorDeclaration = Regex("(?m)^\\s*(?:async\\s+)?function\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*\\(")
    fun wrapAdapter(code: String): String {
        // The upstream adapters use function declarations (hoisted), so capturing
        // the local binding here is safe and preserves lexical classmates. Keep
        // the known validator prefixes first so large scripts cannot push the
        // actual prompt validators past the cap. Do not match lexical const/let
        // initializers: those are in TDZ before the adapter body runs.
        val candidates = validatorDeclaration.findAll(code).map { it.groupValues[1] }
            .filter { it != "main" && it != "run" }.distinct()
        val prioritized = Regex("(?i)(validate|isvalid|check|issemester|isymd|semester(totalweeks|startdate)|startdateinput|dateformat|^is[A-Z])")
        val names: List<String> = (candidates.filter { prioritized.containsMatchIn(it) } +
            candidates.filterNot { prioritized.containsMatchIn(it) }).take(64).toList()
        val registration = if (names.isEmpty()) "" else buildString {
            append("  try { window.__nexioLegacyValidators = Object.assign(window.__nexioLegacyValidators || {}, {")
            append(names.joinToString(",") { name ->
                val literal = JsonPrimitive(name).toString()
                "$literal: (function(){ try { return typeof $name === 'function' ? $name : null; } catch (_) { return null; } })()"
            })
            append("}); } catch (_) {}\n")
        }
        return "(async function(){\n try {\n" + registration + code + "\n } catch (error) {\n" +
            " try { window.NexioLegacyNative.notify('__adapterError', JSON.stringify([String(error && (error.stack || error.message) || error)])); } catch (_) {}\n" +
            " }\n})();"
    }
}

/**
 * Receives adapter bridge calls. All mutable state, app dialog state and
 * JavaScript replies stay on the main thread. Payloads are validated before
 * they are staged; nothing is written to the timetable until the user confirms.
 */
internal class LegacyBridgeController(
    private val listener: (LegacyBridgeEvent) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var disposed = false
    private var active = false
    private var completed = false
    private var courses: List<LegacyCourseDraft>? = null
    private var config: LegacyImportConfig? = null
    private var slots: List<LegacyTimeSlotDraft>? = null
    private var parseError: String? = null
    private val validatingPrompts = mutableSetOf<String>()
    private val dialog = mutableMapOf<String, Pair<LegacyDialogRequest, String>>()
    private val started = AtomicBoolean(false)

    fun attach(view: WebView) {
        webView = view
    }

    fun detach() {
        disposed = true
        webView = null
        dialog.clear()
        validatingPrompts.clear()
        resetState()
        main.removeCallbacksAndMessages(null)
    }

    fun injectShim(view: WebView) {
        if (disposed || view !== webView) return
        view.evaluateJavascript(LegacyBridgeScript.shim, null)
    }

    /** Called on the main thread after the user has confirmed running the downloaded adapter. */
    fun beginSession(view: WebView) {
        if (disposed || view !== webView) return
        resetState()
        active = true
        completed = false
        emit(LegacyBridgeEvent.Progress(0, false, 0))
    }

    fun injectAdapterCode(view: WebView, code: String): Boolean {
        if (disposed || view !== webView || !active) return false
        view.evaluateJavascript(LegacyBridgeScript.wrapAdapter(code), null)
        return true
    }

    /** A navigation destroys the JS world and every awaitable dialog/save promise. */
    fun invalidatePage() {
        val hadSession = active || dialog.isNotEmpty() || courses != null || config != null || slots != null
        dialog.clear()
        validatingPrompts.clear()
        resetState()
        if (hadSession) emit(LegacyBridgeEvent.Reset)
    }

    fun cancelSession() {
        dialog.clear()
        resetState()
        emit(LegacyBridgeEvent.Reset)
    }

    fun confirmAlert(id: String): Boolean {
        val (request, _) = dialog[id] ?: return false
        if (request !is LegacyDialogRequest.Alert) return false
        dialog.remove(id)
        resolve(id, "true")
        emit(LegacyBridgeEvent.DismissDialog(id))
        return true
    }

    fun cancelAlert(id: String): Boolean {
        val (request, _) = dialog[id] ?: return false
        if (request !is LegacyDialogRequest.Alert) return false
        dialog.remove(id)
        resolve(id, "false")
        emit(LegacyBridgeEvent.DismissDialog(id))
        return true
    }

    fun chooseOption(id: String, index: Int?): Boolean {
        val (request, _) = dialog[id] ?: return false
        if (request !is LegacyDialogRequest.SingleChoice) return false
        if (index != null && index !in request.options.indices) return false
        dialog.remove(id)
        resolve(id, index?.toString() ?: "null")
        emit(LegacyBridgeEvent.DismissDialog(id))
        return true
    }

    /**
     * Confirms a prompt. When the adapter supplied a validator, the actual
     * adapter function runs inside the page before the Promise is resolved.
     * A rejected validator removes the dialog, shows the adapter's message and
     * rejects the pending Promise (never silently accepts bad input).
     */
    fun confirmPrompt(id: String, input: String): Boolean {
        val (request, _) = dialog[id] ?: return false
        if (request !is LegacyDialogRequest.Prompt) return false
        if (input.length > 512) {
            emit(LegacyBridgeEvent.Toast("输入内容过长"))
            return true
        }
        if (request.validatorName.isEmpty()) {
            dialog.remove(id)
            resolve(id, JSONObject.quote(input))
            emit(LegacyBridgeEvent.DismissDialog(id))
            return true
        }
        if (!validatingPrompts.add(id)) return true
        val view = webView
        if (view == null) {
            validatingPrompts.remove(id)
            return false
        }
        val quotedName = JSONObject.quote(request.validatorName)
        val quotedInput = JSONObject.quote(input)
        val js = "(function(){try{return JSON.stringify(window.__nexioLegacyCallValidator ? JSON.parse(window.__nexioLegacyCallValidator($quotedName,$quotedInput)) : {ok:false,error:'输入校验函数不可用'});}catch(e){return JSON.stringify({ok:false,error:String(e&&e.message||e)});}})()"
        runCatching {
            view.evaluateJavascript(js) { raw ->
                main.post {
                    validatingPrompts.remove(id)
                    if (disposed || dialog[id]?.first?.id != id) return@post
                    val checked = decodeEvaluationString(raw)
                    val result = runCatching { Json.parseToJsonElement(checked) as? kotlinx.serialization.json.JsonObject }.getOrNull()
                    val ok = (result?.get("ok") as? JsonPrimitive)?.content?.toBooleanStrictOrNull() == true
                    if (ok) {
                        dialog.remove(id)
                        resolve(id, quotedInput)
                        emit(LegacyBridgeEvent.DismissDialog(id))
                    } else {
                        val error = (result?.get("error") as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                            ?: "输入格式不正确，请重新提取后再试"
                        dialog.remove(id)
                        emit(LegacyBridgeEvent.DismissDialog(id))
                        emit(LegacyBridgeEvent.Toast(error.take(240)))
                        reject(id, error.take(500))
                    }
                }
            }
        }.onFailure {
            validatingPrompts.remove(id)
            dialog.remove(id)
            emit(LegacyBridgeEvent.DismissDialog(id))
            reject(id, "输入校验执行失败")
        }
        return true
    }

    fun cancelPrompt(id: String): Boolean {
        val (request, _) = dialog[id] ?: return false
        if (request !is LegacyDialogRequest.Prompt) return false
        if (!validatingPrompts.add(id)) return true
        dialog.remove(id)
        resolve(id, "null")
        emit(LegacyBridgeEvent.DismissDialog(id))
        validatingPrompts.remove(id)
        return true
    }

    @JavascriptInterface
    fun invoke(method: String, id: String, argsJson: String) {
        val safeMethod = method.take(64)
        val safeId = id.takeIf { it.matches(Regex("^[A-Za-z0-9_:-]{1,96}$")) } ?: return
        val safeArgs = argsJson.takeIf { it.toByteArray().size <= 2 * 1024 * 1024 }
        main.post {
            if (disposed) return@post
            if (!started.compareAndSet(false, true)) {
                // A second page load in the same WebView re-creates its JS world;
                // the flag is reset by the page lifecycle calling markPageReloaded.
            }
            handle(true, safeMethod, safeId, safeArgs.orEmpty())
        }
    }

    @JavascriptInterface
    fun notify(method: String, argsJson: String) {
        val safeMethod = method.take(64)
        val safeArgs = argsJson.takeIf { it.toByteArray().size <= 2 * 1024 * 1024 }
        main.post {
            if (disposed) return@post
            handle(false, safeMethod, null, safeArgs.orEmpty())
        }
    }

    private fun markPageReloaded() {
        started.set(false)
    }

    private fun handle(isPromise: Boolean, method: String, id: String?, rawArgs: String) {
        if (method == "__adapterError") {
            val message = runCatching { parseArgs(rawArgs).firstOrNull()?.let(::text) }.getOrNull()
                ?: "适配脚本执行失败，请重试或返回选择其他适配器"
            fail(isPromise, id, message.take(500), emitError = true)
            return
        }
        if (method == "notifyTaskCompletion") {
            finish(isPromise, id)
            return
        }
        if (method == "showToast") {
            val message = runCatching { parseArgs(rawArgs).firstOrNull()?.let(::text) }.getOrNull().orEmpty()
            if (active && message.isNotBlank()) {
                val clean = message.replace(Regex("[\\r\\n\\t]+"), " ").take(240)
                emit(LegacyBridgeEvent.Toast(clean))
            }
            resolveValue(isPromise, id, "true")
            return
        }
        if (!active || completed) {
            resolveValue(isPromise, id, "false")
            return
        }
        try {
            when (method) {
                "saveImportedCourses" -> {
                    if (courses != null) throw LegacyFormatException("适配器重复提交课程，本次未导入")
                    val payload = requiredStringArg(rawArgs, 0)
                    courses = LegacyImportParser.parseCourses(payload)
                    emitProgress()
                    resolveValue(isPromise, id, "true")
                }
                "saveCourseConfig" -> {
                    if (config != null) throw LegacyFormatException("适配器重复提交学期配置，本次未导入")
                    config = LegacyImportParser.parseConfig(requiredStringArg(rawArgs, 0))
                    emitProgress()
                    resolveValue(isPromise, id, "true")
                }
                "savePresetTimeSlots" -> {
                    if (slots != null) throw LegacyFormatException("适配器重复提交作息时间，本次未导入")
                    slots = LegacyImportParser.parseSlots(requiredStringArg(rawArgs, 0))
                    emitProgress()
                    resolveValue(isPromise, id, "true")
                }
                "saveComboSchedule" -> {
                    // The local timetable has a single active section template.
                    // Accepting this would silently lose date-range routines, so
                    // reject explicitly; a script may catch it and keep the base
                    // timetable while the UI explains that seasonal routines were not saved.
                    val message = "组合/分季节作息方案暂不支持在晚风课表中保存，未写入错误的作息时间；基础课程与节制作息仍可继续导入。"
                    emit(LegacyBridgeEvent.Toast(message))
                    rejectValue(isPromise, id, message)
                }
                "showAlert" -> {
                    val args = parseArgs(rawArgs)
                    val title = argText(args, 0, "提示").trim().take(100).ifBlank { "提示" }
                    val message = argText(args, 1, "").trim().take(800)
                    val button = argText(args, 2, "确定").trim().take(24).ifBlank { "确定" }
                    if (!isPromise) {
                        resolveValue(false, id, "false")
                        return
                    }
                    val alertId = nextDialogId(id.orEmpty())
                    val request = LegacyDialogRequest.Alert(alertId, title, message, button)
                    dialog[alertId] = request to "alert"
                    emit(LegacyBridgeEvent.Dialog(request))
                }
                "showSingleSelection" -> {
                    val args = parseArgs(rawArgs)
                    val title = argText(args, 0, "请选择").trim().take(100).ifBlank { "请选择" }
                    val itemsRaw = argText(args, 1, "[]")
                    val itemsElement = Json.parseToJsonElement(itemsRaw) as? JsonArray
                        ?: throw LegacyFormatException("适配器返回的选项列表格式无效")
                    if (itemsElement.isEmpty() || itemsElement.size > 200) throw LegacyFormatException("适配器返回的选项数量无效")
                    val options = itemsElement.map { element ->
                        (element as? JsonPrimitive)?.content?.trim()?.take(200)
                            ?: throw LegacyFormatException("适配器返回的选项文本无效")
                    }
                    val defaultValue = (args.getOrNull(2) as? JsonPrimitive)?.let { primitive ->
                        primitive.intOrNull ?: primitive.content.toIntOrNull()
                    } ?: 0
                    if (!isPromise) {
                        resolveValue(false, id, "false")
                        return
                    }
                    val request = LegacyDialogRequest.SingleChoice(nextDialogId(id.orEmpty()), title, options, defaultValue.coerceIn(0, options.lastIndex))
                    dialog[request.id] = request to "choice"
                    emit(LegacyBridgeEvent.Dialog(request))
                }
                "showPrompt" -> {
                    val args = parseArgs(rawArgs)
                    val title = argText(args, 0, "请输入").trim().take(100).ifBlank { "请输入" }
                    val message = argText(args, 1, "").trim().take(800)
                    val defaultValue = argText(args, 2, "").take(512)
                    val validatorRaw = (args.getOrNull(3) as? JsonPrimitive)
                        ?.takeIf { !it.isString || it.content.isNotBlank() }
                        ?.content?.trim().orEmpty()
                    val validatorName = validatorRaw.takeIf {
                        it != "null" && it != "undefined" && Regex("^[A-Za-z_$][A-Za-z0-9_$]{0,63}$").matches(it)
                    }.orEmpty()
                    if (!isPromise) {
                        resolveValue(false, id, "null")
                        return
                    }
                    val request = LegacyDialogRequest.Prompt(
                        id = nextDialogId(id.orEmpty()),
                        title = title,
                        message = message,
                        defaultValue = defaultValue,
                        validatorName = validatorName,
                    )
                    dialog[request.id] = request to "prompt"
                    emit(LegacyBridgeEvent.Dialog(request))
                }
                else -> throw LegacyFormatException("适配器请求了不受支持的桥方法：${method.take(32)}")
            }
        } catch (failure: Exception) {
            fail(
                isPromise = isPromise,
                id = id,
                message = failure.message ?: "适配器提交的数据无效",
                emitError = true,
                unsupported = failure is LegacyUnsupportedException,
            )
        }
    }

    private fun finish(isPromise: Boolean, id: String?) {
        if (!active || completed) {
            resolveValue(isPromise, id, "false")
            return
        }
        val parseFailure = parseError
        if (parseFailure != null) {
            fail(isPromise, id, parseFailure, emitError = false)
            return
        }
        val staged = courses
        if (staged.isNullOrEmpty()) {
            fail(isPromise, id, "适配器结束了导入流程，但没有提交可用的课程", emitError = true)
            return
        }
        if (dialog.isNotEmpty()) {
            fail(isPromise, id, "适配器还有未完成的对话框，本次未导入", emitError = true)
            return
        }
        completed = true
        active = false
        resolveValue(isPromise, id, "true")
        emit(LegacyBridgeEvent.Completed(LegacyImportBundle(staged, config ?: LegacyImportConfig(), slots.orEmpty())))
    }

    private fun fail(
        isPromise: Boolean,
        id: String?,
        message: String,
        emitError: Boolean,
        unsupported: Boolean = false,
    ) {
        if (parseError == null) parseError = message
        active = false
        completed = true
        dialog.clear()
        rejectValue(isPromise, id, message)
        if (emitError) emit(LegacyBridgeEvent.Failed(message, unsupported))
    }

    private fun emitProgress() {
        emit(LegacyBridgeEvent.Progress(courses?.size ?: 0, config != null, slots?.size ?: 0))
    }

    private fun resetState() {
        active = false
        completed = false
        courses = null
        config = null
        slots = null
        parseError = null
        markPageReloaded()
    }

    private fun nextDialogId(nativeId: String): String = "dialog-$nativeId"

    private fun resolveValue(isPromise: Boolean, id: String?, jsonValue: String) {
        if (isPromise && id != null) resolve(id, jsonValue)
    }

    private fun rejectValue(isPromise: Boolean, id: String?, message: String) {
        if (isPromise && id != null) reject(id, message)
    }

    private fun reject(id: String, message: String) {
        val view = webView ?: return
        if (disposed) return
        val quotedId = JSONObject.quote(id)
        val quotedMessage = JSONObject.quote(message)
        runCatching {
            view.evaluateJavascript(
                "window.__nexioLegacyReject && window.__nexioLegacyReject($quotedId, $quotedMessage);",
                null
            )
        }
    }

    private fun decodeEvaluationString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            (Json.parseToJsonElement(raw) as? JsonPrimitive)?.content ?: ""
        }.getOrDefault("")
    }

    private fun resolve(id: String, jsonValue: String) {
        val view = webView ?: return
        if (disposed) return
        val quotedId = JSONObject.quote(id)
        runCatching {
            view.evaluateJavascript(
                "window.__nexioLegacyResolve && window.__nexioLegacyResolve($quotedId, $jsonValue);",
                null
            )
        }
    }

    private fun requiredStringArg(rawArgs: String, index: Int): String {
        val args = parseArgs(rawArgs)
        val element = args.getOrNull(index) ?: throw LegacyFormatException("适配器没有提交必要数据")
        return when (element) {
            is JsonPrimitive -> element.content
            else -> element.toString()
        }
    }

    private fun argText(args: JsonArray, index: Int, fallback: String): String {
        val element = args.getOrNull(index) ?: return fallback
        if (element is JsonNull) return fallback
        return text(element)
    }

    private fun text(element: JsonElement): String = when (element) {
        is JsonPrimitive -> element.content
        else -> element.toString()
    }

    private fun parseArgs(raw: String): JsonArray {
        if (raw.isBlank()) return JsonArray(emptyList())
        val element = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
        return when (element) {
            is JsonArray -> element
            is JsonPrimitive -> JsonArray(listOf(element))
            else -> JsonArray(emptyList())
        }
    }

    private fun emit(event: LegacyBridgeEvent) {
        if (!disposed) listener(event)
    }
}
