package com.colmir10.sleepbridge

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * R10 연결 · 0xA1 0x03 단발 폴링 · 자동 재연결 루프.
 * 워크스페이스의 colmi-r10-smart-alarm/colmi_r10_alarm.py RingPoller 를 포팅한 것.
 *
 *  - 연결 타임아웃 45초, 최소 폴링 간격 120ms, 응답 타임아웃 1초
 *  - 응답 10회 연속 없음 또는 링크 드롭 → 재연결
 *  - backoff 1.5초 시작, ×1.7, 최대 15초 (연결+알림 구독에 성공하면 초기화)
 *
 * 이 함수는 호출한 코루틴 스코프에서 끝날 때까지 계속 돈다 (취소로만 종료).
 *
 * v3: healthToggles 가 켜져 있으면 가속도 폴링 사이사이에 배터리(0x03) · 걸음(0x43) ·
 * 심박(0x69 type 1) · SpO2(0x69 type 3)를 정해진 간격으로 하나씩 조회한다.
 * (가속도 폴링과 섞이지 않도록 같은 루프에서 순서대로 실행한다)
 *
 * v8.6: 기상 창 안에서는 실험적 RAW 스트림(`A1 04 04`)을 주 움직임 신호로 쓴다(토글 기본 ON → v8.7 기본 OFF).
 *  - `HR_THEN_RAW`: 창 시작에 `0x69` 심박 1회 → 정지(0x6A) 확인 → 800ms 대기 → `A1 04 04` → 창 끝까지 연속 스트림.
 *  - `RAW_ONLY`: 창 시작부터 바로 `A1 04 04`.
 *  - `POLL_ONLY`: RAW OFF · 창 전 밤새 기준선 구간 · RAW 실패/끊김 폴백 → 기존 `0xA1 0x03` 단발 폴링.
 *  - RAW 가 도는 동안에는 `0x69` 를 절대 시작하지 않는다 ([RawStreamPolicy.canStartHrSession] + 클라이언트 가드).
 */
