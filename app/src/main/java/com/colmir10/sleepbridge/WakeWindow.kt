package com.colmir10.sleepbridge

import java.util.Calendar

/** 기상 창 판단 로직 (순수 Kotlin — JVM 단위 테스트 대상). */
object WakeWindow {

    const val DEFAULT_WINDOW_MINUTES: Int = 45

    /** UI에서 고를 수 있는 기상 창 길이(분) */
    val WINDOW_OPTIONS: List<Int> = listOf(30, 45, 60)

    /** 기상 창 시작 시각 = 알람 시각 - 창 길이(분) */
    fun windowStartMs(alarmTimestampMs: Long, windowMinutes: Int): Long =
        alarmTimestampMs - windowMinutes.coerceAtLeast(1) * 60_000L

    /**
     * 지금 R10 연결·폴링을 해야 하는가.
     *  - 옵션 OFF → 항상 true (즉시 폴링)
     *  - 알람 시각을 아직 못 받음(<= 0) → true (즉시 폴링)
     *  - 그 외 → now >= alarmTimestamp - windowMinutes (기상 창 안이면 true)
     */
    fun shouldPollNow(
        nowMs: Long,
        alarmTimestampMs: Long,
        windowMinutes: Int,
        onlyInWindow: Boolean
    ): Boolean {
        if (!onlyInWindow) return true
        if (alarmTimestampMs <= 0L) return true
        return nowMs >= windowStartMs(alarmTimestampMs, windowMinutes)
    }

    /**
     * 알람 시각 TIMESTAMP가 없거나 0이면 HOUR/MINUTE로 다음 알람 시각을 계산한다.
     * HOUR/MINUTE도 없으면 0(알 수 없음)을 돌려준다.
     */
    fun resolveAlarmTimestamp(timestampMs: Long, hour: Int, minute: Int, nowMs: Long): Long {
        if (timestampMs > 0L) return timestampMs
        if (hour !in 0..23 || minute !in 0..59) return 0L
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= nowMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }
}
