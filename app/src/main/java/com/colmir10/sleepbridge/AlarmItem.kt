package com.colmir10.sleepbridge

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * v8: 다중 알람 항목 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 * v6/v7 의 단일 알람 설정을 대신해, 요일·시간·창·민감도·스누즈·소리를 각자 가진 알람을 여러 개
 * 등록할 수 있다. [repeatDaysMask] 는 월~일 비트마스크(bit0=월 … bit6=일)이고 **0 이면 1회성** 알람으로
 * 한 번 울려서 기상 완료하면 자동으로 OFF 된다.
 */
data class AlarmItem(
    val id: String,
    val label: String = "",
    val enabled: Boolean = true,
    val hour: Int,
    val minute: Int,
    /** 월~일 비트마스크 (bit0=월 … bit6=일). 0 이면 1회성 */
    val repeatDaysMask: Int = ALL_DAYS_MASK,
    val windowMinutes: Int = DEFAULT_WINDOW_MINUTES,
    val sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL,
    val snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
    /** 비어 있으면(목록에 없으면) 기본 알람음 */
    val soundUri: String? = null,
    val soundTitle: String? = null,
    /**
     * v8.4: 이 알람만의 출력 방식 — `소리` / `진동` / `둘 다`.
     * null 이면 아직 알람별 값이 없는 이전 버전(v8.3 이하) 알람이라 전역 기본값(`prefs.alarmOutputMode`)을 따른다.
     */
    val outputMode: AlarmOutputMode? = null
) {
    val isOneShot: Boolean get() = (repeatDaysMask and ALL_DAYS_MASK) == 0
    val isRepeating: Boolean get() = !isOneShot

    val windowMs: Long get() = windowMinutes.coerceAtLeast(1) * 60_000L

    /** 이 요일(월=1 … 일=7)에 알람이 울리는가 — 1회성은 요일 반복이 없다 */
    fun isActiveOn(dayOfWeek: DayOfWeek): Boolean {
        if (isOneShot) return false
        return ((repeatDaysMask shr (dayOfWeek.value - 1)) and 1) == 1
    }

    /** `매일` / `평일` / `주말` / `월·수·금` / `1회성` */
    fun repeatSummary(): String = describeDaysMask(repeatDaysMask)

    /** 카드 두 번째 줄: `창 25분 · 보통 · 스누즈 5분` */
    fun cardDetail(): String = "창 ${windowMinutes}분 · ${sensitivity.label} · 스누즈 ${snoozeMinutes}분"

    /** 화면 표시용 알람 소리 이름 */
    fun soundDisplayName(): String = soundTitle?.takeIf { it.isNotBlank() } ?: DEFAULT_SOUND_TITLE

    /** v8.4: 이 알람에 적용할 출력 방식 — 알람별 값이 없으면(이전 알람) [globalDefault] */
    fun effectiveOutputMode(globalDefault: AlarmOutputMode): AlarmOutputMode =
        AlarmOutputMode.effectiveFor(this, globalDefault)

    /** v8.4: 알람 카드에 붙는 짧은 출력 배지 — `출력 소리` / `출력 진동` / `출력 둘 다` */
    fun outputBadge(globalDefault: AlarmOutputMode): String =
        "출력 " + effectiveOutputMode(globalDefault).label

    /** 범위를 벗어난 값을 기본값으로 정리한다 (저장·불러오기·계산 전 공통) */
    fun sanitized(): AlarmItem {
        val uri = soundUri?.takeIf { it.isNotBlank() }
        return copy(
            label = label.trim(),
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59),
            repeatDaysMask = repeatDaysMask and ALL_DAYS_MASK,
            windowMinutes = sanitizeWindowMinutes(windowMinutes),
            snoozeMinutes = if (snoozeMinutes in SNOOZE_OPTIONS) snoozeMinutes else DEFAULT_SNOOZE_MINUTES,
            soundUri = uri,
            soundTitle = if (uri == null) null else soundTitle?.takeIf { it.isNotBlank() }
        )
    }

    companion object {
        const val ALL_DAYS_MASK: Int = 0b1111111
        const val WEEKDAY_MASK: Int = 0b0011111 // 월~금
        const val WEEKEND_MASK: Int = 0b1100000 // 토·일

        const val DEFAULT_HOUR: Int = 7
        const val DEFAULT_MINUTE: Int = 0
        const val DEFAULT_WINDOW_MINUTES: Int = 25
        const val DEFAULT_SNOOZE_MINUTES: Int = 5
        const val DEFAULT_SOUND_TITLE: String = "기본 알람음"

        /** v8.8: 기상 창 길이 허용 범위(분) — 5~60분 */
        const val WINDOW_MIN_MINUTES: Int = 5
        const val WINDOW_MAX_MINUTES: Int = 60

        /**
         * v8.8: UI에서 고를 수 있는 기상 창 길이(분) — 5~60분을 5분 간격으로 고른다.
         * (v8.7 까지는 15/25/30/45 네 가지뿐이었다. 예전 저장값은 모두 범위 안이라 그대로 유효하다.)
         */
        val WINDOW_OPTIONS: List<Int> = (WINDOW_MIN_MINUTES..WINDOW_MAX_MINUTES step 5).toList()

        /** v8.8: 저장·계산 전 창 길이 보정 — 5~60분 밖이면 기본값 25분 */
        fun sanitizeWindowMinutes(minutes: Int): Int =
            if (minutes in WINDOW_MIN_MINUTES..WINDOW_MAX_MINUTES) minutes else DEFAULT_WINDOW_MINUTES

        /**
         * v8.8: 편집 다이얼로그 드롭다운에 보여 줄 창 길이 목록 — 기본 목록(5~60분 5분 간격)에
         * 현재 값이 없으면(예전·직접 저장한 5분 간격이 아닌 값) 그 값을 끼워 넣어 선택 상태가 보존되게 한다.
         */
        fun windowChoicesFor(current: Int): List<Int> {
            val v = sanitizeWindowMinutes(current)
            return (WINDOW_OPTIONS + v).distinct().sorted()
        }

        /**
         * v8.8: 편집 다이얼로그의 기상 창 안내 문구 — 목표 시각과 창 시작 시각(자정 넘김 포함),
         * 그 안의 30초 평가 구간 수를 보여 준다. 예: `창 25분 — 06:00~06:25 사이에 깊지 않은 잠이 보이면 먼저 깨웁니다 · 30초 평가 50구간`
         */
        fun windowNoteText(hour: Int, minute: Int, windowMinutes: Int): String {
            val w = sanitizeWindowMinutes(windowMinutes)
            val target = hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)
            val start = ((target - w) % 1440 + 1440) % 1440
            fun clock(t: Int): String = String.format(Locale.US, "%02d:%02d", t / 60, t % 60)
            return "창 ${w}분 — ${clock(start)}~${clock(target)} 사이에 깊지 않은 잠이 보이면 먼저 깨웁니다 · 30초 평가 ${w * 2}구간"
        }

        /** UI에서 고를 수 있는 스누즈 길이(분) */
        val SNOOZE_OPTIONS: List<Int> = listOf(5, 10)

        /** 요일 버튼 라벨 (월요일부터) */
        val DAY_LABELS: List<String> = listOf("월", "화", "수", "목", "금", "토", "일")

        fun dayBit(dayOfWeek: DayOfWeek): Int = 1 shl (dayOfWeek.value - 1)

        fun describeDaysMask(mask: Int): String {
            val m = mask and ALL_DAYS_MASK
            return when (m) {
                0 -> "1회성"
                ALL_DAYS_MASK -> "매일"
                WEEKDAY_MASK -> "평일"
                WEEKEND_MASK -> "주말"
                else -> DAY_LABELS.filterIndexed { index, _ -> ((m shr index) and 1) == 1 }.joinToString("·")
            }
        }

        /** 새 알람 고유 ID */
        fun newId(nowMs: Long = System.currentTimeMillis()): String = "alarm-" + nowMs.toString(36)
    }
}

