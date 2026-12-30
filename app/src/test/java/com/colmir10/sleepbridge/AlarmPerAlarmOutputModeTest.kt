package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * v8.4: **알람별** 출력 방식(소리 / 진동 / 둘 다) 단위 테스트 (순수 Kotlin).
 *
 *  - `AlarmItem.outputMode` 가 알람마다 저장되고 코덱(v2)이 그대로 보존한다.
 *  - v8.3 이하의 v1 줄(출력 방식 필드 없음)은 null 로 읽혀 전역 기본값(`prefs.alarmOutputMode`)을 따른다.
 *  - 알람별 값이 있으면 전역 기본값·다른 알람과 무관하게 그 알람만의 방식을 쓴다.
 *  - 스누즈도 같은 alarmId 를 쓰므로 같은 알람의 출력 방식을 유지한다.
 *  - 테스트 미리보기는 가장 가까운 활성 알람의 출력 방식을 따른다.
 */
class AlarmPerAlarmOutputModeTest {

    private fun alarm(
        id: String,
        label: String = "",
        enabled: Boolean = true,
        hour: Int = 7,
        minute: Int = 0,
        outputMode: AlarmOutputMode? = null,
        soundUri: String? = null,
        soundTitle: String? = null
    ) = AlarmItem(
        id = id, label = label, enabled = enabled, hour = hour, minute = minute,
        soundUri = soundUri, soundTitle = soundTitle, outputMode = outputMode
    )

    private fun request(kind: String, alarmId: String?, triggerAtMs: Long = 1_000L) =
        AlarmRingRequest(kind = kind, targetMs = 10_000L, triggerAtMs = triggerAtMs, alarmId = alarmId)

    // ---------------------------------------------------------------------
    // 저장(코덱) — 알람별 출력 방식
    // ---------------------------------------------------------------------

