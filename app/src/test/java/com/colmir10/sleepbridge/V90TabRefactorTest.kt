package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v9.0: 메인 화면을 `알람` / `설정 · 권한` 2탭으로 정리.
 * 사용자 요청: "알람 탭에는 알람 부분만 두고 나머진 권한 설정 탭만들어서 넣자 진단 테스트 부분은 그쪽으로 빼고"
 *
 *  - 탭 순서·기본값 (`알람` 0, `설정 · 권한` 1) · 옛 이름 `DIAGNOSTICS` → `SETTINGS` 이어 열기
 *  - `진단 · 테스트` 섹션은 `설정 · 권한` 맨 아래에서 **기본 접힘**(`DiagnosticsSectionPolicy`)
 *  - `알람` 탭 1줄 경고 배너는 권한 부족 · R10 주소 없음 · RAW 스트림 경고일 때만 (`AlarmTabWarningPolicy`)
 */
class V90TabRefactorTest {

    // ---------------------------------------------------------------------
    // 탭 이름 · 순서 · 기본값
    // ---------------------------------------------------------------------

    @Test
    fun twoTabs_areAlarmThenSettings_withExactKoreanLabels() {
        assertEquals(2, MainTab.values().size)
        assertEquals(listOf("알람", "설정 · 권한"), MainTab.values().map { it.title })
        assertEquals(listOf(0, 1), MainTab.values().map { it.position })
        assertEquals(MainTab.ALARM, MainTabPolicy.DEFAULT)
        assertEquals(2, MainTabPolicy.TAB_COUNT)
    }