/**
 * v8: 알람 목록 저장용 문자열 코덱 (순수 Kotlin — SharedPreferences 에 문자열 하나로 보관).
 *
 * 한 줄에 알람 하나, `|` 로 필드를 나눈다. 문자열 안의 `%`, `|`, 줄바꿈은 이스케이프한다.
 *
 * v8.4: 줄 형식이 `v1`(12필드) → `v2`(13필드, 마지막에 알람별 출력 방식 이름 또는 빈 값)으로 늘어났다.
 * 예전 `v1` 줄도 그대로 읽고, `outputMode` 가 없는 알람은 null(→ 전역 기본값 폴백)로 둔다.
 */
object AlarmItemCodec {

    private const val VERSION_V1 = "v1"
    private const val VERSION = "v2"
    private const val FIELD_COUNT_V1 = 12
    private const val FIELD_COUNT = 13

    fun encode(items: List<AlarmItem>): String = items.joinToString("\n") { encodeOne(it) }

    private fun encodeOne(a: AlarmItem): String = listOf(
        VERSION,
        escape(a.id),
        escape(a.label),
        if (a.enabled) "1" else "0",
        a.hour.toString(),
        a.minute.toString(),
        a.repeatDaysMask.toString(),
        a.windowMinutes.toString(),
        a.sensitivity.name,
        a.snoozeMinutes.toString(),
        escape(a.soundUri ?: ""),
        escape(a.soundTitle ?: ""),
        a.outputMode?.name ?: ""
    ).joinToString("|")

