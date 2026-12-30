package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * v8: 다중 알람 중 다음 알람 선택 · 자정 넘김 · 같은 시각 충돌 · 1회성 · 밤새 연결 계산 (순수 Kotlin — JVM 단위 테스트).
 * 기준 시간대는 Asia/Seoul 고정. 2026-12-26 = 토요일, 12-27 = 일요일, 12-28 = 월요일.
 */
class AlarmPlanMathTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute, second).atZone(zone).toInstant().toEpochMilli()

    private fun alarm(
        id: String,
        hour: Int,
        minute: Int,
        mask: Int = AlarmItem.ALL_DAYS_MASK,
        enabled: Boolean = true,
        window: Int = 25,
        sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL,
        snooze: Int = 5,
        label: String = "",
        soundUri: String? = null,
        soundTitle: String? = null
    ) = AlarmItem(id, label, enabled, hour, minute, mask, window, sensitivity, snooze, soundUri, soundTitle)

    private val weekdayAlarm = alarm("weekday", 6, 25, mask = AlarmItem.WEEKDAY_MASK, label = "평일 출근")
    private val weekendAlarm = alarm("weekend", 8, 25, mask = AlarmItem.WEEKEND_MASK, label = "주말")

    // ---------------------------------------------------------------------
    // 단일 알람 다음 목표 시각
    // ---------------------------------------------------------------------

    @Test
    fun daily_sameDayWhenTargetAhead() {
        val now = at(2026, 12, 26, 0, 30) // 토요일 00:30
        assertEquals(at(2026, 12, 26, 6, 25), AlarmPlanMath.nextTargetMs(alarm("d", 6, 25), now, zone))
        assertEquals(DayOfWeek.SATURDAY, LocalDateTime.of(2026, 12, 26, 6, 25).dayOfWeek)
    }

    @Test
    fun daily_nextDayAfterTargetPassed_andExactlyAtTargetRollsOver() {
        val a = alarm("d", 6, 25)
        assertEquals(at(2026, 12, 27, 6, 25), AlarmPlanMath.nextTargetMs(a, at(2026, 12, 26, 7, 0), zone))
        // 목표 시각 정각(now == target)은 "엄격히 뒤"가 아니므로 다음 날
        assertEquals(at(2026, 12, 27, 6, 25), AlarmPlanMath.nextTargetMs(a, at(2026, 12, 26, 6, 25), zone))
        // 1초 전이면 오늘 그 시각
        assertEquals(at(2026, 12, 26, 6, 25), AlarmPlanMath.nextTargetMs(a, at(2026, 12, 26, 6, 24, 59), zone))
    }

    @Test
    fun daily_rollsOverMidnight_forEarlyMorningTarget() {
        val a = alarm("dawn", 0, 30)
        val target = AlarmPlanMath.nextTargetMs(a, at(2026, 12, 26, 23, 30), zone) // 토요일 밤
        assertEquals(at(2026, 12, 27, 0, 30), target)
        assertEquals(DayOfWeek.SUNDAY, LocalDateTime.of(2026, 12, 27, 0, 30).dayOfWeek)
    }

    @Test
    fun daily_lateNightTargetFromAfternoonIsSameDay() {
        val a = alarm("night", 23, 45)
        assertEquals(at(2026, 12, 26, 23, 45), AlarmPlanMath.nextTargetMs(a, at(2026, 12, 26, 14, 0), zone))
        // 23:45 를 넘긴 23:50 → 다음 날 23:45
        assertEquals(at(2026, 12, 27, 23, 45), AlarmPlanMath.nextTargetMs(a, at(2026, 12, 26, 23, 50), zone))
    }

    @Test
    fun weekdayAlarm_fromSaturdayJumpsToMonday() {
        val target = AlarmPlanMath.nextTargetMs(weekdayAlarm, at(2026, 12, 26, 1, 0), zone)
        assertEquals(at(2026, 12, 28, 6, 25), target) // 월요일
        assertEquals(DayOfWeek.MONDAY, LocalDateTime.of(2026, 12, 28, 6, 25).dayOfWeek)
        // 일요일 밤 → 월요일 아침
        assertEquals(at(2026, 12, 28, 6, 25), AlarmPlanMath.nextTargetMs(weekdayAlarm, at(2026, 12, 27, 22, 0), zone))
        // 월요일 05:00 → 같은 날 06:25
        assertEquals(at(2026, 12, 28, 6, 25), AlarmPlanMath.nextTargetMs(weekdayAlarm, at(2026, 12, 28, 5, 0), zone))
        // 금요일 07:00 (지남) → 다음 주 월요일
        assertEquals(at(2027, 1, 4, 6, 25), AlarmPlanMath.nextTargetMs(weekdayAlarm, at(2027, 1, 1, 7, 0), zone))
    }

    @Test
    fun weekendAlarm_fromFridayEveningToSaturday_andSundayToNextSaturday() {
        assertEquals(at(2026, 12, 26, 8, 25), AlarmPlanMath.nextTargetMs(weekendAlarm, at(2026, 12, 25, 22, 0), zone))
        assertEquals(at(2027, 1, 2, 8, 25), AlarmPlanMath.nextTargetMs(weekendAlarm, at(2026, 12, 27, 9, 0), zone))
        // 토요일 07:00 → 같은 날 08:25
        assertEquals(at(2026, 12, 26, 8, 25), AlarmPlanMath.nextTargetMs(weekendAlarm, at(2026, 12, 26, 7, 0), zone))
    }

    @Test
    fun customMask_onlySelectedDays() {
        val wed = alarm("wed", 6, 25, mask = AlarmItem.dayBit(DayOfWeek.WEDNESDAY))
        assertEquals(at(2026, 12, 30, 6, 25), AlarmPlanMath.nextTargetMs(wed, at(2026, 12, 26, 12, 0), zone))
        assertEquals(at(2027, 1, 6, 6, 25), AlarmPlanMath.nextTargetMs(wed, at(2026, 12, 30, 7, 0), zone))

        val monThu = alarm("mt", 6, 25, mask = AlarmItem.dayBit(DayOfWeek.MONDAY) or AlarmItem.dayBit(DayOfWeek.THURSDAY))
        assertEquals(at(2026, 12, 28, 6, 25), AlarmPlanMath.nextTargetMs(monThu, at(2026, 12, 26, 12, 0), zone))
        assertEquals(at(2026, 12, 31, 6, 25), AlarmPlanMath.nextTargetMs(monThu, at(2026, 12, 28, 7, 0), zone))
    }

    @Test
    fun oneShot_withoutRepeatDays_firesOnceThenNextDayIfMissed() {
        val once = alarm("once", 6, 25, mask = 0)
        // 토요일 00:30 → 오늘 06:25
        assertEquals(at(2026, 12, 26, 6, 25), AlarmPlanMath.nextTargetMs(once, at(2026, 12, 26, 0, 30), zone))
        // 토요일 07:00 (이미 지남) → 일요일 06:25 (요일 제한 없이 다음 날 같은 시각)
        assertEquals(at(2026, 12, 27, 6, 25), AlarmPlanMath.nextTargetMs(once, at(2026, 12, 26, 7, 0), zone))
        // 자정 넘김
        assertEquals(at(2026, 12, 27, 0, 10), AlarmPlanMath.nextTargetMs(alarm("once2", 0, 10, mask = 0), at(2026, 12, 26, 23, 50), zone))
    }

    // ---------------------------------------------------------------------
    // 다중 알람 중 다음 1건 선택
    // ---------------------------------------------------------------------

    @Test
    fun planNext_weekday0625_weekend0825_fromSaturdayEarlyMorning_picksWeekend() {
        val now = at(2026, 12, 26, 1, 0) // 토요일 01:00
        val plan = AlarmPlanMath.planNext(listOf(weekdayAlarm, weekendAlarm), now, true, zone)
        assertNotNull(plan)
        assertEquals("weekend", plan!!.alarmId)
        assertEquals(at(2026, 12, 26, 8, 25), plan.targetMs)
        assertEquals(at(2026, 12, 26, 8, 0), plan.windowStartMs) // 창 25분
        assertEquals(at(2026, 12, 26, 8, 0), plan.monitoringStartMs)
        assertEquals("주말", plan.label)
    }

    @Test
    fun planNext_weekday0625_weekend0825_fromSaturdayAfterWeekend_picksSundayWeekend() {
        val now = at(2026, 12, 26, 9, 0) // 토요일 08:25 지남 → 같은 주말 일요일 08:25 가 월요일 06:25 보다 먼저
        val plan = AlarmPlanMath.planNext(listOf(weekdayAlarm, weekendAlarm), now, true, zone)!!
        assertEquals("weekend", plan.alarmId)
        assertEquals(at(2026, 12, 27, 8, 25), plan.targetMs) // 일요일
        assertEquals(at(2026, 12, 27, 8, 0), plan.windowStartMs)
    }

    @Test
    fun planNext_sundayMorningAfterWeekend_picksMondayWeekday() {
        val plan = AlarmPlanMath.planNext(listOf(weekdayAlarm, weekendAlarm), at(2026, 12, 27, 9, 0), true, zone)!!
        assertEquals("weekday", plan.alarmId)
        assertEquals(at(2026, 12, 28, 6, 25), plan.targetMs)
    }

    @Test
    fun planNext_fridayEvening_picksSaturdayWeekend() {
        val plan = AlarmPlanMath.planNext(listOf(weekdayAlarm, weekendAlarm), at(2026, 12, 25, 22, 0), true, zone)!!
        assertEquals("weekend", plan.alarmId)
        assertEquals(at(2026, 12, 26, 8, 25), plan.targetMs)
    }

    @Test
    fun planNext_mondayBeforeWeekday_picksWeekday() {
        val plan = AlarmPlanMath.planNext(listOf(weekdayAlarm, weekendAlarm), at(2026, 12, 28, 5, 30), true, zone)!!
        assertEquals("weekday", plan.alarmId)
        assertEquals(at(2026, 12, 28, 6, 25), plan.targetMs)
    }

    @Test
    fun planNext_ignoresDisabledAlarms() {
        val now = at(2026, 12, 26, 1, 0)
        // 주말 알람을 끄면 월요일 평일 알람이 다음이 된다
        val plan = AlarmPlanMath.planNext(listOf(weekdayAlarm, weekendAlarm.copy(enabled = false)), now, true, zone)!!
        assertEquals("weekday", plan.alarmId)
        assertEquals(at(2026, 12, 28, 6, 25), plan.targetMs)

        // 둘 다 끄면 null
        assertNull(AlarmPlanMath.planNext(listOf(weekdayAlarm.copy(enabled = false), weekendAlarm.copy(enabled = false)), now, true, zone))
        // 빈 목록
        assertNull(AlarmPlanMath.planNext(emptyList(), now, true, zone))
    }

    @Test
    fun planNext_threeAlarms_picksEarliestTarget() {
        val a = alarm("late", 9, 0)
        val b = alarm("early", 5, 0)
        val c = alarm("mid", 7, 0)
        val plan = AlarmPlanMath.planNext(listOf(a, b, c), at(2026, 12, 26, 0, 10), true, zone)!!
        assertEquals("early", plan.alarmId)
        assertEquals(at(2026, 12, 26, 5, 0), plan.targetMs)
        // 05:01 이 지나면 07:00
        val next = AlarmPlanMath.planNext(listOf(a, b, c), at(2026, 12, 26, 5, 1), true, zone)!!
        assertEquals("mid", next.alarmId)
        assertEquals(at(2026, 12, 26, 7, 0), next.targetMs)
        // 07:01 이 지나면 09:00
        val last = AlarmPlanMath.planNext(listOf(a, b, c), at(2026, 12, 26, 7, 1), true, zone)!!
        assertEquals("late", last.alarmId)
        assertEquals(at(2026, 12, 26, 9, 0), last.targetMs)
    }

    @Test
    fun planNext_sameTargetTime_tieBreaksByListOrder() {
        val first = alarm("first", 6, 25, label = "첫째")
        val second = alarm("second", 6, 25, label = "둘째")
        val now = at(2026, 12, 26, 1, 0)
        assertEquals("first", AlarmPlanMath.planNext(listOf(first, second), now, true, zone)!!.alarmId)
        // 순서를 바꾸면 그 쪽이 이긴다 — 목록 순서로 결정적
        assertEquals("second", AlarmPlanMath.planNext(listOf(second, first), now, true, zone)!!.alarmId)
        // 같은 시각의 알람이라도 예약은 한 건만 잡히고, 하나를 끄면 다른 하나가 잡힌다
        val afterFirstDisabled = AlarmPlanMath.planNext(listOf(first.copy(enabled = false), second), now, true, zone)!!
        assertEquals("second", afterFirstDisabled.alarmId)
        assertEquals(at(2026, 12, 26, 6, 25), afterFirstDisabled.targetMs)
        // 첫째가 울린 뒤 +1초: 둘째의 다음 목표도 내일이므로 같은 순서 규칙이 이어진다
        val afterWake = AlarmPlanMath.planNext(listOf(first, second), at(2026, 12, 26, 6, 25, 1), true, zone)!!
        assertEquals("first", afterWake.alarmId)
        assertEquals(at(2026, 12, 27, 6, 25), afterWake.targetMs)
    }

    // ---------------------------------------------------------------------
    // 기상 완료 뒤 다음 알람 (afterMs)
    // ---------------------------------------------------------------------

    @Test
    fun afterWake_repeatingAlarm_doesNotCatchSameOccurrenceAgain() {
        val now = at(2026, 12, 26, 6, 25, 1) // 토요일 주말 알람 08:25 전이지만...
        val weekly = alarm("weekly", 6, 25, mask = AlarmItem.WEEKDAY_MASK)
        // 월요일 06:25 에 울린 평일 알람이 1초 뒤 기상 완료 → 다음은 화요일 06:25 (같은 날 재예약 금지)
        val after = at(2026, 12, 28, 6, 25, 1)
        val plan = AlarmPlanMath.planNext(listOf(weekly), after, true, zone)!!
        assertEquals(at(2026, 12, 29, 6, 25), plan.targetMs)
        assertTrue(plan.targetMs > after)
        // 위 now 는 토요일 → 월요일 06:25
        assertEquals(at(2026, 12, 28, 6, 25), AlarmPlanMath.planNext(listOf(weekly), now, true, zone)!!.targetMs)
    }

    @Test
    fun afterWake_wakeBeforeTargetTime_stillRollsToNextOccurrence() {
        // 스마트 트리거로 목표 06:25 보다 13분 먼저(06:12) 깼지만, after = target + 1초 로 예약하므로 오늘 알람을 다시 잡지 않는다
        val weekly = alarm("weekly", 6, 25, mask = AlarmItem.WEEKDAY_MASK)
        val after = at(2026, 12, 28, 6, 25, 1)
        val plan = AlarmPlanMath.planNext(listOf(weekly), after, true, zone)!!
        assertEquals(at(2026, 12, 29, 6, 25), plan.targetMs)
    }

    @Test
    fun afterWake_oneShotDisabled_thenNextEnabledAlarmIsScheduled() {
        val once = alarm("once", 6, 25, mask = 0, label = "하루만")
        val weekdays = alarm("weekdays", 6, 25, mask = AlarmItem.WEEKDAY_MASK)
        val items = listOf(once, weekdays)
        // 토요일 00:30 → 1회성 06:25 가 먼저
        assertEquals("once", AlarmPlanMath.planNext(items, at(2026, 12, 26, 0, 30), true, zone)!!.alarmId)
        // 토요일 06:25 에 울리고 기상 완료 → 1회성만 OFF
        val afterWake = AlarmMigration.applyWakeCompleted(items, "once")
        assertEquals(false, afterWake.first { it.id == "once" }.enabled)
        // 다음은 월요일 평일 06:25
        val plan = AlarmPlanMath.planNext(afterWake, at(2026, 12, 26, 6, 25, 1), true, zone)!!
        assertEquals("weekdays", plan.alarmId)
        assertEquals(at(2026, 12, 28, 6, 25), plan.targetMs)
    }

    @Test
    fun afterWake_onlyOneShot_thenNoAlarmLeft() {
        val once = alarm("once", 6, 25, mask = 0)
        // 일주일 넘게 꺼 둔 경우에도 1회성은 하루 뒤 같은 시각만 본다
        val afterWake = AlarmMigration.applyWakeCompleted(listOf(once), "once")
        assertNull(AlarmPlanMath.planNext(afterWake, at(2026, 12, 26, 6, 25, 1), true, zone))
    }

    // ---------------------------------------------------------------------
    // 알람별 설정(창·민감도·스누즈·소리·라벨) 전달
    // ---------------------------------------------------------------------

    @Test
    fun plan_carriesPerAlarmSettings() {
        val a = alarm(
            id = "custom", hour = 8, minute = 25, mask = AlarmItem.WEEKEND_MASK, window = 45,
            sensitivity = AlarmSensitivity.HIGH, snooze = 10, label = "주말 늦잠",
            soundUri = "content://media/internal/audio/media/7", soundTitle = "갤럭시 기본 알람음"
        )
        val plan = AlarmPlanMath.plan(a, at(2026, 12, 26, 1, 0), true, zone)
        assertEquals("custom", plan.alarmId)
        assertEquals("주말 늦잠", plan.label)
        assertEquals(at(2026, 12, 26, 8, 25), plan.targetMs)
        assertEquals(at(2026, 12, 26, 7, 40), plan.windowStartMs) // 45분 창
        assertEquals(45, plan.windowMinutes)
        assertEquals(AlarmSensitivity.HIGH, plan.sensitivity)
        assertEquals(10, plan.snoozeMinutes)
        assertEquals("content://media/internal/audio/media/7", plan.soundUri)
        assertEquals("갤럭시 기본 알람음", plan.soundTitle)
    }

    @Test
    fun plan_defaultSoundTitleWhenAlarmHasNoSound() {
        val plan = AlarmPlanMath.plan(alarm("a", 7, 0), at(2026, 12, 26, 0, 0), true, zone)
        assertNull(plan.soundUri)
        assertEquals("기본 알람음", plan.soundTitle)
        assertEquals(AlarmItem.DEFAULT_WINDOW_MINUTES, plan.windowMinutes)
        assertEquals(AlarmSensitivity.NORMAL, plan.sensitivity)
        assertEquals(AlarmItem.DEFAULT_SNOOZE_MINUTES, plan.snoozeMinutes)
    }

    @Test
    fun planNext_usesChosenAlarmsWindowMinutes() {
        // 06:25(창 15분) 이 06:30(창 45분) 보다 먼저 → 06:25 알람이 잡히고 창 시작은 06:10
        val a = alarm("a", 6, 25, window = 15)
        val b = alarm("b", 6, 30, window = 45)
        val plan = AlarmPlanMath.planNext(listOf(a, b), at(2026, 12, 26, 0, 0), true, zone)!!
        assertEquals("a", plan.alarmId)
        assertEquals(at(2026, 12, 26, 6, 10), plan.windowStartMs)

        // a 가 꺼지면 b: 06:30, 창 45분 → 05:45
        val planB = AlarmPlanMath.planNext(listOf(a.copy(enabled = false), b), at(2026, 12, 26, 0, 0), true, zone)!!
        assertEquals("b", planB.alarmId)
        assertEquals(at(2026, 12, 26, 5, 45), planB.windowStartMs)
    }

    @Test
    fun onlyInWindowFalse_startsMonitoryOvernightEightHoursBeforeWindow() {
        val a = alarm("a", 6, 25, window = 25)
        val now = at(2026, 12, 26, 14, 0) // 토요일 오후 → 다음 목표 일요일 06:25
        val plan = AlarmPlanMath.plan(a, now, onlyInWindow = false, zone = zone)
        assertEquals(at(2026, 12, 27, 6, 25), plan.targetMs)
        assertEquals(at(2026, 12, 27, 6, 0), plan.windowStartMs)
        assertEquals(at(2026, 12, 26, 22, 0), plan.monitoringStartMs) // 창 시작 8시간 전
        assertEquals(false, plan.onlyInWindow)
    }

    @Test
    fun onlyInWindowFalse_afterOvernightStartPassed_startsNow() {
        val a = alarm("a", 6, 25, window = 25)
        val now = at(2026, 12, 26, 0, 30) // 토요일 00:30 — 전날 22:00 은 이미 지남
        val plan = AlarmPlanMath.plan(a, now, onlyInWindow = false, zone = zone)
        assertEquals(now, plan.monitoringStartMs)
        assertEquals(at(2026, 12, 26, 6, 25), plan.targetMs)
    }

    @Test
    fun onlyInWindowTrue_alreadyInsideWindow_startsNow() {
        val a = alarm("a", 6, 25, window = 25)
        val now = at(2026, 12, 26, 6, 10)
        val plan = AlarmPlanMath.plan(a, now, onlyInWindow = true, zone = zone)
        assertEquals(at(2026, 12, 26, 6, 25), plan.targetMs)
        assertEquals(at(2026, 12, 26, 6, 0), plan.windowStartMs)
        assertEquals(now, plan.monitoringStartMs)
    }

    @Test
    fun planNext_atTargetTime_rollsToNextOccurrence() {
        val now = at(2026, 12, 26, 8, 25) // 토요일 주말 알람 목표 시각 정각 → 일요일 08:25
        val plan = AlarmPlanMath.planNext(listOf(weekdayAlarm, weekendAlarm), now, true, zone)!!
        assertEquals("weekend", plan.alarmId)
        assertEquals(at(2026, 12, 27, 8, 25), plan.targetMs)
        // 일요일 08:25 정각이면 주말 반복은 끝 → 월요일 평일 06:25
        val monday = AlarmPlanMath.planNext(listOf(weekdayAlarm, weekendAlarm), at(2026, 12, 27, 8, 25), true, zone)!!
        assertEquals("weekday", monday.alarmId)
        assertEquals(at(2026, 12, 28, 6, 25), monday.targetMs)
    }

    @Test
    fun windowStartMs_neverShorterThanOneMinute() {
        val target = at(2026, 12, 27, 6, 25)
        assertEquals(target - 25 * 60_000L, AlarmPlanMath.windowStartMs(target, 25))
        assertEquals(target - 60_000L, AlarmPlanMath.windowStartMs(target, 0))
    }

    // ---------------------------------------------------------------------
    // upcoming (화면 표시·테스트 소리용)
    // ---------------------------------------------------------------------

    @Test
    fun upcoming_sortedByTargetAndSkipsDisabled() {
        val now = at(2026, 12, 26, 1, 0)
        val a = alarm("w", 9, 0) // 오늘 09:00
        val b = alarm("d", 7, 0) // 오늘 07:00
        val c = alarm("off", 3, 0, enabled = false) // 꺼짐
        val list = AlarmPlanMath.upcoming(listOf(a, c, b), now, zone)
        assertEquals(listOf("d", "w"), list.map { it.first.id })
        assertEquals(at(2026, 12, 26, 7, 0), list[0].second)
        assertEquals(at(2026, 12, 26, 9, 0), list[1].second)
        assertTrue(AlarmPlanMath.upcoming(emptyList(), now, zone).isEmpty())
        assertTrue(AlarmPlanMath.upcoming(listOf(c), now, zone).isEmpty())
    }
}