    @Test
    fun tabPositions_mapBothWays_andOutOfRangeIsAlarm() {
        assertEquals(MainTab.ALARM, MainTabPolicy.fromPosition(MainTab.ALARM.position))
        assertEquals(MainTab.SETTINGS, MainTabPolicy.fromPosition(MainTab.SETTINGS.position))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromPosition(-5))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromPosition(2))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromPosition(100))
    }

    @Test
    fun legacyDiagnosticsName_restoresToSettingsTab() {
        // v8.7 `진단 · 테스트` 탭을 보고 화면 회전 → 이제 `설정 · 권한` 탭으로 이어서 연다
        assertEquals(MainTab.SETTINGS, MainTabPolicy.fromStoredName("DIAGNOSTICS"))
        assertEquals(MainTab.LEGACY_NAME_DIAGNOSTICS, "DIAGNOSTICS")
    }

    @Test
    fun storedNames_roundTrip_andUnknownNamesFallBackToAlarm() {
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName("ALARM"))
        assertEquals(MainTab.SETTINGS, MainTabPolicy.fromStoredName("SETTINGS"))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName(null))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName(""))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName("  "))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName("settings"))
        assertEquals(MainTab.ALARM, MainTabPolicy.fromStoredName("UNKNOWN"))
        for (tab in MainTab.values()) {
            assertEquals(tab, MainTabPolicy.fromStoredName(MainTabPolicy.stateName(tab)))
        }
    }

    @Test
    fun stateKey_isUnchangedFromV87() {
        assertEquals("main_selected_tab", MainTabPolicy.STATE_KEY_SELECTED_TAB)
        assertEquals("ALARM", MainTabPolicy.stateName(MainTab.ALARM))
        assertEquals("SETTINGS", MainTabPolicy.stateName(MainTab.SETTINGS))
    }

    @Test
    fun showsSettings_isTrueOnlyForSettingsTab() {
        assertFalse(MainTabPolicy.showsSettings(MainTab.ALARM))
        assertTrue(MainTabPolicy.showsSettings(MainTab.SETTINGS))
    }

    // ---------------------------------------------------------------------
    // `진단 · 테스트` 섹션 — 기본 접힘
    // ---------------------------------------------------------------------

    @Test
    fun diagnosticsSection_isCollapsedByDefault() {
        assertFalse(DiagnosticsSectionPolicy.DEFAULT_EXPANDED)
        assertFalse(DiagnosticsSectionPolicy.restoredExpanded(null))
        assertFalse(DiagnosticsSectionPolicy.restoredExpanded(false))
        assertTrue(DiagnosticsSectionPolicy.restoredExpanded(true))
    }

    @Test
    fun diagnosticsSection_togglesBackAndForth() {
        assertTrue(DiagnosticsSectionPolicy.toggled(false))
        assertFalse(DiagnosticsSectionPolicy.toggled(true))
        var expanded = DiagnosticsSectionPolicy.DEFAULT_EXPANDED
        expanded = DiagnosticsSectionPolicy.toggled(expanded)
        assertTrue(expanded)
        expanded = DiagnosticsSectionPolicy.toggled(expanded)
        assertFalse(expanded)
    }

    @Test
    fun diagnosticsHeader_textShowsCurrentAction() {
        assertEquals("진단 · 테스트", DiagnosticsSectionPolicy.TITLE)
        assertTrue(DiagnosticsSectionPolicy.headerText(false).contains("진단 · 테스트"))
        assertTrue(DiagnosticsSectionPolicy.headerText(false).contains("펼치기"))
        assertFalse(DiagnosticsSectionPolicy.headerText(false).contains("접기"))
        assertTrue(DiagnosticsSectionPolicy.headerText(true).contains("접기"))
        assertFalse(DiagnosticsSectionPolicy.headerText(true).contains("펼치기"))
    }

    @Test
    fun diagnosticsSummary_mentionsRawStreamDefaultOff() {
        for (expanded in listOf(false, true)) {
            val summary = DiagnosticsSectionPolicy.summaryText(expanded)
            assertTrue(summary.contains("RAW 스트림"))
            assertTrue(summary.contains("기본 OFF"))
            assertTrue(summary.contains("로그 보기"))
        }
        assertTrue(DiagnosticsSectionPolicy.summaryText(false).contains("펼치기"))
    }

    @Test
    fun diagnosticsExpandedStateKey_isStable() {
        assertEquals("main_diagnostics_expanded", DiagnosticsSectionPolicy.STATE_KEY_EXPANDED)
    }

    // ---------------------------------------------------------------------
    // `알람` 탭 1줄 경고 배너 — 꼭 필요할 때만
    // ---------------------------------------------------------------------

    @Test
    fun warningBanner_hiddenWhenEverythingIsReady() {
        val reasons = AlarmTabWarningPolicy.reasons(
            bluetoothGranted = true,
            notificationsGranted = true,
            exactAlarmAllowed = true,
            fullScreenIntentAllowed = true,
            hasRingAddress = true,
            rawWedgeWarning = false
        )
        assertTrue(reasons.isEmpty())
        assertFalse(
            AlarmTabWarningPolicy.needsBanner(
                bluetoothGranted = true,
                notificationsGranted = true,
                exactAlarmAllowed = true,
                fullScreenIntentAllowed = true,
                hasRingAddress = true,
                rawWedgeWarning = false
            )
        )
        assertEquals("", AlarmTabWarningPolicy.bannerText(reasons))
    }

    @Test
    fun warningBanner_listsEachMissingPermissionOrSetup() {
        fun reasons(
            bluetooth: Boolean = true,
            notifications: Boolean = true,
            exact: Boolean = true,
            fsi: Boolean = true,
            ring: Boolean = true,
            wedge: Boolean = false
        ) = AlarmTabWarningPolicy.reasons(bluetooth, notifications, exact, fsi, ring, wedge)

        assertEquals(listOf(AlarmTabWarningPolicy.REASON_BLUETOOTH), reasons(bluetooth = false))
        assertEquals(listOf(AlarmTabWarningPolicy.REASON_NOTIFICATIONS), reasons(notifications = false))
        assertEquals(listOf(AlarmTabWarningPolicy.REASON_EXACT_ALARM), reasons(exact = false))
        assertEquals(listOf(AlarmTabWarningPolicy.REASON_FULL_SCREEN_INTENT), reasons(fsi = false))
        assertEquals(listOf(AlarmTabWarningPolicy.REASON_RING_NOT_SAVED), reasons(ring = false))
        assertEquals(listOf(AlarmTabWarningPolicy.REASON_RAW_WEDGE), reasons(wedge = true))
    }

    @Test
    fun warningBanner_needsBannerWhenAnyReasonApplies() {
        assertTrue(
            AlarmTabWarningPolicy.needsBanner(
                bluetoothGranted = false,
                notificationsGranted = true,
                exactAlarmAllowed = true,
                fullScreenIntentAllowed = true,
                hasRingAddress = true,
                rawWedgeWarning = false
            )
        )
        assertTrue(
            AlarmTabWarningPolicy.needsBanner(
                bluetoothGranted = true,
                notificationsGranted = true,
                exactAlarmAllowed = true,
                fullScreenIntentAllowed = true,
                hasRingAddress = false,
                rawWedgeWarning = false
            )
        )
        assertTrue(
            AlarmTabWarningPolicy.needsBanner(
                bluetoothGranted = true,
                notificationsGranted = true,
                exactAlarmAllowed = true,
                fullScreenIntentAllowed = true,
                hasRingAddress = true,
                rawWedgeWarning = true
            )
        )
    }

    @Test
    fun warningBanner_textIsOneLine_joiningReasons_andPointsToSettingsTab() {
        val reasons = AlarmTabWarningPolicy.reasons(
            bluetoothGranted = false,
            notificationsGranted = false,
            exactAlarmAllowed = false,
            fullScreenIntentAllowed = false,
            hasRingAddress = false,
            rawWedgeWarning = true
        )
        assertEquals(
            listOf(
                "블루투스 권한",
                "알림 권한",
                "정확한 알람 권한",
                "전체 화면 알림 권한",
                "R10 주소 미설정",
                "RAW 스트림 경고"
            ),
            reasons
        )
        val text = AlarmTabWarningPolicy.bannerText(reasons)
        assertTrue(text.startsWith("⚠ "))
        assertTrue(text.contains("블루투스 권한 · 알림 권한 · 정확한 알람 권한 · 전체 화면 알림 권한 · R10 주소 미설정 · RAW 스트림 경고"))
        assertTrue(text.endsWith("눌러서 '설정 · 권한'으로"))
        assertFalse(text.contains("\n"))
    }

    @Test
    fun warningBanner_exactAlarmAndFullScreenTextsAreDistinct() {
        assertFalse(AlarmTabWarningPolicy.REASON_EXACT_ALARM == AlarmTabWarningPolicy.REASON_FULL_SCREEN_INTENT)
        assertEquals(
            "⚠ 전체 화면 알림 권한 — 눌러서 '설정 · 권한'으로",
            AlarmTabWarningPolicy.bannerText(listOf(AlarmTabWarningPolicy.REASON_FULL_SCREEN_INTENT))
        )
    }
}