    /** 깨진 줄은 건너뛴다. 빈 문자열이면 빈 목록 */
    fun decode(text: String?): List<AlarmItem> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<AlarmItem>()
        for (line in text.split("\n")) {
            if (line.isBlank()) continue
            decodeOne(line)?.let { out.add(it) }
        }
        return out
    }

    private fun decodeOne(line: String): AlarmItem? {
        val p = line.split("|")
        val isV1 = p[0] == VERSION_V1
        val isV2 = p[0] == VERSION
        if (!isV1 && !isV2) return null
        if (p.size < if (isV1) FIELD_COUNT_V1 else FIELD_COUNT) return null
        return try {
            val id = unescape(p[1])
            if (id.isBlank()) return null
            val hour = p[4].toInt()
            val minute = p[5].toInt()
            if (hour !in 0..23 || minute !in 0..59) return null
            AlarmItem(
                id = id,
                label = unescape(p[2]),
                enabled = p[3] == "1",
                hour = hour,
                minute = minute,
                repeatDaysMask = p[6].toInt() and AlarmItem.ALL_DAYS_MASK,
                windowMinutes = p[7].toInt(),
                sensitivity = AlarmSensitivity.fromName(p[8]),
                snoozeMinutes = p[9].toInt(),
                soundUri = unescape(p[10]).takeIf { it.isNotEmpty() },
                soundTitle = unescape(p[11]).takeIf { it.isNotEmpty() },
                // v1 에는 출력 방식 필드가 없다 → null (전역 기본값 폴백)
                outputMode = if (isV2) AlarmOutputMode.parseOrNull(p[12]) else null
            ).sanitized()
        } catch (_: Exception) {
            null
        }
    }

    private fun escape(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            when (c) {
                '%' -> sb.append("%25")
                '|' -> sb.append("%7C")
                '\n' -> sb.append("%0A")
                '\r' -> sb.append("%0D")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun unescape(text: String): String {
        if (!text.contains('%')) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 2 < text.length) {
                val code = text.substring(i + 1, i + 3).uppercase()
                val decoded = when (code) {
                    "25" -> '%'
                    "7C" -> '|'
                    "0A" -> '\n'
                    "0D" -> '\r'
                    else -> null
                }
                if (decoded != null) {
                    sb.append(decoded)
                    i += 3
                    continue
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }
}

/**
 * v8: v6/v7 단일 알람 설정 → 다중 알람 목록 마이그레이션 (순수 Kotlin).
 */
object AlarmMigration {

    const val LEGACY_ID = "alarm-legacy"
    const val DEFAULT_ID = "alarm-default"

    /** v6/v7 단일 설정 한 벌을 [AlarmItem] 하나로 옮긴다 (기존 값 보존) */
    fun fromLegacy(
        enabled: Boolean,
        hour: Int,
        minute: Int,
        repeatName: String?,
        daysMask: Int,
        windowMinutes: Int,
        sensitivityName: String?,
        snoozeMinutes: Int,
        soundUri: String?,
        soundTitle: String?
    ): AlarmItem {
        val mask = when (RepeatMode.fromName(repeatName)) {
            RepeatMode.DAILY -> AlarmItem.ALL_DAYS_MASK
            RepeatMode.WEEKDAYS -> AlarmItem.WEEKDAY_MASK
            RepeatMode.WEEKENDS -> AlarmItem.WEEKEND_MASK
            RepeatMode.CUSTOM -> (daysMask and AlarmItem.ALL_DAYS_MASK).let {
                if (it == 0) AlarmItem.ALL_DAYS_MASK else it // v6 CUSTOM 의 0 = 매일 폴백
            }
        }
        return AlarmItem(
            id = LEGACY_ID,
            label = "",
            enabled = enabled,
            hour = hour,
            minute = minute,
            repeatDaysMask = mask,
            windowMinutes = windowMinutes,
            sensitivity = AlarmSensitivity.fromName(sensitivityName),
            snoozeMinutes = snoozeMinutes,
            soundUri = soundUri,
            soundTitle = soundTitle
        ).sanitized()
    }

    /** 처음 설치했을 때 보여 줄 기본 알람 1개 — `07:00 매일`, 꺼진 상태 */
    fun defaultAlarm(): AlarmItem = AlarmItem(
        id = DEFAULT_ID,
        label = "",
        enabled = false,
        hour = AlarmItem.DEFAULT_HOUR,
        minute = AlarmItem.DEFAULT_MINUTE,
        repeatDaysMask = AlarmItem.ALL_DAYS_MASK,
        windowMinutes = AlarmItem.DEFAULT_WINDOW_MINUTES,
        sensitivity = AlarmSensitivity.NORMAL,
        snoozeMinutes = AlarmItem.DEFAULT_SNOOZE_MINUTES,
        soundUri = null,
        soundTitle = null
    )

    /**
     * 기상 완료 처리: 울린 알람이 1회성이면 그 알람만 OFF 로 바꾼 목록을 돌려준다.
     * 반복 알람은 그대로 둔다.
     */
    fun applyWakeCompleted(items: List<AlarmItem>, alarmId: String?): List<AlarmItem> {
        if (alarmId == null) return items
        return items.map { if (it.id == alarmId && it.isOneShot) it.copy(enabled = false) else it }
    }
}

/**
 * v8: 다중 알람 중 다음 알람 선택 · 예약 시각 계산 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 *  - 활성(enabled) 알람 전체 중 **목표 시각이 가장 먼저 오는 알람 1건**을 고른다.
 *    목표 시각이 같으면 목록에서 앞에 있는 알람을 고른다.
 *  - 다음 목표 시각은 [nowMs] 보다 **엄격히 뒤**(> now)인 시각이다.
 *    · 반복 알람: 다음 활성 요일의 hour:minute (자정을 넘어가면 다음 날짜로)
 *    · 1회성(repeatDaysMask == 0): 오늘 남은 시각이 있으면 오늘, 지났으면 내일 같은 시각
 *  - 기상 창 시작 = 목표 시각 - 그 알람의 창 길이
 *  - 밤새 연결(OFF)이면 감시 시작 = 기상 창 시작 - 8시간 (이미 지났으면 now)
 *  - 지금이 이미 기상 창 안이면 감시 시작 시각 = now
 */
object AlarmPlanMath {

    /** 예약 결과 한 벌 (알람 ID 포함) */
    data class Planned(
        val alarmId: String,
        val label: String,
        val targetMs: Long,
        val windowStartMs: Long,
        /** 스마트 알람 서비스를 깨워 감시를 시작할 시각 (이미 지났으면 now) */
        val monitoringStartMs: Long,
        /** true = 기상 창에서만 R10 연결 / false = 밤새 연결 */
        val onlyInWindow: Boolean,
        val windowMinutes: Int,
        val sensitivity: AlarmSensitivity,
        val snoozeMinutes: Int,
        val soundUri: String?,
        val soundTitle: String
    )

    /** [nowMs] 보다 엄격히 뒤인 이 알람의 다음 목표 시각(Unix ms) */
    fun nextTargetMs(
        alarm: AlarmItem,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val hour = alarm.hour.coerceIn(0, 23)
        val minute = alarm.minute.coerceIn(0, 59)
        val maxOffset = if (alarm.isOneShot) 1 else 14
        for (offset in 0..maxOffset) {
            val date = now.toLocalDate().plusDays(offset.toLong())
            if (alarm.isRepeating && !alarm.isActiveOn(date.dayOfWeek)) continue
            val candidateMs = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
            if (candidateMs > nowMs) return candidateMs
        }
        // 안전망(활성 요일 비정상 등): 내일 같은 시각
        return now.toLocalDate().plusDays(1).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    }

    /** 정해진 목표 시각([targetMs])에 대한 예약 한 벌 */
    fun planFor(
        alarm: AlarmItem,
        targetMs: Long,
        nowMs: Long,
        onlyInWindow: Boolean
    ): Planned {
        val windowStart = windowStartMs(targetMs, alarm.windowMinutes)
        val rawStart = if (onlyInWindow) {
            windowStart
        } else {
            windowStart - SmartAlarmSchedule.DEFAULT_OVERNIGHT_LEAD_MINUTES * 60_000L
        }
        return Planned(
            alarmId = alarm.id,
            label = alarm.label,
            targetMs = targetMs,
            windowStartMs = windowStart,
            monitoringStartMs = maxOf(nowMs, rawStart),
            onlyInWindow = onlyInWindow,
            windowMinutes = alarm.windowMinutes,
            sensitivity = alarm.sensitivity,
            snoozeMinutes = alarm.snoozeMinutes,
            soundUri = alarm.soundUri,
            soundTitle = alarm.soundTitle ?: AlarmItem.DEFAULT_SOUND_TITLE
        )
    }

    /** 이 알람 하나의 다음 예약 */
    fun plan(
        alarm: AlarmItem,
        nowMs: Long,
        onlyInWindow: Boolean,
        zone: ZoneId = ZoneId.systemDefault()
    ): Planned {
        val a = alarm.sanitized()
        val target = nextTargetMs(a, nowMs, zone)
        return planFor(a, target, nowMs, onlyInWindow)
    }

    /**
     * 활성 알람 전체 중 가장 먼저 다가오는 알람 1건의 예약.
     * 활성 알람이 없으면 null.
     */
    fun planNext(
        items: List<AlarmItem>,
        nowMs: Long,
        onlyInWindow: Boolean,
        zone: ZoneId = ZoneId.systemDefault()
    ): Planned? {
        var bestAlarm: AlarmItem? = null
        var bestTarget = Long.MAX_VALUE
        for (raw in items) {
            val a = raw.sanitized()
            if (!a.enabled) continue
            val target = nextTargetMs(a, nowMs, zone)
            if (target < bestTarget) { // 같은 시각이면 목록에서 앞의 알람 유지
                bestTarget = target
                bestAlarm = a
            }
        }
        val chosen = bestAlarm ?: return null
        return planFor(chosen, bestTarget, nowMs, onlyInWindow)
    }

    /** 현재 시각 기준 활성 알람들의 (알람, 다음 목표 시각) — 가까운 순, 화면 표시·테스트용 */
    fun upcoming(
        items: List<AlarmItem>,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<Pair<AlarmItem, Long>> =
        items.map { it.sanitized() }
            .filter { it.enabled }
            .map { it to nextTargetMs(it, nowMs, zone) }
            .sortedBy { it.second }

    /** 기상 창 시작 = 목표 시각 - 창 길이(분) */
    fun windowStartMs(targetMs: Long, windowMinutes: Int): Long =
        targetMs - windowMinutes.coerceAtLeast(1) * 60_000L
}
