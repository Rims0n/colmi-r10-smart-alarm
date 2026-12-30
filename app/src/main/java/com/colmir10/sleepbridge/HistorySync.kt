package com.colmir10.sleepbridge

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * v4: R10에 저장된 이력(수면 · 체온 · SpO2 이력 · HRV 이력 · 심박 이력)을 읽어
 * 화면 로그에 남기고 Health Connect(→ 삼성 헬스)로 넘긴다.
 *
 * 유휴 상태(서비스 중지)에서만 버튼으로 실행한다. 링은 한 번에 연결 하나만 허용하므로
 * 호출자가 다른 작업(폴링 테스트·헬스 읽기·서비스)이 끝난 뒤에 부른다.
 *
 * 각 조회는 순서대로 하나씩, 정해진 시간 안에만 기다린다:
 *  - Big Data(수면 0x27 · 체온 0x25 · SpO2 0x2A): 첫 조각 6초, 조각마다 1.2초 연장.
 *    요청은 ha-colmi-ble(R09 실측) 형식 → 응답 없으면 Gadgetbridge 형식으로 한 번 더 시도.
 *  - HRV(0x39) · 심박(0x15): 첫 패킷 5초, 패킷마다 2초 연장.
 * 모든 응답은 첫 조각/패킷 hex 를 로그에 남겨, 펌웨어가 다르면 정확한 바이트를 보고 맞출 수 있게 한다.
 * 읽은 값은 범위 검증(심박 25~250, SpO2 70~100, 체온 30~42°C, HRV 1~200ms, 수면 단계 비어있지 않음)을
 * 통과한 것만, clientRecordId 를 붙여(재동기화해도 중복 없음) Health Connect 에 쓴다.
 */
object HistorySync {

    private val DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    private const val STEP_GAP_MS: Long = 400L
    private const val REQUEST_GAP_MS: Long = 350L

    private data class BigDataResult(
        val frames: List<BigDataFrame>,
        val request: ByteArray = ByteArray(0)
    )

    private fun formatDateTime(ms: Long): String =
        DATE_TIME_FORMAT.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

    /**
     * 이력 동기화 한 번. [onProgress] 는 진행 중 화면 갱신용(누적 줄 텍스트).
     *
     * v6: 기상 검증을 위해 읽은 결과를 콜백으로도 넘긴다 —
     * [onSleepSessions] 수면 세션(0x27) · [onHrvPlans] HRV(0x39, 30분 슬롯) ·
     * [onTemperaturePlans] 체온(0x25, 30분 슬롯). 기본값은 아무 것도 하지 않는다.
     * @return 결과 줄 목록 (화면 최종 표시용)
     */
    suspend fun run(
        context: Context,
        client: ColmiBleClient,
        toggles: HistoryToggles,
        onSleepSessions: (List<SleepSessionData>) -> Unit = {},
        onHrvPlans: (List<HrvPlan>) -> Unit = {},
        onTemperaturePlans: (List<TemperaturePlan>) -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): List<String> {
        val appContext = context.applicationContext
        val lines = ArrayList<String>()
        val prefs = BridgePrefs(appContext)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val now = System.currentTimeMillis()
        val hcOn = prefs.healthConnect
        val version = System.currentTimeMillis()

        fun line(text: String) {
            lines.add(text)
            BridgeLog.log("[이력] $text")
            onProgress(lines.joinToString("\n"))
        }
        val logger: (String) -> Unit = { text -> line(text) }

        if (!hcOn) line("참고: Health Connect 기록 스위치가 OFF — 링에서 읽어 표시만 하고 Health Connect에는 쓰지 않습니다")

        if (toggles.sleep) {
            onProgress((lines + "수면 이력(0x27) 읽는 중…").joinToString("\n"))
            syncSleep(client, appContext, hcOn, zone, today, now, version, logger, onSleepSessions)
            delay(STEP_GAP_MS)
        }
        if (toggles.temperature) {
            onProgress((lines + "체온 이력(0x25) 읽는 중…").joinToString("\n"))
            syncTemperature(client, appContext, hcOn, zone, today, now, version, logger, onTemperaturePlans)
            delay(STEP_GAP_MS)
        }
        if (toggles.spo2) {
            onProgress((lines + "SpO2 이력(0x2A) 읽는 중…").joinToString("\n"))
            syncSpo2History(client, appContext, hcOn, zone, today, now, version, logger)
            delay(STEP_GAP_MS)
        }
        if (toggles.hrv) {
            onProgress((lines + "HRV 이력(0x39) 읽는 중…").joinToString("\n"))
            syncHrv(client, appContext, hcOn, zone, today, now, version, logger, onHrvPlans)
            delay(STEP_GAP_MS)
        }
        if (toggles.heartRate) {
            onProgress((lines + "심박 이력(0x15) 읽는 중…").joinToString("\n"))
            // v8.9: 0x15 를 읽기 전에 0x16 심박 로그 기록 간격을 선택한 값으로 맞춘다
            syncHeartRateHistory(client, appContext, hcOn, zone, today, now, version, prefs.hrLogIntervalChoice, logger)
        }

        if (lines.isEmpty()) line("켜진 이력 항목이 없습니다")
        return lines
    }

