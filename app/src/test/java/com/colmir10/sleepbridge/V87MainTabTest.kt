package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v8.7: 메인 화면 2탭 분리 (`알람` = 홈·기본 / 둘째 탭) + RAW 스트림 기본 OFF.
 *
 * v9.0 에서 둘째 탭이 `진단 · 테스트` → `설정 · 권한` 으로 바뀌었으므로 탭 이름·복원 규칙 기대값을
 * 갱신했다(옛 이름 `DIAGNOSTICS` → 새 `SETTINGS` 탭으로 이어서 연다 — `V90TabRefactorTest` 참고).
 *
 *  - 탭 기본값·순서·복원 규칙(`MainTabPolicy`, 순수 Kotlin)
 *  - `RAW 스트림` 기본값 OFF — 저장값이 없을 때만 false, `heartRateWithRaw` 체크박스 기본 ON
 *  - 기본 상태(둘 다 미저장)에서 창 안 움직임은 기존 `0xA1 0x03` 단발 폴링 + `0x69` 심박 2분 주기 경로
 */
class V87MainTabTest {

    // ---------------------------------------------------------------------
    // 탭 기본값 · 위치 · 복원
    // ---------------------------------------------------------------------

    @Test
    fun defaultTab_isAlarmHome_andTabOrderIsAlarmThenSettings() {
        assertEquals(MainTab.ALARM, MainTabPolicy.DEFAULT)
        assertEquals(0, MainTab.ALARM.position)
        assertEquals(1, MainTab.SETTINGS.position)
        assertEquals("알람", MainTab.ALARM.title)
        assertEquals("설정 · 권한", MainTab.SETTINGS.title)
        assertEquals(2, MainTabPolicy.TAB_COUNT)
        assertEquals(MainTab.values().size, MainTabPolicy.TAB_COUNT)
    }

    @Test
    fun fromPosition_mapsTabLayoutPositions_andFallsBackToAlarm() {
        assertEquals(MainTab.ALARM, MainTabPolicy.fromPosition(0))
        assertEquals(MainTab.SETTINGS, MainTabPolicy.fromPosition(1))
        // 범위 밖은 항상 기본 알람 탭 — 잘못된 위치로 빈 화면이 되지 않는다
        assertEquals(MainTab.ALARM, MainTabPolicy.fromPosition(-1))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromPosition(2))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromPosition(99))
    }

    @Test
    fun fromStoredName_roundTrips_andUnknownOrMissingFallsBackToAlarm() {
        for (tab in MainTab.values()) {
            assertEquals(tab, MainTabPolicy.fromStoredName(MainTabPolicy.stateName(tab)))
        }
        // v8.7 이름 `DIAGNOSTICS` 는 v9.0 의 `설정 · 권한` 탭으로 이어서 연다
        assertEquals(MainTab.SETTINGS, MainTabPolicy.fromStoredName("DIAGNOSTICS"))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName(null))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName(""))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName("   "))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName("diagnostics"))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName("SOMETHING_ELSE"))
    }

    @Test
    fun showsSettings_onlyOnSettingsTab() {
        assertFalse(MainTabPolicy.showsSettings(MainTab.ALARM))
        assertTrue(MainTabPolicy.showsSettings(MainTab.SETTINGS))
    }

    // ---------------------------------------------------------------------
    // RAW 스트림 기본 OFF (v8.7)
    // ---------------------------------------------------------------------

    @Test
    fun rawStream_defaultsToOff_whileHeartRateCheckboxStaysOn() {
        val defaults = RawStreamPrefs()
        assertFalse(defaults.rawStreamEnabled)
        assertTrue(defaults.hrWithRaw)
        assertFalse(RawStreamPolicy.DEFAULT_RAW_STREAM_ENABLED)
        assertTrue(RawStreamPolicy.DEFAULT_HR_WITH_RAW)
    }

    @Test
    fun defaultPrefs_useSingleShotPolling_withWindowHrScheduleEveryTwoMinutes() {
        // v8.6 에서 사용자가 직접 껐던 상태와 같은 기본값 → v8.5 동작 (A1 0x03 단발 폴링 + 창 안 2분 주기 심박)
        val defaults = RawStreamPrefs()
        assertEquals(WakeMotionMode.POLL_ONLY, RawStreamPolicy.modeFor(inWindow = true, prefs = defaults))
        assertEquals(WakeMotionMode.POLL_ONLY, RawStreamPolicy.modeFor(inWindow = false, prefs = defaults))
        assertEquals(
            WakeMotionStep.POLL,
            RawStreamPolicy.nextStep(
                mode = WakeMotionMode.POLL_ONLY,
                rawActive = false,
                hrDoneForWindow = false,
                fallbackToPolling = false
            )
        )
        // 심박은 2분 주기 스케줄을 그대로 쓴다 (RAW OFF + 체크 ON)
        assertTrue(RawStreamPolicy.hrScheduledInWindow(rawEnabled = false, hrWithRaw = true))
        assertTrue(RawStreamPolicy.canStartHrSession(rawActive = false))
    }

    @Test
    fun rawStreamOptIn_stillWorksOnlyInWindow_withHrFirstThenRaw() {
        // `설정 · 권한` > `진단 · 테스트` 섹션에서 사용자가 직접 켠 경우(v8.6 과 동일한 동작 보존)
        val optedIn = RawStreamPrefs(rawStreamEnabled = true, hrWithRaw = true)
        assertEquals(WakeMotionMode.HR_THEN_RAW, RawStreamPolicy.modeFor(inWindow = true, prefs = optedIn))
        assertEquals(WakeMotionMode.POLL_ONLY, RawStreamPolicy.modeFor(inWindow = false, prefs = optedIn))
        assertFalse(RawStreamPolicy.hrScheduledInWindow(rawEnabled = true, hrWithRaw = true))
        assertFalse(RawStreamPolicy.canStartHrSession(rawActive = true))

        val optedInNoHr = RawStreamPrefs(rawStreamEnabled = true, hrWithRaw = false)
        assertEquals(WakeMotionMode.RAW_ONLY, RawStreamPolicy.modeFor(inWindow = true, prefs = optedInNoHr))
    }

    @Test
    fun stateKey_isStable() {
        assertEquals("main_selected_tab", MainTabPolicy.STATE_KEY_SELECTED_TAB)
        assertEquals("ALARM", MainTabPolicy.stateName(MainTab.ALARM))
        assertEquals("SETTINGS", MainTabPolicy.stateName(MainTab.SETTINGS))
    }
}
