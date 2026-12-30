package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.1: 포그라운드 서비스 알림 문구 — 최소 상태 라벨 + R10 배터리 % (순수 Kotlin — JVM 단위 테스트).
 *
 * 알림에는 Hz·샘플 수·가속도 크기·배치 초·심박·SpO2 같은 실측값이 들어가면 안 된다.
 */
class NotificationStatusTest {

    // ---------------------------------------------------------------------
    // 일시정지
    // ---------------------------------------------------------------------

    @Test
    fun paused_withBattery() {
        assertEquals(
            "일시정지 · 배터리 78%",
            NotificationStatus.format(
                paused = true, pollNow = false, pollingActive = false,
                batteryLevel = 78, charging = false
            )
        )
    }

    @Test
    fun paused_charging() {
        assertEquals(
            "일시정지 · 배터리 78%(충전)",
            NotificationStatus.format(
                paused = true, pollNow = false, pollingActive = false,
                batteryLevel = 78, charging = true
            )
        )
    }

    @Test
    fun paused_withoutBattery() {
        assertEquals(
            "일시정지",
            NotificationStatus.format(
                paused = true, pollNow = false, pollingActive = false,
                batteryLevel = null, charging = false
            )
        )
    }

    // ---------------------------------------------------------------------
    // 대기 중 (기상 창 밖)
    // ---------------------------------------------------------------------

    @Test
    fun waiting_withBattery() {
        assertEquals(
            "대기 중 · 배터리 55%",
            NotificationStatus.format(
                paused = false, pollNow = false, pollingActive = false,
                batteryLevel = 55, charging = false
            )
        )
    }

    @Test
    fun waiting_charging() {
        assertEquals(
            "대기 중 · 배터리 55%(충전)",
            NotificationStatus.format(
                paused = false, pollNow = false, pollingActive = true,
                batteryLevel = 55, charging = true
            )
        )
    }

    @Test
    fun waiting_withoutBattery() {
        assertEquals(
            "대기 중",
            NotificationStatus.format(
                paused = false, pollNow = false, pollingActive = false,
                batteryLevel = null, charging = false
            )
        )
    }

    // ---------------------------------------------------------------------
    // 준비 중 (poller == null)
    // ---------------------------------------------------------------------

    @Test
    fun preparing_withBattery() {
        assertEquals(
            "준비 중 · 배터리 90%",
            NotificationStatus.format(
                paused = false, pollNow = true, pollingActive = false,
                batteryLevel = 90, charging = false
            )
        )
    }

    @Test
    fun preparing_charging() {
        assertEquals(
            "준비 중 · 배터리 90%(충전)",
            NotificationStatus.format(
                paused = false, pollNow = true, pollingActive = false,
                batteryLevel = 90, charging = true
            )
        )
    }

    @Test
    fun preparing_withoutBattery() {
        assertEquals(
            "준비 중",
            NotificationStatus.format(
                paused = false, pollNow = true, pollingActive = false,
                batteryLevel = null, charging = false
            )
        )
    }

    // ---------------------------------------------------------------------
    // 동작 중
    // ---------------------------------------------------------------------

    @Test
    fun active_withBattery() {
        assertEquals(
            "동작 중 · 배터리 42%",
            NotificationStatus.format(
                paused = false, pollNow = true, pollingActive = true,
                batteryLevel = 42, charging = false
            )
        )
    }

    @Test
    fun active_charging() {
        assertEquals(
            "동작 중 · 배터리 42%(충전)",
            NotificationStatus.format(
                paused = false, pollNow = true, pollingActive = true,
                batteryLevel = 42, charging = true
            )
        )
    }

    @Test
    fun active_withoutBattery() {
        assertEquals(
            "동작 중",
            NotificationStatus.format(
                paused = false, pollNow = true, pollingActive = true,
                batteryLevel = null, charging = false
            )
        )
    }

    @Test
    fun active_zeroBattery_isStillShown() {
        assertEquals(
            "동작 중 · 배터리 0%",
            NotificationStatus.format(
                paused = false, pollNow = true, pollingActive = true,
                batteryLevel = 0, charging = false
            )
        )
    }

    @Test
    fun chargingDefaultsToFalse() {
        assertEquals(
            "동작 중 · 배터리 42%",
            NotificationStatus.format(
                paused = false, pollNow = true, pollingActive = true,
                batteryLevel = 42
            )
        )
    }

