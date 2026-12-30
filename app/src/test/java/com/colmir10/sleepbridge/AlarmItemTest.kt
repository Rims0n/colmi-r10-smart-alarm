package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

/**
 * v8: 다중 알람 모델 · 요약 문구 · 저장 코덱 · v6/v7 마이그레이션 · 1회성 자동 OFF (순수 Kotlin — JVM 단위 테스트).
 */
class AlarmItemTest {

    private fun alarm(
        id: String = "a1",
        label: String = "",
        enabled: Boolean = true,
        hour: Int = 6,
        minute: Int = 25,
        mask: Int = AlarmItem.ALL_DAYS_MASK,
        window: Int = 25,
        sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL,
        snooze: Int = 5,
        soundUri: String? = null,
        soundTitle: String? = null
    ) = AlarmItem(id, label, enabled, hour, minute, mask, window, sensitivity, snooze, soundUri, soundTitle)

    // ---------------------------------------------------------------------
    // 요약 문구
    // ---------------------------------------------------------------------

    @Test
    fun repeatSummary_standardMasks() {
        assertEquals("매일", AlarmItem.describeDaysMask(AlarmItem.ALL_DAYS_MASK))
        assertEquals("평일", AlarmItem.describeDaysMask(AlarmItem.WEEKDAY_MASK))
        assertEquals("주말", AlarmItem.describeDaysMask(AlarmItem.WEEKEND_MASK))
        assertEquals("1회성", AlarmItem.describeDaysMask(0))
    }

    @Test
    fun repeatSummary_customDaysInMondayFirstOrder() {
        val mon = AlarmItem.dayBit(DayOfWeek.MONDAY)
        val wed = AlarmItem.dayBit(DayOfWeek.WEDNESDAY)
        val fri = AlarmItem.dayBit(DayOfWeek.FRIDAY)
        assertEquals("월·수·금", AlarmItem.describeDaysMask(mon or wed or fri))
        assertEquals("화", AlarmItem.describeDaysMask(AlarmItem.dayBit(DayOfWeek.TUESDAY)))
        assertEquals("일", AlarmItem.describeDaysMask(AlarmItem.dayBit(DayOfWeek.SUNDAY)))
        assertEquals("월·화·수·목·금·토", AlarmItem.describeDaysMask(0b0111111))
        // 범위 밖 비트는 무시
        assertEquals("매일", AlarmItem.describeDaysMask(AlarmItem.ALL_DAYS_MASK or 0b10000000))
    }

    @Test
    fun cardDetail_matchesSpecFormat() {
        val a = alarm(window = 25, sensitivity = AlarmSensitivity.NORMAL, snooze = 5)
        assertEquals("창 25분 · 보통 · 스누즈 5분", a.cardDetail())
        val b = alarm(window = 45, sensitivity = AlarmSensitivity.HIGH, snooze = 10)
        assertEquals("창 45분 · 높음 · 스누즈 10분", b.cardDetail())
    }

    @Test
    fun oneShot_and_activeDay() {
        val once = alarm(mask = 0)
        assertTrue(once.isOneShot)
        assertFalse(once.isRepeating)
        assertEquals("1회성", once.repeatSummary())
        // 1회성은 요일 반복이 없다
        for (day in DayOfWeek.entries) assertFalse(once.isActiveOn(day))

        val weekdays = alarm(mask = AlarmItem.WEEKDAY_MASK)
        assertFalse(weekdays.isOneShot)
        assertTrue(weekdays.isActiveOn(DayOfWeek.MONDAY))
        assertTrue(weekdays.isActiveOn(DayOfWeek.FRIDAY))
        assertFalse(weekdays.isActiveOn(DayOfWeek.SATURDAY))
        assertFalse(weekdays.isActiveOn(DayOfWeek.SUNDAY))

        val wednesdayOnly = alarm(mask = AlarmItem.dayBit(DayOfWeek.WEDNESDAY))
        assertTrue(wednesdayOnly.isActiveOn(DayOfWeek.WEDNESDAY))
        assertFalse(wednesdayOnly.isActiveOn(DayOfWeek.THURSDAY))
    }

    @Test
    fun soundDisplayName_fallsBackToDefault() {
        assertEquals("기본 알람음", alarm(soundUri = null, soundTitle = null).soundDisplayName())
        assertEquals("기본 알람음", alarm(soundUri = null, soundTitle = "고스트 제목").sanitized().soundDisplayName())
        assertEquals("기본 알람음", alarm(soundUri = "content://x", soundTitle = "  ").sanitized().soundDisplayName())
        assertEquals("내 벨소리", alarm(soundUri = "content://x", soundTitle = "내 벨소리").soundDisplayName())
    }

