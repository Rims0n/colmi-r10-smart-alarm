package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * v6: 스마트 알람 예약 시각 계산 (순수 Kotlin — JVM 단위 테스트).
 * 기준 시간대는 Asia/Seoul 고정.
 */
class SmartAlarmScheduleTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute, second).atZone(zone).toInstant().toEpochMilli()

    private fun schedule(
        hour: Int = 6,
        minute: Int = 25,
        window: Int = 30,
        repeat: RepeatMode = RepeatMode.DAILY,
        daysMask: Int = SmartAlarmSchedule.ALL_DAYS_MASK,
        sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL
    ) = SmartAlarmSchedule(hour, minute, window, sensitivity, repeat, daysMask)

    // 2026-12-26 = 토요일 (기준일)

    // ---------------------------------------------------------------------
    // 다음 목표 시각
    // ---------------------------------------------------------------------

    @Test
    fun daily_sameDayWhenTargetAhead() {
        val now = at(2026, 12, 26, 0, 30) // 토요일 00:30
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(), now, zone)
        assertEquals(at(2026, 12, 26, 6, 25), target)
        assertEquals(DayOfWeek.SATURDAY, LocalDateTime.of(2026, 12, 26, 6, 25).dayOfWeek)
    }

    @Test
    fun daily_nextDayAfterTargetPassed() {
        val now = at(2026, 12, 26, 7, 0) // 토요일 07:00 — 06:25 지남
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(), now, zone)
        assertEquals(at(2026, 12, 27, 6, 25), target)
    }

    @Test
    fun daily_exactlyAtTarget_rollsToNextDay() {
        val now = at(2026, 12, 26, 6, 25)
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(), now, zone)
        assertEquals(at(2026, 12, 27, 6, 25), target)
    }

    @Test
    fun daily_rollsOverMidnight_forEarlyMorningTarget() {
        val now = at(2026, 12, 26, 23, 30) // 토요일 밤
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(hour = 0, minute = 30), now, zone)
        assertEquals(at(2026, 12, 27, 0, 30), target)
        assertEquals(DayOfWeek.SUNDAY, LocalDateTime.of(2026, 12, 27, 0, 30).dayOfWeek)
    }

    @Test
    fun weekdayMode_skipsWeekendFromSaturday() {
        val now = at(2026, 12, 26, 1, 0) // 토요일
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(repeat = RepeatMode.WEEKDAYS), now, zone)
        assertEquals(at(2026, 12, 28, 6, 25), target) // 월요일
        assertEquals(DayOfWeek.MONDAY, LocalDateTime.of(2026, 12, 28, 6, 25).dayOfWeek)
    }

    @Test
    fun weekdayMode_sameMondayWhenBeforeTarget() {
        val now = at(2026, 12, 28, 5, 0)
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(repeat = RepeatMode.WEEKDAYS), now, zone)
        assertEquals(at(2026, 12, 28, 6, 25), target)
    }

    @Test
    fun weekendMode_fromFridayEveningToSaturday() {
        val now = at(2026, 12, 25, 22, 0) // 금요일
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(repeat = RepeatMode.WEEKENDS), now, zone)
        assertEquals(at(2026, 12, 26, 6, 25), target) // 토요일
    }

    @Test
    fun weekendMode_fromSundayMorningToNextSaturday() {
        val now = at(2026, 12, 27, 7, 0) // 일요일 07:00 (지난 06:25)
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(repeat = RepeatMode.WEEKENDS), now, zone)
        assertEquals(at(2027, 1, 2, 6, 25), target) // 다음 토요일
        assertEquals(DayOfWeek.SATURDAY, LocalDateTime.of(2027, 1, 2, 6, 25).dayOfWeek)
    }

    @Test
    fun customMask_onlySelectedDay() {
        // 수요일만 (bit2 = 4)
        val mask = 1 shl (DayOfWeek.WEDNESDAY.value - 1)
        val now = at(2026, 12, 26, 12, 0) // 토요일
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(repeat = RepeatMode.CUSTOM, daysMask = mask), now, zone)
        assertEquals(at(2026, 12, 30, 6, 25), target) // 수요일
        val afterThat = SmartAlarmScheduleMath.nextTargetMs(schedule(repeat = RepeatMode.CUSTOM, daysMask = mask), at(2026, 12, 30, 7, 0), zone)
        assertEquals(at(2027, 1, 6, 6, 25), afterThat) // 다음 주 수요일
    }

    @Test
    fun customMask_multiDays() {
        val mask = SmartAlarmSchedule.dayBit(DayOfWeek.MONDAY) or SmartAlarmSchedule.dayBit(DayOfWeek.THURSDAY)
        val target = SmartAlarmScheduleMath.nextTargetMs(schedule(repeat = RepeatMode.CUSTOM, daysMask = mask), at(2026, 12, 26, 12, 0), zone)
        assertEquals(at(2026, 12, 28, 6, 25), target) // 월요일
        val next = SmartAlarmScheduleMath.nextTargetMs(schedule(repeat = RepeatMode.CUSTOM, daysMask = mask), at(2026, 12, 28, 7, 0), zone)
        assertEquals(at(2026, 12, 31, 6, 25), next) // 목요일
    }

    @Test
    fun customMask_emptyFallsBackToDaily() {
        val s = schedule(repeat = RepeatMode.CUSTOM, daysMask = 0)
        assertTrue(s.isActiveOn(DayOfWeek.SATURDAY))
        assertTrue(s.isActiveOn(DayOfWeek.MONDAY))
        assertEquals(at(2026, 12, 26, 6, 25), SmartAlarmScheduleMath.nextTargetMs(s, at(2026, 12, 26, 0, 30), zone))
    }

    @Test
    fun isActiveOn_matchesRepeatModes() {
        val daily = schedule(repeat = RepeatMode.DAILY)
        assertTrue(daily.isActiveOn(DayOfWeek.SATURDAY))
        assertTrue(daily.isActiveOn(DayOfWeek.WEDNESDAY))

        val weekdays = schedule(repeat = RepeatMode.WEEKDAYS)
        assertTrue(weekdays.isActiveOn(DayOfWeek.FRIDAY))
        assertFalse(weekdays.isActiveOn(DayOfWeek.SATURDAY))
        assertFalse(weekdays.isActiveOn(DayOfWeek.SUNDAY))

        val weekends = schedule(repeat = RepeatMode.WEEKENDS)
        assertFalse(weekends.isActiveOn(DayOfWeek.FRIDAY))
        assertTrue(weekends.isActiveOn(DayOfWeek.SATURDAY))
        assertTrue(weekends.isActiveOn(DayOfWeek.SUNDAY))
    }

    @Test
    fun weekdayMaskAndWeekendMaskConstants() {
        assertEquals(0b0011111, SmartAlarmSchedule.WEEKDAY_MASK)
        assertEquals(0b1100000, SmartAlarmSchedule.WEEKEND_MASK)
        assertEquals(0b1111111, SmartAlarmSchedule.ALL_DAYS_MASK)
        val weekdays = schedule(repeat = RepeatMode.CUSTOM, daysMask = SmartAlarmSchedule.WEEKDAY_MASK)
        assertTrue(weekdays.isActiveOn(DayOfWeek.MONDAY))
        assertFalse(weekdays.isActiveOn(DayOfWeek.SUNDAY))
        val weekends = schedule(repeat = RepeatMode.CUSTOM, daysMask = SmartAlarmSchedule.WEEKEND_MASK)
        assertTrue(weekends.isActiveOn(DayOfWeek.SATURDAY))
        assertFalse(weekends.isActiveOn(DayOfWeek.WEDNESDAY))
    }

    @Test
    fun dayBit_mondayIsBit0_sundayIsBit6() {
        assertEquals(1, SmartAlarmSchedule.dayBit(DayOfWeek.MONDAY))
        assertEquals(2, SmartAlarmSchedule.dayBit(DayOfWeek.TUESDAY))
        assertEquals(64, SmartAlarmSchedule.dayBit(DayOfWeek.SUNDAY))
        assertEquals(listOf("월", "화", "수", "목", "금", "토", "일"), SmartAlarmSchedule.DAY_LABELS)
    }

    // ---------------------------------------------------------------------
    // 기상 창 · 진행률 · 밤새 연결 시작
    // ---------------------------------------------------------------------

    @Test
    fun windowStartIsAlwaysBeforeTarget_forAllOptions() {
        val target = at(2026, 12, 27, 6, 25)
        for (minutes in SmartAlarmSchedule.WINDOW_OPTIONS) {
            val start = SmartAlarmScheduleMath.windowStartMs(target, minutes)
            assertTrue("window $minutes", start < target)
            assertEquals(target - minutes * 60_000L, start)
        }
        assertEquals(listOf(15, 25, 30, 45), SmartAlarmSchedule.WINDOW_OPTIONS)
        assertEquals(listOf(5, 10), SmartAlarmSchedule.SNOOZE_OPTIONS)
        // 0 이하를 넣어도 최소 1분
        assertEquals(target - 60_000L, SmartAlarmScheduleMath.windowStartMs(target, 0))
    }

    @Test
    fun isInWindow_boundaries() {
        val target = at(2026, 12, 27, 6, 25)
        val start = target - 30 * 60_000L
        assertFalse(SmartAlarmScheduleMath.isInWindow(start - 1, target, 30))
        assertTrue(SmartAlarmScheduleMath.isInWindow(start, target, 30))
        assertTrue(SmartAlarmScheduleMath.isInWindow(target, target, 30))
        assertFalse(SmartAlarmScheduleMath.isInWindow(target + 1, target, 30))
    }

    @Test
    fun progress_isClampedZeroToOne() {
        val target = at(2026, 12, 27, 6, 25)
        assertEquals(0.0, SmartAlarmScheduleMath.progress(target, 30, target - 40 * 60_000L), 1e-12)
        assertEquals(0.0, SmartAlarmScheduleMath.progress(target, 30, target - 30 * 60_000L), 1e-12)
        assertEquals(0.5, SmartAlarmScheduleMath.progress(target, 30, target - 15 * 60_000L), 1e-12)
        assertEquals(1.0, SmartAlarmScheduleMath.progress(target, 30, target), 1e-12)
        assertEquals(1.0, SmartAlarmScheduleMath.progress(target, 30, target + 60_000L), 1e-12)
    }

    @Test
    fun overnightStart_isEightHoursBeforeWindowStart() {
        val target = at(2026, 12, 27, 6, 25)
        val windowStart = target - 30 * 60_000L // 05:55
        val overnight = SmartAlarmScheduleMath.overnightStartMs(schedule(), target)
        assertEquals(windowStart - 8 * 60 * 60_000L, overnight) // 전날 21:55
        assertEquals(at(2026, 12, 26, 21, 55), overnight)
        assertEquals(480, SmartAlarmSchedule.DEFAULT_OVERNIGHT_LEAD_MINUTES)
    }

    @Test
    fun plan_windowOnly_beforeWindow_waitsUntilWindowStart() {
        val now = at(2026, 12, 26, 0, 30)
        val plan = SmartAlarmScheduleMath.plan(schedule(), now, onlyInWindow = true, zone = zone)
        assertEquals(at(2026, 12, 26, 6, 25), plan.targetMs)
        assertEquals(at(2026, 12, 26, 5, 55), plan.windowStartMs)
        assertEquals(at(2026, 12, 26, 5, 55), plan.monitoringStartMs)
        assertTrue(plan.onlyInWindow)
    }

    @Test
    fun plan_windowOnly_alreadyInsideWindow_startsNow() {
        val now = at(2026, 12, 26, 6, 10)
        val plan = SmartAlarmScheduleMath.plan(schedule(), now, onlyInWindow = true, zone = zone)
        assertEquals(at(2026, 12, 26, 6, 25), plan.targetMs)
        assertEquals(now, plan.monitoringStartMs)
    }

    @Test
    fun plan_overnight_fromEvening_schedulesOvernightStart() {
        val now = at(2026, 12, 26, 14, 0) // 토요일 오후 → 다음 목표는 일요일 06:25
        val plan = SmartAlarmScheduleMath.plan(schedule(), now, onlyInWindow = false, zone = zone)
        assertEquals(at(2026, 12, 27, 6, 25), plan.targetMs)
        assertEquals(at(2026, 12, 26, 21, 55), plan.monitoringStartMs)
        assertEquals(at(2026, 12, 27, 5, 55), plan.windowStartMs)
    }

    @Test
    fun plan_overnight_afterOvernightStartPassed_startsNow() {
        val now = at(2026, 12, 26, 0, 30) // 토요일 00:30 — 전날 21:55 는 이미 지남
        val plan = SmartAlarmScheduleMath.plan(schedule(), now, onlyInWindow = false, zone = zone)
        assertEquals(at(2026, 12, 26, 6, 25), plan.targetMs)
        assertEquals(now, plan.monitoringStartMs)
    }

    @Test
    fun plan_afterTarget_schedulesNextNightNotToday() {
        val now = at(2026, 12, 26, 6, 25) // 목표 시각 정각 — 방금 울린 알람을 또 잡으면 안 됨
        val plan = SmartAlarmScheduleMath.plan(schedule(), now, onlyInWindow = true, zone = zone)
        assertEquals(at(2026, 12, 27, 6, 25), plan.targetMs)
    }

    @Test
    fun schedule_windowMsAndDefaults() {
        assertEquals(30 * 60_000L, schedule().windowMs)
        assertEquals(15 * 60_000L, schedule(window = 15).windowMs)
        assertEquals(30, SmartAlarmSchedule.DEFAULT_WINDOW_MINUTES)
        assertEquals(5, SmartAlarmSchedule.DEFAULT_SNOOZE_MINUTES)
        assertEquals(7, SmartAlarmSchedule.DEFAULT_HOUR)
        assertEquals(0, SmartAlarmSchedule.DEFAULT_MINUTE)
        val s = schedule()
        assertEquals(AlarmSensitivity.NORMAL, s.sensitivity)
        assertEquals(RepeatMode.DAILY, s.repeatMode)
    }

    @Test
    fun repeatMode_fromName() {
        assertEquals(RepeatMode.DAILY, RepeatMode.fromName(null))
        assertEquals(RepeatMode.CUSTOM, RepeatMode.fromName("CUSTOM"))
        assertEquals(RepeatMode.WEEKENDS, RepeatMode.fromName("WEEKENDS"))
        assertEquals("매일", RepeatMode.DAILY.label)
        assertEquals("평일", RepeatMode.WEEKDAYS.label)
        assertEquals("주말", RepeatMode.WEEKENDS.label)
        assertEquals("요일 선택", RepeatMode.CUSTOM.label)
    }
}
