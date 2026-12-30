package com.colmir10.sleepbridge

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Health Connect HeartRateRecord 로 옮길 심박 샘플 묶음 (순수 Kotlin) */
data class HeartRatePlan(
    val startMs: Long,
    val endMs: Long,
    val samples: List<HrSample>,
    /** 이력 동기화처럼 같은 기록을 다시 쓸 때 덮어쓰기(upsert)할 때만 지정. 실시간 측정은 null */
    val clientRecordId: String? = null
)

data class HrSample(val timeMs: Long, val bpm: Int)

/** Health Connect OxygenSaturationRecord 로 옮길 SpO2 한 점 */
data class Spo2Plan(val timeMs: Long, val percent: Double)

/** Health Connect StepsRecord 로 옮길 15분 구간 하나 */
data class StepPlan(
    val clientRecordId: String,
    val startMs: Long,
    val endMs: Long,
    val steps: Long
)

/** v4: Health Connect SleepSessionRecord 로 옮길 수면 세션 하나 */
data class SleepStagePlan(val stageType: Int, val startMs: Long, val endMs: Long)

data class SleepPlan(
    val clientRecordId: String,
    val startMs: Long,
    val endMs: Long,
    val stages: List<SleepStagePlan>
)

/** v4: HeartRateVariabilityRmssdRecord 한 점(ms) */
data class HrvPlan(val clientRecordId: String, val timeMs: Long, val hrvMs: Double)

/** v4: BodyTemperatureRecord 한 점(°C) */
data class TemperaturePlan(val clientRecordId: String, val timeMs: Long, val celsius: Double)

/** v4: SpO2 이력 OxygenSaturationRecord 한 점(%) */
data class Spo2HistoryPlan(val clientRecordId: String, val timeMs: Long, val percent: Double)

data class StepTotals(
    val steps: Int,
    val calories: Int,
    val distanceM: Int,
    val slots: Int,
    /** 표시용 kcal — calories(cal 또는 kcal 혼합) 대신 구간별 [ColmiHealth.StepsSlot.caloriesKcal] 합 */
    val caloriesKcal: Double = calories / 1000.0
)

/**
 * R10에서 읽은 값 → Health Connect 로 넘길 형태로 바꾸는 순수 로직.
 * Android API를 쓰지 않으므로 JVM 단위 테스트(HealthMappingTest)로 검증한다.
 */
object HealthMapping {

    private val CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val BASIC_DATE: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
    private val DAY_HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

    fun validHeartRates(values: List<Int>): List<Int> =
        values.filter { ColmiHealth.isValidHeartRate(it) }

    fun validSpo2(values: List<Int>): List<Int> =
        values.filter { ColmiHealth.isValidSpo2(it) }

    /** 중앙값 (짝수면 가운데 두 값의 평균, 정수 나눗셈). 비었으면 null */
    fun median(values: List<Int>): Int? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    /**
     * 심박 샘플 시각(ms)과 값(bpm)을 한 레코드용 plan 으로. 값이 유효한 것만 남기고 시각 순으로 정렬.
     * 샘플이 하나뿐이거나 시각이 같으면 endMs 를 startMs + 1초로 잡는다 (Health Connect 는 end > start 필요).
     */
    fun heartRatePlan(sampleTimesMs: List<Long>, values: List<Int>): HeartRatePlan? {
        val n = minOf(sampleTimesMs.size, values.size)
        val samples = ArrayList<HrSample>(n)
        for (i in 0 until n) {
            if (ColmiHealth.isValidHeartRate(values[i])) {
                samples.add(HrSample(sampleTimesMs[i], values[i]))
            }
        }
        if (samples.isEmpty()) return null
        val sorted = samples.sortedBy { it.timeMs }
        val start = sorted.first().timeMs
        var end = sorted.last().timeMs
        if (end <= start) end = start + 1_000L
        return HeartRatePlan(start, end, sorted)
    }

    /** SpO2 한 점 plan. 유효 범위(70~100%) 밖이면 null */
    fun spo2Plan(percent: Int, timeMs: Long): Spo2Plan? =
        if (ColmiHealth.isValidSpo2(percent)) Spo2Plan(timeMs, percent.toDouble()) else null

