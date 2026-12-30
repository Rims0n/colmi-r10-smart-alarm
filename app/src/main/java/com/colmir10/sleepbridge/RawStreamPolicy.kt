package com.colmir10.sleepbridge

import java.util.Locale

/**
 * v8.6: 기상 창 안에서 움직임을 어떻게 얻을지 정하는 순수 정책 (JVM 단위 테스트 대상).
 *
 * 배경(2026-12-27/28 실기 로그): R10의 `0xA1 0x03` 단발 폴링은 15분 내내 같은 캐시 벡터만 돌려줬다
 * (`고유 1개 · σ3축 0.000`). 반면 ha-colmi-ble 이 R10에서 캡처한 RAW 스트림(`testdata/r10-variant-orviwan.jsonl`,
 * `# start_frame: a10404…a9`)에서는 `A1 04 04` 를 보낸 뒤 링이 **1 Hz로 변하는** `A1 01/02/03/05` 를
 * 푸시한다(같은 파서로 풀면 σ3축·고유 수가 실제로 움직인다 — V85ProtocolFixesTest 확인).
 *
 * 사용자 결정(2026-12-28 통화):
 *  1. RAW 스트림이 주 신호 — v8.6 에서 토글 기본 ON 으로 두었다.
 *  2. `심박수도 같이 보기` 체크박스 추가 — 심박은 보조 신호.
 *  3. 창 안에서 RAW 를 켰다 껐다 반복하지 않는다: **창 시작에 심박을 1회 측정(RAW 시작 전) →
 *     정지(0x6A) 확인 → RAW 스트림을 창이 끝날 때까지 연속 유지**. RAW 가 도는 동안 `0x69` 금지.
 *  4. 안전: RAW 시작 실패·연결 끊김이면 남은 창은 기존 단발 폴링으로 폴백.
 *
 * v8.7 (2026-12-28 23:37 실기 확인): `RAW 스트림 10초 테스트` 는 샘플 9개를 받았지만 그 직후 링이
 * 웨지되어 `연결 실패: GATT 상태 147 (newState=0)` 이 되었고, `08 01` 재부팅 정지 요청 뒤에도 풀리지 않았다
 * (충전기에 올려야 리셋). 같은 시간 `빠른 원시 진단`(0xA1 0x03 단발 폴링 + 0x69 심박)은
 * `가속도 샘플 23개 · 고유 23개 · σ3축 10.242` · `심박 77/79/77/77 bpm` 으로 정상 동작했다.
 * 그래서 v8.7 부터 **RAW 스트림 기본값은 OFF(false)** 이고, 토글은 v9.0 `설정 · 권한` 맨 아래(접힘) `진단 · 테스트` 섹션에서만 연다.
 *  5. 안전 기본값: RAW 스트림 토글 기본 OFF (v8.7) — OFF = 0xA1 0x03 단발 폴링 + 0x69 심박(창 안 2분 주기).
 *     `raw_stream_enabled` 키와 저장된 사용자 값은 그대로 두어(v8.6 에서 직접 끈 사람은 OFF 유지) 마이그레이션으로 덮지 않는다.
 *
 * 그래서 여기에는 (a) 창 안 방식 선택, (b) 다음 단계(HR 먼저 → RAW → 스트림) 결정,
 * (c) RAW 가 도는 동안 0x69 금지, (d) 폴백·무응답 판정, (e) 10초 테스트 정책과 로그 문구가 모여 있다.
 */
enum class WakeMotionMode {
    /** RAW 스트림 OFF (또는 창 전 밤새 기준선 구간) — 기존 `0xA1 0x03` 단발 폴링 */
    POLL_ONLY,

    /** RAW ON + 심박 체크 ON — 창 시작에 `0x69` 심박 1회 → 정지·대기 → `A1 04 04` RAW 스트림 */
    HR_THEN_RAW,

    /** RAW ON + 심박 체크 OFF — 창 시작부터 바로 `A1 04 04` RAW 스트림 (0x69 세션 없음) */
    RAW_ONLY
}

/** v8.6: 기상 창 처리 루프가 이번 반복에서 할 일 */
enum class WakeMotionStep {
    /** 기존 0xA1 0x03 단발 폴링 + 헬스 스케줄 */
    POLL,

    /** 창 시작: 0x69 심박 1회 측정 → 0x6A 정지 확인 → settle → 다음 반복에서 RAW 시작 */
    MEASURE_HR_THEN_RAW,

    /** A1 04 04 RAW 스트림 시작 */
    START_RAW,

