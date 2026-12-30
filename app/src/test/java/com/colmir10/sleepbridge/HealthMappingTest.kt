package com.colmir10.sleepbridge

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyTemperatureMeasurementLocation
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * v3 매핑 로직 JVM 단위 테스트:
 *  - HealthMapping: R10 값 → Health Connect 형태
 *  - HealthConnectRecords / HealthConnectWriter.requiredPermissions: Health Connect 레코드 · 권한
 */
class HealthMappingTest {

    private val zone = ZoneId.of("Asia/Seoul")
    private val today = LocalDate.of(2026, 12, 25)

    private fun slot(
        timeIndex: Int,
        steps: Int,
        calories: Int = 100,
        distanceM: Int = 70,
        date: LocalDate = today
    ) = ColmiHealth.StepsSlot(date.year, date.monthValue, date.dayOfMonth, timeIndex, steps, calories, distanceM)

    // ---------------------------------------------------------------------
    // HealthMapping
    // ---------------------------------------------------------------------

    @Test
    fun validFilters_keepOnlyPlausibleValues() {
        assertEquals(listOf(62, 61, 250), HealthMapping.validHeartRates(listOf(0, 62, 24, 61, 251, 250, 0)))
        assertEquals(listOf(97, 70, 100), HealthMapping.validSpo2(listOf(0, 97, 69, 70, 101, 100)))
        assertTrue(HealthMapping.validHeartRates(emptyList()).isEmpty())
    }

    @Test
    fun median_handlesOddEvenAndEmpty() {
        assertNull(HealthMapping.median(emptyList()))
        assertEquals(61, HealthMapping.median(listOf(61)))
        assertEquals(62, HealthMapping.median(listOf(64, 60, 62)))
        assertEquals(62, HealthMapping.median(listOf(60, 64, 61, 63))) // (61+63)/2
        assertEquals(97, HealthMapping.median(listOf(96, 98, 97)))
    }

    @Test
    fun heartRatePlan_sortsSamplesAndFiltersInvalid() {
        val times = listOf(3_000L, 1_000L, 2_000L, 4_000L)
        val values = listOf(64, 0, 62, 63) // 두 번째(0)는 버려진다
        val plan = HealthMapping.heartRatePlan(times, values)
        assertNotNull(plan)
        plan!!
        assertEquals(2_000L, plan.startMs) // 값이 버려진 1_000L 은 시작이 아니다
        assertEquals(4_000L, plan.endMs)
        assertEquals(listOf(62, 64, 63), plan.samples.map { it.bpm })
        assertEquals(listOf(2_000L, 3_000L, 4_000L), plan.samples.map { it.timeMs })
    }

    @Test
    fun heartRatePlan_singleSampleGetsOneSecondWindow() {
        val plan = HealthMapping.heartRatePlan(listOf(5_000L), listOf(58))!!
        assertEquals(5_000L, plan.startMs)
        assertEquals(6_000L, plan.endMs)
        assertEquals(1, plan.samples.size)
    }

    @Test
    fun heartRatePlan_returnsNullWhenNothingValid() {
        assertNull(HealthMapping.heartRatePlan(listOf(1_000L, 2_000L), listOf(0, 300)))
        assertNull(HealthMapping.heartRatePlan(emptyList(), emptyList()))
        assertNull(HealthMapping.heartRatePlan(listOf(1_000L), emptyList()))
    }

    @Test
    fun spo2Plan_validatesRange() {
        val plan = HealthMapping.spo2Plan(97, 1_700_000_000_000L)!!
        assertEquals(1_700_000_000_000L, plan.timeMs)
        assertEquals(97.0, plan.percent, 1e-9)
        assertNull(HealthMapping.spo2Plan(0, 1L))
        assertNull(HealthMapping.spo2Plan(101, 1L))
    }

