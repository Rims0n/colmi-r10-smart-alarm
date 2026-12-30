package com.colmir10.sleepbridge

/**
 * v9.0: 메인 화면 2탭 — `알람`(홈, 기본) / `설정 · 권한`.
 *
 * 사용자 요청(2026-12-30): "알람 탭에는 알람 부분만 두고 나머진 권한 설정 탭만들어서 넣자
 * 진단 테스트 부분은 그쪽으로 빼고" →
 *  - 탭 1 `알람`: 다음 알람 한 줄 · (꼭 필요할 때만 보이는) 1줄 경고 배너 · 알람 카드 목록 ·
 *    `+ 알람 추가` · 기본 출력 방식(소리/진동/둘 다) — 그 외에는 아무것도 두지 않는다.
 *  - 탭 2 `설정 · 권한`: 권한·배터리 최적화 · R10 연결/MAC · 배터리/헬스 읽기 · Health Connect ·
 *    링 저장 이력 동기화(0x16 간격 선택기 포함) · `기상 창에서만 R10 연결` · `심박수도 같이 보기` ·
 *    현재 상태 · 맨 아래 접힌 `진단 · 테스트` 섹션(기본 접힘).
 *
 * MainActivity 는 두 컨테이너(`containerAlarmTab` · `containerSettingsTab`)의 visibility 만 바꾼다.
 * 화면을 다시 만들지 않으므로 진행 중인 스마트 알람 감시·테스트 코루틴과 각 결과 TextView·입력값이
 * 탭을 오가도 그대로 유지된다.
 *
 * 이 파일은 순수 Kotlin 이라 JVM 단위 테스트(`V87MainTabTest` · `V90TabRefactorTest`)에서
 * 탭 기본값·순서·복원 규칙, 경고 배너 조건, 접힌 진단 섹션 기본값을 검증한다.
 */
enum class MainTab(val position: Int, val title: String) {
    /** 탭 1 (기본) — 다음 알람 · 알람 목록 · `+ 알람 추가` · 기본 출력 방식 */
    ALARM(0, "알람"),

    /** 탭 2 — 권한 · R10 · 헬스/Health Connect · 이력 동기화 · 알람 연결 동작 · 현재 상태 · 진단 · 테스트(접힘) */
    SETTINGS(1, "설정 · 권한");

    companion object {
        /** v8.7(`알람` / `진단 · 테스트`)의 둘째 탭 이름 — v9.0 에서는 `설정 · 권한` 탭으로 복원한다. */
        const val LEGACY_NAME_DIAGNOSTICS: String = "DIAGNOSTICS"
    }
}

object MainTabPolicy {
    /** 앱을 열면 항상 `알람`(홈) 탭부터. */
    val DEFAULT: MainTab = MainTab.ALARM

    /** TabLayout 에 들어가는 탭 수 (`알람` · `설정 · 권한`). */
    const val TAB_COUNT: Int = 2

    /** 화면 회전·프로세스 복원 때 선택 탭을 저장하는 Bundle 키. */
    const val STATE_KEY_SELECTED_TAB: String = "main_selected_tab"

    /** TabLayout 탭 위치(0, 1) → 탭. 범위 밖이면 기본 `알람` 탭. */
    fun fromPosition(position: Int): MainTab =
        MainTab.values().firstOrNull { it.position == position } ?: DEFAULT

    /**
     * 저장해 둔 이름(enum name) → 탭.
     *  - v8.7 이름 `DIAGNOSTICS` 는 v9.0 의 `설정 · 권한`(SETTINGS) 탭으로 이어서 연다.
     *  - null · 빈 값 · 알 수 없는 이름이면 기본 `알람` 탭.
     */
    fun fromStoredName(name: String?): MainTab {
        if (name.isNullOrBlank()) return DEFAULT
        if (name == MainTab.LEGACY_NAME_DIAGNOSTICS) return MainTab.SETTINGS
        return MainTab.values().firstOrNull { it.name == name } ?: DEFAULT
    }

    /** 이 탭에서 `설정 · 권한` 컨테이너를 보여 줄지 (알람 탭이면 false → 알람 컨테이너 표시). */
    fun showsSettings(tab: MainTab): Boolean = tab == MainTab.SETTINGS

    /** [tab] 을 저장할 이름 (복원용). */
    fun stateName(tab: MainTab): String = tab.name
}

