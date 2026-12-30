package com.colmir10.sleepbridge

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import java.util.Locale

/**
 * Android Health Connect(→ 삼성 헬스) 직접 쓰기.
 *
 *  - 심박  HeartRateRecord (실시간/이력)    android.permission.health.WRITE_HEART_RATE
 *  - SpO2  OxygenSaturationRecord           android.permission.health.WRITE_OXYGEN_SATURATION
 *  - 걸음  StepsRecord (15분 구간)          android.permission.health.WRITE_STEPS
 *  - 수면  SleepSessionRecord (단계 포함)   android.permission.health.WRITE_SLEEP
 *  - HRV   HeartRateVariabilityRmssdRecord  android.permission.health.WRITE_HEART_RATE_VARIABILITY
 *  - 체온  BodyTemperatureRecord            android.permission.health.WRITE_BODY_TEMPERATURE
 *
 * Health Connect가 없거나 권한이 없으면 로그만 남기고 조용히 건너뛴다.
 *
 * v4 로그 개선 (v3 의 "심박 0회" 미스터리 재발 방지):
 *  - 기록 실패는 10분 스로틀 없이 **매번** 예외 클래스·메시지·원인(cause) 연쇄까지 로그로 남긴다.
 *  - 권한이 없어서 건너뛸 때도 **매번** 어떤 권한이 없는지 로그로 남긴다.
 */
object HealthConnectWriter {

    /** Health Connect 자체를 쓸 수 없을 때 같은 안내 로그를 10분에 한 번만 남긴다 */
    private const val SKIP_LOG_INTERVAL_MS = 10 * 60_000L