    // ---------------------------------------------------------------------
    // Big Data 공통 — 요청 후보 2개를 차례로 시도하고, 해당 type 프레임만 돌려준다
    // ---------------------------------------------------------------------

    private suspend fun requestBigDataFrames(
        client: ColmiBleClient,
        type: Int,
        label: String,
        log: (String) -> Unit
    ): BigDataResult {
        for (req in ColmiHistory.bigDataRequestCandidates(type)) {
            log("$label 요청: ${ColmiHistory.hexPreview(req)}")
            val outcome = client.readBigData(req, onFirstChunk = { chunk ->
                log("$label 응답 첫 조각(${chunk.size}B): ${ColmiHistory.hexPreview(chunk)}")
            })
            when (outcome) {
                is BigDataReadOutcome.Frames -> {
                    val mine = outcome.frames.filter { it.type == type }
                    if (mine.isNotEmpty()) {
                        log(
                            "$label 응답: 프레임 ${outcome.frames.size}개 (조각 ${outcome.chunks}개 · " +
                                "CRC 불량 ${outcome.badCrc}개) — payload ${mine.sumOf { it.payload.size }}B"
                        )
                        return BigDataResult(mine, req)
                    }
                    val types = outcome.frames.joinToString(",") { String.format(Locale.US, "0x%02X", it.type) }
                    log("$label 응답 프레임 type 불일치($types) — 다음 요청 형식으로 재시도")
                }
                is BigDataReadOutcome.Unparsed -> {
                    log(
                        "$label 응답 조각 ${outcome.chunks}개를 받았지만 완성/CRC 통과 프레임 없음 " +
                            "(CRC 불량 ${outcome.badCrc}개) — 다음 요청 형식으로 재시도"
                    )
                }
                BigDataReadOutcome.NoService -> {
                    log("$label: 링에 Big Data 서비스(de5bf728…) 없음 — 이 항목은 건너뜁니다")
                    return BigDataResult(emptyList(), req)
                }
                BigDataReadOutcome.Timeout -> log("$label: 응답 없음 (첫 조각 6초 시간 초과)")
                BigDataReadOutcome.WriteFailed -> {
                    log("$label: 요청 쓰기 실패 — 건너뜁니다")
                    return BigDataResult(emptyList(), req)
                }
                BigDataReadOutcome.Disconnected -> {
                    log("$label: 연결이 끊겼습니다 — 건너뜁니다")
                    return BigDataResult(emptyList(), req)
                }
            }
            delay(REQUEST_GAP_MS)
        }
        return BigDataResult(emptyList())
    }

    // ---------------------------------------------------------------------
    // 1) 수면 0x27 → SleepSessionRecord
    // ---------------------------------------------------------------------

