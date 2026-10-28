package com.yunshu.time.performance

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.view.FrameMetrics
import android.view.Window
import java.util.concurrent.atomic.AtomicBoolean

internal data class StartupFrameResult(
    val shouldSuggest: Boolean,
    val frames: Int,
    val slowFrames: Int,
    val consecutiveSlowWindows: Int
)

/** 有限的真实渲染采样，不驱动画面、不跑基准负载，所有逐帧统计在独立线程完成。 */
internal class StartupFrameMonitor(
    private val window: Window,
    private val onComplete: (StartupFrameResult) -> Unit
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val completed = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("StartupFrames", Process.THREAD_PRIORITY_BACKGROUND)
    private lateinit var handler: Handler
    private var attached = false
    private val fallbackBudget = (1_000_000_000.0 /
        (window.decorView.display?.refreshRate?.takeIf { it.isFinite() && it in 20f..240f } ?: 60f)).toLong()
    private var collectAfter = 0L
    private var bucketStart = 0L
    private var bucketFrames = 0
    private var bucketSlow = 0
    private var consecutiveSlow = 0
    private var frames = 0
    private var slowFrames = 0
    private var lastFrameStart = 0L

    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
        if (!closed.get() && !completed.get()) sample(metrics, dropped)
    }

    fun start() {
        check(Looper.myLooper() == Looper.getMainLooper())
        thread.start()
        handler = Handler(thread.looper)
        if (!window.decorView.isHardwareAccelerated) {
            finish(false)
            return
        }
        try {
            window.addOnFrameMetricsAvailableListener(listener, handler)
            attached = true
            // 没有绘制或指标不完整时自然结束，绝不把缺少帧报告视为卡顿。
            handler.postDelayed({ finish(false) }, MAX_LIFETIME_MS)
        } catch (_: RuntimeException) {
            finish(false)
        }
    }

    private fun sample(metrics: FrameMetrics, dropped: Int) {
        val started = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
        if (started <= lastFrameStart) return
        lastFrameStart = started
        if (collectAfter == 0L) {
            // 从首帧真正完成后预热，首帧本身很慢时也不会立即开始判断。
            collectAfter = System.nanoTime() + WARMUP_NS
            bucketStart = collectAfter
        }
        if (started < collectAfter || metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) != 0L) return
        val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        if (duration <= 0L) return
        if (dropped > 0) {
            // 报告丢失只代表采样不完整，不能凭此推测掉帧。
            resetBucket(started)
            consecutiveSlow = 0
        }
        if (started - bucketStart >= WINDOW_NS) {
            if (started - bucketStart < WINDOW_NS * 2) {
                val slow = bucketFrames >= 4 && bucketSlow >= 3 && bucketSlow.toDouble() / bucketFrames >= 0.30
                consecutiveSlow = if (slow) consecutiveSlow + 1 else 0
            } else {
                consecutiveSlow = 0
            }
            resetBucket(started)
            if (consecutiveSlow >= 2) {
                finish(true)
                return
            }
        }
        val deadline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) metrics.getMetric(FrameMetrics.DEADLINE) else -1L
        val budget = deadline.takeIf { it in 1_000_000L..100_000_000L } ?: fallbackBudget
        // 留出微小调度波动；使用系统帧预算适配高刷新率，不硬编码 60 FPS。
        val slow = duration > maxOf(budget * 3 / 2, budget + 4_000_000L)
        frames++
        bucketFrames++
        if (slow) {
            slowFrames++
            bucketSlow++
        }
        if (started - collectAfter >= OBSERVE_NS) finish(false)
    }

    private fun resetBucket(started: Long) {
        bucketStart = started
        bucketFrames = 0
        bucketSlow = 0
    }

    private fun finish(shouldSuggest: Boolean) {
        if (!completed.compareAndSet(false, true)) return
        val result = StartupFrameResult(shouldSuggest, frames, slowFrames, consecutiveSlow)
        mainHandler.post {
            if (!closed.get()) {
                // 完成即自行释放，不依赖界面重组或提示是否有机会显示。
                close()
                onComplete(result)
            }
        }
    }

    override fun close() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (!closed.compareAndSet(false, true)) return
        if (attached) window.removeOnFrameMetricsAvailableListener(listener)
        mainHandler.removeCallbacksAndMessages(null)
        if (::handler.isInitialized) handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }

    private companion object {
        const val WARMUP_NS = 3_000_000_000L
        const val WINDOW_NS = 2_500_000_000L
        const val OBSERVE_NS = 12_000_000_000L
        const val MAX_LIFETIME_MS = 25_000L
    }
}
