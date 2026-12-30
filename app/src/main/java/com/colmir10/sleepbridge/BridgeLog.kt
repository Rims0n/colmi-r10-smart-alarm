package com.colmir10.sleepbridge

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 서비스·액티비티·리시버가 같은 프로세스에서 함께 쓰는 상태와 로그. */
object BridgeLog {
    private const val MAX_LINES = 300

    private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    private val _status = MutableStateFlow("대기 중")
    val status: StateFlow<String> = _status

    private val _tracking = MutableStateFlow(false)
    val tracking: StateFlow<Boolean> = _tracking

    private val _polling = MutableStateFlow(false)
    val polling: StateFlow<Boolean> = _polling

    // ---- v3: 헬스 데이터 상태 (화면·알림 표시용) ----

    private val _ringBattery = MutableStateFlow<RingBatteryState?>(null)
    val ringBattery: StateFlow<RingBatteryState?> = _ringBattery

    private val _latestHr = MutableStateFlow<MetricValue?>(null)
    val latestHr: StateFlow<MetricValue?> = _latestHr

    private val _latestSpo2 = MutableStateFlow<MetricValue?>(null)
    val latestSpo2: StateFlow<MetricValue?> = _latestSpo2

    private val _stepsToday = MutableStateFlow<StepsTodayState?>(null)
    val stepsToday: StateFlow<StepsTodayState?> = _stepsToday

    private val _hcCounts = MutableStateFlow<HcCounts?>(null)
    val hcCounts: StateFlow<HcCounts?> = _hcCounts

    // ---- v6: 마지막 기상 검증 결과 (화면 표시용) ----

    private val _lastVerification = MutableStateFlow<VerificationRecord?>(null)
    val lastVerification: StateFlow<VerificationRecord?> = _lastVerification

    fun setLastVerification(record: VerificationRecord?) {
        _lastVerification.value = record
    }

    fun setRingBattery(state: RingBatteryState?) {
        _ringBattery.value = state
    }

    fun setLatestHr(value: MetricValue?) {
        _latestHr.value = value
    }

    fun setLatestSpo2(value: MetricValue?) {
        _latestSpo2.value = value
    }

    fun setStepsToday(state: StepsTodayState?) {
        _stepsToday.value = state
    }

    fun setHcCounts(counts: HcCounts?) {
        _hcCounts.value = counts
    }

    fun log(message: String) {
        val line = "${LocalTime.now().format(timeFormat)}  $message"
        _lines.update { old -> (old + line).takeLast(MAX_LINES) }
    }

    /** v7: 로그 화면의 '로그 지우기' 버튼 */
    fun clear() {
        _lines.value = emptyList()
    }

    fun setStatus(text: String) {
        _status.value = text
    }

    fun setTracking(value: Boolean) {
        _tracking.value = value
    }

    fun setPolling(value: Boolean) {
        _polling.value = value
    }
}