    private suspend fun syncSleep(
        client: ColmiBleClient,
        context: Context,
        hcOn: Boolean,
        zone: ZoneId,
        today: LocalDate,
        now: Long,
        version: Long,
        log: (String) -> Unit,
        onSleepSessions: (List<SleepSessionData>) -> Unit
    ) {
        val res = requestBigDataFrames(client, ColmiHistory.TYPE_SLEEP, "수면(0x27)", log)
        if (res.frames.isEmpty()) {
            log("수면: 기록 없음/응답 없음")
            return
        }
        val first = res.frames.first()
        log("수면 payload(${first.payload.size}B): ${ColmiHistory.hexPreview(first.payload, 64)}")

        val sessions = ArrayList<SleepSessionData>()
        for (f in res.frames) sessions.addAll(SleepHistoryParser.parse(f.payload, zone, today))
        if (sessions.isEmpty()) {
            log("수면: 기록 없음 (payload ${res.frames.sumOf { it.payload.size }}B)")
            return
        }
        val totalMin = sessions.sumOf { (it.endMs - it.startMs) / 60_000L }
        val stageCount = sessions.sumOf { it.stages.size }
        onSleepSessions(sessions)
        log("수면: 세션 ${sessions.size}개 · 총 ${totalMin}분 · 단계 ${stageCount}개")
        for (s in sessions.take(3)) {
            log("  · ${formatDateTime(s.startMs)} ~ ${formatDateTime(s.endMs)} (${(s.endMs - s.startMs) / 60_000L}분 · 단계 ${s.stages.size}개)")
        }
        val plans = HealthMapping.sleepPlans(sessions, zone, now)
        if (plans.isEmpty()) {
            log("수면: 저장할 수 있는 유효한 세션 없음 — 기록 생략")
            return
        }
        if (!hcOn) {
            log("수면: Health Connect 기록 스위치 OFF — 기록 생략 (세션 ${plans.size}개 파싱됨)")
            return
        }
        HealthConnectWriter.writeSleep(context, plans, version)
    }

    // ---------------------------------------------------------------------
    // 2) 체온 0x25 → BodyTemperatureRecord
    // ---------------------------------------------------------------------

    private suspend fun syncTemperature(
        client: ColmiBleClient,
        context: Context,
        hcOn: Boolean,
        zone: ZoneId,
        today: LocalDate,
        now: Long,
        version: Long,
        log: (String) -> Unit,
        onPlans: (List<TemperaturePlan>) -> Unit
    ) {
        val res = requestBigDataFrames(client, ColmiHistory.TYPE_TEMPERATURE, "체온(0x25)", log)
        if (res.frames.isEmpty()) {
            log("체온: 기록 없음/응답 없음")
            return
        }
        val first = res.frames.first()
        log("체온 payload(${first.payload.size}B): ${ColmiHistory.hexPreview(first.payload, 64)}")

        val days = res.frames.flatMap { TemperatureHistoryParser.parse(it.payload) }
        val samples = days.flatMap { it.samples }
        if (samples.isEmpty()) {
            log("체온: 기록 없음 (payload ${res.frames.sumOf { it.payload.size }}B)")
            return
        }
        val minC = samples.minOf { it.celsius }
        val maxC = samples.maxOf { it.celsius }
        log(String.format(Locale.US, "체온: %d개 슬롯 · %.1f~%.1f°C (하루 %d일분)", samples.size, minC, maxC, days.size))

        val plans = HealthMapping.temperaturePlans(days, zone, today, now)
        if (plans.isEmpty()) {
            log("체온: 저장할 수 있는 유효한 값 없음 — 기록 생략")
            return
        }
        onPlans(plans)
        if (!hcOn) {
            log("체온: Health Connect 기록 스위치 OFF — 기록 생략 (값 ${plans.size}개 파싱됨)")
            return
        }
        HealthConnectWriter.writeTemperature(context, plans, version)
    }

    // ---------------------------------------------------------------------
    // 3) SpO2 이력 0x2A → OxygenSaturationRecord
    // ---------------------------------------------------------------------

    private suspend fun syncSpo2History(
        client: ColmiBleClient,
        context: Context,
        hcOn: Boolean,
        zone: ZoneId,
        today: LocalDate,
        now: Long,
        version: Long,
        log: (String) -> Unit
    ) {
        val res = requestBigDataFrames(client, ColmiHistory.TYPE_SPO2, "SpO2 이력(0x2A)", log)
        if (res.frames.isEmpty()) {
            log("SpO2 이력: 기록 없음/응답 없음")
            return
        }
        val first = res.frames.first()
        log("SpO2 이력 payload(${first.payload.size}B): ${ColmiHistory.hexPreview(first.payload, 64)}")

        val samples = res.frames.flatMap { Spo2HistoryParser.parse(it.payload) }
        if (samples.isEmpty()) {
            log("SpO2 이력: 기록 없음 (payload ${res.frames.sumOf { it.payload.size }}B)")
            return
        }
        val avg = samples.map { it.percent }.average()
        log(String.format(Locale.US, "SpO2 이력: %d개 시간대 · 평균 %.0f%%", samples.size, avg))

        val plans = HealthMapping.spo2HistoryPlans(samples, zone, today, now)
        if (plans.isEmpty()) {
            log("SpO2 이력: 저장할 수 있는 유효한 값 없음 — 기록 생략")
            return
        }
        if (!hcOn) {
            log("SpO2 이력: Health Connect 기록 스위치 OFF — 기록 생략 (값 ${plans.size}개 파싱됨)")
            return
        }
        HealthConnectWriter.writeSpo2History(context, plans, version)
    }

