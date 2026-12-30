package com.colmir10.sleepbridge

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/**
 * v6: 스마트 알람 반복 방식.
 *
 *  - DAILY    매일
 *  - WEEKDAYS 평일(월~금)
 *  - WEEKENDS 주말(토·일)
 *  - CUSTOM   요일 개별 선택([SmartAlarmSchedule.daysMask], bit0=월 … bit6=일)
 */
enum class RepeatMode(val label: String) {
    DAILY("매일"),
    WEEKDAYS("평일"),
    WEEKENDS("주말"),
    CUSTOM("요일 선택");

    companion object {
        fun fromName(name: String?): RepeatMode = entries.firstOrNull { it.name == name } ?: DAILY
    }
}

/**
 * v6: 스마트 알람 예약 정보 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 * [hour]:[minute] 이 목표 기상 시각이고, 창 길이([windowMinutes]) 만큼 앞선
 * `[target - windowMinutes, target]` 구간이 기상 창(얕은 잠 감지 구간)이다.
 */
data class SmartAlarmSchedule(
    val hour: Int,
    val minute: Int,
    val windowMinutes: Int = DEFAULT_WINDOW_MINUTES,
    val sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL,
    val repeatMode: RepeatMode = RepeatMode.DAILY,
    /** 요일 개별(CUSTOM) 비트 마스크 — bit0=월요일 … bit6=일요일 */
    val daysMask: Int = ALL_DAYS_MASK
) {
    val windowMs: Long get() = windowMinutes.coerceAtLeast(1) * 60_000L

    /** 이 요일(월=1 … 일=7)에 알람이 울리는가 */
    fun isActiveOn(dayOfWeek: DayOfWeek): Boolean = when (repeatMode) {
        RepeatMode.DAILY -> true
        RepeatMode.WEEKDAYS -> dayOfWeek != DayOfWeek.SATURDAY && dayOfWeek != DayOfWeek.SUNDAY
        RepeatMode.WEEKENDS -> dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY
        RepeatMode.CUSTOM -> {
            val mask = daysMask and ALL_DAYS_MASK
            if (mask == 0) true else ((mask shr (dayOfWeek.value - 1)) and 1) == 1
        }
    }

    companion object {
        const val ALL_DAYS_MASK: Int = 0b1111111
        const val WEEKDAY_MASK: Int = 0b0011111 // 월~금
        const val WEEKEND_MASK: Int = 0b1100000 // 토·일

        const val DEFAULT_HOUR: Int = 7
        const val DEFAULT_MINUTE: Int = 0
        const val DEFAULT_WINDOW_MINUTES: Int = 30
        const val DEFAULT_SNOOZE_MINUTES: Int = 5

        /** 밤새 연결(BLE 상시 연결) 모드에서 기준선 수집을 시작하는 시각 = 기상 창 시작보다 이만큼 앞 */
        const val DEFAULT_OVERNIGHT_LEAD_MINUTES: Int = 8 * 60

        /** UI에서 고를 수 있는 기상 창 길이(분) */
        val WINDOW_OPTIONS: List<Int> = listOf(15, 25, 30, 45)

        /** UI에서 고를 수 있는 스누즈 길이(분) */
        val SNOOZE_OPTIONS: List<Int> = listOf(5, 10)

        /** 요일 버튼 라벨 (월요일부터) */
        val DAY_LABELS: List<String> = listOf("월", "화", "수", "목", "금", "토", "일")

        fun dayBit(dayOfWeek: DayOfWeek): Int = 1 shl (dayOfWeek.value - 1)
    }
}

/**
 * v6: 스마트 알람 예약 시각 계산 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 *  - 다음 목표 시각: 지금보다 **엄격히 뒤**(> now)에 오는 활성 요일의 hour:minute
 *    (자정을 넘겨도 Calendar 대신 java.time 으로 날짜를 정확히 계산)
 *  - 기상 창 시작 = 목표 시각 - 창 길이
 *  - 밤새 연결 시작 = 기상 창 시작 - 8시간 (이미 지났으면 지금부터)
 *  - [now] 가 이미 기상 창 안(창 시작 <= now < 목표)이면 감시 시작 시각은 now
 */
object SmartAlarmScheduleMath {

    /** 예약 결과 한 벌 */
    data class Planned(
        val targetMs: Long,
        val windowStartMs: Long,
        /** 스마트 알람 서비스를 깨워 감시를 시작할 시각 (이미 지났으면 now) */
        val monitoringStartMs: Long,
        /** true = 기상 창에서만 R10 연결 / false = 밤새 연결 */
        val onlyInWindow: Boolean
    )

    /** [nowMs] 보다 엄격히 뒤인 다음 목표 시각(Unix ms) */
    fun nextTargetMs(
        schedule: SmartAlarmSchedule,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val hour = schedule.hour.coerceIn(0, 23)
        val minute = schedule.minute.coerceIn(0, 59)
        for (offset in 0..14) {
            val date = now.toLocalDate().plusDays(offset.toLong())
            if (!schedule.isActiveOn(date.dayOfWeek)) continue
            val candidateMs = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
            if (candidateMs > nowMs) return candidateMs
        }
        // 활성 요일이 하나도 없는 비정상 설정 — 안전하게 하루 뒤 같은 시각
        val tomorrow = now.toLocalDate().plusDays(1).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        return tomorrow
    }

    /** 기상 창 시작 = 목표 시각 - 창 길이(분) */
    fun windowStartMs(targetMs: Long, windowMinutes: Int): Long =
        targetMs - windowMinutes.coerceAtLeast(1) * 60_000L

    /** 지금이 기상 창 [창 시작, 목표] 안인가 (목표 시각 정각 포함) */
    fun isInWindow(nowMs: Long, targetMs: Long, windowMinutes: Int): Boolean =
        nowMs >= windowStartMs(targetMs, windowMinutes) && nowMs <= targetMs

    /** 창 [창 시작, 목표] 안에서의 진행률 0.0..1.0 (창 전 0.0, 목표 이후 1.0) */
    fun progress(targetMs: Long, windowMinutes: Int, nowMs: Long): Double {
        val start = windowStartMs(targetMs, windowMinutes)
        val total = (targetMs - start).toDouble()
        if (total <= 0.0) return 1.0
        return ((nowMs - start).toDouble() / total).coerceIn(0.0, 1.0)
    }

    /** 밤새 연결 모드의 감시 시작 시각 = 기상 창 시작 - leadMinutes */
    fun overnightStartMs(
        schedule: SmartAlarmSchedule,
        targetMs: Long,
        leadMinutes: Int = SmartAlarmSchedule.DEFAULT_OVERNIGHT_LEAD_MINUTES
    ): Long = windowStartMs(targetMs, schedule.windowMinutes) - leadMinutes.coerceAtLeast(0) * 60_000L

    /** [nowMs] 기준 다음 알람 예약 한 벌 */
    fun plan(
        schedule: SmartAlarmSchedule,
        nowMs: Long,
        onlyInWindow: Boolean,
        zone: ZoneId = ZoneId.systemDefault()
    ): Planned {
        val target = nextTargetMs(schedule, nowMs, zone)
        val windowStart = windowStartMs(target, schedule.windowMinutes)
        val rawStart = if (onlyInWindow) windowStart else overnightStartMs(schedule, target)
        return Planned(
            targetMs = target,
            windowStartMs = windowStart,
            monitoringStartMs = maxOf(nowMs, rawStart),
            onlyInWindow = onlyInWindow
        )
    }
}
