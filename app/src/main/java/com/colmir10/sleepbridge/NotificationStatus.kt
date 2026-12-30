package com.colmir10.sleepbridge

/**
 * v5.1: 포그라운드 서비스 알림에 표시하는 최소 상태 문구.
 *
 * 알림에는 "일시정지 / 대기 중 / 준비 중 / 동작 중" 중 하나와 R10 배터리 %(알고 있으면)만 쓴다.
 * Hz·샘플 수·가속도 크기·배치 초·심박·SpO2 같은 자세한 값은 [BridgeLog.setStatus] (앱 화면 상태 줄)에만 남긴다.
 * Android API를 쓰지 않으므로 JVM 단위 테스트 대상이다.
 */
object NotificationStatus {

    const val PAUSED = "일시정지"
    const val WAITING = "대기 중"
    const val PREPARING = "준비 중"
    const val ACTIVE = "동작 중"

    /** v5 자동 이력 동기화 중 알림 문구 (앱 로그 상태 줄은 말줄임표가 붙은 기존 문구 그대로) */
    const val AUTO_SYNC_PREPARING = "자동 동기화 준비 중"
    const val AUTO_SYNC_RUNNING = "자동 이력 동기화 중"

    /**
     * 알림 본문 문구.
     *
     * 우선순위: paused → !pollNow → !pollingActive → 동작 중.
     * [batteryLevel] 이 null 이 아니면 `" · 배터리 N%"`(+ 충전 중이면 `"(충전)"`)를 뒤에 붙인다.
     */
    fun format(
        paused: Boolean,
        pollNow: Boolean,
        pollingActive: Boolean,
        batteryLevel: Int?,
        charging: Boolean = false
    ): String {
        val label = when {
            paused -> PAUSED
            !pollNow -> WAITING
            !pollingActive -> PREPARING
            else -> ACTIVE
        }
        return withBattery(label, batteryLevel, charging)
    }

    /** 상태 문구 뒤에 배터리 표시를 붙인다. 배터리를 모르면(null) 상태 문구만 돌려준다. */
    fun withBattery(label: String, batteryLevel: Int?, charging: Boolean): String {
        if (batteryLevel == null) return label
        return "$label · 배터리 ${batteryLevel}%${if (charging) "(충전)" else ""}"
    }

    /**
     * v5.1: 같은 문구일 때는 `NotificationManager.notify()` 를 다시 부르지 않기 위한 판단.
     * [previous] 가 null 이면(첫 게시·초기화 후) 항상 게시한다.
     */
    fun shouldPost(previous: String?, next: String): Boolean = previous != next
}
