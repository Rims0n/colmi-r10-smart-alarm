package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * v8.1: 알람 울림 세션 키(중복 재생 방지) 단위 테스트 (순수 Kotlin).
 *
 * 같은 세션 키 = 이미 울리는 중인 알람 → AlarmRingingService 가 소리를 다시 시작하지 않는다.
 * 다른 세션 키 = 새 알람 발동(또는 테스트 스누즈 재알람) → 소리를 새로 시작한다.
 */
class AlarmRingSessionTest {

    @Test
    fun sameAlarmTriggerGivesSameSessionKey() {
        val first = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_BACKUP, 1_700_000_000_000L, "alarm-a")
        val second = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_BACKUP, 1_700_000_000_000L, "alarm-a")
        assertEquals(first, second)
    }

    @Test
    fun newTriggerTimeGivesNewSessionKey() {
        val fired = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_BACKUP, 1_700_000_000_000L, "alarm-a")
        val reRing = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_BACKUP, 1_700_000_000_500L, "alarm-a")
        assertNotEquals(fired, reRing)
    }

    @Test
    fun differentKindGivesNewSessionKey() {
        val backup = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_BACKUP, 1_700_000_000_000L, "alarm-a")
        val snooze = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_SNOOZE, 1_700_000_000_000L, "alarm-a")
        val smart = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_SMART, 1_700_000_000_000L, "alarm-a")
        assertNotEquals(backup, snooze)
        assertNotEquals(snooze, smart)
        assertNotEquals(backup, smart)
    }

    @Test
    fun differentAlarmGivesNewSessionKey() {
        val a = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_SMART, 1_700_000_000_000L, "alarm-a")
        val b = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_SMART, 1_700_000_000_000L, "alarm-b")
        assertNotEquals(a, b)
    }

    @Test
    fun nullAndBlankAlarmIdAreTheSameSession() {
        val a = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_TEST, 42L, null)
        val b = AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_TEST, 42L, "")
        assertEquals(a, b)
    }

    @Test
    fun requestSessionKeyMatchesItsFields() {
        val request = AlarmRingRequest(
            kind = AlarmScheduler.KIND_SMART,
            targetMs = 2_000L,
            triggerAtMs = 1_000L,
            alarmId = "alarm-1"
        )
        assertEquals(AlarmRingRequest.sessionKeyOf(AlarmScheduler.KIND_SMART, 1_000L, "alarm-1"), request.sessionKey)
    }

    @Test
    fun testSnoozeReRingIsANewSession() {
        // 테스트 스누즈 10초 재알람은 triggerAtMs 가 새 값으로 와서 새 세션으로 울린다
        val firstRing = AlarmRingRequest(kind = AlarmScheduler.KIND_TEST, targetMs = 0L, triggerAtMs = 1_000L)
        val reRing = AlarmRingRequest(kind = AlarmScheduler.KIND_TEST, targetMs = 0L, triggerAtMs = 11_000L)
        assertNotEquals(firstRing.sessionKey, reRing.sessionKey)
    }
}
