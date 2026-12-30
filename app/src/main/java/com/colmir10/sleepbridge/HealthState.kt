package com.colmir10.sleepbridge

/** 화면·알림에 보여 줄 R10 배터리 상태 */
data class RingBatteryState(val level: Int, val charging: Boolean, val atMs: Long)

/** 화면에 보여 줄 최근 측정값 (심박 bpm / SpO2 %) */
data class MetricValue(val value: Int, val atMs: Long)

/** 화면에 보여 줄 오늘 걸음 요약 */
data class StepsTodayState(
    val steps: Int,
    val calories: Int,
    val distanceM: Int,
    val slots: Int,
    val atMs: Long,
    /** 표시용 kcal (칼로리 원값은 소칼로리 단위 — v4에서 /1000 로 고침) */
    val caloriesKcal: Double = calories / 1000.0
)

/** Health Connect에 기록한 누적 횟수 (SharedPreferences에 저장) */
data class HcCounts(
    val heartRate: Long,
    val spo2: Long,
    val steps: Long,
    val sleep: Long = 0,
    val hrv: Long = 0,
    val temperature: Long = 0,
    val spo2History: Long = 0
)

/** v4: 링 저장 이력 동기화 항목 토글 (기본값 모두 ON) */
data class HistoryToggles(
    val sleep: Boolean = true,
    val hrv: Boolean = true,
    val temperature: Boolean = true,
    val spo2: Boolean = true,
    val heartRate: Boolean = true
) {
    val anyEnabled: Boolean get() = sleep || hrv || temperature || spo2 || heartRate

    companion object {
        fun from(prefs: BridgePrefs): HistoryToggles = HistoryToggles(
            sleep = prefs.historySleep,
            hrv = prefs.historyHrv,
            temperature = prefs.historyTemperature,
            spo2 = prefs.historySpo2,
            heartRate = prefs.historyHeartRate
        )
    }
}

/** v3 헬스 데이터 토글 (기본값은 모두 ON — 사용자가 UI에서 끌 수 있다) */
data class HealthToggles(
    val battery: Boolean = true,
    val heartRate: Boolean = true,
    val spo2: Boolean = true,
    val steps: Boolean = true
) {
    val anyEnabled: Boolean get() = battery || heartRate || spo2 || steps

    companion object {
        val ALL_OFF = HealthToggles(battery = false, heartRate = false, spo2 = false, steps = false)

        fun from(prefs: BridgePrefs): HealthToggles = HealthToggles(
            battery = prefs.healthBattery,
            heartRate = prefs.healthHeartRate,
            spo2 = prefs.healthSpo2,
            steps = prefs.healthSteps
        )
    }
}

/**
 * 추적 중 R10에 여분의 헬스 명령을 보내는 간격.
 * 가속도(0xA1 0x03) 폴링을 잠깐 멈추고 한 번에 하나씩만 실행한다.
 */
object HealthSchedule {
    /** 연결 직후 배터리 첫 조회 (폴링 한두 번 뒤) */
    const val BATTERY_FIRST_DELAY_MS: Long = 2_000L

    /** 배터리 재조회 간격 */
    const val BATTERY_INTERVAL_MS: Long = 10 * 60_000L

    /** 연결 후 첫 걸음 조회까지 */
    const val STEPS_FIRST_DELAY_MS: Long = 6_000L

    /** 걸음 재조회 간격 */
    const val STEPS_INTERVAL_MS: Long = 15 * 60_000L

    /** 연결 후 첫 심박 측정까지 (가속도 폴링이 30초쯤 자리 잡은 뒤) */
    const val HR_FIRST_DELAY_MS: Long = 30_000L

    /** 심박 측정 간격 */
    const val HR_INTERVAL_MS: Long = 5 * 60_000L

    /** 연결 후 첫 SpO2 측정까지 (첫 심박 측정이 끝난 뒤) */
    const val SPO2_FIRST_DELAY_MS: Long = 95_000L

    /** SpO2 측정 간격 */
    const val SPO2_INTERVAL_MS: Long = 10 * 60_000L
}
