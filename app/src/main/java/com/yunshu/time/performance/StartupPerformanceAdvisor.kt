package com.yunshu.time.performance

import android.view.Window
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunshu.time.data.datastore.PerformancePreferences

@Composable
internal fun StartupPerformanceAdvisor(
    window: Window,
    preferences: PerformancePreferences?,
    vm: StartupPerformanceViewModel
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focused = LocalWindowInfo.current.isWindowFocused
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val eligible = preferences?.let { !it.performanceMode && it.startupCheckEnabled } == true && !state.finished && focused
    LaunchedEffect(preferences) {
        if (preferences?.let { it.performanceMode || !it.startupCheckEnabled } == true) vm.skip()
    }
    LifecycleResumeEffect(eligible) {
        val monitor = if (eligible) StartupFrameMonitor(window) { result ->
            if (window.decorView.hasWindowFocus() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                vm.measured(result)
            } else {
                vm.skip()
            }
        }.also { it.start() } else null
        onPauseOrDispose { monitor?.close() }
    }

    var dontAskAgain by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.showSuggestion) {
        if (!state.showSuggestion) dontAskAgain = false
    }
    if (state.showSuggestion && preferences?.performanceMode == false && preferences.startupCheckEnabled) {
        // 卡顿提示本身使用纯色对话框，避免再叠加玻璃采样和折射负载。
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = { if (!state.saving) vm.choose(false, dontAskAgain) },
            title = { Text("检测到界面卡顿") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("启动后检测到持续掉帧。开启性能模式可关闭玻璃特效，让界面更流畅。你可以随时在设置中切换。")
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp).defaultMinSize(minHeight = 48.dp)
                            .toggleable(dontAskAgain, enabled = !state.saving, role = Role.Checkbox, onValueChange = { dontAskAgain = it }),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = dontAskAgain, onCheckedChange = null, enabled = !state.saving,
                            modifier = Modifier.padding(end = 8.dp))
                        Text("不再提示", modifier = Modifier.weight(1f))
                    }
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.choose(true, dontAskAgain) }, enabled = !state.saving) {
                    Text(if (state.saving) "正在保存…" else "开启性能模式")
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.choose(false, dontAskAgain) }, enabled = !state.saving) { Text("暂不切换") }
            }
        )
    }
}