    /** RAW 스트림 샘플 수신·진단(창 끝까지 연속 유지) */
    STREAM_RAW
}

/** v8.6: BridgePrefs 기본값·키 (순수 Kotlin — 단위 테스트에서 기본값 확인) */
data class RawStreamPrefs(
    val rawStreamEnabled: Boolean = RawStreamPolicy.DEFAULT_RAW_STREAM_ENABLED,
    val hrWithRaw: Boolean = RawStreamPolicy.DEFAULT_HR_WITH_RAW
)

object RawStreamPolicy {

    // ---- 기본값 (v8.7: RAW 기본 OFF — 2026-12-28 실기 GATT 147 웨지 확인 · 체크박스 기본 ON) ----
    // 키 이름(raw_stream_enabled)은 그대로 두어 사용자가 v8.6 에서 직접 저장한 값은 건드리지 않는다.
    // 저장된 값이 없을 때만 false — 이미 앱에서 꺼 둔 사용자는 그대로 OFF, v8.6 에서 켜 둔 값은 유지된다.
    const val DEFAULT_RAW_STREAM_ENABLED: Boolean = false
    const val DEFAULT_HR_WITH_RAW: Boolean = true

    const val PREF_KEY_RAW_STREAM_ENABLED: String = "raw_stream_enabled"
    const val PREF_KEY_HR_WITH_RAW: String = "hr_with_raw"
    const val PREF_KEY_RAW_STREAM_MAY_BE_RUNNING: String = "raw_stream_may_be_running"
    const val PREF_KEY_RAW_WEDGE_NOTICE: String = "raw_wedge_notice"

    // ---- 시간 상수 ----
    /** v8.6: `6. 진단` 의 RAW 스트림 10초 테스트 길이 */
    const val RAW_TEST_DURATION_MS: Long = 10_000L

    /** 심박 세션 정지(0x6A) 확인 뒤 RAW 스트림을 시작하기 전 대기 — 기존 HR 재시도 간격(800ms)과 같은 패턴 */
    const val HR_STOP_SETTLE_MS: Long = 800L

    /** A1 04 04 를 쓴 뒤 첫 RAW 샘플을 기다리는 한도 — 넘으면 시작 실패로 보고 폴링 폴백 */
    const val RAW_START_CONFIRM_MS: Long = 6_000L

    /** RAW 스트림이 이만큼 조용하면(샘플 0) 폴백 — ha-colmi-ble MOTION_STREAM_SILENCE_TIMEOUT_S = 30s */
    const val RAW_SILENCE_FALLBACK_MS: Long = 30_000L

    /** RAW 스트림 상태를 30초마다 한 줄로 남기는 간격 */
    const val RAW_DIAG_INTERVAL_MS: Long = 30_000L

    /** 정지(재부팅 08 01) 전 잠깐 — ha-colmi-ble _MOTION_STOP_SETTLE_S = 0.5s */
    const val RAW_STOP_SETTLE_MS: Long = 500L

    /** 정지 best-effort 한도 — 넘으면 포기하고 연결을 닫는다 (종료를 막지 않음) */
    const val RAW_STOP_TIMEOUT_MS: Long = 2_000L

    // ---- 방식 선택 ----

    /**
     * 창 안 움직임 방식.
     *  - 창 전(밤새 연결 모드의 기준선 구간)은 RAW 를 켜지 않는다(배터리·센서 독점 — ha-colmi-ble: "draws heavy power
     *    and disables other sensors"). 창 안에서만 RAW.
     *  - RAW 스트림 토글 OFF → 기존 폴링(심박 스케줄은 [hrScheduledInWindow]).
     */
    fun modeFor(inWindow: Boolean, rawEnabled: Boolean, hrWithRaw: Boolean): WakeMotionMode = when {
        !inWindow || !rawEnabled -> WakeMotionMode.POLL_ONLY
        hrWithRaw -> WakeMotionMode.HR_THEN_RAW
        else -> WakeMotionMode.RAW_ONLY
    }

    /** [RawStreamPrefs] 로 방식 선택 */
    fun modeFor(inWindow: Boolean, prefs: RawStreamPrefs): WakeMotionMode =
        modeFor(inWindow, prefs.rawStreamEnabled, prefs.hrWithRaw)

