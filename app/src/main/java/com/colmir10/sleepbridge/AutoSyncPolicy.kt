package com.colmir10.sleepbridge

/**
 * v5: 세션 종료 직후 자동 이력 동기화를 실행할지 판단하는 순수 정책.
 *
 *  - 설정 `자동 이력 동기화`(기본 ON)가 OFF면 실행하지 않는다.
 *  - 추적 시간이 15분 미만이면 실행하지 않는다 (10초 센서 테스트 등 짧은 추적에서 링에 부담을 주지 않기 위해).
 *  - 마지막 자동 동기화에서 5분이 지나지 않았으면 실행하지 않는다 (연속 종료 요청의 중복 실행 방지).
 *
 * Android API를 쓰지 않으므로 JVM 단위 테스트 대상이다.
 */
object AutoSyncPolicy {

    /** 자동 동기화를 실행할 최소 추적 시간(분) */
    const val MIN_TRACKING_MINUTES: Long = 15L
    const val MIN_TRACKING_DURATION_MS: Long = MIN_TRACKING_MINUTES * 60_000L

    /** 자동 동기화 사이 최소 간격(밀리초) — 5분 */
    const val COOLDOWN_MS: Long = 5 * 60_000L

    /** 자동 동기화 전체(연결 넘겨받기 → 이력 → 걸음 → 해제)의 최대 시간 */
    const val TOTAL_TIMEOUT_MS: Long = 90_000L

    /** 추적 중 폴러가 BLE 연결을 넘겨줄 때까지 기다리는 최대 시간 */
    const val HANDOFF_WAIT_MS: Long = 6_000L

    /** 연결을 넘겨받지 못했을 때, 기존 연결이 정리될 시간을 준 뒤 새로 연결 시도까지의 간격 */
    const val RECONNECT_GAP_MS: Long = 1_500L

    /** 연결을 넘겨받지 못했을 때 새로 연결을 시도하는 최대 시간 (유휴 링은 20~40초 걸릴 수 있음) */
    const val RECONNECT_TIMEOUT_MS: Long = 30_000L

    /** 가속도 폴링을 멈춘 뒤 이력 동기화를 시작하기 전까지 쉬는 시간 (링이 응답을 정리할 틈) */
    const val SETTLE_DELAY_MS: Long = 2_500L

    data class Decision(
        val shouldRun: Boolean,
        /** 화면 로그에 `[자동 동기화] ` 접두어를 붙여 그대로 남길 사유·요약 문구 */
        val reason: String,
        val trackingDurationMs: Long
    ) {
        val trackingMinutes: Long get() = trackingDurationMs / 60_000L
    }

    /**
     * [trackingStartMs] 에 시작해 [stopAtMs] 에 끝난 추적에 대해 자동 이력 동기화를 실행할지 판단한다.
     * 시각은 모두 같은 기준의 벽시계(Unix ms) 값이다.
     */
    fun decide(
        enabled: Boolean,
        trackingStartMs: Long,
        stopAtMs: Long,
        lastAutoSyncMs: Long
    ): Decision {
        val duration =
            if (trackingStartMs > 0L && stopAtMs > trackingStartMs) stopAtMs - trackingStartMs else 0L
        val minutes = duration / 60_000L
        return when {
            !enabled -> Decision(
                shouldRun = false,
                reason = "설정 OFF — 자동 이력 동기화 건너뜀",
                trackingDurationMs = duration
            )
            duration < MIN_TRACKING_DURATION_MS -> Decision(
                shouldRun = false,
                reason = "짧은 추적(${minutes}분)이라 자동 동기화 건너뜀 (15분 이상 시 실행)",
                trackingDurationMs = duration
            )
            lastAutoSyncMs > 0L && stopAtMs - lastAutoSyncMs < COOLDOWN_MS -> Decision(
                shouldRun = false,
                reason = "최근 자동 동기화 후 5분이 지나지 않아 건너뜀",
                trackingDurationMs = duration
            )
            else -> Decision(
                shouldRun = true,
                reason = "추적 종료(${minutes}분) 감지 → 수면 · HRV · 체온 · SpO2 · 걸음 이력 동기화 시작",
                trackingDurationMs = duration
            )
        }
    }
}
