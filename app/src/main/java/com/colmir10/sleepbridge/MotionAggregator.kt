package com.colmir10.sleepbridge

/**
 * 가속도 10초 구간 최댓값 집계기 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 *  - 가속도 크기 sqrt(x²+y²+z²) [m/s²] 를 10초 구간마다 최댓값으로 집계
 *  - 배치(기본 120초 = 12구간)가 차면 float 배열로 한 번에 방출
 *  - 폴링하지 않는 구간은 0.0f 로 채운다
 *
 * (v7: Sleep as Android 브리지를 걷어낸 뒤로는 서비스에서 쓰지 않지만, 가속도 집계 규칙과 단위 테스트는 그대로 둔다)
 */
class MotionAggregator(
    initialBatchSeconds: Long = DEFAULT_BATCH_SECONDS,
    private val onBatch: (FloatArray) -> Unit
) {
    companion object {
        const val INTERVAL_MS: Long = 10_000L
        const val DEFAULT_BATCH_SECONDS: Long = 120L
        const val MIN_BATCH_SECONDS: Long = 10L
        const val MAX_BATCH_SECONDS: Long = 600L
    }

    private var batchSeconds: Long = clampBatchSeconds(initialBatchSeconds)
    private val batch = ArrayList<Float>()
    private var currentMax: Float = 0f

    /** 현재 10초 구간에 쌓인 최댓값 (m/s²) */
    val currentIntervalMaxMs2: Float get() = currentMax

    /** 아직 전송되지 않은 구간 수 */
    val pendingCount: Int get() = batch.size

    /** 한 배치를 이루는 10초 구간 수 (기본 120초 → 12) */
    fun targetIntervals(): Int = maxOf(1, (batchSeconds / 10L).toInt())

    fun getBatchSeconds(): Long = batchSeconds

    /** 폴링으로 받은 가속도 크기(m/s²). 10초 구간 최댓값으로만 쓴다. */
    fun addSample(magnitudeMs2: Float) {
        if (magnitudeMs2.isFinite() && magnitudeMs2 > currentMax) {
            currentMax = magnitudeMs2
        }
    }

    /**
     * 10초 구간이 끝날 때 호출. 구간 최댓값(폴링하지 않은 구간이면 0.0f)을 배치에 넣고,
     * 배치가 가득 차면 onBatch로 방출한다.
     *
     * @param polled 이번 구간에 BLE 폴링(기상 창 안 + 일시정지 아님)이 돌았는지
     * @return 이번 구간에 기록한 값
     */
    fun endInterval(polled: Boolean): Float {
        val value = if (polled) currentMax else 0f
        batch.add(value)
        currentMax = 0f
        if (batch.size >= targetIntervals()) flush()
        return value
    }

    /** 배치 길이(초). 10초 단위로 내림, 10~600초로 제한. */
    fun setBatchSeconds(seconds: Long) {
        batchSeconds = clampBatchSeconds(seconds)
        if (batch.isNotEmpty() && batch.size >= targetIntervals()) flush()
    }

    /** 모아 둔 배치를 즉시 방출한다(비어 있으면 아무 것도 하지 않음). 현재 구간 최댓값은 유지. */
    fun flush() {
        if (batch.isEmpty()) return
        val out = FloatArray(batch.size) { batch[it] }
        batch.clear()
        onBatch(out)
    }

    /** 배치와 현재 구간 최댓값을 모두 비운다 (추적 시작 시). */
    fun reset() {
        batch.clear()
        currentMax = 0f
    }

    private fun clampBatchSeconds(seconds: Long): Long {
        val inRange = seconds.coerceIn(MIN_BATCH_SECONDS, MAX_BATCH_SECONDS)
        return (inRange / 10L) * 10L
    }
}
