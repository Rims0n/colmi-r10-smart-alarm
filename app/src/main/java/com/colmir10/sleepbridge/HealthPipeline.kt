package com.colmir10.sleepbridge

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * R10에서 배터리·심박·SpO2·걸음을 읽어 화면 상태(BridgeLog) · Health Connect(→ 삼성 헬스) 로 넘기는 공통 파이프라인.
 * 감시 중에는 RingPoller 가, 유휴 중에는 MainActivity 의 '지금 읽기' 버튼이 같은 함수를 부른다.
 *
 * 어떤 실패가 나도 예외를 밖으로 던지지 않는다 (스마트 알람 감시를 끊지 않기 위해).
 */
object HealthPipeline {

    const val HR_NEEDED_SAMPLES: Int = 3
    const val HR_MAX_DURATION_MS: Long = 35_000L

    /** v8.5: 심박 시작 `69 01 01` 뒤 이 시간 동안 `0x69` 프레임이 하나도 없으면 `69 01 00`(QRing SDK)으로 재시도 */
    const val HR_SILENCE_RETRY_MS: Long = 6_000L

    const val SPO2_NEEDED_SAMPLES: Int = 3
    const val SPO2_MAX_DURATION_MS: Long = 35_000L

    /** SpO2 시작 바이트 0x25에 아무 프레임도 없으면 이만큼 기다렸다 0x01로 재시도 */
    const val SPO2_SILENCE_RETRY_MS: Long = 12_000L

    private fun failureReason(code: Int?): String = when (code) {
        1 -> "링 오류 1 (착용 위치/접촉 확인)"
        2 -> "링 오류 2 (측정값 없음 — 착용 중인지 확인)"
        null -> "응답 없음/유효한 값 없음"
        else -> "링 오류 코드 $code"
    }