    val requiredPermissions: Set<String> = setOf(
        HealthPermission.getWritePermission(HeartRateRecord::class),
        HealthPermission.getWritePermission(OxygenSaturationRecord::class),
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getWritePermission(SleepSessionRecord::class),
        HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class),
        HealthPermission.getWritePermission(BodyTemperatureRecord::class)
    )

    @Volatile
    private var lastSkipLogAt: Long = 0L

    fun sdkStatus(context: Context): Int = HealthConnectClient.getSdkStatus(context)

    fun isAvailable(context: Context): Boolean = sdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    fun statusText(context: Context): String = when (sdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> "사용 가능"
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> "Health Connect 앱 업데이트 필요"
        else -> "사용 불가 (Android 13 이하면 Play 스토어에서 Health Connect 앱 설치 필요)"
    }

    /** 지금 허용된 권한 (실패하면 빈 집합) */
    suspend fun grantedPermissions(context: Context): Set<String> = try {
        if (!isAvailable(context)) {
            emptySet()
        } else {
            HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
        }
    } catch (e: Exception) {
        emptySet()
    }

    fun counts(prefs: BridgePrefs): HcCounts =
        HcCounts(
            heartRate = prefs.hcHrRecords,
            spo2 = prefs.hcSpo2Records,
            steps = prefs.hcStepRecords,
            sleep = prefs.hcSleepRecords,
            hrv = prefs.hcHrvRecords,
            temperature = prefs.hcTempRecords,
            spo2History = prefs.hcSpo2HistoryRecords
        )

    private fun logUnavailable(message: String) {
        val now = System.currentTimeMillis()
        if (now - lastSkipLogAt >= SKIP_LOG_INTERVAL_MS) {
            lastSkipLogAt = now
            BridgeLog.log("Health Connect: $message")
        }
    }

    /** 예외 클래스·메시지·원인(cause) 연쇄를 한 줄로 */
    private fun describe(e: Throwable): String {
        val sb = StringBuilder()
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth < 4) {
            if (depth > 0) sb.append(" ← ")
            sb.append(cur.javaClass.simpleName)
            val msg = cur.message
            if (!msg.isNullOrBlank()) sb.append(" ").append(msg.trim())
            cur = cur.cause
            depth += 1
        }
        return sb.toString()
    }

    /** 기록 실패는 스로틀 없이 매번 남긴다 */
    private fun logFailure(what: String, e: Exception) {
        BridgeLog.log("Health Connect $what 기록 실패: ${describe(e)}")
    }

    private fun logPermissionMissing(permission: String) {
        BridgeLog.log(
            "Health Connect 권한 없음(${permission.substringAfterLast('.')}) — " +
                "앱의 'Health Connect 권한 요청'을 눌러 허용하세요"
        )
    }

    /** 사용 가능 + 권한 확인까지 통과한 클라이언트. 아니면 null */
    private suspend fun readyClient(context: Context, permission: String): HealthConnectClient? {
        if (!isAvailable(context)) {
            logUnavailable("${statusText(context)} — 기록을 건너뜁니다")
            return null
        }
        val client = try {
            HealthConnectClient.getOrCreate(context)
        } catch (e: Exception) {
            logUnavailable("연결 실패(${e.javaClass.simpleName}) — 기록을 건너뜁니다")
            return null
        }
        val granted = try {
            client.permissionController.getGrantedPermissions()
        } catch (e: Exception) {
            emptySet()
        }
        if (permission !in granted) {
            logPermissionMissing(permission)
            return null
        }
        return client
    }

    private fun publishCounts(context: Context, prefs: BridgePrefs) {
        BridgeLog.setHcCounts(counts(prefs))
    }

    suspend fun writeHeartRate(context: Context, plan: HeartRatePlan): Boolean {
        val permission = HealthPermission.getWritePermission(HeartRateRecord::class)
        val client = readyClient(context, permission) ?: return false
        return try {
            val version = System.currentTimeMillis()
            val record = HealthConnectRecords.heartRateRecord(plan, clientRecordVersion = version)
            client.insertRecords(listOf(record))
            val prefs = BridgePrefs(context)
            prefs.hcHrRecords = prefs.hcHrRecords + 1
            publishCounts(context, prefs)
            BridgeLog.log(
                String.format(
                    Locale.US,
                    "→ Health Connect 기록: 심박 %d개 샘플 (누적 %d회 · %s~%s)",
                    plan.samples.size,
                    prefs.hcHrRecords,
                    HealthMapping.formatClock(plan.startMs),
                    HealthMapping.formatClock(plan.endMs)
                )
            )
            true
        } catch (e: Exception) {
            logFailure("심박", e)
            false
        }
    }

    suspend fun writeSpo2(context: Context, plan: Spo2Plan): Boolean {
        val permission = HealthPermission.getWritePermission(OxygenSaturationRecord::class)
        val client = readyClient(context, permission) ?: return false
        return try {
            val record = HealthConnectRecords.spo2Record(plan)
            client.insertRecords(listOf(record))
            val prefs = BridgePrefs(context)
            prefs.hcSpo2Records = prefs.hcSpo2Records + 1
            publishCounts(context, prefs)
            BridgeLog.log(
                String.format(
                    Locale.US,
                    "→ Health Connect 기록: SpO2 %.0f%% (누적 %d회)",
                    plan.percent, prefs.hcSpo2Records
                )
            )
            true
        } catch (e: Exception) {
            logFailure("SpO2", e)
            false
        }
    }

    suspend fun writeSteps(context: Context, plans: List<StepPlan>): Boolean {
        if (plans.isEmpty()) return false
        val permission = HealthPermission.getWritePermission(StepsRecord::class)
        val client = readyClient(context, permission) ?: return false
        return try {
            val records = HealthConnectRecords.stepsRecords(plans, version = System.currentTimeMillis())
            client.insertRecords(records)
            val prefs = BridgePrefs(context)
            prefs.hcStepRecords = prefs.hcStepRecords + plans.size
            publishCounts(context, prefs)
            BridgeLog.log(
                String.format(
                    Locale.US,
                    "→ Health Connect 기록: 걸음 %d구간 %d걸음 (누적 %d구간)",
                    plans.size, plans.sumOf { it.steps }.toInt(), prefs.hcStepRecords
                )
            )
            true
        } catch (e: Exception) {
            logFailure("걸음", e)
            false
        }
    }

    /** v4: 수면 세션(단계 포함) → SleepSessionRecord (clientRecordId upsert) */
    suspend fun writeSleep(context: Context, plans: List<SleepPlan>, version: Long): Boolean {
        if (plans.isEmpty()) return false
        val permission = HealthPermission.getWritePermission(SleepSessionRecord::class)
        val client = readyClient(context, permission) ?: return false
        return try {
            client.insertRecords(HealthConnectRecords.sleepSessionRecords(plans, version))
            val prefs = BridgePrefs(context)
            prefs.hcSleepRecords = prefs.hcSleepRecords + plans.size
            publishCounts(context, prefs)
            val totalMin = plans.sumOf { (it.endMs - it.startMs) / 60_000L }
            val stageCount = plans.sumOf { it.stages.size }
            BridgeLog.log(
                String.format(
                    Locale.US,
                    "→ Health Connect 기록: 수면 세션 %d개 (%d분 · 단계 %d개 · 누적 %d개)",
                    plans.size, totalMin, stageCount, prefs.hcSleepRecords
                )
            )
            true
        } catch (e: Exception) {
            logFailure("수면", e)
            false
        }
    }

    /** v4: HRV 이력 → HeartRateVariabilityRmssdRecord (clientRecordId upsert) */
    suspend fun writeHrv(context: Context, plans: List<HrvPlan>, version: Long): Boolean {
        if (plans.isEmpty()) return false
        val permission = HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class)
        val client = readyClient(context, permission) ?: return false
        return try {
            client.insertRecords(HealthConnectRecords.hrvRecords(plans, version))
            val prefs = BridgePrefs(context)
            prefs.hcHrvRecords = prefs.hcHrvRecords + plans.size
            publishCounts(context, prefs)
            val avg = plans.map { it.hrvMs }.average()
            BridgeLog.log(
                String.format(
                    Locale.US,
                    "→ Health Connect 기록: HRV %d개 (평균 %.1f ms · 누적 %d개)",
                    plans.size, avg, prefs.hcHrvRecords
                )
            )
            true
        } catch (e: Exception) {
            logFailure("HRV", e)
            false
        }
    }

    /** v4: 체온 이력 → BodyTemperatureRecord (clientRecordId upsert) */
    suspend fun writeTemperature(context: Context, plans: List<TemperaturePlan>, version: Long): Boolean {
        if (plans.isEmpty()) return false
        val permission = HealthPermission.getWritePermission(BodyTemperatureRecord::class)
        val client = readyClient(context, permission) ?: return false
        return try {
            client.insertRecords(HealthConnectRecords.temperatureRecords(plans, version))
            val prefs = BridgePrefs(context)
            prefs.hcTempRecords = prefs.hcTempRecords + plans.size
            publishCounts(context, prefs)
            val avg = plans.map { it.celsius }.average()
            BridgeLog.log(
                String.format(
                    Locale.US,
                    "→ Health Connect 기록: 체온 %d개 (평균 %.1f°C · 누적 %d개)",
                    plans.size, avg, prefs.hcTempRecords
                )
            )
            true
        } catch (e: Exception) {
            logFailure("체온", e)
            false
        }
    }

    /** v4: SpO2 이력 → OxygenSaturationRecord (clientRecordId upsert) */
    suspend fun writeSpo2History(context: Context, plans: List<Spo2HistoryPlan>, version: Long): Boolean {
        if (plans.isEmpty()) return false
        val permission = HealthPermission.getWritePermission(OxygenSaturationRecord::class)
        val client = readyClient(context, permission) ?: return false
        return try {
            client.insertRecords(HealthConnectRecords.spo2HistoryRecords(plans, version))
            val prefs = BridgePrefs(context)
            prefs.hcSpo2HistoryRecords = prefs.hcSpo2HistoryRecords + plans.size
            publishCounts(context, prefs)
            val avg = plans.map { it.percent }.average()
            BridgeLog.log(
                String.format(
                    Locale.US,
                    "→ Health Connect 기록: SpO2 이력 %d개 (평균 %.0f%% · 누적 %d개)",
                    plans.size, avg, prefs.hcSpo2HistoryRecords
                )
            )
            true
        } catch (e: Exception) {
            logFailure("SpO2 이력", e)
            false
        }
    }
}