    /**
     * 0x43 걸음 15분 구간 → Health Connect StepsRecord plan 목록.
     *  - 링이 알려 준 날짜(연·월·일)가 오늘(today)인 구간만 넣는다 (링 시계가 틀어진 경우를 막는다)
     *  - steps <= 0 인 구간은 넣지 않는다
     *  - 같은 timeIndex 가 중복되면 마지막 것을 쓴다
     *  - clientRecordId 는 "colmi-r10-steps-YYYYMMDD-<timeIndex>" — 다시 넣으면 같은 레코드를 덮어쓴다(upsert)
     */
    fun stepPlans(slots: List<ColmiHealth.StepsSlot>, zone: ZoneId, today: LocalDate): List<StepPlan> {
        val byIndex = LinkedHashMap<Int, ColmiHealth.StepsSlot>()
        for (s in slots) {
            if (s.timeIndex !in 0..95) continue
            if (s.steps <= 0) continue
            val date = try {
                LocalDate.of(s.year, s.month, s.day)
            } catch (e: Exception) {
                continue
            }
            if (date != today) continue
            byIndex[s.timeIndex] = s
        }
        val out = ArrayList<StepPlan>(byIndex.size)
        for ((timeIndex, s) in byIndex) {
            val date = LocalDate.of(s.year, s.month, s.day)
            val start = date.atTime(s.hour, s.minute).atZone(zone).toInstant().toEpochMilli()
            val id = "colmi-r10-steps-${today.format(BASIC_DATE)}-${timeIndex}"
            out.add(StepPlan(id, start, start + 15 * 60_000L, s.steps.toLong()))
        }
        return out.sortedBy { it.startMs }
    }

    /** 링이 알려 준 날짜가 today 인 구간만 합산 (화면 표시용 "오늘 걸음") */
    fun sumStepsForDate(slots: List<ColmiHealth.StepsSlot>, today: LocalDate): StepTotals {
        var steps = 0
        var calories = 0
        var caloriesKcal = 0.0
        var distance = 0
        var count = 0
        for (s in slots) {
            val date = try {
                LocalDate.of(s.year, s.month, s.day)
            } catch (e: Exception) {
                continue
            }
            if (date != today) continue
            steps += s.steps
            calories += s.calories
            caloriesKcal += s.caloriesKcal
            distance += s.distanceM
            count += 1
        }
        return StepTotals(steps, calories, distance, count, caloriesKcal)
    }

    /**
     * 칼로리 표시 문자열. R10 새 규격의 링 칼로리 값은 소칼로리(cal, 0.001 kcal) 단위라
     * 1000 으로 나눈다. (v3 버그: 41,110 cal 을 "41,110 kcal" 로 표시 → 지금은 "41.1 kcal")
     */
    fun kcalText(caloriesCal: Int): String = String.format(Locale.US, "%.1f kcal", caloriesCal / 1000.0)

    // ---------------------------------------------------------------------
    // v4: 링 저장 이력 → Health Connect plan (clientRecordId 로 재동기화 중복 방지)
    // ---------------------------------------------------------------------

    /**
     * 수면 세션 → SleepSessionRecord plan.
     *  - Health Connect 검증 조건을 지킨다: start < end, 단계는 세션 안·겹치지 않음·시간 순
     *  - 끝이 미래(+1분)이거나 시작이 30일보다 오래된 세션은 버린다
     *  - clientRecordId = "colmi-r10-sleep-<시작 yyyyMMdd-HHmm>" — 다시 동기화해도 같은 레코드를 덮어쓴다
     */
    fun sleepPlans(sessions: List<SleepSessionData>, zone: ZoneId, nowMs: Long): List<SleepPlan> {
        val out = ArrayList<SleepPlan>()
        val seen = HashSet<String>()
        val limit = nowMs + 60_000L
        val oldest = nowMs - 30L * 24 * 3600_000L
        for (s in sessions) {
            if (s.startMs >= s.endMs) continue
            if (s.endMs > limit || s.startMs < oldest) continue
            if (s.stages.isEmpty()) continue
            val stages = ArrayList<SleepStagePlan>()
            for (st in s.stages.sortedBy { it.startMs }) {
                if (st.startMs >= st.endMs) continue
                if (st.startMs < s.startMs || st.endMs > s.endMs) continue
                if (stages.isNotEmpty() && st.startMs < stages.last().endMs) continue
                stages.add(SleepStagePlan(st.hcStageType, st.startMs, st.endMs))
            }
            if (stages.isEmpty()) continue
            val id = "colmi-r10-sleep-" + Instant.ofEpochMilli(s.startMs).atZone(zone).format(DAY_HHMM)
            if (!seen.add(id)) continue
            out.add(SleepPlan(id, s.startMs, s.endMs, stages))
        }
        return out.sortedBy { it.startMs }
    }

    /**
     * HRV 이력(30분 슬롯 48개) → HeartRateVariabilityRmssdRecord plan.
     *  - 0(값 없음)과 1..200ms 밖은 버린다 (Health Connect RMSSD 허용 범위가 1..200ms)
     *  - 슬롯 시각 = date 로컬 자정 + slot × 30분, 미래 슬롯은 버린다
     */
    fun hrvPlans(values: List<Int>, date: LocalDate, zone: ZoneId, nowMs: Long): List<HrvPlan> {
        val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val limit = nowMs + 60_000L
        val dayId = date.format(BASIC_DATE)
        val out = ArrayList<HrvPlan>()
        for (slot in 0 until minOf(values.size, ColmiHistory.HRV_SLOTS_PER_DAY)) {
            val v = values[slot]
            if (v <= 0) continue
            val hrv = v.toDouble()
            if (hrv < ColmiHistory.HRV_MIN_MS || hrv > ColmiHistory.HRV_MAX_MS) continue
            val time = dayStart + slot * ColmiHistory.HRV_SLOT_MINUTES * 60_000L
            if (time > limit) continue
            out.add(HrvPlan("colmi-r10-hrv-$dayId-$slot", time, hrv))
        }
        return out
    }