    /** 0x03 배터리 조회 → 화면 상태 갱신 + 로그 */
    suspend fun readBattery(context: Context, client: ColmiBleClient): BatteryInfo? {
        return try {
            val info = client.readBattery()
            if (info == null) {
                BridgeLog.log("배터리: 응답 없음")
                null
            } else {
                val now = System.currentTimeMillis()
                BridgeLog.setRingBattery(RingBatteryState(info.level, info.charging, now))
                BridgeLog.log("배터리: ${HealthMapping.batteryText(info.level, info.charging)}")
                info
            }
        } catch (e: Exception) {
            BridgeLog.log("배터리 조회 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            null
        }
    }

    /**
     * 0x69 type 1 실시간 심박 측정 (측정 중 링 LED 켜짐, 기본 최대 35초).
     * 성공하면 화면 상태와 Health Connect(HeartRateRecord)로 넘긴다.
     *
     * v6: [maxDurationMs] 를 줄여 부를 수 있다.
     * v8.2: 스마트 알람 모드는 20초 제한([HrMeasurePolicy.SMART_MAX_DURATION_MS])으로 늘리고,
     *       첫 시도가 빈 값이면 0x6A 정지로 깨끗이 끝낸 뒤 [maxAttempts] 만큼 다시 시도한다.
     *       시도가 빈 값으로 끝나면 링이 실제로 보낸 패킷 요약([RealtimeFrameTrace])을 함께 남긴다.
     * v8.5: `0x1E 0x03` 조회(→ `0x9E` 회신)를 1초마다 보내고, 값이 1개 들어와도 계속 조회한다.
     *       35초 한 번 시도로 웜업(~25초)을 넘긴다([HrMeasurePolicy]). `0x69` 프레임이 6초간 없으면
     *       `69 01 00`(QRing SDK)으로 다시 시작해 본다.
     */
    suspend fun measureHeartRate(
        context: Context,
        client: ColmiBleClient,
        maxDurationMs: Long = HR_MAX_DURATION_MS,
        maxAttempts: Int = 1,
        retryGapMs: Long = 0L
    ): List<Int> {
        val appContext = context.applicationContext
        // v8.6: RAW 스트림(A1 04 04)이 돌고 있으면 0x69 세션을 시작하지 않는다 (R10 웨지 방지)
        if (client.rawStreamActive) {
            BridgeLog.log("심박 측정 건너뜀 — RAW 스트림이 실행 중입니다 (0x69 시작 금지 · RAW 스트림을 먼저 정지해야 함)")
            return emptyList()
        }
        return try {
            val attempts = maxAttempts.coerceAtLeast(1)
            BridgeLog.log(
                "심박 측정 시작 (최대 ${maxDurationMs / 1000}초" +
                    (if (attempts > 1) " · 최대 ${attempts}회 시도" else "") +
                    " · 측정 중 링 LED 켜짐)"
            )
            var attempt = 0
            while (attempt < attempts) {
                attempt++
                val result = client.measureRealTime(
                    type = ColmiHealth.RT_TYPE_HEART_RATE,
                    // v8.5: 0x01 먼저, 프레임이 6초간 없으면 QRing/Oudmon SDK의 0x00(`69 01 00`)으로 재시도
                    startSubtypes = listOf(ColmiHealth.RT_ACTION_START, ColmiHealth.RT_HR_START_VENDOR),
                    neededSamples = HR_NEEDED_SAMPLES,
                    maxDurationMs = maxDurationMs,
                    silenceRetryMs = HR_SILENCE_RETRY_MS,
                    hrQueryEnabled = true,
                    onLog = { BridgeLog.log("심박: $it") }
                )
                if (result.values.isNotEmpty()) {
                    val lastValue = result.values.last()
                    val lastAt = result.sampleWallTimesMs.lastOrNull() ?: System.currentTimeMillis()
                    BridgeLog.setLatestHr(MetricValue(lastValue, lastAt))
                    BridgeLog.log("심박: ${result.values.joinToString("/")} bpm → $lastValue bpm")

                    if (BridgePrefs(appContext).healthConnect) {
                        val plan = HealthMapping.heartRatePlan(result.sampleWallTimesMs, result.values)
                        if (plan != null) HealthConnectWriter.writeHeartRate(appContext, plan)
                    }
                    return result.values
                }
                val attemptLabel = if (attempts > 1) " (${attempt}/${attempts}회차)" else ""
                BridgeLog.log(
                    "심박: 값 없음$attemptLabel — ${failureReason(result.errorCode)} · 패킷 ${result.trace.summary()}"
                )
                if (!HrMeasurePolicy.shouldRetry(attempt, attempts, result.values.size, client.isConnected)) break
                BridgeLog.log("심박: 정지 패킷 확인됨 — ${retryGapMs}ms 뒤 깨끗이 다시 시도합니다")
                if (retryGapMs > 0L) delay(retryGapMs)
            }
            emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BridgeLog.log("심박 측정 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            emptyList()
        }
    }

    /**
     * 0x69 type 3 실시간 SpO2 측정 (측정 중 링 LED 켜짐, 최대 40초 × 최대 2회 시도).
     * 시작 바이트는 QRing 앱이 쓰는 0x25 를 먼저, 12초 동안 아무 응답이 없으면 tahnok 방식 0x01 로 재시도한다.
     */
    suspend fun measureSpo2(context: Context, client: ColmiBleClient): Int? {
        val appContext = context.applicationContext
        if (client.rawStreamActive) {
            BridgeLog.log("SpO2 측정 건너뜀 — RAW 스트림이 실행 중입니다 (0x69 시작 금지)")
            return null
        }
        return try {
            BridgeLog.log("SpO2 측정 시작 (최대 ${SPO2_MAX_DURATION_MS / 1000}초 · 측정 중 링 LED 켜짐)")
            val result = client.measureRealTime(
                type = ColmiHealth.RT_TYPE_SPO2,
                startSubtypes = listOf(ColmiHealth.RT_VENDOR_START, ColmiHealth.RT_ACTION_START),
                neededSamples = SPO2_NEEDED_SAMPLES,
                maxDurationMs = SPO2_MAX_DURATION_MS,
                silenceRetryMs = SPO2_SILENCE_RETRY_MS,
                hrQueryEnabled = false,
                onLog = { BridgeLog.log("SpO2: $it") }
            )
            if (result.values.isEmpty()) {
                BridgeLog.log("SpO2: 값 없음 — ${failureReason(result.errorCode)} · 패킷 ${result.trace.summary()}")
                return null
            }
            val percent = HealthMapping.median(result.values) ?: return null
            val lastAt = result.sampleWallTimesMs.lastOrNull() ?: System.currentTimeMillis()
            BridgeLog.setLatestSpo2(MetricValue(percent, lastAt))
            BridgeLog.log(
                String.format(
                    Locale.US,
                    "SpO2: %s%% → 중앙값 %d%% (시작 바이트 0x%02X)",
                    result.values.joinToString("/"),
                    percent,
                    result.startSubtypeUsed ?: 0
                )
            )

            if (BridgePrefs(appContext).healthConnect) {
                val plan = HealthMapping.spo2Plan(percent, lastAt)
                if (plan != null) HealthConnectWriter.writeSpo2(appContext, plan)
            }
            percent
        } catch (e: Exception) {
            BridgeLog.log("SpO2 측정 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            null
        }
    }

    /**
     * 0x43 오늘 걸음 조회 (15분 구간). 화면 상태를 갱신하고, 링 날짜가 오늘인 구간을
     * Health Connect StepsRecord(15분 구간, upsert)로 기록한다.
     */
    suspend fun readSteps(context: Context, client: ColmiBleClient): List<ColmiHealth.StepsSlot>? {
        val appContext = context.applicationContext
        return try {
            val slots = client.readTodaySteps()
            if (slots == null) {
                BridgeLog.log("걸음: 응답 없음")
                return null
            }
            if (slots.isEmpty()) {
                BridgeLog.log("걸음: 오늘 기록 없음")
                return emptyList()
            }
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val totals = HealthMapping.sumStepsForDate(slots, today)
            val now = System.currentTimeMillis()
            if (totals.slots > 0) {
                BridgeLog.setStepsToday(
                    StepsTodayState(totals.steps, totals.calories, totals.distanceM, totals.slots, now, totals.caloriesKcal)
                )
                BridgeLog.log(
                    String.format(
                        Locale.US,
                        "걸음: 오늘 %,d걸음 · %.1f kcal · %.2f km (%d구간)",
                        totals.steps, totals.caloriesKcal, totals.distanceM / 1000.0, totals.slots
                    )
                )
            } else {
                val first = slots.first()
                BridgeLog.log(
                    String.format(
                        Locale.US,
                        "걸음: 링 날짜(%04d-%02d-%02d)가 오늘(%s)과 달라 화면·기록에서 제외",
                        first.year, first.month, first.day, today.toString()
                    )
                )
            }

            if (BridgePrefs(appContext).healthConnect) {
                val plans = HealthMapping.stepPlans(slots, zone, today)
                if (plans.isNotEmpty()) HealthConnectWriter.writeSteps(appContext, plans)
            }
            slots
        } catch (e: Exception) {
            BridgeLog.log("걸음 조회 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            null
        }
    }
}
