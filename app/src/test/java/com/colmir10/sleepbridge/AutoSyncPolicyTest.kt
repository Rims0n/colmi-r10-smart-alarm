package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5: 세션 종료 직후 자동 이력 동기화 실행 여부 판단 (순수 Kotlin — JVM 단위 테스트).
 *
 * 규칙: 설정 ON · 추적 15분 이상 · 마지막 자동 동기화 후 5분 경과.
 */
class AutoSyncPolicyTest {

    private val min = 60_000L
    private val start = 1_796_000_000_000L // 임의의 시작 시각

    // ---------------------------------------------------------------------
    // 상수
    // ---------------------------------------------------------------------

    @Test
    fun constants_matchBrief() {
        assertEquals(15L, AutoSyncPolicy.MIN_TRACKING_MINUTES)
        assertEquals(15 * min, AutoSyncPolicy.MIN_TRACKING_DURATION_MS)
        assertEquals(5 * min, AutoSyncPolicy.COOLDOWN_MS)
        assertEquals(90_000L, AutoSyncPolicy.TOTAL_TIMEOUT_MS)
    }

    // ---------------------------------------------------------------------
    // 15분 경계
    // ---------------------------------------------------------------------

    @Test
    fun exactly15Minutes_runs() {
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = start + 15 * min,
            lastAutoSyncMs = 0L
        )
        assertTrue(d.shouldRun)
        assertEquals(15L, d.trackingMinutes)
        assertEquals("추적 종료(15분) 감지 → 수면 · HRV · 체온 · SpO2 · 걸음 이력 동기화 시작", d.reason)
    }

    @Test
    fun oneMillisecondUnder15Minutes_skips() {
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = start + 15 * min - 1L,
            lastAutoSyncMs = 0L
        )
        assertFalse(d.shouldRun)
        assertEquals(14L, d.trackingMinutes)
        assertEquals("짧은 추적(14분)이라 자동 동기화 건너뜀 (15분 이상 시 실행)", d.reason)
    }

    @Test
    fun tenSecondSensorTest_skips() {
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = start + 10_000L,
            lastAutoSyncMs = 0L
        )
        assertFalse(d.shouldRun)
        assertEquals("짧은 추적(0분)이라 자동 동기화 건너뜀 (15분 이상 시 실행)", d.reason)
    }

    @Test
    fun fullNightSleep_runs() {
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = start + 8 * 60 * min + 38 * min,
            lastAutoSyncMs = 0L
        )
        assertTrue(d.shouldRun)
        assertEquals(518L, d.trackingMinutes)
        assertTrue(d.reason.startsWith("추적 종료(518분) 감지"))
    }

    // ---------------------------------------------------------------------
    // 설정 OFF
    // ---------------------------------------------------------------------

    @Test
    fun toggleOff_skipsEvenAfterLongSleep() {
        val d = AutoSyncPolicy.decide(
            enabled = false,
            trackingStartMs = start,
            stopAtMs = start + 8 * 60 * min,
            lastAutoSyncMs = 0L
        )
        assertFalse(d.shouldRun)
        assertEquals("설정 OFF — 자동 이력 동기화 건너뜀", d.reason)
        assertEquals(480L, d.trackingMinutes)
    }

    // ---------------------------------------------------------------------
    // 5분 쿨다운 (같은 종료 요청이 중복으로 와도 두 번 실행하지 않는다)
    // ---------------------------------------------------------------------

    @Test
    fun neverAutoSynced_runs() {
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = start + 30 * min,
            lastAutoSyncMs = 0L
        )
        assertTrue(d.shouldRun)
    }

    @Test
    fun within5MinutesOfLastAutoSync_skips() {
        val stopAt = start + 60 * min
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = stopAt,
            lastAutoSyncMs = stopAt - 5 * min + 1L
        )
        assertFalse(d.shouldRun)
        assertEquals("최근 자동 동기화 후 5분이 지나지 않아 건너뜀", d.reason)
    }

    @Test
    fun exactly5MinutesAfterLastAutoSync_runs() {
        val stopAt = start + 60 * min
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = stopAt,
            lastAutoSyncMs = stopAt - 5 * min
        )
        assertTrue(d.shouldRun)
    }

    @Test
    fun clockWentBackwardsSinceLastAutoSync_skips() {
        val stopAt = start + 60 * min
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = stopAt,
            lastAutoSyncMs = stopAt + 10_000L
        )
        assertFalse(d.shouldRun)
    }

    @Test
    fun cooldownSkippedEvenWhenTrackingWasLong_enough() {
        // 15분 이상이어도 쿨다운 중이면 건너뜀 — 두 조건이 모두 필요
        val stopAt = start + 20 * min
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = stopAt,
            lastAutoSyncMs = stopAt - 60_000L
        )
        assertFalse(d.shouldRun)
    }

    // ---------------------------------------------------------------------
    // 시작 시각을 모르는 경우 / 시계 역행
    // ---------------------------------------------------------------------

    @Test
    fun unknownTrackingStart_skips() {
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = 0L,
            stopAtMs = start + 60 * min,
            lastAutoSyncMs = 0L
        )
        assertFalse(d.shouldRun)
        assertEquals(0L, d.trackingDurationMs)
        assertEquals("짧은 추적(0분)이라 자동 동기화 건너뜀 (15분 이상 시 실행)", d.reason)
    }

    @Test
    fun stopBeforeStart_skips() {
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start + 60 * min,
            stopAtMs = start,
            lastAutoSyncMs = 0L
        )
        assertFalse(d.shouldRun)
        assertEquals(0L, d.trackingDurationMs)
    }

    @Test
    fun decisionTrackingMinutes_isFloorOfDuration() {
        val d = AutoSyncPolicy.decide(
            enabled = true,
            trackingStartMs = start,
            stopAtMs = start + 42 * min + 59_999L,
            lastAutoSyncMs = 0L
        )
        assertTrue(d.shouldRun)
        assertEquals(42L, d.trackingMinutes)
    }
}