    /**
     * 이번 반복의 단계.
     *  - 폴백(RAW 시작 실패·끊김·무응답)이면 남은 창은 무조건 폴링 — 심박 스케줄도 다시 켜지 않는다.
     *  - RAW 가 이미 돌고 있으면(또는 시작 직후 샘플 대기 중) 언제나 [WakeMotionStep.STREAM_RAW] —
     *    HR_THEN_RAW 라도 `0x69` 를 다시 시작하지 않는다.
     *  - HR_THEN_RAW 는 창 시작에 HR 을 1회 마치기 전까지 [WakeMotionStep.MEASURE_HR_THEN_RAW].
     */
    fun nextStep(
        mode: WakeMotionMode,
        rawActive: Boolean,
        hrDoneForWindow: Boolean,
        fallbackToPolling: Boolean
    ): WakeMotionStep = when {
        fallbackToPolling -> WakeMotionStep.POLL
        mode == WakeMotionMode.POLL_ONLY -> WakeMotionStep.POLL
        rawActive -> WakeMotionStep.STREAM_RAW
        mode == WakeMotionMode.HR_THEN_RAW && !hrDoneForWindow -> WakeMotionStep.MEASURE_HR_THEN_RAW
        else -> WakeMotionStep.START_RAW
    }

    /** RAW 스트림이 돌고 있으면 0x69 심박 세션을 절대 시작하지 않는다 (R10/R11/R12 는 0x69 시작 시에도 웨지 보고) */
    fun canStartHrSession(rawActive: Boolean): Boolean = !rawActive

    /**
     * RAW 스트림 토글이 꺼져 있을 때 창 안에서 기존 2분 주기 심박 스케줄을 쓸지 — 체크박스([hrWithRaw])를 따른다.
     * RAW ON 이면 창 시작 1회 측정([HR_THEN_RAW]) 또는 없음([RAW_ONLY])이라 스케줄 측정은 하지 않는다.
     */
    fun hrScheduledInWindow(rawEnabled: Boolean, hrWithRaw: Boolean): Boolean = !rawEnabled && hrWithRaw

    /** RAW 시작 실패 또는 스트림 중 연결 끊김 → 남은 창은 단발 폴링 폴백 */
    fun shouldFallbackToPolling(rawStartFailed: Boolean, droppedDuringRaw: Boolean): Boolean =
        rawStartFailed || droppedDuringRaw

    /** A1 04 04 뒤 첫 샘플 대기 한도 초과 */
    fun rawStartConfirmTimedOut(msSinceStart: Long): Boolean = msSinceStart >= RAW_START_CONFIRM_MS

    /** 마지막 RAW 샘플 뒤 무응답 한도 초과 */
    fun rawSilenceFallbackExceeded(msSinceLastSample: Long): Boolean = msSinceLastSample >= RAW_SILENCE_FALLBACK_MS

    /** RAW 10초 테스트 종료 판정 */
    fun rawTestFinished(elapsedMs: Long): Boolean = elapsedMs >= RAW_TEST_DURATION_MS

    // ---- 로그 문구 ----

    /** 30초마다·10초 테스트에서 남기는 RAW 스트림 요약 한 줄 */
    fun rawDiagLine(sampleCount: Int, sigma3AxisMs2: Double, uniqueCount: Int, meanAbsMs2: Double = 0.0): String {
        if (sampleCount == 0) {
            return "RAW 스트림: 샘플 0개 (A1 04 04 뒤 수신 없음 — 링이 RAW 스트림을 보내지 않았습니다)"
        }
        val base = String.format(
            Locale.US,
            "RAW 스트림: 샘플 %d개 · σ3축 %.3f · 고유 %d개",
            sampleCount, sigma3AxisMs2, uniqueCount
        )
        return if (meanAbsMs2 > 0.0) String.format(Locale.US, "%s · 평균 %.2f m/s²", base, meanAbsMs2) else base
    }

    /** RAW 10초 테스트 결과 줄 목록 — 요약 · A1 0x03 첫 hex · subtype별 첫 hex */
    fun rawTestSummaryLines(features: EpochFeatures, trace: AccelResponseTrace): List<String> {
        val lines = ArrayList<String>()
        lines.add(rawDiagLine(features.sampleCount, features.activityStdMs2, features.uniqueSampleCount, features.magnitudeMeanMs2))
        if (features.sampleCount > 0) {
            lines.add("A1 0x03 첫 hex: ${trace.firstHexSummary()}")
            lines.add("A1 패킷: ${trace.summary()}")
            if (features.sampleCount >= 2 && features.uniqueSampleCount == 1) {
                lines.add("⚠ 모든 샘플이 같은 값 — RAW 스트림에서도 센서 값이 변하지 않았습니다")
            }
        } else {
            lines.add("A1 패킷: ${trace.summary()}")
        }
        return lines
    }
}