    @Test
    fun sanitized_clampsOutOfRangeValues() {
        val dirty = AlarmItem(
            id = "x", label = "  평일 출근  ", enabled = true, hour = 99, minute = -3,
            repeatDaysMask = 0b111111111, windowMinutes = 99, sensitivity = AlarmSensitivity.NORMAL,
            snoozeMinutes = 7, soundUri = "  ", soundTitle = "고아 제목"
        ).sanitized()
        assertEquals("평일 출근", dirty.label)
        assertEquals(23, dirty.hour)
        assertEquals(0, dirty.minute)
        assertEquals(AlarmItem.ALL_DAYS_MASK, dirty.repeatDaysMask)
        assertEquals(AlarmItem.DEFAULT_WINDOW_MINUTES, dirty.windowMinutes) // v8.8: 99 는 허용 범위(5~60) 밖 → 기본 25
        assertEquals(AlarmItem.DEFAULT_SNOOZE_MINUTES, dirty.snoozeMinutes) // 7 → 기본 5
        assertNull(dirty.soundUri)
        assertNull(dirty.soundTitle) // URI 가 없으면 제목도 버린다
        // 허용된 옵션은 그대로 유지
        assertEquals(45, alarm(window = 45).sanitized().windowMinutes)
        assertEquals(10, alarm(snooze = 10).sanitized().snoozeMinutes)
        assertEquals(15, alarm(window = 15).sanitized().windowMinutes)
        assertEquals(30, alarm(window = 30).sanitized().windowMinutes)
        // v8.8: 5~60분 범위 안이면 5분 간격이 아니어도 유지, 밖이면 기본값
        assertEquals(20, alarm(window = 20).sanitized().windowMinutes)
        assertEquals(5, alarm(window = 5).sanitized().windowMinutes)
        assertEquals(60, alarm(window = 60).sanitized().windowMinutes)
        assertEquals(AlarmItem.DEFAULT_WINDOW_MINUTES, alarm(window = 4).sanitized().windowMinutes)
        assertEquals(AlarmItem.DEFAULT_WINDOW_MINUTES, alarm(window = 61).sanitized().windowMinutes)
    }

    @Test
    fun newId_isUniqueForDifferentTimes() {
        val a = AlarmItem.newId(1_000L)
        val b = AlarmItem.newId(2_000L)
        assertTrue(a.startsWith("alarm-"))
        assertTrue(a != b)
    }

    @Test
    fun defaults_matchBrief() {
        assertEquals(25, AlarmItem.DEFAULT_WINDOW_MINUTES)
        assertEquals(5, AlarmItem.DEFAULT_SNOOZE_MINUTES)
        // v8.8: 창 길이 5~60분 5분 간격 (v8.7 의 15/25/30/45 는 그대로 포함)
        assertEquals((5..60 step 5).toList(), AlarmItem.WINDOW_OPTIONS)
        assertEquals(listOf(5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60), AlarmItem.WINDOW_OPTIONS)
        assertEquals(listOf(5, 10), AlarmItem.SNOOZE_OPTIONS)
    }

    // ---------------------------------------------------------------------
    // 저장 코덱
    // ---------------------------------------------------------------------

    @Test
    fun codec_roundTrip_preservesEveryField() {
        val items = listOf(
            alarm(id = "a1", label = "평일 출근", enabled = true, hour = 6, minute = 25, mask = AlarmItem.WEEKDAY_MASK, window = 25, sensitivity = AlarmSensitivity.NORMAL, snooze = 5),
            alarm(id = "a2", label = "주말", enabled = false, hour = 8, minute = 25, mask = AlarmItem.WEEKEND_MASK, window = 45, sensitivity = AlarmSensitivity.HIGH, snooze = 10, soundUri = "content://media/internal/audio/media/42", soundTitle = "기본 알람음 2"),
            alarm(id = "a3", label = "", enabled = true, hour = 0, minute = 5, mask = 0, window = 15, sensitivity = AlarmSensitivity.LOW, snooze = 5)
        )
        val decoded = AlarmItemCodec.decode(AlarmItemCodec.encode(items))
        assertEquals(items, decoded)
    }

