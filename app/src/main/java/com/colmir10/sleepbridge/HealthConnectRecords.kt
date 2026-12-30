package com.colmir10.sleepbridge

import androidx.health.connect.client.records.BodyTemperatureMeasurementLocation
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Temperature
import java.time.Instant
import java.time.ZoneId

/**
 * plan → Health Connect 레코드 생성 (순수 Kotlin — Health Connect 레코드 클래스는 Android 의존이 없어
 * JVM 단위 테스트에서도 만들 수 있다).
 *
 *  - 심박  HeartRateRecord (샘플 시리즈)            WRITE_HEART_RATE
 *  - SpO2  OxygenSaturationRecord (실시간/이력)      WRITE_OXYGEN_SATURATION
 *  - 걸음  StepsRecord (15분 구간, upsert)           WRITE_STEPS
 *  - 수면  SleepSessionRecord (단계 포함, upsert)     WRITE_SLEEP
 *  - HRV   HeartRateVariabilityRmssdRecord (upsert)  WRITE_HEART_RATE_VARIABILITY
 *  - 체온  BodyTemperatureRecord (finger, upsert)    WRITE_BODY_TEMPERATURE
 *
 * 이력 레코드는 clientRecordId 를 붙여 다시 동기화해도 중복 없이 덮어쓴다(upsert).
 */
object HealthConnectRecords {

    /** 메타데이터에 적는 원본 기기 (Health Connect 원본 출처 표시) */
    val R10_DEVICE: Device = Device(type = Device.TYPE_RING, manufacturer = "Colmi", model = "R10")

    private fun metadata(clientRecordId: String?, clientRecordVersion: Long): Metadata =
        if (clientRecordId != null) {
            Metadata.autoRecorded(
                device = R10_DEVICE,
                clientRecordId = clientRecordId,
                clientRecordVersion = clientRecordVersion
            )
        } else {
            Metadata.autoRecorded(device = R10_DEVICE)
        }

    fun heartRateRecord(
        plan: HeartRatePlan,
        zone: ZoneId = ZoneId.systemDefault(),
        clientRecordVersion: Long = 0L
    ): HeartRateRecord {
        val start = Instant.ofEpochMilli(plan.startMs)
        val end = Instant.ofEpochMilli(plan.endMs)
        return HeartRateRecord(
            startTime = start,
            startZoneOffset = HealthMapping.offsetAt(plan.startMs, zone),
            endTime = end,
            endZoneOffset = HealthMapping.offsetAt(plan.endMs, zone),
            samples = plan.samples.map {
                HeartRateRecord.Sample(
                    time = Instant.ofEpochMilli(it.timeMs),
                    beatsPerMinute = it.bpm.toLong()
                )
            },
            metadata = metadata(plan.clientRecordId, clientRecordVersion)
        )
    }

    fun spo2Record(plan: Spo2Plan, zone: ZoneId = ZoneId.systemDefault()): OxygenSaturationRecord {
        return OxygenSaturationRecord(
            time = Instant.ofEpochMilli(plan.timeMs),
            zoneOffset = HealthMapping.offsetAt(plan.timeMs, zone),
            percentage = Percentage(plan.percent),
            metadata = metadata(null, 0L)
        )
    }

    /**
     * 15분 구간들 → StepsRecord 목록.
     * clientRecordId 로 upsert 하므로 version 은 이번 쓰기 시각(ms)처럼 이전보다 큰 값을 넣는다.
     */
    fun stepsRecords(
        plans: List<StepPlan>,
        version: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<StepsRecord> = plans.map { plan ->
        StepsRecord(
            startTime = Instant.ofEpochMilli(plan.startMs),
            startZoneOffset = HealthMapping.offsetAt(plan.startMs, zone),
            endTime = Instant.ofEpochMilli(plan.endMs),
            endZoneOffset = HealthMapping.offsetAt(plan.endMs, zone),
            count = plan.steps,
            metadata = metadata(plan.clientRecordId, version)
        )
    }

    /** v4: 수면 세션(단계 포함) → SleepSessionRecord (clientRecordId upsert) */
    fun sleepSessionRecords(
        plans: List<SleepPlan>,
        version: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<SleepSessionRecord> = plans.map { plan ->
        SleepSessionRecord(
            startTime = Instant.ofEpochMilli(plan.startMs),
            startZoneOffset = HealthMapping.offsetAt(plan.startMs, zone),
            endTime = Instant.ofEpochMilli(plan.endMs),
            endZoneOffset = HealthMapping.offsetAt(plan.endMs, zone),
            metadata = metadata(plan.clientRecordId, version),
            title = "수면 (Colmi R10)",
            stages = plan.stages.map { st ->
                SleepSessionRecord.Stage(
                    startTime = Instant.ofEpochMilli(st.startMs),
                    endTime = Instant.ofEpochMilli(st.endMs),
                    stage = st.stageType
                )
            }
        )
    }

    /** v4: HRV(RMSSD, ms) → HeartRateVariabilityRmssdRecord (clientRecordId upsert) */
    fun hrvRecords(
        plans: List<HrvPlan>,
        version: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<HeartRateVariabilityRmssdRecord> = plans.map { plan ->
        HeartRateVariabilityRmssdRecord(
            time = Instant.ofEpochMilli(plan.timeMs),
            zoneOffset = HealthMapping.offsetAt(plan.timeMs, zone),
            heartRateVariabilityMillis = plan.hrvMs,
            metadata = metadata(plan.clientRecordId, version)
        )
    }

    /** v4: 체온(°C, 손가락 피부) → BodyTemperatureRecord (clientRecordId upsert) */
    fun temperatureRecords(
        plans: List<TemperaturePlan>,
        version: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<BodyTemperatureRecord> = plans.map { plan ->
        BodyTemperatureRecord(
            time = Instant.ofEpochMilli(plan.timeMs),
            zoneOffset = HealthMapping.offsetAt(plan.timeMs, zone),
            metadata = metadata(plan.clientRecordId, version),
            temperature = Temperature.celsius(plan.celsius),
            measurementLocation = BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_FINGER
        )
    }

    /** v4: SpO2 이력 → OxygenSaturationRecord (clientRecordId upsert) */
    fun spo2HistoryRecords(
        plans: List<Spo2HistoryPlan>,
        version: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<OxygenSaturationRecord> = plans.map { plan ->
        OxygenSaturationRecord(
            time = Instant.ofEpochMilli(plan.timeMs),
            zoneOffset = HealthMapping.offsetAt(plan.timeMs, zone),
            percentage = Percentage(plan.percent),
            metadata = metadata(plan.clientRecordId, version)
        )
    }
}
