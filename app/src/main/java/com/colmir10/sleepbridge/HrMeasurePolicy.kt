package com.colmir10.sleepbridge

/**
 * v8.2 → v8.5: 스마트 알람 모드 실시간 심박(0x69 type 1) 측정 정책 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 * v8.2 는 12초가 짧다는 이유로 한 번의 시도를 20초로 늘리고 0.8초 뒤 1회 재시도(최대 2회)했다.
 * v8.5 실기 로그(2026-12-28 06:07~06:22)에서 링은 20초 내내 `69 01 00 00`(값 0)만 2 Hz로 보내고
 * 값은 한 번도 없었다. 원인은 ① `0x1E` 조회 응답이 **`0x9E`** 로 오는데 파서가 `0x1E`만 받아 버린 것,
 * ② 조회 간격이 4초로 성긴 것, ③ R02 계열 실측 문서에서 시작 후 **~25.5초 웜업** 뒤에야 값이
 * 나오기 시작한다는 점(세션은 ~35초)이다. 20초 × 2회는 재시도 때마다 웜업이 리셋되어 25초 벽을
 * 넘지 못하므로, 한 번의 시도를 **35초**로 늘리고 재시도 없이(1회) 다음 측정 주기(2분)에 다시 잰다.
 */
object HrMeasurePolicy {
    /** v8.5: 스마트 알람 모드 심박 한 번 시도 최대 시간 — 20초 → 35초 (웜업 ~25초 + 값 수신 여유) */
    const val SMART_MAX_DURATION_MS: Long = 35_000L

    /** v8.5: 한 번에 35초로 충분(재시도하면 웜업이 리셋됨) — 값이 없으면 다음 주기(2분 뒤)에 다시 시도 */
    const val SMART_MAX_ATTEMPTS: Int = 1

    /** 정지 패킷(0x6A) 뒤 재시도까지 대기 (다른 호출자가 maxAttempts>1을 줄 때 사용) */
    const val RETRY_GAP_MS: Long = 800L

    /** [attempt]회차(1부터)를 마쳤을 때 다시 시도할지 — 값이 없고, 남은 시도가 있고, 연결돼 있을 때만 */
    fun shouldRetry(attempt: Int, maxAttempts: Int, valueCount: Int, connected: Boolean): Boolean =
        valueCount == 0 && attempt < maxAttempts && connected
}

/**
 * v8.5: `0x69` 실시간 심박 세션 중 `0x1E 0x03` 조회(링이 계산한 BPM)를 언제 보낼지 정하는 순수 정책.
 *
 * - QRing/Oudmon SDK는 시작 패킷 뒤 **~1초마다 `1E 03`** 을 보내며 이 조회가 keepalive 역할도 한다
 *   (lukr-99/ring-set `LIVE_KEEPALIVE_MS = 1_000`, openring `realtimeHrPacket()`).
 * - v8.2 코드는 4초마다 한 번, 그리고 값이 하나라도 들어오면(`values.isEmpty()`가 false) 조회를
 *   멈춰 버려 0x9E 응답에 BPM이 있어도 1개만 받고 끝났다.
 * - 여기서는 (a) 켜져 있고, (b) 아직 필요한 개수보다 적게 모았고, (c) 첫 조회 지연 뒤이며,
 *   (d) 마지막 조회에서 간격이 지났을 때만 보낸다.
 */
object HrQueryPolicy {
    /** 세션 시작 뒤 첫 `0x1E 0x03` 조회까지 (링이 측정을 시작할 아주 짧은 여유) */
    const val FIRST_DELAY_MS: Long = 1_500L

    /** `0x1E 0x03` 조회 간격 — QRing SDK의 ~1초 keepalive와 동일 */
    const val INTERVAL_MS: Long = 1_000L

    fun shouldQuery(
        hrQueryEnabled: Boolean,
        valuesCollected: Int,
        neededSamples: Int,
        elapsedSinceStartMs: Long,
        sinceLastQueryMs: Long
    ): Boolean {
        if (!hrQueryEnabled) return false
        if (valuesCollected >= neededSamples) return false
        if (elapsedSinceStartMs < FIRST_DELAY_MS) return false
        return sinceLastQueryMs >= INTERVAL_MS
    }
}
