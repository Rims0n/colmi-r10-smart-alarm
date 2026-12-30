package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v8.3: 알람 출력 방식(소리 / 진동 / 둘 다) 단위 테스트 (순수 Kotlin).
 *
 *  - 저장값이 없거나(v8.2 이하에서 올라온 기존 설치) 알 수 없으면 **기본 = 둘 다(SOUND_AND_VIBRATE)**
 *    로 기존 소리 + 진동 동작이 그대로 유지된다.
 *  - 모드별 shouldPlaySound / shouldVibrate 가 알람 울림 동작을 결정한다.
 */
class AlarmOutputModeTest {

    @Test
    fun defaultIsSoundAndVibrate() {
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmOutputMode.DEFAULT)
    }

    @Test
    fun missingStoredValueFallsBackToDefault() {
        // v8.2 이하에서 올라오면 SharedPreferences 에 키가 없다 → null
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmOutputMode.fromStoredName(null))
    }

    @Test
    fun blankStoredValueFallsBackToDefault() {
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmOutputMode.fromStoredName(""))
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmOutputMode.fromStoredName("   "))
    }

    @Test
    fun unknownStoredValueFallsBackToDefault() {
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmOutputMode.fromStoredName("SOUND"))
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmOutputMode.fromStoredName("sound_only"))
        assertEquals(AlarmOutputMode.SOUND_AND_VIBRATE, AlarmOutputMode.fromStoredName("BOTH"))
    }

    @Test
    fun storedNameRoundTripsForEveryMode() {
        for (mode in AlarmOutputMode.entries) {
            assertEquals(mode, AlarmOutputMode.fromStoredName(mode.name))
        }
    }

    @Test
    fun shouldPlaySoundMatrix() {
        assertTrue(AlarmOutputMode.SOUND_AND_VIBRATE.shouldPlaySound)
        assertTrue(AlarmOutputMode.SOUND_ONLY.shouldPlaySound)
        assertFalse(AlarmOutputMode.VIBRATE_ONLY.shouldPlaySound)
    }

    @Test
    fun shouldVibrateMatrix() {
        assertTrue(AlarmOutputMode.SOUND_AND_VIBRATE.shouldVibrate)
        assertFalse(AlarmOutputMode.SOUND_ONLY.shouldVibrate)
        assertTrue(AlarmOutputMode.VIBRATE_ONLY.shouldVibrate)
    }

    @Test
    fun labelsAreSoundVibrateBoth() {
        assertEquals("소리", AlarmOutputMode.SOUND_ONLY.label)
        assertEquals("진동", AlarmOutputMode.VIBRATE_ONLY.label)
        assertEquals("둘 다", AlarmOutputMode.SOUND_AND_VIBRATE.label)
    }

    @Test
    fun summaryAndStatusTextMatchMode() {
        assertEquals("소리만", AlarmOutputMode.SOUND_ONLY.summary)
        assertEquals("진동만", AlarmOutputMode.VIBRATE_ONLY.summary)
        assertEquals("소리 + 진동", AlarmOutputMode.SOUND_AND_VIBRATE.summary)

        assertEquals("소리만 (진동 없음)", AlarmOutputMode.SOUND_ONLY.statusText)
        assertEquals("진동만 (소리 없음)", AlarmOutputMode.VIBRATE_ONLY.statusText)
        assertEquals("소리 + 진동", AlarmOutputMode.SOUND_AND_VIBRATE.statusText)
    }

    @Test
    fun prefsKeyIsStable() {
        // 키 이름이 바뀌면 기존 사용자의 선택이 날아간다 — 고정 값 확인
        assertEquals("alarm_output_mode", AlarmOutputMode.PREFS_KEY)
    }

    @Test
    fun ringStartLogLineDescribesEachMode() {
        val item = AlarmItem(id = "alarm-a", hour = 7, minute = 0, soundTitle = "갤럭시 기본 알람음")
        val request = AlarmRingRequest(
            kind = AlarmScheduler.KIND_BACKUP,
            targetMs = 2_000L,
            triggerAtMs = 1_000L,
            alarmId = "alarm-a"
        )

        val both = AlarmRingingService.ringStartLogLine(request, item, AlarmOutputMode.SOUND_AND_VIBRATE)
        assertTrue(both.contains("출력 소리 + 진동"))
        assertTrue(both.contains("소리 갤럭시 기본 알람음"))
        assertTrue(both.contains("45초 페이드인"))
        assertTrue(both.contains("· 진동 ·"))
        assertFalse(both.contains("진동 없음"))

        val soundOnly = AlarmRingingService.ringStartLogLine(request, item, AlarmOutputMode.SOUND_ONLY)
        assertTrue(soundOnly.contains("출력 소리만"))
        assertTrue(soundOnly.contains("소리 갤럭시 기본 알람음"))
        assertTrue(soundOnly.contains("진동 없음"))

        val vibrateOnly = AlarmRingingService.ringStartLogLine(request, item, AlarmOutputMode.VIBRATE_ONLY)
        assertTrue(vibrateOnly.contains("출력 진동만"))
        assertTrue(vibrateOnly.contains("소리 없음"))
        assertTrue(vibrateOnly.contains("· 진동"))
        assertFalse(vibrateOnly.contains("갤럭시 기본 알람음"))
        assertFalse(vibrateOnly.contains("페이드인"))

        assertEquals(
            "[스마트 알람] 폴백 울림 — 출력 진동만 (소리 없음)",
            AlarmRingingService.ringFallbackLogLine(AlarmOutputMode.VIBRATE_ONLY)
        )
    }
}