class RingPoller(
    context: Context,
    val address: String,
    private val log: (String) -> Unit,
    private val onSample: (AccelSample) -> Unit,
    private val healthToggles: () -> HealthToggles = { HealthToggles.ALL_OFF },
    /** v6: 첫 심박 측정 지연(밀리초) — 스마트 알람 모드는 기본값보다 짧게 기동한다 */
    private val hrFirstDelayMs: Long = HealthSchedule.HR_FIRST_DELAY_MS,
    /** v6: 심박 재측정 간격을 호출 시점마다 정한다 (기본은 고정 5분) */
    private val hrIntervalProvider: () -> Long = { HealthSchedule.HR_INTERVAL_MS },
    /** v6: 심박 한 번 측정의 최대 시간 (기본 35초, 스마트 알람 모드는 v8.2부터 20초) */
    private val hrMeasureMaxDurationMs: Long = HealthPipeline.HR_MAX_DURATION_MS,
    /** v8.2: 심박 한 번 측정의 최대 시도 횟수 (1 = 재시도 없음). 스마트 알람 모드는 2 */
    private val hrMeasureMaxAttempts: Int = 1,
    /** v8.2: 재시도 전 대기 (정지 패킷 0x6A 뒤) */
    private val hrMeasureRetryGapMs: Long = 0L,
    /** v8.6 → v8.7: 실험적 RAW 스트림 사용 (prefs.rawStreamEnabled, 기본 OFF) */
    private val rawStreamEnabled: () -> Boolean = { false },
    /** v8.6: 심박수도 같이 보기 (prefs.hrWithRaw, 기본 ON) */
    private val hrWithRaw: () -> Boolean = { false },
    /** v8.6: 지금 기상 창 안인지 — RAW 스트림은 창 안에서만 켠다 */
    private val inWindowProvider: () -> Boolean = { true },
    /** v8.6: RAW 스트림 상태 변화 (true = A1 04 04 시작 성공 · 첫 샘플, false = 정지 성공·끊김) */
    private val onRawStreamState: (Boolean) -> Unit = {}
) {
    private val appContext = context.applicationContext

    var samples: Long = 0L
        private set
    var timeouts: Long = 0L
        private set
    var connects: Long = 0L
        private set
    var connectFailures: Long = 0L
        private set
    var drops: Long = 0L
        private set
    var lastError: String? = null
        private set

    @Volatile
    var connected: Boolean = false
        private set

    var lastSample: AccelSample? = null
        private set

    private var firstSampleElapsed: Long = -1L
    private var lastSampleElapsed: Long = -1L

    // ---- v8.6: RAW 스트림 상태 (이 RingPoller = 이번 스마트 알람 세션 동안 유지) ----

    /**
     * v8.6: 폴러가 종료(취소)될 때 RAW 스트림을 재부팅(08 01)으로 best-effort 정지할지.
     * 기본 false — 기상 알람 발동·목표 도달로 끝날 때는 기상 완료 자동 동기화를 먼저 시도한 뒤 그쪽에서 정지한다.
     * 사용자가 알림 '중지'로 완전히 끝낼 때나 자동 동기화가 OFF 일 때만 서비스가 true 로 둔다.
     */
    @Volatile
    var stopRawOnExit: Boolean = false

    /** v8.6: 이번 창에서 0x69 심박 1회 측정을 마쳤는지 (재연결이 있어도 유지 — 창 시작 1회만) */
    private var hrMeasuredForWindow: Boolean = false

    /** v8.6: RAW 시작 실패·스트림 중 끊김·무응답 → 남은 창은 단발 폴링 폴백 (재연결이 있어도 유지) */
    private var rawFallbackForWindow: Boolean = false

    // ---- v5: 추적 종료 자동 이력 동기화로 BLE 연결을 넘겨줄 때 사용 ----

    private val handoffRequested = AtomicBoolean(false)
    private val handoffAborted = AtomicBoolean(false)
    private val handoffDeferred = CompletableDeferred<ColmiBleClient?>()
    private val handoffLock = Any()
    @Volatile
    private var handedOffClient: ColmiBleClient? = null

    /**
     * v5: 폴링 루프를 **연결을 닫지 않고** 정상 종료시키고, 지금 연결된 클라이언트를 돌려준다.
     * 돌려받은 클라이언트는 호출자가 close()까지 책임진다 (run()의 finally는 닫지 않는다).
     * 타임아웃 안에 넘겨주지 못하면 null — 이후 호출자가 stopPoller()로 정리한다.
     */
    suspend fun handoffConnection(timeoutMs: Long = AutoSyncPolicy.HANDOFF_WAIT_MS): ColmiBleClient? {
        handoffRequested.set(true)
        val handed = withTimeoutOrNull(timeoutMs) { handoffDeferred.await() }
        if (handed != null) return handed
        return synchronized(handoffLock) { handedOffClient }
    }

    /**
     * v5: [handoffConnection] 대기를 취소할 때 정리한다.
     * 아직 넘겨주지 않았으면 넘기지 않게 막고(폴러가 스스로 닫는다), 이미 넘어왔으면 여기서 닫는다.
     */
    fun abortHandoff() {
        handoffAborted.set(true)
        handoffRequested.set(true)
        val handed = synchronized(handoffLock) {
            val c = handedOffClient
            handedOffClient = null
            c
        }
        try {
            handed?.close()
        } catch (_: Exception) {
        }
        handoffDeferred.complete(null)
    }

    /** 실측 샘플레이트 (샘플 간 경과 시간 기준) */
    fun effectiveHz(): Double {
        if (samples < 2 || firstSampleElapsed < 0 || lastSampleElapsed <= firstSampleElapsed) return 0.0
        return (samples - 1).toDouble() * 1000.0 / (lastSampleElapsed - firstSampleElapsed).toDouble()
    }

    suspend fun run() {
        var backoff = ColmiProtocol.BACKOFF_INITIAL_MS

        try {
            while (currentCoroutineContext().isActive) {
                if (handoffRequested.get()) {
                    // v5: 아직 연결돼 있지 않으면 바로 양보한다 — 자동 동기화가 새로 연결한다
                    handoffDeferred.complete(null)
                    return
                }
                val client = ColmiBleClient(appContext, address, log)
                var handedOff = false
                try {
                    val t0 = SystemClock.elapsedRealtime()
                    log("연결 시도: $address (타임아웃 ${ColmiProtocol.CONNECT_TIMEOUT_MS / 1000}초 — 유휴 R10은 20~40초 걸릴 수 있음)")
                    if (client.connect()) {
                        connects++
                        connected = true
                        backoff = ColmiProtocol.BACKOFF_INITIAL_MS
                        log("연결됨 (${SystemClock.elapsedRealtime() - t0}ms) — 알림 구독 완료, 0xA1 0x03 폴링 시작")
                        pollSession(client)
                        connected = false
                        if (handoffRequested.get()) {
                            // v5: 추적 종료 자동 동기화에 연결을 넘긴다 (close() 금지 — 그대로 이어 쓴다)
                            if (client.isConnected && !handoffAborted.get()) {
                                handedOff = true
                                log("자동 이력 동기화에 BLE 연결을 넘김 (연결 유지)")
                                synchronized(handoffLock) {
                                    handedOffClient = client
                                    handoffDeferred.complete(client)
                                }
                            } else {
                                handoffDeferred.complete(null)
                            }
                            return
                        }
                        if (currentCoroutineContext().isActive) {
                            drops++
                            lastError = client.lastError ?: lastError ?: "링크 끊김"
                            log("링크가 끊겨 재연결로 넘어갑니다 (드롭 ${drops}회: $lastError)")
                        }
                    } else {
                        connectFailures++
                        lastError = client.lastError ?: "연결 실패"
                        log("연결 실패: $lastError")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e.message ?: e.javaClass.simpleName
                    log("폴링 오류: $lastError")
                    if (client.isConnected) drops++ else connectFailures++
                } finally {
                    connected = false
                    if (!handedOff) {
                        // v8.6: RAW 스트림이 켜진 채로 연결을 닫아야 하면 재부팅(08 01)으로 best-effort 정지.
                        // (기상 알람 발동·목표 도달 종료(stopRawOnExit=false)는 기상 완료 자동 동기화를 먼저 시도한 뒤
                        //  그쪽에서 정지한다 — 동기화가 먼저, RAW 정지는 그 다음)
                        if (client.rawStreamActive && stopRawOnExit) {
                            withContext(NonCancellable) {
                                log("RAW 스트림 정지 시도 — 실패하면 링이 충전 전까지 BLE 불통일 수 있음")
                                val stopped = client.stopRawStreamBestEffort()
                                if (stopped) {
                                    onRawStreamState(false)
                                    log("RAW 스트림 정지(재부팅 08 01) 전송 완료")
                                } else {
                                    log("RAW 스트림 정지 전송 실패 — 링이 충전 전까지 BLE 불통일 수 있음")
                                }
                            }
                        }
                        client.close()
                    }
                }

                if (!currentCoroutineContext().isActive) break
                log(String.format(Locale.US, "%.1f초 후 재연결 시도", backoff / 1000.0))
                delay(backoff)
                backoff = (backoff * 17L / 10L).coerceAtMost(ColmiProtocol.BACKOFF_MAX_MS)
            }
        } finally {
            // 아직 넘겨주지 못한 대기자를 깨운다 (이미 넘겼으면 complete는 false)
            handoffDeferred.complete(null)
        }
    }

    private suspend fun pollSession(client: ColmiBleClient) {
        var misses = 0
        var lastStatusLog = SystemClock.elapsedRealtime()
        // v8.5: 이번 연결의 첫 0xA1 0x03 원본 hex 1회 로그 + 고유 1개(고정값) 경고 1회
        var loggedAccelHex = false
        var loggedFrozenWarning = false

        // v3: 헬스 데이터 조회 스케줄 (연결 세션 시작 기준)
        val sessionStart = SystemClock.elapsedRealtime()
        var nextBatteryAt = sessionStart + HealthSchedule.BATTERY_FIRST_DELAY_MS
        var nextStepsAt = sessionStart + HealthSchedule.STEPS_FIRST_DELAY_MS
        var nextHrAt = sessionStart + hrFirstDelayMs
        var nextSpo2At = sessionStart + HealthSchedule.SPO2_FIRST_DELAY_MS

        // v8.6: 이번 연결의 RAW 스트림 상태
        var rawStreaming = false      // 첫 샘플 수신 후 — 창 끝까지 연속 유지 (끄지 않는다)
        var rawStartPending = false   // A1 04 04 전송 후 첫 샘플 대기 중
        var rawStartAt = 0L
        var lastRawSampleAt = 0L
        var rawPreflightDone = false
        var lastRawDiagAt = 0L
        var rawTotal = 0L
        val rawDiagAcc = EpochAccumulator()

        while (currentCoroutineContext().isActive && !handoffRequested.get()) {
            // ---- v8.6: 기상 창 안 움직임 방식 — HR 먼저 → RAW / RAW 바로 / 폴링 ----
            val inWindowNow = inWindowProvider()
            val rawEnabledNow = rawStreamEnabled()
            val hrWithRawNow = hrWithRaw()
            val mode = RawStreamPolicy.modeFor(inWindowNow, rawEnabledNow, hrWithRawNow)
            val step = RawStreamPolicy.nextStep(
                mode = mode,
                rawActive = rawStreaming || rawStartPending,
                hrDoneForWindow = hrMeasuredForWindow,
                fallbackToPolling = rawFallbackForWindow
            )

            if (step == WakeMotionStep.MEASURE_HR_THEN_RAW || step == WakeMotionStep.START_RAW) {
                // RAW 준비 전 1회 배터리 조회 (0x03 단발 조회 — RAW 와 충돌하지 않음 · UI·로그용)
                if (!rawPreflightDone) {
                    rawPreflightDone = true
                    if (healthToggles().battery) {
                        HealthPipeline.readBattery(appContext, client)
                        if (!client.isConnected) {
                            lastError = client.lastError ?: "링크 끊김"
                            return
                        }
                    }
                }
            }

            when (step) {
                WakeMotionStep.MEASURE_HR_THEN_RAW -> {
                    // 사용자 결정: 창 시작에 심박 1회 측정(RAW 시작 전) → 0x6A 정지 확인 → 800ms 대기 → RAW
                    if (!RawStreamPolicy.canStartHrSession(client.rawStreamActive)) {
                        log("경고: RAW 스트림이 아직 실행 중 — 0x69 심박 측정을 건너뜁니다")
                    } else {
                        log(
                            "RAW 순서: 창 시작 심박 1회 측정 (최대 ${hrMeasureMaxDurationMs / 1000}초 · 측정 중 링 LED 켜짐) → 정지 후 RAW 스트림 시작"
                        )
                        val hr = HealthPipeline.measureHeartRate(
                            appContext,
                            client,
                            maxDurationMs = hrMeasureMaxDurationMs,
                            maxAttempts = hrMeasureMaxAttempts,
                            retryGapMs = hrMeasureRetryGapMs
                        )
                        log(
                            if (hr.isEmpty()) "심박: 값 없음 — RAW 스트림은 그대로 진행합니다"
                            else "심박(창 시작 1회): ${hr.joinToString("/")} bpm"
                        )
                    }
                    hrMeasuredForWindow = true
                    if (!client.isConnected) {
                        lastError = client.lastError ?: "링크 끊김"
                        return
                    }
                    delay(RawStreamPolicy.HR_STOP_SETTLE_MS)
                    continue
                }

                WakeMotionStep.START_RAW -> {
                    val ok = client.startRawStream()
                    if (!ok) {
                        rawFallbackForWindow = true
                        log(
                            "RAW 스트림 시작 실패 (${client.lastError ?: "쓰기 실패"}) — 남은 창은 단발 0xA1 0x03 폴링으로 계속합니다"
                        )
                        continue
                    }
                    rawStartPending = true
                    rawStartAt = SystemClock.elapsedRealtime()
                    lastRawSampleAt = rawStartAt
                    lastRawDiagAt = rawStartAt
                    // A1 04 04 를 보낸 순간부터 링은 스트림 상태일 수 있다 — 첫 샘플 전에 끊기더라도 플래그는 유지
                    onRawStreamState(true)
                    log("RAW 스트림 시작 (A1 04 04) — 링이 A1 01/02/03/05 를 1 Hz로 푸시합니다 (첫 샘플 대기)")
                    continue
                }

                WakeMotionStep.STREAM_RAW -> {
                    val sample = client.awaitAccelSample(RAW_SAMPLE_WAIT_MS)
                    val now = SystemClock.elapsedRealtime()
                    if (sample != null) {
                        if (rawStartPending) {
                            rawStartPending = false
                            rawStreaming = true
                            log(
                                String.format(
                                    Locale.US,
                                    "RAW 스트림 첫 샘플 수신 (%.2f m/s²) — 창 끝까지 연속 유지",
                                    sample.magnitudeMs2
                                )
                            )
                        }
                        lastRawSampleAt = now
                        rawTotal++
                        // 텔레메트리(실측 Hz · 샘플 수)에도 포함 — 서비스의 1분 상태 줄이 RAW 푸시를 반영한다
                        val nowElapsed = SystemClock.elapsedRealtime()
                        if (firstSampleElapsed < 0) firstSampleElapsed = nowElapsed
                        lastSampleElapsed = nowElapsed
                        samples++
                        lastSample = sample
                        onSample(sample)
                        rawDiagAcc.addSample(sample, System.currentTimeMillis())
                        if (now - lastRawDiagAt >= RawStreamPolicy.RAW_DIAG_INTERVAL_MS) {
                            lastRawDiagAt = now
                            val f = rawDiagAcc.takeEpoch(0, Long.MAX_VALUE)
                            log(
                                RawStreamPolicy.rawDiagLine(
                                    f.sampleCount, f.activityStdMs2, f.uniqueSampleCount, f.magnitudeMeanMs2
                                ) + " · 누적 ${rawTotal}개"
                            )
                        }
                    } else if (!client.isConnected) {
                        // RAW 스트림 중 연결 끊김 → 남은 창은 단발 폴링 폴백
                        // (링이 아직 스트리밍 중일 수 있으므로 rawStreamMayBeRunning 플래그는 유지한다)
                        rawFallbackForWindow = true
                        rawStartPending = false
                        rawStreaming = false
                        lastError = client.lastError ?: "링크 끊김"
                        log("RAW 스트림 중 연결 끊김 — 남은 창은 단발 0xA1 0x03 폴링으로 폴백합니다")
                        return
                    } else if (rawStartPending && RawStreamPolicy.rawStartConfirmTimedOut(now - rawStartAt)) {
                        rawFallbackForWindow = true
                        rawStartPending = false
                        log(
                            "RAW 스트림 시작 후 ${RawStreamPolicy.RAW_START_CONFIRM_MS / 1000}초 동안 샘플이 오지 않음 — 남은 창은 단발 0xA1 0x03 폴링으로 폴백합니다"
                        )
                        continue
                    } else if (rawStreaming && RawStreamPolicy.rawSilenceFallbackExceeded(now - lastRawSampleAt)) {
                        rawFallbackForWindow = true
                        log(
                            "RAW 스트림이 ${RawStreamPolicy.RAW_SILENCE_FALLBACK_MS / 1000}초간 조용함 — 남은 창은 단발 0xA1 0x03 폴링으로 폴백합니다"
                        )
                        continue
                    }
                    continue
                }

                WakeMotionStep.POLL -> {
                    // ---- 기존 0xA1 0x03 단발 폴링 경로 (RAW OFF · 창 전 · RAW 폴백) ----
                    val tWrite = SystemClock.elapsedRealtime()
                    val sample = client.pollOnce()

                    if (sample == null) {
                        if (!client.isConnected) {
                            lastError = client.lastError ?: "링크 끊김"
                            return
                        }
                        timeouts++
                        misses++
                        if (misses >= ColmiProtocol.MISS_LIMIT) {
                            lastError = "${ColmiProtocol.MISS_LIMIT}회 연속 응답 없음"
                            log("응답 없음 반복 → 재연결")
                            return
                        }
                    } else {
                        misses = 0
                        val nowElapsed = SystemClock.elapsedRealtime()
                        if (firstSampleElapsed < 0) firstSampleElapsed = nowElapsed
                        lastSampleElapsed = nowElapsed
                        samples++
                        lastSample = sample
                        onSample(sample)
                        // v8.5: 첫 2개 0xA1 0x03 원본 패킷 hex — 센서 고정/파싱 문제를 로그만으로 판단
                        val trace = client.accelTrace
                        if (!loggedAccelHex && trace.sampleCount >= 2) {
                            loggedAccelHex = true
                            log("0xA1 0x03 원본 응답: ${trace.firstHexSummary()}")
                        }
                        if (!loggedFrozenWarning && trace.sampleCount >= 30 && trace.uniqueSampleCount == 1) {
                            loggedFrozenWarning = true
                            log(
                                "0xA1 0x03 응답이 고정값 — ${trace.summary()} · 첫 ${trace.firstHexSummary()} " +
                                    "(R10은 RAW 스트림 A1 04 04 없이는 마지막 캐시값만 돌려주는 것으로 보임 — " +
                                    "RAW 스트림 토글은 '설정 · 권한' 탭 맨 아래 '진단 · 테스트'에 있고 v8.7부터 기본 OFF, 스트림 정지 시 링이 웨지(GATT 147)될 수 있음)"
                            )
                        }
                        if (nowElapsed - lastStatusLog >= 30_000L) {
                            lastStatusLog = nowElapsed
                            log(
                                String.format(
                                    Locale.US,
                                    "폴링 중: 샘플 %d개 · 평균 %.1f Hz · 타임아웃 %d · 재연결 %d · A1 0x03 고유 %d개",
                                    samples, effectiveHz(), timeouts, (connects - 1).coerceAtLeast(0), trace.uniqueSampleCount
                                )
                            )
                        }
                    }

                    // ---- v3: 여분의 헬스 명령 (한 번에 하나씩, 가속도 폴링을 잠깐 멈추고) ----
                    val toggles = healthToggles()
                    if (toggles.anyEnabled) {
                        val now = SystemClock.elapsedRealtime()
                        if (toggles.battery && now >= nextBatteryAt) {
                            nextBatteryAt = now + HealthSchedule.BATTERY_INTERVAL_MS
                            HealthPipeline.readBattery(appContext, client)
                        }
                        if (!client.isConnected) {
                            lastError = client.lastError ?: "링크 끊김"
                            return
                        }
                        if (toggles.steps && SystemClock.elapsedRealtime() >= nextStepsAt) {
                            nextStepsAt = SystemClock.elapsedRealtime() + HealthSchedule.STEPS_INTERVAL_MS
                            HealthPipeline.readSteps(appContext, client)
                        }
                        if (!client.isConnected) {
                            lastError = client.lastError ?: "링크 끊김"
                            return
                        }
                        if (toggles.heartRate && SystemClock.elapsedRealtime() >= nextHrAt) {
                            // v8.6: 창 안에서는 RAW OFF + '심박수도 같이 보기' ON 일 때만 기존 2분 주기 심박 스케줄.
                            //       RAW 를 시도했는데 폴백한 창에서는 0x69 를 다시 시작하지 않는다 (링 웨지 방지).
                            val allowHr = if (inWindowNow) {
                                RawStreamPolicy.hrScheduledInWindow(rawEnabledNow, hrWithRawNow) &&
                                    !rawFallbackForWindow &&
                                    RawStreamPolicy.canStartHrSession(client.rawStreamActive)
                            } else {
                                RawStreamPolicy.canStartHrSession(client.rawStreamActive)
                            }
                            if (allowHr) {
                                nextHrAt = SystemClock.elapsedRealtime() + hrIntervalProvider().coerceAtLeast(10_000L)
                                HealthPipeline.measureHeartRate(
                                    appContext,
                                    client,
                                    maxDurationMs = hrMeasureMaxDurationMs,
                                    maxAttempts = hrMeasureMaxAttempts,
                                    retryGapMs = hrMeasureRetryGapMs
                                )
                            } else {
                                nextHrAt = SystemClock.elapsedRealtime() + RAW_HR_RECHECK_MS
                            }
                        }
                        if (!client.isConnected) {
                            lastError = client.lastError ?: "링크 끊김"
                            return
                        }
                        if (toggles.spo2 && SystemClock.elapsedRealtime() >= nextSpo2At) {
                            nextSpo2At = SystemClock.elapsedRealtime() + HealthSchedule.SPO2_INTERVAL_MS
                            HealthPipeline.measureSpo2(appContext, client)
                        }
                        if (!client.isConnected) {
                            lastError = client.lastError ?: "링크 끊김"
                            return
                        }
                    }

                    val elapsed = SystemClock.elapsedRealtime() - tWrite
                    val wait = ColmiProtocol.POLL_INTERVAL_MS - elapsed
                    if (wait > 0) delay(wait)
                    // v5: 연결을 넘겨달라는 요청이 오면 다음 반복에서 빠져나간다 (가속도 폴링을 먼저 멈춘다)
                    if (handoffRequested.get()) return
                }
            }
        }
    }

    companion object {
        /** v8.6: RAW 스트림 샘플 대기 한 번의 최대 — 링은 1 Hz로 푸시하므로 1초면 충분 */
        private const val RAW_SAMPLE_WAIT_MS: Long = 1_000L
        /** v8.6: 창 안에서 심박 스케줄이 막혔을 때(RAW 사용 중) 다시 검사하는 간격 */
        private const val RAW_HR_RECHECK_MS: Long = 10_000L
    }
}