    // ---------------------------------------------------------------------
    // 4) HRV 이력 0x39 → HeartRateVariabilityRmssdRecord
    // ---------------------------------------------------------------------

    private suspend fun syncHrv(
        client: ColmiBleClient,
        context: Context,
        hcOn: Boolean,
        zone: ZoneId,
        today: LocalDate,
        now: Long,
        version: Long,
        log: (String) -> Unit,
        onPlans: (List<HrvPlan>) -> Unit
    ) {
        log("HRV 이력(0x39) 요청: ${ColmiHistory.hexPreview(ColmiHistory.hrvHistoryRequest(0))}")
        val r = client.readHrvHistory(daysAgo = 0, onFirstPacket = { p ->
            log("HRV 응답 첫 패킷(${p.size}B): ${ColmiHistory.hexPreview(p)}")
        })
        when (r) {
            is HistoryBurst.Done -> {
                val values = r.data.values
                val nonZero = values.count { it > 0 }
                log("HRV: 슬롯 ${values.size}개 중 값 ${nonZero}개 (30분 간격 · 오늘)")
                val plans = HealthMapping.hrvPlans(values, today, zone, now)
                if (plans.isEmpty()) {
                    log("HRV: 저장할 수 있는 유효한 값 없음 — 기록 생략")
                    return
                }
                onPlans(plans)
                val avg = plans.map { it.hrvMs }.average()
                log(String.format(Locale.US, "HRV: 유효 %d개 · 평균 %.1f ms", plans.size, avg))
                if (!hcOn) {
                    log("HRV: Health Connect 기록 스위치 OFF — 기록 생략")
                    return
                }
                HealthConnectWriter.writeHrv(context, plans, version)
            }
            HistoryBurst.NoData -> log("HRV: 기록 없음 (링이 빈 응답 0xFF)")
            HistoryBurst.Timeout -> log("HRV: 응답 없음/시간 초과")
            HistoryBurst.WriteFailed -> log("HRV: 요청 쓰기 실패")
            HistoryBurst.Disconnected -> log("HRV: 연결이 끊겼습니다")
        }
    }

    // ---------------------------------------------------------------------
    // 5) 심박 이력 0x15 → HeartRateRecord (하루치 시리즈, clientRecordId upsert)
    // ---------------------------------------------------------------------

    private suspend fun syncHeartRateHistory(
        client: ColmiBleClient,
        context: Context,
        hcOn: Boolean,
        zone: ZoneId,
        today: LocalDate,
        now: Long,
        version: Long,
        hrLogChoice: HrLogIntervalChoice,
        log: (String) -> Unit
    ) {
        // v8.9: 먼저 링의 0x16 심박 로그 설정을 선택한 간격으로 맞춘다(read-modify-write).
        //       이 단계가 실패·무응답이어도 로그만 남기고 아래 0x15 심박 이력 읽기는 그대로 진행한다.
        val hrLogSettings = applyHrLogInterval(client, hrLogChoice, log)

        log("심박 이력(0x15) 요청($today): ${ColmiHistory.hexPreview(ColmiHistory.hrHistoryRequest(today))}")
        val r = client.readHrHistory(today, onFirstPacket = { p ->
            log("심박 이력 응답 첫 패킷(${p.size}B): ${ColmiHistory.hexPreview(p)}")
        })
        when (r) {
            is HistoryBurst.Done -> {
                val done = r.data
                val nonZero = done.values.count { it > 0 }
                log("심박 이력: 슬롯 ${done.values.size}개 중 값 ${nonZero}개 (간격 ${done.rangeMinutes}분)")
                val plan = HealthMapping.hrHistoryPlan(done.values, done.rangeMinutes, today, zone, now)
                if (plan == null) {
                    log("심박 이력: 저장할 수 있는 유효한 값 없음 — 기록 생략")
                    return
                }
                log("심박 이력: 유효 샘플 ${plan.samples.size}개 (${formatDateTime(plan.startMs)} ~ ${formatDateTime(plan.endMs)})")
                if (!hcOn) {
                    log("심박 이력: Health Connect 기록 스위치 OFF — 기록 생략")
                    return
                }
                HealthConnectWriter.writeHeartRate(context, plan)
            }
            HistoryBurst.NoData -> {
                log("심박 이력: 기록 없음 (링이 빈 응답 0xFF)")
                // v8.6: 일일 심박 이력 0x15가 0xFF면 링의 0x16 심박 로그 설정을 확인한다 —
                //       링의 기록(켜짐) 바이트가 꺼져 있으면 링이 주기 심박을 저장하지 않아 항상 "no data" 이고,
                //       켜져 있으면 그냥 아직 기록이 없다는 뜻이다 (ha-colmi-ble switch.py).
                // v8.9: 0x16 확인·쓰기는 위 applyHrLogInterval 에서 이미 했으므로 최종 상태만 안내한다.
                log(HrLogIntervalPolicy.statusAfterNoData(hrLogSettings))
            }
            HistoryBurst.Timeout -> log("심박 이력: 응답 없음/시간 초과")
            HistoryBurst.WriteFailed -> log("심박 이력: 요청 쓰기 실패")
            HistoryBurst.Disconnected -> log("심박 이력: 연결이 끊겼습니다")
        }
    }

