package com.yunshu.time.performance

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunshu.time.BuildConfig
import com.yunshu.time.data.datastore.PerformancePreferences
import com.yunshu.time.data.datastore.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class StartupPerformanceState(
    val finished: Boolean = false,
    val showSuggestion: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null
)

@HiltViewModel
internal class StartupPerformanceViewModel @Inject constructor(private val settingsStore: SettingsStore) : ViewModel() {
    val preferences = settingsStore.performancePreferences.stateIn<PerformancePreferences?>(
        viewModelScope, SharingStarted.Eagerly, null
    )
    private val mutableState = MutableStateFlow(StartupPerformanceState())
    val state = mutableState.asStateFlow()

    fun skip() {
        if (!mutableState.value.saving) mutableState.value = StartupPerformanceState(finished = true)
    }

    fun measured(result: StartupFrameResult) {
        if (mutableState.value.finished) return
        val prefs = preferences.value ?: return
        val suggest = result.shouldSuggest && !prefs.performanceMode && prefs.startupCheckEnabled
        mutableState.value = StartupPerformanceState(finished = true, showSuggestion = suggest)
        if (BuildConfig.DEBUG) {
            Log.d("StartupPerformance", "frames=${result.frames} slow=${result.slowFrames} consecutive=${result.consecutiveSlowWindows} suggest=$suggest")
        }
    }

    fun choose(enablePerformanceMode: Boolean, dontAskAgain: Boolean) {
        if (mutableState.value.saving || !mutableState.value.showSuggestion) return
        mutableState.value = mutableState.value.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                if (enablePerformanceMode || dontAskAgain) {
                    settingsStore.update {
                        it.copy(
                            performanceMode = it.performanceMode || enablePerformanceMode,
                            startupPerformanceCheckEnabled = it.startupPerformanceCheckEnabled && !dontAskAgain
                        )
                    }
                }
                mutableState.value = StartupPerformanceState(finished = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(saving = false, error = "保存失败，请重试")
            }
        }
    }
}
