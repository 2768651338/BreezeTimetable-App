package com.yunshu.time.ui.timetable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoreMenuMotionTest {
    @Test
    fun revealWaitsForSpringStartThenFinishesBeforeRowsSettle() {
        assertEquals(0f, moreMenuRevealProgress(0f), 0f)
        assertEquals(1f, moreMenuRevealProgress(MORE_MENU_REVEAL_AT), 0.0001f)
        assertEquals(1f, moreMenuRevealProgress(1.02f), 1f)
        assertTrue(moreMenuRevealProgress(0.2f) > 0f)
        assertTrue(moreMenuRevealProgress(0.2f) < 1f)
    }

    @Test
    fun rowsStartInOrderAndAllReachOneTogether() {
        val early = 0.10f
        val first = moreMenuRowProgress(early, 0)
        val second = moreMenuRowProgress(early, 1)
        val third = moreMenuRowProgress(early, 2)
        assertTrue(first > second)
        assertTrue(second > third)
        assertEquals(early, first, 0f)
        assertEquals(1f, moreMenuRowProgress(1f, 0), 0.0001f)
        assertEquals(1f, moreMenuRowProgress(1f, 1), 0.0001f)
        assertEquals(1f, moreMenuRowProgress(1f, 2), 0.0001f)
    }

    @Test
    fun springOvershootStaysWithinTwoPercent() {
        val overshoot = 1.02f
        val scales = (0..2).map { moreMenuItemScale(moreMenuRowProgress(overshoot, it)) }
        assertTrue(scales.all { it in 1.009f..1.02f })
        assertEquals(0.5f, moreMenuItemScale(moreMenuRowProgress(0f, 0)), 0.0001f)
    }

    @Test
    fun closeRemovesLowerRowsFirstWhileTopRowLingers() {
        val closing = 0.12f
        val alphas = (0..2).map { moreMenuItemAlpha(moreMenuRowProgress(closing, it)) }
        assertEquals(0f, alphas[2], 0f)
        assertTrue(alphas[1] > 0f)
        assertTrue(alphas[0] > alphas[1])
        assertTrue((0..2).all { moreMenuItemAlpha(moreMenuRowProgress(0f, it)) == 0f })
    }

    @Test
    fun shadowArrivesAfterContentWithoutOvershooting() {
        assertEquals(0f, moreMenuShadowProgress(0f), 0f)
        assertEquals(0f, moreMenuShadowProgress(0.28f), 0f)
        assertTrue(moreMenuShadowProgress(0.5f) in 0.01f..0.99f)
        assertEquals(1f, moreMenuShadowProgress(1f), 0.0001f)
        assertEquals(1f, moreMenuShadowProgress(1.02f), 1f)
        assertEquals(0f, moreMenuShadowProgress(-0.1f), 0f)
    }

    @Test
    fun earlyFadeKeepsRowsTranslucentWhileScaleIsAlreadyMoving() {
        val early = moreMenuRowProgress(0.25f, 0)
        val scale = moreMenuItemScale(early)
        val alpha = moreMenuItemAlpha(early)
        assertTrue(scale > 0.6f)
        assertTrue(alpha < scale - 0.3f)
        assertEquals(1f, moreMenuItemAlpha(1.02f), 1f)
    }
}
