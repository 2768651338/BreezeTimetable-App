package com.yunshu.time

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.yunshu.time.data.remote.AppEnvironment
import com.yunshu.time.push.GetuiPush
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Requires the real isolated API, its transport proxy, and an actual Getui SDK registration. */
class GetuiBindingInstrumentation : Instrumentation() {
    private lateinit var arguments: Bundle

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        this.arguments = arguments
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            check(AppEnvironment.API_BASE == "http://10.0.2.2:18995/") { "Isolated API required" }
            runBlocking { verify() }
            result.putString("stream", "PASS: actual CID, delayed-binding logout, re-login, exhausted retries, foreground recovery, network recovery, disable unbind")
            finish(Activity.RESULT_OK, result)
        } catch (failure: Throwable) {
            result.putString("stream", "FAIL: ${failure.javaClass.simpleName}: ${failure.message}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private suspend fun verify() {
        val app = targetContext.applicationContext as YunshuTimeApp
        val repository = app.cloudRepo.get()
        val name = requireNotNull(arguments.getString("qaName"))
        val password = requireNotNull(arguments.getString("qaPassword"))
        runOnMainSync { GetuiPush.enable(app) }
        await("Actual SDK CID") { GetuiPush.state.value.clientId.isNotBlank() && GetuiPush.state.value.registered }
        progress("Actual SDK CID available")
        check(repository.logout().isSuccess) { "Initial logout failed" }
        control("fault?delay=6000", "POST")
        check(repository.login(name, password).isSuccess) { "Actual password login failed" }
        await("Delayed real binding response") { control("status").getBoolean("delayed") }
        val started = SystemClock.elapsedRealtime()
        check(repository.logout().isSuccess) { "Concurrent logout failed" }
        check(SystemClock.elapsedRealtime() - started >= 3000) { "Logout did not await the in-flight binding" }
        check(!control("status").getBoolean("timetableBound")) { "Server retained binding after logout" }
        check(!GetuiPush.state.value.bound) { "Local cache restored a stale binding" }
        progress("Delayed binding logout left server and local state unbound")
        check(repository.login(name, password).isSuccess) { "Re-login failed" }
        await("Re-login bound") { GetuiPush.state.value.bound && control("status").getBoolean("timetableBound") }
        progress("Re-login binding confirmed")

        runOnMainSync { GetuiPush.disable(app) }
        await("Disable unbound") { !control("status").getBoolean("timetableBound") }
        val before = control("status").getInt("bindings")
        control("fault?drop=100", "POST")
        runOnMainSync { GetuiPush.enable(app) }
        await("Three failed real requests") { control("status").getInt("bindings") >= before + 3 }
        awaitRequestsIdle()
        check(!control("status").getBoolean("timetableBound")) { "Transport failure did not cover retry exhaustion" }
        control("fault", "POST")
        // A real Activity entry invokes the production foreground retry trigger.
        runOnMainSync {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        await("Foreground recovered binding") { GetuiPush.state.value.bound && control("status").getBoolean("timetableBound") }
        progress("Foreground recovered exhausted binding requests")

        runOnMainSync { GetuiPush.disable(app) }
        await("Disable before network test") { !control("status").getBoolean("timetableBound") }
        val networkAttemptStart = control("status").getInt("bindings")
        control("fault?drop=100", "POST")
        runOnMainSync { GetuiPush.enable(app) }
        await("Network scenario failed requests") { control("status").getInt("bindings") >= networkAttemptStart + 3 }
        awaitRequestsIdle()
        check(!control("status").getBoolean("timetableBound")) { "Network scenario did not exhaust requests" }
        control("fault", "POST")
        shell("input keyevent KEYCODE_HOME")
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        try {
            shell("svc wifi disable")
            shell("svc data disable")
            await("Actual default network disconnected") { connectivity.activeNetwork == null }
        } finally {
            shell("svc wifi enable")
            shell("svc data enable")
        }
        await("Background network recovery bound") {
            GetuiPush.state.value.bound && control("status").getBoolean("timetableBound")
        }
        progress("Background network recovered exhausted binding requests")
        runOnMainSync { GetuiPush.disable(app) }
        await("Final disable unbound") { !control("status").getBoolean("timetableBound") }
        check(repository.logout().isSuccess) { "Final logout failed" }
    }

    private fun progress(message: String) {
        sendStatus(0, Bundle().apply { putString("stream", message + "\n") })
    }

    private suspend fun shell(command: String) = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        Unit
    }

    private suspend fun awaitRequestsIdle() {
        var previous = control("status").getInt("bindings")
        var unchangedSince = SystemClock.elapsedRealtime()
        await("Failed requests have stopped") {
            val current = control("status").getInt("bindings")
            if (current != previous) {
                previous = current
                unchangedSince = SystemClock.elapsedRealtime()
            }
            SystemClock.elapsedRealtime() - unchangedSince >= 8000
        }
    }

    private suspend fun await(label: String, condition: suspend () -> Boolean) {
        try {
            withTimeout(90000) { while (!condition()) delay(200) }
        } catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
            error("Timed out: $label")
        }
    }

    private suspend fun control(path: String, method: String = "GET"): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL(AppEnvironment.API_BASE + "__qa/" + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 3000
            connection.readTimeout = 5000
            check(connection.responseCode == 200) { "Local verification control failed" }
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }
}
