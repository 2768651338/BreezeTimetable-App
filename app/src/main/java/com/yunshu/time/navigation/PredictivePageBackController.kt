package com.yunshu.time.navigation

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

/** 使用真实系统 BackEvent，变换当前窗口内容；透明窗口下方是实际上一页 Activity。 */
class PredictivePageBackController(
    private val activity: ComponentActivity,
    private val isBackBlocked: () -> Boolean = { false }
) {
    private val content: View = activity.findViewById(android.R.id.content)
    private val originalOutline = content.outlineProvider
    private val originalClip = content.clipToOutline
    private val density = activity.resources.displayMetrics.density
    private val easing = PathInterpolator(0.1f, 0.1f, 0f, 1f)
    private val settleEasing = PathInterpolator(0.2f, 0f, 0f, 1f)
    private var animator: ValueAnimator? = null
    private var progress = 0f
    private var startY = 0f
    private var offsetY = 0f
    private var direction = 1f
    private var radius = 0f
    private var tracking = false
    private var committing = false
    private var finished = false

    private val outline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }

    private val callback = object : OnBackPressedCallback(true) {
        override fun handleOnBackStarted(backEvent: BackEventCompat) {
            if (blockIfLocked()) return
            if (committing || finished || content.width == 0 || content.height == 0) return
            stopAnimator()
            tracking = true
            startY = backEvent.touchY
            offsetY = 0f
            direction = if (backEvent.swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
            content.outlineProvider = outline
            content.clipToOutline = true
            applyProgress(backEvent.progress)
        }

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            if (blockIfLocked()) return
            if (!tracking || committing || finished) return
            val limitY = minOf(24f * density, content.height * 0.03f)
            offsetY = ((backEvent.touchY - startY) * 0.12f).coerceIn(-limitY, limitY)
            applyProgress(backEvent.progress)
        }

        override fun handleOnBackCancelled() {
            if (blockIfLocked()) return
            if (!tracking || committing || finished) return
            tracking = false
            val initial = progress
            val initialY = offsetY
            animate(180L, update = { fraction ->
                offsetY = initialY * (1f - fraction)
                applyProgress(initial * (1f - fraction))
            }, complete = ::reset)
        }

        override fun handleOnBackPressed() {
            if (blockIfLocked()) return
            if (committing || finished) return
            if (!tracking) {
                finishOnce()
                return
            }
            tracking = false
            committing = true
            val initial = progress
            animate(150L, update = { fraction ->
                applyProgress(initial + (1f - initial) * fraction)
                content.alpha = 1f - fraction
            }, complete = ::finishOnce)
        }
    }

    init {
        activity.onBackPressedDispatcher.addCallback(activity, callback)
    }

    private fun applyProgress(value: Float) {
        progress = value.coerceIn(0f, 1f)
        val eased = easing.getInterpolation(progress)
        content.pivotX = content.width / 2f
        content.pivotY = content.height / 2f
        content.scaleX = 1f - 0.10f * eased
        content.scaleY = 1f - 0.10f * eased
        // 位移小于缩放留白，保证左右两侧的圆角都留在屏幕内。
        content.translationX = direction * minOf(content.width * 0.03f, 16f * density) * eased
        content.translationY = offsetY * eased
        radius = 32f * density * eased
        content.invalidateOutline()
    }

    private fun animate(duration: Long, update: (Float) -> Unit, complete: () -> Unit) {
        stopAnimator()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = settleEasing
            addUpdateListener { update(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    animator = null
                    complete()
                }
            })
            start()
        }
    }

    private fun stopAnimator() {
        animator?.let {
            it.removeAllUpdateListeners()
            it.removeAllListeners()
            it.cancel()
        }
        animator = null
    }

    @Suppress("DEPRECATION")
    private fun finishOnce() {
        if (blockIfLocked()) return
        if (finished) return
        stopAnimator()
        finished = true
        committing = false
        if (!activity.isFinishing && !activity.isDestroyed) {
            activity.finish()
            // 兼容层已绘制结束帧，避免再叠加一次系统窗口退出动画。
            activity.overridePendingTransition(0, 0)
        }
    }

    private fun blockIfLocked(): Boolean {
        if (!isBackBlocked()) return false
        committing = false
        reset()
        return true
    }

    private fun reset() {
        stopAnimator()
        tracking = false
        progress = 0f
        offsetY = 0f
        radius = 0f
        content.scaleX = 1f
        content.scaleY = 1f
        content.translationX = 0f
        content.translationY = 0f
        content.alpha = 1f
        content.outlineProvider = originalOutline
        content.clipToOutline = originalClip
        content.invalidateOutline()
    }

    fun onHostPaused() {
        if (finished) return
        if (committing) finishOnce() else reset()
    }

    fun dispose() {
        callback.remove()
        reset()
    }
}