    @Test
    fun codec_v2_roundTrip_preservesPerAlarmOutputMode() {
        val items = listOf(
            alarm("a", label = "평일 출근", outputMode = AlarmOutputMode.SOUND_ONLY),
            alarm("b", label = "주말", outputMode = AlarmOutputMode.VIBRATE_ONLY, soundUri = "content://x", soundTitle = "내 음악"),
            alarm("c", label = "둘 다", outputMode = AlarmOutputMode.SOUND_AND_VIBRATE),
            alarm("d", label = "이전 알람", outputMode = null)
        )
        val encoded = AlarmItemCodec.encode(items)
        assertEquals(4, encoded.split("\n").size)
        assertTrue(encoded.split("\n").all { it.startsWith("v2|") })
        val decoded = AlarmItemCodec.decode(encoded)
        assertEquals(items, decoded)
        assertEquals(AlarmOutputMode.SOUND_ONLY, decoded[0].outputMode)
        assertEquals(AlarmOutputMode.VIBRATE_ONLY, decoded[1].outputMode)
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, decoded[2].outputMode)
        assertNull(decoded[3].outputMode)
    }

    @Test
    fun codec_readsLegacyV1LineWithoutOutputModeAsNull() {
        // v8.3 이하 저장 줄: v1 + 12필드 (출력 방식 필드 없음)
        val legacy = "v1|alarm-legacy|평일 출근|1|6|25|31|30|HIGH|10|content://tone/1|갤럭시 기본 알람음"
        val decoded = AlarmItemCodec.decode(legacy)
        assertEquals(1, decoded.size)
        val a = decoded[0]
        assertEquals("alarm-legacy", a.id)
        assertEquals("평일 출근", a.label)
        assertTrue(a.enabled)
        assertEquals(6, a.hour)
        assertEquals(25, a.minute)
        assertEquals(AlarmItem.WEEKDAY_MASK, a.repeatDaysMask)
        assertEquals(30, a.windowMinutes)
        assertEquals(AlarmSensitivity.HIGH, a.sensitivity)
        assertEquals(10, a.snoozeMinutes)
        assertEquals("content://tone/1", a.soundUri)
        assertEquals("갤럭시 기본 알람음", a.soundTitle)
        assertNull(a.outputMode)
    }

    @Test
    fun codec_v2_blankOrUnknownOutputModeFallsBackToNull() {
        assertTrue(AlarmItemCodec.decode("v2|a||1|6|25|127|25|NORMAL|5|||").isNotEmpty())
        assertTrue(AlarmItemCodec.decode("v2|a||1|6|25|127|25|NORMAL|5|||BOGUS").isNotEmpty())
        assertNull(AlarmItemCodec.decode("v2|a||1|6|25|127|25|NORMAL|5|||")[0].outputMode)
        assertNull(AlarmItemCodec.decode("v2|a||1|6|25|127|25|NORMAL|5|||BOGUS")[0].outputMode)
    }

    @Test
    fun codec_mixedV1AndV2LinesDecodeTogether() {
        val v1 = "v1|old||1|6|25|127|25|NORMAL|5||"
        val v2 = AlarmItemCodec.encode(listOf(alarm("new", outputMode = AlarmOutputMode.VIBRATE_ONLY)))
        val decoded = AlarmItemCodec.decode(v1 + "\n" + v2)
        assertEquals(2, decoded.size)
        assertEquals("old", decoded[0].id)
        assertNull(decoded[0].outputMode)
        assertEquals("new", decoded[1].id)
        assertEquals(AlarmOutputMode.VIBRATE_ONLY, decoded[1].outputMode)
    }

    @Test
    fun parseOrNull_acceptsOnlyExactModeNames() {
        for (mode in AlarmOutputMode.entries) assertEquals(mode, AlarmOutputMode.parseOrNull(mode.name))
        assertNull(AlarmOutputMode.parseOrNull(null))
        assertNull(AlarmOutputMode.parseOrNull(""))
        assertNull(AlarmOutputMode.parseOrNull("   "))
        assertNull(AlarmOutputMode.parseOrNull("sound_only"))
        assertNull(AlarmOutputMode.parseOrNull("진동"))
    }

    // ---------------------------------------------------------------------
    // 이전 알람 마이그레이션 폴백 — 알람 값 없음 → 전역 기본값 → 없으면 둘 다
    // ---------------------------------------------------------------------

    @Test
    fun effectiveFor_explicitItemModeWinsOverGlobalDefault() {
        val item = alarm("a", outputMode = AlarmOutputMode.VIBRATE_ONLY)
        for (global in AlarmOutputMode.entries) {
            assertEquals(AlarmOutputMode.VIBRATE_ONLY, AlarmOutputMode.effectiveFor(item, global))
            assertEquals(AlarmOutputMode.VIBRATE_ONLY, item.effectiveOutputMode(global))
        }
    }

    @Test
    fun effectiveFor_legacyItemWithoutModeFallsBackToGlobal() {
        val legacy = alarm("old", outputMode = null)
        for (global in AlarmOutputMode.entries) {
            assertEquals(global, AlarmOutputMode.effectiveFor(legacy, global))
            assertEquals(global, legacy.effectiveOutputMode(global))
        }
        // 전역 값이 없는 첫 설치 = DEFAULT(둘 다)
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, legacy.effectiveOutputMode(AlarmOutputMode.DEFAULT))
    }

    @Test
    fun effectiveFor_noItemFallsBackToGlobal() {
        for (global in AlarmOutputMode.entries) {
            assertEquals(global, AlarmOutputMode.effectiveFor(null, global))
        }
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmOutputMode.effectiveFor(null, AlarmOutputMode.DEFAULT))
    }

    @Test
    fun migrationFromLegacySettings_leavesOutputModeNullSoGlobalApplies() {
        val migrated = AlarmMigration.fromLegacy(
            enabled = true, hour = 6, minute = 25, repeatName = "WEEKDAYS", daysMask = 0,
            windowMinutes = 30, sensitivityName = "HIGH", snoozeMinutes = 10,
            soundUri = null, soundTitle = null
        )
        assertNull(migrated.outputMode)
        assertEquals(AlarmOutputMode.VIBRATE_ONLY, migrated.effectiveOutputMode(AlarmOutputMode.VIBRATE_ONLY))
        assertNull(AlarmMigration.defaultAlarm().outputMode)
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmMigration.defaultAlarm().effectiveOutputMode(AlarmOutputMode.DEFAULT))
    }

    @Test
    fun outputBadge_showsEffectiveMode() {
        assertEquals("출력 소리", alarm("a", outputMode = AlarmOutputMode.SOUND_ONLY).outputBadge(AlarmOutputMode.SOUND_AND_VIBRATE))
        assertEquals("출력 진동", alarm("b", outputMode = AlarmOutputMode.VIBRATE_ONLY).outputBadge(AlarmOutputMode.SOUND_AND_VIBRATE))
        assertEquals("출력 둘 다", alarm("c", outputMode = AlarmOutputMode.SOUND_AND_VIBRATE).outputBadge(AlarmOutputMode.SOUND_ONLY))
        // 이전 알람(값 없음)은 전역 기본값 배지를 보여 준다
        assertEquals("출력 진동", alarm("old", outputMode = null).outputBadge(AlarmOutputMode.VIBRATE_ONLY))
    }

    // ---------------------------------------------------------------------
    // 발동 시 알람별 출력 방식 해석 — 스마트 · 백업 · 스누즈 · 테스트
    // ---------------------------------------------------------------------

    @Test
    fun perAlarmResolution_eachAlarmHonorsItsOwnModeIndependentOfGlobal() {
        val a = alarm("a", label = "소리 알람", hour = 6, minute = 30, outputMode = AlarmOutputMode.SOUND_ONLY)
        val b = alarm("b", label = "진동 알람", hour = 7, minute = 0, outputMode = AlarmOutputMode.VIBRATE_ONLY)
        val c = alarm("c", label = "둘 다 알람", hour = 8, minute = 0, outputMode = AlarmOutputMode.SOUND_AND_VIBRATE)
        val legacy = alarm("old", label = "이전 알람", hour = 9, minute = 0, outputMode = null)
        val items = listOf(a, b, c, legacy)
        val now = 0L
        val global = AlarmOutputMode.SOUND_ONLY

        // 스마트 알람 — 각자 자기 방식
        val smartA = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_SMART, "a"), now)!!
        val smartB = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_SMART, "b"), now)!!
        assertEquals(AlarmOutputMode.SOUND_ONLY, smartA.effectiveOutputMode(global))
        assertEquals(AlarmOutputMode.VIBRATE_ONLY, smartB.effectiveOutputMode(global))

        // 백업 알람 — 같은 알람은 같은 방식
        val backupB = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_BACKUP, "b"), now)!!
        val backupC = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_BACKUP, "c"), now)!!
        assertEquals(AlarmOutputMode.VIBRATE_ONLY, backupB.effectiveOutputMode(global))
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, backupC.effectiveOutputMode(global))

        // 이전 알람은 전역 기본값을 따른다
        val backupLegacy = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_BACKUP, "old"), now)!!
        assertEquals(AlarmOutputMode.SOUND_ONLY, backupLegacy.effectiveOutputMode(global))

        // 전역 기본값을 바꿔도 알람별로 저장된 값은 그대로, 이전 알람만 전역을 따라간다
        for (g in AlarmOutputMode.entries) {
            val bEach = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_SMART, "b"), now)!!
            val cEach = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_BACKUP, "c"), now)!!
            val oldEach = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_BACKUP, "old"), now)!!
            assertEquals(AlarmOutputMode.VIBRATE_ONLY, bEach.effectiveOutputMode(g))
            assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, cEach.effectiveOutputMode(g))
            assertEquals(g, oldEach.effectiveOutputMode(g))
        }
    }

    @Test
    fun snooze_preservesSameAlarmsOutputMode() {
        val b = alarm("b", label = "진동 알람", outputMode = AlarmOutputMode.VIBRATE_ONLY)
        val c = alarm("c", label = "소리 알람", outputMode = AlarmOutputMode.SOUND_ONLY)
        val items = listOf(b, c)
        val global = AlarmOutputMode.SOUND_AND_VIBRATE

        // 스누즈 예약은 같은 alarmId 를 그대로 싣는다 → 그 알람 항목을 다시 찾아 같은 출력 방식을 쓴다
        val snoozeReq = request(AlarmScheduler.KIND_SNOOZE, "b", triggerAtMs = 60_000L)
        val resolved = AlarmRingingService.resolveAlarmFrom(items, snoozeReq, 50_000L)
        assertEquals("b", resolved?.id)
        assertEquals(AlarmOutputMode.VIBRATE_ONLY, resolved!!.effectiveOutputMode(global))

        // 다른 알람의 스누즈는 그 알람 자신의 방식을 따른다
        val snoozeOther = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_SNOOZE, "c", 60_000L), 50_000L)
        assertEquals("c", snoozeOther?.id)
        assertEquals(AlarmOutputMode.SOUND_ONLY, snoozeOther!!.effectiveOutputMode(global))
    }

    @Test
    fun missingAlarmId_fallsBackToGlobalDefault() {
        val items = listOf(alarm("b", outputMode = AlarmOutputMode.VIBRATE_ONLY))
        val req = request(AlarmScheduler.KIND_SNOOZE, "deleted-id")
        assertNull(AlarmRingingService.resolveAlarmFrom(items, req, 0L))
        val global = AlarmOutputMode.SOUND_ONLY
        assertEquals(global, AlarmOutputMode.effectiveFor(AlarmRingingService.resolveAlarmFrom(items, req, 0L), global))
    }

    @Test
    fun testAlarm_previewsNearestActiveAlarmsOutputMode() {
        val zone = ZoneId.of("Asia/Seoul")
        val now = ZonedDateTime.of(2026, 12, 28, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val later = alarm("later", hour = 9, minute = 0, outputMode = AlarmOutputMode.SOUND_ONLY)
        val next = alarm("next", hour = 6, minute = 30, outputMode = AlarmOutputMode.VIBRATE_ONLY)
        val disabled = AlarmItem(
            id = "off", enabled = false, hour = 5, minute = 0,
            outputMode = AlarmOutputMode.SOUND_AND_VIBRATE
        )
        val items = listOf(later, next, disabled)
        val resolved = AlarmRingingService.resolveAlarmFrom(items, request(AlarmScheduler.KIND_TEST, null), now)
        assertEquals("next", resolved?.id)
        // 전역이 무엇이든 미리보기 알람 자신의 방식
        assertEquals(AlarmOutputMode.VIBRATE_ONLY, resolved!!.effectiveOutputMode(AlarmOutputMode.SOUND_ONLY))
        assertEquals(AlarmOutputMode.VIBRATE_ONLY, resolved.effectiveOutputMode(AlarmOutputMode.SOUND_AND_VIBRATE))
    }

    @Test
    fun testAlarm_withNoAlarmsFallsBackToGlobalDefault() {
        assertNull(AlarmRingingService.resolveAlarmFrom(emptyList(), request(AlarmScheduler.KIND_TEST, null), 0L))
        assertEquals(
            AlarmOutputMode.VIBRATE_ONLY,
            AlarmOutputMode.effectiveFor(
                AlarmRingingService.resolveAlarmFrom(emptyList(), request(AlarmScheduler.KIND_TEST, null), 0L),
                AlarmOutputMode.VIBRATE_ONLY
            )
        )
    }

    // ---------------------------------------------------------------------
    // 로그 줄 — 그 알람의 라벨과 정확한 출력 요약
    // ---------------------------------------------------------------------

    @Test
    fun ringStartLogLine_includesAlarmLabelAndExactOutputSummary() {
        val vibrate = alarm("b", label = "주말 기상", outputMode = AlarmOutputMode.VIBRATE_ONLY, soundTitle = "내 음악")
        val req = request(AlarmScheduler.KIND_SNOOZE, "b")

        val vibrateLine = AlarmRingingService.ringStartLogLine(req, vibrate, AlarmOutputMode.VIBRATE_ONLY)
        assertTrue(vibrateLine.contains("스누즈 기상"))
        assertTrue(vibrateLine.contains("알람 주말 기상"))
        assertTrue(vibrateLine.contains("출력 진동만"))
        assertTrue(vibrateLine.contains("소리 없음"))

        val soundItem = alarm("b", label = "평일 출근", outputMode = AlarmOutputMode.SOUND_ONLY)
        val soundLine = AlarmRingingService.ringStartLogLine(req, soundItem, AlarmOutputMode.SOUND_ONLY)
        assertTrue(soundLine.contains("알람 평일 출근"))
        assertTrue(soundLine.contains("출력 소리만"))
        assertTrue(soundLine.contains("진동 없음"))

        val bothLine = AlarmRingingService.ringStartLogLine(req, vibrate, AlarmOutputMode.SOUND_AND_VIBRATE)
        assertTrue(bothLine.contains("알람 주말 기상"))
        assertTrue(bothLine.contains("출력 소리 + 진동"))
        assertTrue(bothLine.contains("소리 내 음악"))
    }

    @Test
    fun ringFallbackLogLine_includesLabelWhenPresent() {
        assertEquals(
            "[스마트 알람] 폴백 울림 — 출력 진동만 (소리 없음)",
            AlarmRingingService.ringFallbackLogLine(AlarmOutputMode.VIBRATE_ONLY)
        )
        assertEquals(
            "[스마트 알람] 폴백 울림 — 출력 진동만 (소리 없음)",
            AlarmRingingService.ringFallbackLogLine(AlarmOutputMode.VIBRATE_ONLY, "")
        )
        assertEquals(
            "[스마트 알람] 폴백 울림 — 알람 주말 기상 · 출력 소리만 (진동 없음)",
            AlarmRingingService.ringFallbackLogLine(AlarmOutputMode.SOUND_ONLY, "주말 기상")
        )
    }
}