    @Test
    fun codec_escapesSeparatorsAndSpecialCharacters() {
        val tricky = listOf(
            alarm(
                id = "id|with|pipes",
                label = "A|B\nC%7C\\D",
                hour = 23, minute = 59, soundUri = "content://x?a=1%7Cy%25z|z", soundTitle = "제목|%0A\n줄바꿈"
            ),
            alarm(id = "b", label = "두 번째", hour = 7, minute = 0)
        )
        val encoded = AlarmItemCodec.encode(tricky)
        // 줄바꿈이 이스케이프되어 알람 2개가 정확히 2줄로 저장된다
        assertEquals(2, encoded.split("\n").size)
        val decoded = AlarmItemCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("A|B\nC%7C\\D", decoded[0].label)
        assertEquals("id|with|pipes", decoded[0].id)
        assertEquals("content://x?a=1%7Cy%25z|z", decoded[0].soundUri)
        assertEquals("제목|%0A\n줄바꿈", decoded[0].soundTitle)
        assertEquals(tricky, decoded)
    }

    @Test
    fun codec_decode_garbageOrEmptyIsSafe() {
        assertTrue(AlarmItemCodec.decode(null).isEmpty())
        assertTrue(AlarmItemCodec.decode("").isEmpty())
        assertTrue(AlarmItemCodec.decode("   \n  ").isEmpty())
        assertTrue(AlarmItemCodec.decode("not a valid line").isEmpty())
        assertTrue(AlarmItemCodec.decode("v3|a||1|6|25|127|25|NORMAL|5||").isEmpty()) // 버전 불일치
        assertTrue(AlarmItemCodec.decode("v1|a||1|25|61|127|25|NORMAL|5||").isEmpty()) // 시각 범위 밖
        // 정상 줄 앞뒤의 깨진 줄은 건너뛰고 정상 줄만 살린다
        val good = AlarmItemCodec.encode(listOf(alarm(id = "ok", hour = 6, minute = 25)))
        val mixed = "garbage\n\n" + good + "\nv1|broken|line"
        val decoded = AlarmItemCodec.decode(mixed)
        assertEquals(1, decoded.size)
        assertEquals("ok", decoded[0].id)
    }

    @Test
    fun codec_emptyListEncodesToEmptyAndDecodesEmpty() {
        assertEquals("", AlarmItemCodec.encode(emptyList()))
        assertTrue(AlarmItemCodec.decode(AlarmItemCodec.encode(emptyList())).isEmpty())
    }

    // ---------------------------------------------------------------------
    // v6/v7 단일 설정 → 다중 알람 마이그레이션
    // ---------------------------------------------------------------------

    @Test
    fun migration_preservesLegacyValues() {
        val a = AlarmMigration.fromLegacy(
            enabled = true, hour = 6, minute = 25, repeatName = "WEEKDAYS", daysMask = 0,
            windowMinutes = 30, sensitivityName = "HIGH", snoozeMinutes = 10,
            soundUri = "content://tone/1", soundTitle = "갤럭시 기본 알람음"
        )
        assertEquals(AlarmMigration.LEGACY_ID, a.id)
        assertTrue(a.enabled)
        assertEquals(6, a.hour)
        assertEquals(25, a.minute)
        assertEquals(AlarmItem.WEEKDAY_MASK, a.repeatDaysMask)
        assertEquals("평일", a.repeatSummary())
        assertEquals(30, a.windowMinutes)
        assertEquals(AlarmSensitivity.HIGH, a.sensitivity)
        assertEquals(10, a.snoozeMinutes)
        assertEquals("content://tone/1", a.soundUri)
        assertEquals("갤럭시 기본 알람음", a.soundTitle)
        assertEquals("", a.label)
    }