    /**
     * v8.9: 동기화할 때마다 링의 `0x16` 심박 로그 설정을 읽어 선택한 간격으로 맞춘다 (read-modify-write).
     *
     *  - 선택지 `5분` / `10분` / `30분`: 꺼져 있거나 간격이 다르면 `enabled = true` + 원하는 간격으로 쓰고
     *    (읽은 extra 4바이트 echo 유지 — ha-colmi-ble hr_settings_packet), 350ms 뒤 재조회해 실제 반영값을
     *    로그로 남긴다 (`0x16 심박 간격: 30분 → 5분 반영 확인`). 이미 켜짐 + 같은 간격이면 쓰기 생략.
     *  - `링 값 유지`: 켜져 있으면 기존 간격을 건드리지 않고(쓰기 생략), 꺼져 있을 때만 v8.6 처럼 켠다.
     *  - 응답 없음 · 쓰기 실패 · 예외는 로그만 남기고 넘어간다 — 나머지 수면·심박·SpO2·HRV·체온 동기화를 막지 않는다.
     *
     * @return 이번 동기화 뒤 링의 최종 0x16 상태 (응답을 못 받았으면 null)
     */
    private suspend fun applyHrLogInterval(
        client: ColmiBleClient,
        choice: HrLogIntervalChoice,
        log: (String) -> Unit
    ): HrLogSettings? {
        return try {
            log("심박 로그 설정(0x16) 확인: ${ColmiHistory.hexPreview(ColmiHealth.HR_LOG_SETTINGS_READ)}")
            val current = client.readHrLogSettings(onFirstPacket = { p ->
                log("심박 로그 설정 응답: ${ColmiHistory.hexPreview(p)}")
            })
            if (current == null) {
                log(HrLogIntervalPolicy.responseMissingMessage())
                null
            } else {
                when (val action = HrLogIntervalPolicy.plan(current, choice)) {
                    is HrLogIntervalAction.Skip -> {
                        log(action.message)
                        current
                    }
                    is HrLogIntervalAction.Write -> {
                        log(action.message)
                        val ok = client.writeHrLogSettings(
                            current,
                            enabled = true,
                            intervalMinutes = action.targetIntervalMinutes
                        )
                        if (!ok) {
                            log(HrLogIntervalPolicy.writeFailedMessage())
                            current
                        } else {
                            delay(REQUEST_GAP_MS)
                            val after = client.readHrLogSettings()
                            when {
                                after == null -> {
                                    log(HrLogIntervalPolicy.confirmUnavailableMessage(action.targetIntervalMinutes))
                                    current
                                }
                                after.enabled && after.intervalMinutes == action.targetIntervalMinutes -> {
                                    log(HrLogIntervalPolicy.appliedMessage(current, after))
                                    after
                                }
                                else -> {
                                    log(HrLogIntervalPolicy.mismatchMessage(current, action.targetIntervalMinutes, after))
                                    after
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("심박 로그 설정(0x16): 처리 중 오류 ${e.javaClass.simpleName} — 건너뜁니다 (다른 이력 동기화는 계속)")
            null
        }
    }
}