/**
 * v9.0: `설정 · 권한` 맨 아래의 `진단 · 테스트` 섹션 — **기본은 접힘**.
 * 헤더를 누르면 펼치고 접는다. 화면 회전 때만 Bundle 로 펼침 상태를 복원하고,
 * 앱을 새로 열면 다시 접힌 상태로 시작한다.
 */
object DiagnosticsSectionPolicy {
    const val DEFAULT_EXPANDED: Boolean = false
    const val STATE_KEY_EXPANDED: String = "main_diagnostics_expanded"
    const val TITLE: String = "진단 · 테스트"

    /** 아직 펼침 상태를 저장하지 않았으면(null) 기본값 = 접힘. */
    fun restoredExpanded(saved: Boolean?): Boolean = saved ?: DEFAULT_EXPANDED

    fun toggled(current: Boolean): Boolean = !current

    /** 헤더 버튼 문구. */
    fun headerText(expanded: Boolean): String =
        if (expanded) "$TITLE  ▾ 접기" else "$TITLE  ▸ 펼치기"

    /** 헤더 아래 작은 안내 문구 (접힌 상태에서도 무엇이 들어 있는지 한 줄로). */
    fun summaryText(expanded: Boolean): String =
        if (expanded) "알람 화면·소리 테스트 · 60초 폴링 · 빠른 원시 진단 · RAW 스트림(실험적 · 기본 OFF) · 최근 기상 검증 · 로그 보기"
        else "알람 화면·소리 테스트 · 진단 · RAW 스트림(실험적 · 기본 OFF) · 로그 보기 — 눌러서 펼치기"
}

/**
 * v9.0: `알람` 탭 맨 위의 1줄 경고 배너 — 아래 경우 중 하나라도 해당할 때만 보이고,
 * 누르면 `설정 · 권한` 탭으로 바로 이동한다.
 *  - 블루투스 권한 · 알림 권한 · 정확한 알람 권한 · 전체 화면 알림 권한 중 하나라도 없음
 *  - R10 MAC 주소가 아직 저장되지 않음
 *  - RAW 스트림 멈춤 경고(링 웨지 또는 RAW 가 켜진 채 남았을 수 있음)
 */
object AlarmTabWarningPolicy {
    const val REASON_BLUETOOTH: String = "블루투스 권한"
    const val REASON_NOTIFICATIONS: String = "알림 권한"
    const val REASON_EXACT_ALARM: String = "정확한 알람 권한"
    const val REASON_FULL_SCREEN_INTENT: String = "전체 화면 알림 권한"
    const val REASON_RING_NOT_SAVED: String = "R10 주소 미설정"
    const val REASON_RAW_WEDGE: String = "RAW 스트림 경고"
    const val BANNER_PREFIX: String = "⚠ "
    const val BANNER_SUFFIX: String = " — 눌러서 '설정 · 권한'으로"

    /** 경고 사유 목록 (비어 있으면 배너를 숨긴다). */
    fun reasons(
        bluetoothGranted: Boolean,
        notificationsGranted: Boolean,
        exactAlarmAllowed: Boolean,
        fullScreenIntentAllowed: Boolean,
        hasRingAddress: Boolean,
        rawWedgeWarning: Boolean
    ): List<String> = buildList {
        if (!bluetoothGranted) add(REASON_BLUETOOTH)
        if (!notificationsGranted) add(REASON_NOTIFICATIONS)
        if (!exactAlarmAllowed) add(REASON_EXACT_ALARM)
        if (!fullScreenIntentAllowed) add(REASON_FULL_SCREEN_INTENT)
        if (!hasRingAddress) add(REASON_RING_NOT_SAVED)
        if (rawWedgeWarning) add(REASON_RAW_WEDGE)
    }

    fun needsBanner(
        bluetoothGranted: Boolean,
        notificationsGranted: Boolean,
        exactAlarmAllowed: Boolean,
        fullScreenIntentAllowed: Boolean,
        hasRingAddress: Boolean,
        rawWedgeWarning: Boolean
    ): Boolean = reasons(
        bluetoothGranted, notificationsGranted, exactAlarmAllowed,
        fullScreenIntentAllowed, hasRingAddress, rawWedgeWarning
    ).isNotEmpty()

    /** 배너 한 줄 문구. 사유가 없으면 빈 문자열. */
    fun bannerText(reasons: List<String>): String =
        if (reasons.isEmpty()) "" else BANNER_PREFIX + reasons.joinToString(" · ") + BANNER_SUFFIX
}