    @Test
    fun migration_mapsRepeatModesToDayMask() {
        assertEquals(AlarmItem.ALL_DAYS_MASK, AlarmMigration.fromLegacy(true, 7, 0, "DAILY", 0, 25, "NORMAL", 5, null, null).repeatDaysMask)
        assertEquals(AlarmItem.WEEKDAY_MASK, AlarmMigration.fromLegacy(true, 7, 0, "WEEKDAYS", 0, 25, "NORMAL", 5, null, null).repeatDaysMask)
        assertEquals(AlarmItem.WEEKEND_MASK, AlarmMigration.fromLegacy(true, 7, 0, "WEEKENDS", 0, 25, "NORMAL", 5, null, null).repeatDaysMask)
        val monThu = AlarmItem.dayBit(DayOfWeek.MONDAY) or AlarmItem.dayBit(DayOfWeek.THURSDAY)
        assertEquals(monThu, AlarmMigration.fromLegacy(true, 7, 0, "CUSTOM", monThu, 25, "NORMAL", 5, null, null).repeatDaysMask)
        // v6 CUSTOM 의 0 은 매일로 동작했으므로 그대로 매일
        assertEquals(AlarmItem.ALL_DAYS_MASK, AlarmMigration.fromLegacy(true, 7, 0, "CUSTOM", 0, 25, "NORMAL", 5, null, null).repeatDaysMask)
        // 알 수 없는 반복 이름은 기본 DAILY
        assertEquals(AlarmItem.ALL_DAYS_MASK, AlarmMigration.fromLegacy(true, 7, 0, null, 0, 25, "NORMAL", 5, null, null).repeatDaysMask)
    }

    @Test
    fun migration_keepsDisabledLegacyAlarmOff() {
        val a = AlarmMigration.fromLegacy(false, 7, 0, "DAILY", 0, 25, "NORMAL", 5, null, null)
        assertFalse(a.enabled)
    }

    @Test
    fun migration_invalidLegacyValuesFallBackToDefaults() {
        val a = AlarmMigration.fromLegacy(true, 7, 0, "DAILY", 0, 99, "??", 99, null, null)
        assertEquals(AlarmItem.DEFAULT_WINDOW_MINUTES, a.windowMinutes)
        assertEquals(AlarmItem.DEFAULT_SNOOZE_MINUTES, a.snoozeMinutes)
        assertEquals(AlarmSensitivity.NORMAL, a.sensitivity)
    }

    @Test
    fun defaultAlarm_isSingle0700DailyOff() {
        val d = AlarmMigration.defaultAlarm()
        assertEquals(AlarmMigration.DEFAULT_ID, d.id)
        assertFalse(d.enabled)
        assertEquals(7, d.hour)
        assertEquals(0, d.minute)
        assertEquals(AlarmItem.ALL_DAYS_MASK, d.repeatDaysMask)
        assertEquals("매일", d.repeatSummary())
        assertEquals(AlarmItem.DEFAULT_WINDOW_MINUTES, d.windowMinutes)
        assertEquals(AlarmSensitivity.NORMAL, d.sensitivity)
        assertEquals(AlarmItem.DEFAULT_SNOOZE_MINUTES, d.snoozeMinutes)
        assertNull(d.soundUri)
    }

    // ---------------------------------------------------------------------
    // 1회성 자동 OFF
    // ---------------------------------------------------------------------

    @Test
    fun applyWakeCompleted_disablesOnlyOneShotAlarmThatRang() {
        val once = alarm(id = "once", mask = 0, enabled = true)
        val daily = alarm(id = "daily", mask = AlarmItem.ALL_DAYS_MASK, enabled = true)
        val otherOnce = alarm(id = "once2", mask = 0, enabled = true)
        val items = listOf(once, daily, otherOnce)

        val afterOnce = AlarmMigration.applyWakeCompleted(items, "once")
        assertFalse(afterOnce.first { it.id == "once" }.enabled)
        assertTrue(afterOnce.first { it.id == "daily" }.enabled)
        assertTrue(afterOnce.first { it.id == "once2" }.enabled) // 다른 1회성은 그대로

        val afterDaily = AlarmMigration.applyWakeCompleted(items, "daily")
        assertTrue(afterDaily.first { it.id == "daily" }.enabled) // 반복 알람은 그대로
        assertEquals(items, afterDaily)

        // 알 수 없는 ID · null 이면 아무것도 바꾸지 않는다
        assertEquals(items, AlarmMigration.applyWakeCompleted(items, "missing"))
        assertEquals(items, AlarmMigration.applyWakeCompleted(items, null))
    }

    @Test
    fun applyWakeCompleted_secondWakeTurnsNothingElseOff() {
        val once = alarm(id = "once", mask = 0, enabled = true)
        val afterFirst = AlarmMigration.applyWakeCompleted(listOf(once), "once")
        assertFalse(afterFirst[0].enabled)
        // 이미 꺼진 1회성을 다시 적용해도 그대로 꺼짐
        val afterSecond = AlarmMigration.applyWakeCompleted(afterFirst, "once")
        assertFalse(afterSecond[0].enabled)
    }
}