    @Test
    fun stepPlans_buildsQuarterHourRecordsForTodayOnly() {
        val slots = listOf(
            slot(timeIndex = 8, steps = 40, calories = 120, distanceM = 30),   // 02:00
            slot(timeIndex = 9, steps = 0),                                     // 0걸음 → 제외
            slot(timeIndex = 10, steps = 25),                                   // 02:30
            slot(timeIndex = 10, steps = 30),                                   // 같은 구간 중복 → 마지막 것
            slot(timeIndex = 200, steps = 50),                                  // 범위 밖 → 제외
            slot(timeIndex = 4, steps = 99, date = today.minusDays(1))          // 어제 → 제외
        )
        val plans = HealthMapping.stepPlans(slots, zone, today)
        assertEquals(2, plans.size)

        val first = plans[0]
        assertEquals("colmi-r10-steps-20261225-8", first.clientRecordId)
        assertEquals(40L, first.steps)
        val expectedStart = today.atTime(2, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedStart, first.startMs)
        assertEquals(expectedStart + 15 * 60_000L, first.endMs)

        val second = plans[1]
        assertEquals("colmi-r10-steps-20261225-10", second.clientRecordId)
        assertEquals(30L, second.steps) // 중복 timeIndex 는 마지막 값
        val expectedStart2 = today.atTime(2, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedStart2, second.startMs)
    }

    @Test
    fun stepPlans_emptyWhenRingDateIsNotToday() {
        val slots = listOf(slot(timeIndex = 8, steps = 40, date = LocalDate.of(2026, 12, 24)))
        assertTrue(HealthMapping.stepPlans(slots, zone, today).isEmpty())
    }

    @Test
    fun sumStepsForDate_addsOnlyMatchingDate() {
        val slots = listOf(
            slot(timeIndex = 8, steps = 40, calories = 120, distanceM = 30),
            slot(timeIndex = 10, steps = 25, calories = 80, distanceM = 20),
            slot(timeIndex = 4, steps = 99, calories = 300, distanceM = 90, date = today.minusDays(1))
        )
        val totals = HealthMapping.sumStepsForDate(slots, today)
        assertEquals(65, totals.steps)
        assertEquals(200, totals.calories)
        assertEquals(50, totals.distanceM)
        assertEquals(2, totals.slots)
    }

    @Test
    fun batteryText_formatsKoreanStatus() {
        assertEquals("배터리 78% (충전 중)", HealthMapping.batteryText(78, true))
        assertEquals("배터리 78% (사용 중)", HealthMapping.batteryText(78, false))
        assertEquals("배터리 100% (사용 중)", HealthMapping.batteryText(150, false))
    }

    // ---------------------------------------------------------------------
    // Health Connect 레코드 · 권한
    // ---------------------------------------------------------------------

    @Test
    fun healthConnectRecords_heartRateRecordFromPlan() {
        val plan = HeartRatePlan(
            startMs = 1_700_000_000_000L,
            endMs = 1_700_000_008_000L,
            samples = listOf(HrSample(1_700_000_000_000L, 60), HrSample(1_700_000_008_000L, 64))
        )
        val record = HealthConnectRecords.heartRateRecord(plan, zone)
        assertEquals(1_700_000_000_000L, record.startTime.toEpochMilli())
        assertEquals(1_700_000_008_000L, record.endTime.toEpochMilli())
        assertEquals(2, record.samples.size)
        assertEquals(60L, record.samples[0].beatsPerMinute)
        assertEquals(64L, record.samples[1].beatsPerMinute)
        assertEquals(1_700_000_000_000L, record.samples[0].time.toEpochMilli())
        assertEquals("Colmi", record.metadata.device?.manufacturer)
        assertEquals("R10", record.metadata.device?.model)
        assertEquals(Device.TYPE_RING, record.metadata.device!!.type)
    }

    @Test
    fun healthConnectRecords_spo2RecordFromPlan() {
        val record = HealthConnectRecords.spo2Record(Spo2Plan(1_700_000_000_000L, 97.0), zone)
        assertEquals(1_700_000_000_000L, record.time.toEpochMilli())
        assertEquals(97.0, record.percentage.value, 1e-9)
        assertEquals("R10", record.metadata.device?.model)
    }