    /**
     * 체온 이력 → BodyTemperatureRecord plan.
     *  - 30~42°C 밖은 버리고, 시각 = date 로컬 자정 + slot × slotMinutes, 미래는 버린다
     */
    fun temperaturePlans(
        days: List<TemperatureDayData>,
        zone: ZoneId,
        today: LocalDate,
        nowMs: Long
    ): List<TemperaturePlan> {
        val limit = nowMs + 60_000L
        val out = ArrayList<TemperaturePlan>()
        for (d in days) {
            if (d.daysAgo > ColmiHistory.MAX_DAYS_AGO) continue
            val date = today.minusDays(d.daysAgo.toLong())
            val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayId = date.format(BASIC_DATE)
            val stepMin = if (d.slotMinutes in 1..120) d.slotMinutes else ColmiHistory.TEMP_DEFAULT_SLOT_MINUTES
            for (s in d.samples) {
                if (s.celsius < ColmiHistory.TEMP_MIN_C || s.celsius > ColmiHistory.TEMP_MAX_C) continue
                val time = dayStart + s.slot * stepMin * 60_000L
                if (time > limit) continue
                out.add(TemperaturePlan("colmi-r10-temp-$dayId-${s.slot}", time, s.celsius))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /**
     * SpO2 이력(시간별 한 점) → OxygenSaturationRecord plan.
     *  - 70..100% 밖은 버린다, 시각 = date 로컬 자정 + hour 시간, 미래 시간대는 버린다
     */
    fun spo2HistoryPlans(
        samples: List<Spo2HistorySample>,
        zone: ZoneId,
        today: LocalDate,
        nowMs: Long
    ): List<Spo2HistoryPlan> {
        val limit = nowMs + 60_000L
        val out = ArrayList<Spo2HistoryPlan>()
        for (s in samples) {
            if (s.daysAgo > ColmiHistory.MAX_DAYS_AGO) continue
            if (s.hour !in 0 until ColmiHistory.SPO2_SLOTS_PER_DAY) continue
            if (!ColmiHealth.isValidSpo2(s.percent)) continue
            val date = today.minusDays(s.daysAgo.toLong())
            val time = date.atStartOfDay(zone).toInstant().toEpochMilli() + s.hour * 3600_000L
            if (time > limit) continue
            val dayId = date.format(BASIC_DATE)
            out.add(Spo2HistoryPlan("colmi-r10-spo2-history-$dayId-${s.hour}", time, s.percent.toDouble()))
        }
        return out.sortedBy { it.timeMs }
    }

    /**
     * 심박 이력(슬롯 값들) → HeartRateRecord plan.
     *  - 슬롯 시각 = date 로컬 자정 + i × rangeMinutes, 유효 심박(25..250)만·미래·다음 날 초과는 버린다
     *  - 샘플이 없으면 null
     */
    fun hrHistoryPlan(
        values: List<Int>,
        rangeMinutes: Int,
        date: LocalDate,
        zone: ZoneId,
        nowMs: Long
    ): HeartRatePlan? {
        val stepMin = if (rangeMinutes in 1..1440) rangeMinutes else ColmiHistory.HR_DEFAULT_RANGE_MINUTES
        val step = stepMin * 60_000L
        val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = dayStart + 24 * 3600_000L
        val limit = minOf(nowMs + 60_000L, dayEnd)
        val samples = ArrayList<HrSample>()
        for (i in values.indices) {
            val v = values[i]
            if (!ColmiHealth.isValidHeartRate(v)) continue
            val time = dayStart + i * step
            if (time >= limit) break
            if (samples.isNotEmpty() && time <= samples.last().timeMs) continue
            samples.add(HrSample(time, v))
        }
        if (samples.isEmpty()) return null
        val start = samples.first().timeMs
        var end = maxOf(samples.last().timeMs, start + 1_000L)
        if (end > limit) end = maxOf(limit, start + 1_000L)
        val id = "colmi-r10-hr-history-" + date.format(BASIC_DATE)
        return HeartRatePlan(start, end, samples, id)
    }

    /** "배터리 78% (충전 중)" / "배터리 78% (사용 중)" */
    fun batteryText(level: Int, charging: Boolean): String =
        "배터리 ${level.coerceIn(0, 100)}% (${if (charging) "충전 중" else "사용 중"})"

    fun formatClock(epochMs: Long): String = CLOCK_FORMAT
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMs))

    fun offsetAt(epochMs: Long, zone: ZoneId): ZoneOffset =
        zone.rules.getOffset(Instant.ofEpochMilli(epochMs))
}