    // ---------------------------------------------------------------------
    // 우선순위: paused → !pollNow → !pollingActive → 동작 중
    // ---------------------------------------------------------------------

    @Test
    fun paused_takesPriorityOverEverything() {
        assertEquals(
            "일시정지",
            NotificationStatus.format(
                paused = true, pollNow = true, pollingActive = true,
                batteryLevel = null, charging = false
            )
        )
    }

    @Test
    fun pollNowTakesPriorityOverPollerPresence() {
        // 대기 중이면 폴러가 남아 있든 없든 "대기 중"
        assertEquals(
            "대기 중",
            NotificationStatus.format(
                paused = false, pollNow = false, pollingActive = true,
                batteryLevel = null, charging = false
            )
        )
    }

    // ---------------------------------------------------------------------
    // 최소 문구 — 실측값이 절대 들어가지 않는다
    // ---------------------------------------------------------------------

    @Test
    fun format_containsNoMeasuredValues() {
        val banned = listOf("Hz", "샘플", "m/s", "배치", "bpm", "SpO2", "심박", "최근", "폴링 중")
        val cases = listOf(
            NotificationStatus.format(true, false, false, 78, true),
            NotificationStatus.format(false, false, false, 55, false),
            NotificationStatus.format(false, true, false, null, false),
            NotificationStatus.format(false, true, true, 42, true)
        )
        for (text in cases) {
            for (token in banned) {
                assertFalse("알림 문구에 '$token' 이 들어가면 안 됨: $text", text.contains(token))
            }
        }
    }

    // ---------------------------------------------------------------------
    // 자동 동기화 알림 문구 (withBattery)
    // ---------------------------------------------------------------------

    @Test
    fun autoSyncLabels_withBattery() {
        assertEquals(
            "자동 이력 동기화 중 · 배터리 42%",
            NotificationStatus.withBattery(NotificationStatus.AUTO_SYNC_RUNNING, 42, false)
        )
        assertEquals(
            "자동 동기화 준비 중 · 배터리 42%(충전)",
            NotificationStatus.withBattery(NotificationStatus.AUTO_SYNC_PREPARING, 42, true)
        )
        assertEquals(
            "자동 동기화 준비 중",
            NotificationStatus.withBattery(NotificationStatus.AUTO_SYNC_PREPARING, null, false)
        )
        assertEquals(
            "자동 이력 동기화 중",
            NotificationStatus.withBattery(NotificationStatus.AUTO_SYNC_RUNNING, null, false)
        )
    }

    // ---------------------------------------------------------------------
    // 중복 게시 억제 (shouldPost)
    // ---------------------------------------------------------------------

    @Test
    fun shouldPost_firstTextIsAlwaysPosted() {
        assertTrue(NotificationStatus.shouldPost(null, "준비 중"))
        assertTrue(NotificationStatus.shouldPost(null, "동작 중 · 배터리 42%"))
    }

    @Test
    fun shouldPost_sameTextIsSuppressed() {
        assertFalse(NotificationStatus.shouldPost("동작 중 · 배터리 42%", "동작 중 · 배터리 42%"))
        assertFalse(NotificationStatus.shouldPost("일시정지", "일시정지"))
    }

    @Test
    fun shouldPost_changedTextIsPosted() {
        assertTrue(NotificationStatus.shouldPost("준비 중", "동작 중 · 배터리 42%"))
        // 상태가 같아도 배터리 숫자가 바뀌면 문구가 바뀌므로 게시한다
        assertTrue(NotificationStatus.shouldPost("동작 중 · 배터리 42%", "동작 중 · 배터리 41%"))
        // 충전 표시만 바뀌어도 문구가 바뀌므로 게시한다
        assertTrue(NotificationStatus.shouldPost("동작 중 · 배터리 42%", "동작 중 · 배터리 42%(충전)"))
        // 배터리 정보가 새로 생기면 게시한다
        assertTrue(NotificationStatus.shouldPost("동작 중", "동작 중 · 배터리 42%"))
    }

    @Test
    fun shouldPost_afterResetNullPostsAgain() {
        var cached: String? = "동작 중 · 배터리 42%"
        val next = "동작 중 · 배터리 42%"
        assertFalse(NotificationStatus.shouldPost(cached, next))
        cached = null // 서비스 종료·재시작 시 초기화
        assertTrue(NotificationStatus.shouldPost(cached, next))
    }
}