    @Test
    fun healthConnectRecords_stepsRecordsCarryClientRecordIdAndVersion() {
        val plans = listOf(
            StepPlan("colmi-r10-steps-20261225-8", 1_000L, 901_000L, 40L),
            StepPlan("colmi-r10-steps-20261225-10", 901_000L, 1_801_000L, 30L)
        )
        val records = HealthConnectRecords.stepsRecords(plans, version = 123_456L, zone = zone)
        assertEquals(2, records.size)
        val r0 = records[0]
        assertEquals(40L, r0.count)
        assertEquals(1_000L, r0.startTime.toEpochMilli())
        assertEquals(901_000L, r0.endTime.toEpochMilli())
        assertEquals("colmi-r10-steps-20261225-8", r0.metadata.clientRecordId)
        assertEquals(123_456L, r0.metadata.clientRecordVersion)
        assertEquals("colmi-r10-steps-20261225-10", records[1].metadata.clientRecordId)
        assertTrue(records.all { it is StepsRecord })
    }

    @Test
    fun healthConnectWriter_requiresExactlyTheSixWritePermissions() {
        assertEquals(
            setOf(
                "android.permission.health.WRITE_HEART_RATE",
                "android.permission.health.WRITE_OXYGEN_SATURATION",
                "android.permission.health.WRITE_STEPS",
                "android.permission.health.WRITE_SLEEP",
                "android.permission.health.WRITE_HEART_RATE_VARIABILITY",
                "android.permission.health.WRITE_BODY_TEMPERATURE"
            ),
            HealthConnectWriter.requiredPermissions
        )
        assertTrue(HealthConnectWriter.requiredPermissions.contains(HealthPermission.getWritePermission(HeartRateRecord::class)))
        assertTrue(HealthConnectWriter.requiredPermissions.contains(HealthPermission.getWritePermission(OxygenSaturationRecord::class)))
        assertTrue(HealthConnectWriter.requiredPermissions.contains(HealthPermission.getWritePermission(StepsRecord::class)))
        assertTrue(HealthConnectWriter.requiredPermissions.contains(HealthPermission.getWritePermission(SleepSessionRecord::class)))
        assertTrue(HealthConnectWriter.requiredPermissions.contains(HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class)))
        assertTrue(HealthConnectWriter.requiredPermissions.contains(HealthPermission.getWritePermission(BodyTemperatureRecord::class)))
    }

    // ---------------------------------------------------------------------
    // v4: 칼로리 단위 버그 수정 (41,110 kcal → 41.1 kcal)
    // ---------------------------------------------------------------------

    @Test
    fun calorieFix_realDevice1072StepsIs41Point1KcalNot41110() {
        val parser = ColmiHealth.StepsLogParser()
        parser.parse(ColmiHealth.packStepHeader(newCalorieProtocol = true))
        // 실측 R10(2026-12-25): 오늘 1,072걸음 → v3 화면 "41,110 kcal" (실제 41.11 kcal)
        val rawCalories = intArrayOf(383, 1150, 2578) // 합 4,111 → ×10 = 41,110 cal
        val steps = intArrayOf(100, 300, 672)         // 합 1,072
        var last: ColmiHealth.StepsParseResult = ColmiHealth.StepsParseResult.InProgress
        for (i in rawCalories.indices) {
            last = parser.parse(
                ColmiHealth.packStepSlot(
                    year = today.year, month = today.monthValue, day = today.dayOfMonth,
                    timeIndex = 40 + i * 4, index = i, total = rawCalories.size,
                    steps = steps[i], calories = rawCalories[i], distanceM = 500
                )
            )
        }
        val done = last as ColmiHealth.StepsParseResult.Done
        assertEquals(41110, done.slots.sumOf { it.calories }) // tahnok 규격 값은 소칼로리(cal)
        assertTrue(done.slots.all { it.caloriesInSmallCal })

        val totals = HealthMapping.sumStepsForDate(done.slots, today)
        assertEquals(1072, totals.steps)
        assertEquals(41.11, totals.caloriesKcal, 1e-6)
        assertEquals("41.1 kcal", HealthMapping.kcalText(totals.calories))
        assertNotEquals("41,110 kcal", HealthMapping.kcalText(totals.calories))
    }

    @Test
    fun calorieFix_oldProtocolValuesStayWholeKcal() {
        val parser = ColmiHealth.StepsLogParser()
        parser.parse(ColmiHealth.packStepHeader(newCalorieProtocol = false))
        val p = ColmiHealth.packStepSlot(
            today.year, today.monthValue, today.dayOfMonth, 8, 0, 1, steps = 100, calories = 45, distanceM = 70
        )
        val slot = (parser.parse(p) as ColmiHealth.StepsParseResult.Done).slots.single()
        assertEquals(45, slot.calories)
        assertEquals(false, slot.caloriesInSmallCal)
        assertEquals(45.0, slot.caloriesKcal, 1e-9)
        assertEquals(45.0, HealthMapping.sumStepsForDate(listOf(slot), today).caloriesKcal, 1e-9)
    }

    // ---------------------------------------------------------------------
    // v4: 저장 이력 매핑 (수면 · HRV · 체온 · SpO2 이력 · 심박 이력)
    // ---------------------------------------------------------------------

    @Test
    fun colmiHistoryStageConstants_matchHealthConnectSleepStageConstants() {
        assertEquals(SleepSessionRecord.STAGE_TYPE_AWAKE, ColmiHistory.HC_STAGE_AWAKE)
        assertEquals(SleepSessionRecord.STAGE_TYPE_LIGHT, ColmiHistory.HC_STAGE_LIGHT)
        assertEquals(SleepSessionRecord.STAGE_TYPE_DEEP, ColmiHistory.HC_STAGE_DEEP)
        assertEquals(SleepSessionRecord.STAGE_TYPE_REM, ColmiHistory.HC_STAGE_REM)
    }

    @Test
    fun sleepPlans_buildsStableUpsertIdAndFiltersInvalidSessions() {
        val start = today.atTime(1, 49).atZone(zone).toInstant().toEpochMilli()
        val end = today.atTime(10, 27).atZone(zone).toInstant().toEpochMilli()
        val good = SleepSessionData(
            daysAgo = 0, startMs = start, endMs = end,
            stages = listOf(
                SleepStageData(ColmiHistory.HC_STAGE_LIGHT, start, start + 60 * 60_000L),
                SleepStageData(ColmiHistory.HC_STAGE_DEEP, start + 60 * 60_000L, start + 120 * 60_000L),
                SleepStageData(ColmiHistory.HC_STAGE_AWAKE, end, end + 10 * 60_000L) // 세션 끝을 넘음 → 버림
            )
        )
        val noStages = SleepSessionData(0, start, end, emptyList())
        val reversed = SleepSessionData(0, end, start, listOf(SleepStageData(4, end, end + 60_000L)))
        val later = end + 2 * 3600_000L
        val future = SleepSessionData(0, later, later + 3600_000L, listOf(SleepStageData(4, later, later + 3600_000L)))
        val now = end + 60 * 60_000L

        val plans = HealthMapping.sleepPlans(listOf(good, noStages, reversed, future, good), zone, now)
        assertEquals(1, plans.size) // 같은 세션 중복은 하나만
        val p = plans.single()
        assertEquals("colmi-r10-sleep-20261225-0149", p.clientRecordId)
        assertEquals(start, p.startMs)
        assertEquals(end, p.endMs)
        assertEquals(2, p.stages.size)
        assertEquals(ColmiHistory.HC_STAGE_LIGHT, p.stages[0].stageType)
        assertEquals(ColmiHistory.HC_STAGE_DEEP, p.stages[1].stageType)
    }

    @Test
    fun hrvPlans_filtersOutOfRangeAndFutureSlots() {
        val values = IntArray(48)
        values[0] = 37   // 00:00
        values[2] = 250  // HC RMSSD 최대 200 초과 → 버림
        values[4] = 40   // 02:00
        values[47] = 50  // 23:30 — 지금(03:00)보다 미래 → 버림
        val now = today.atTime(3, 0).atZone(zone).toInstant().toEpochMilli()
        val plans = HealthMapping.hrvPlans(values.toList(), today, zone, now)
        assertEquals(2, plans.size)
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("colmi-r10-hrv-20261225-0", plans[0].clientRecordId)
        assertEquals(dayStart, plans[0].timeMs)
        assertEquals(37.0, plans[0].hrvMs, 1e-9)
        assertEquals("colmi-r10-hrv-20261225-4", plans[1].clientRecordId)
        assertEquals(dayStart + 2 * 3600_000L, plans[1].timeMs)
        assertEquals(40.0, plans[1].hrvMs, 1e-9)
    }

    @Test
    fun temperaturePlans_buildsHalfHourSlotsAndFilters() {
        val days = listOf(
            TemperatureDayData(
                daysAgo = 0, slotMinutes = 30,
                samples = listOf(
                    TemperatureSlotSample(0, 35.9),
                    TemperatureSlotSample(29, 36.9),
                    TemperatureSlotSample(40, 45.0) // 42°C 초과 → 버림
                )
            )
        )
        val now = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        val plans = HealthMapping.temperaturePlans(days, zone, today, now)
        assertEquals(2, plans.size)
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("colmi-r10-temp-20261225-0", plans[0].clientRecordId)
        assertEquals(dayStart, plans[0].timeMs)
        assertEquals(35.9, plans[0].celsius, 1e-9)
        assertEquals(dayStart + 29 * 30 * 60_000L, plans[1].timeMs)
        assertEquals(36.9, plans[1].celsius, 1e-9)
    }

    @Test
    fun spo2HistoryPlans_buildsHourlyRecordsAndFilters() {
        val samples = listOf(
            Spo2HistorySample(0, 2, 96),
            Spo2HistorySample(0, 3, 65),  // 70 미만 → 버림
            Spo2HistorySample(0, 20, 98)  // 지금(09:00)보다 미래 → 버림
        )
        val now = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val plans = HealthMapping.spo2HistoryPlans(samples, zone, today, now)
        assertEquals(1, plans.size)
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("colmi-r10-spo2-history-20261225-2", plans[0].clientRecordId)
        assertEquals(dayStart + 2 * 3600_000L, plans[0].timeMs)
        assertEquals(96.0, plans[0].percent, 1e-9)
    }

    @Test
    fun hrHistoryPlan_mapsSlotsByRangeAndDropsFutureAndInvalid() {
        // 5분 간격: index 0=00:00, 1=00:05, 2=00:10 …
        val values = IntArray(288)
        values[0] = 67
        values[1] = 0    // 측정 없음
        values[2] = 81
        values[3] = 300  // 250 초과 → 버림
        values[200] = 70 // 지금(09:05)보다 미래 → 버림
        val now = today.atTime(9, 5).atZone(zone).toInstant().toEpochMilli()
        val plan = HealthMapping.hrHistoryPlan(values.toList(), 5, today, zone, now)!!
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("colmi-r10-hr-history-20261225", plan.clientRecordId)
        assertEquals(2, plan.samples.size)
        assertEquals(dayStart, plan.samples[0].timeMs)
        assertEquals(67, plan.samples[0].bpm)
        assertEquals(dayStart + 10 * 60_000L, plan.samples[1].timeMs)
        assertEquals(81, plan.samples[1].bpm)
        assertEquals(dayStart, plan.startMs)
        assertEquals(dayStart + 10 * 60_000L, plan.endMs)
        // 값이 없으면 null
        assertNull(HealthMapping.hrHistoryPlan(listOf(0, 0, 0), 5, today, zone, now))
        // 하루 5분 그리드를 넘어가는 꼬리(295슬롯)는 다음 날·미래로 잘린다
        val full = List(295) { 70 }
        val fullPlan = HealthMapping.hrHistoryPlan(full, 5, today.minusDays(1), zone, now)!!
        assertEquals(288, fullPlan.samples.size)
        assertTrue(fullPlan.endMs <= dayStart)
    }

    // ---------------------------------------------------------------------
    // v4: Health Connect 레코드 (수면 · HRV · 체온 · SpO2 이력 · 심박 이력)
    // ---------------------------------------------------------------------

    @Test
    fun healthConnectRecords_sleepSessionRecordCarriesStagesAndClientRecordId() {
        val start = 1_700_000_000_000L
        val plan = SleepPlan(
            clientRecordId = "colmi-r10-sleep-20261225-0149",
            startMs = start,
            endMs = start + 8 * 3600_000L,
            stages = listOf(
                SleepStagePlan(SleepSessionRecord.STAGE_TYPE_LIGHT, start, start + 3600_000L),
                SleepStagePlan(SleepSessionRecord.STAGE_TYPE_DEEP, start + 3600_000L, start + 7200_000L)
            )
        )
        val r = HealthConnectRecords.sleepSessionRecords(listOf(plan), version = 123L, zone = zone).single()
        assertEquals(start, r.startTime.toEpochMilli())
        assertEquals(start + 8 * 3600_000L, r.endTime.toEpochMilli())
        assertEquals(2, r.stages.size)
        assertEquals(SleepSessionRecord.STAGE_TYPE_LIGHT, r.stages[0].stage)
        assertEquals(SleepSessionRecord.STAGE_TYPE_DEEP, r.stages[1].stage)
        assertEquals("colmi-r10-sleep-20261225-0149", r.metadata.clientRecordId)
        assertEquals(123L, r.metadata.clientRecordVersion)
        assertEquals("Colmi", r.metadata.device?.manufacturer)
        assertEquals(Device.TYPE_RING, r.metadata.device!!.type)
    }

    @Test
    fun healthConnectRecords_hrvTemperatureSpo2HistoryRecordsCarryUpsertIds() {
        val t0 = 1_700_000_000_000L
        val hrv = HealthConnectRecords.hrvRecords(
            listOf(HrvPlan("colmi-r10-hrv-20261225-4", t0, 37.0)), version = 5L, zone = zone
        ).single()
        assertEquals(37.0, hrv.heartRateVariabilityMillis, 1e-9)
        assertEquals("colmi-r10-hrv-20261225-4", hrv.metadata.clientRecordId)
        assertEquals(5L, hrv.metadata.clientRecordVersion)

        val temp = HealthConnectRecords.temperatureRecords(
            listOf(TemperaturePlan("colmi-r10-temp-20261225-29", t0, 36.9)), version = 6L, zone = zone
        ).single()
        assertEquals(36.9, temp.temperature.inCelsius, 1e-9)
        assertEquals(BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_FINGER, temp.measurementLocation)
        assertEquals("colmi-r10-temp-20261225-29", temp.metadata.clientRecordId)
        assertEquals(6L, temp.metadata.clientRecordVersion)

        val spo2 = HealthConnectRecords.spo2HistoryRecords(
            listOf(Spo2HistoryPlan("colmi-r10-spo2-history-20261225-2", t0, 96.0)), version = 7L, zone = zone
        ).single()
        assertEquals(96.0, spo2.percentage.value, 1e-9)
        assertEquals("colmi-r10-spo2-history-20261225-2", spo2.metadata.clientRecordId)
        assertEquals(7L, spo2.metadata.clientRecordVersion)
    }

    @Test
    fun healthConnectRecords_heartRateRecordUsesClientRecordIdOnlyWhenPresent() {
        val history = HeartRatePlan(
            startMs = 1_000L, endMs = 2_000L, samples = listOf(HrSample(1_000L, 60)),
            clientRecordId = "colmi-r10-hr-history-20261225"
        )
        val r = HealthConnectRecords.heartRateRecord(history, zone, 99L)
        assertEquals("colmi-r10-hr-history-20261225", r.metadata.clientRecordId)
        assertEquals(99L, r.metadata.clientRecordVersion)
        val live = HealthConnectRecords.heartRateRecord(
            HeartRatePlan(startMs = 1_000L, endMs = 2_000L, samples = listOf(HrSample(1_000L, 60))), zone
        )
        assertNull(live.metadata.clientRecordId)
    }
}
