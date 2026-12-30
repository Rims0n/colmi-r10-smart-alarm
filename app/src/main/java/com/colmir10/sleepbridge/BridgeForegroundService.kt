package com.colmir10.sleepbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * v7: 콜미 R10 스마트 알람 포그라운드 서비스 (Sleep as Android 브리지 없이 단독 동작).
 *
 *  1. 스마트 알람 감시(ACTION_SMART_START) — 기상 창 [목표 - 창 길이, 목표] 안에서 30초 구간마다
 *     R10 가속도 활동도 × 심박 상승 교호작용 점수([SmartAlarmEngine])를 평가해 얕은 잠이면 먼저 깨운다.
 *     `기상 창에서만 R10 연결` ON 이면 창 안에서만 R10 연결(0xA1 0x03 폴링 + 간헐적 심박),
 *     OFF 면 밤새 연결을 유지해 창 시작 전 기준선(움직임·심박)을 쌓는다.
 *  2. 기상 완료(ACTION_ALARM_DISMISSED) — R10 저장 이력(수면 0x27 · HRV 0x39 · 체온 0x25 · SpO2 0x2A ·
 *     심박 0x15 + 오늘 걸음 0x43)을 자동 동기화([runAutoHistorySync])하고 [SmartAlarmVerifier] 로 기상 검증.
 *  3. ACTION_STOP(알림 '중지') — 감시·자동 동기화 취소.
 */
class BridgeForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: BridgePrefs

    private var wakeLock: PowerManager.WakeLock? = null

    // v5.1: 알림 문구가 바뀔 때만 NotificationManager.notify() 를 부른다
    private var lastNotificationText: String? = null

    // v5: 기상 완료 직후 자동 이력 동기화
    private var autoSyncJob: Job? = null
    private var autoSyncClient: ColmiBleClient? = null

    // v6: 스마트 알람 감시 모드 (R10 가속도 × 심박으로 깨우기)
    private var smartJob: Job? = null
    private var smartPoller: RingPoller? = null
    private var smartPollerJob: Job? = null
    private var smartWakeLock: PowerManager.WakeLock? = null
    private var smartWindowStartMs: Long = 0L
    private var smartTargetMs: Long = 0L
    private var smartAccumulator: EpochAccumulator? = null
    // 스마트 알람 종료 직후 서비스를 유지하며 기상 완료 동기화로 넘길 때 true
    private var smartKeepAliveNext: Boolean = false
    // v8.6: 스마트 루프 종료 시 RAW 스트림을 바로 정지(재부팅)할지 — 알림 '중지'·서비스 파괴 때 true
    //       (기상 알람 발동·목표 도달은 기상 완료 자동 동기화를 먼저 시도한 뒤 그쪽에서 정지한다)
    private var stopRawOnSmartExit: Boolean = false
    private var lastLatestMagnitude: Float = 0f
    private var lastTelemetryLogAt: Long = 0L
    // 기상 검증용 — 자동 이력 동기화 중에 읽은 0x27 수면 세션 · 0x39 HRV · 0x25 체온
    private var capturedSleepSessions: List<SleepSessionData> = emptyList()
    private var capturedHrvPlans: List<HrvPlan> = emptyList()
    private var capturedTemperaturePlans: List<TemperaturePlan> = emptyList()

    override fun onCreate() {
        super.onCreate()
        prefs = BridgePrefs(this)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val action = intent.action ?: return START_NOT_STICKY

        when (action) {
            ACTION_SMART_START -> {
                if (autoSyncJob?.isActive == true) {
                    BridgeLog.log("[스마트 알람] 자동 이력 동기화 중 — 스마트 알람 대기는 건너뜁니다")
                    return START_NOT_STICKY
                }
                if (smartJob?.isActive == true) {
                    BridgeLog.log("이미 스마트 알람 대기 중입니다")
                    return START_NOT_STICKY
                }
                if (!promoteToForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startSmartAlarmSession(intent)
            }

            ACTION_SMART_STOP -> {
                if (smartJob?.isActive == true) {
                    BridgeLog.log("[스마트 알람] 중지 요청 — 감시를 종료합니다")
                    smartJob?.cancel()
                } else {
                    stopSelfIfIdle()
                }
            }

            ACTION_ALARM_DISMISSED -> {
                if (autoSyncJob?.isActive == true) {
                    BridgeLog.log("[기상 검증] 이미 자동 이력 동기화 중입니다")
                } else if (smartJob?.isActive == true) {
                    smartKeepAliveNext = true
                    smartJob?.cancel()
                    serviceScope.launch {
                        smartJob?.join()
                        smartKeepAliveNext = false
                        if (!promoteToForeground()) {
                            stopSelf()
                            return@launch
                        }
                        startDismissSync()
                    }
                } else {
                    if (!promoteToForeground()) {
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    startDismissSync()
                }
            }

            ACTION_STOP -> {
                if (smartJob?.isActive == true) {
                    BridgeLog.log("[스마트 알람] 중지 요청 — 감시를 종료합니다")
                    stopRawOnSmartExit = true
                    smartJob?.cancel()
                } else if (autoSyncJob?.isActive == true) {
                    BridgeLog.log("[자동 동기화] 중지 요청 — 자동 동기화를 취소하고 연결을 해제합니다")
                    autoSyncJob?.cancel()
                } else {
                    stopSelfIfIdle()
                }
            }
        }
        return START_NOT_STICKY
    }

    // ---------------------------------------------------------------------
    // v6: 스마트 알람 감시 모드 (R10 가속도 × 심박으로 깨우기)
    // ---------------------------------------------------------------------

    /**
     * 스마트 알람 감시 세션 시작.
     *  - `기상 창에서만 R10 연결`(prefs.onlyInWindow) ON : 창 시작 전에는 BLE 를 안 잡고 대기,
     *    창 안에서만 연결·폴링 · 심박 측정.
     *  - OFF : 밤새 연결을 유지하며 창 시작 전 구간에는 기준선(움직임·심박)만 수집하고,
     *    창 [target - windowMinutes, target] 안에서만 트리거를 평가한다.
     */
    private fun startSmartAlarmSession(intent: Intent) {
        val alarmId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
        val alarm = prefs.findAlarm(alarmId)
        if (alarm == null || !alarm.enabled) {
            BridgeLog.log("[스마트 알람] 꺼졌거나 찾을 수 없는 알람(${alarmId ?: "?"}) — 감시를 시작하지 않습니다")
            stopSelfIfIdle()
            return
        }
        if (prefs.ringAddress.isNullOrBlank()) {
            BridgeLog.log("[스마트 알람] R10 주소가 없어 감시를 시작할 수 없습니다")
            stopSelfIfIdle()
            return
        }
        val now = System.currentTimeMillis()
        var targetMs = intent.getLongExtra(AlarmScheduler.EXTRA_TARGET_MS, 0L)
        if (targetMs <= now) {
            targetMs = AlarmPlanMath.nextTargetMs(alarm, now)
        }
        var windowStartMs = intent.getLongExtra(AlarmScheduler.EXTRA_WINDOW_START_MS, 0L)
        val expectedWindowStart = AlarmPlanMath.windowStartMs(targetMs, alarm.windowMinutes)
        if (windowStartMs <= 0L || windowStartMs > targetMs || kotlin.math.abs(windowStartMs - expectedWindowStart) > 60_000L) {
            windowStartMs = expectedWindowStart
        }
        smartTargetMs = targetMs
        smartWindowStartMs = windowStartMs
        smartAccumulator = EpochAccumulator()
        lastTelemetryLogAt = 0L
        stopRawOnSmartExit = false
        acquireSmartWakeLock()
        isTracking = true
        BridgeLog.setTracking(true)
        val job = serviceScope.launch(start = CoroutineStart.LAZY) { smartAlarmLoop(alarm) }
        smartJob = job
        job.start()
    }

    private suspend fun smartAlarmLoop(alarm: AlarmItem) {
        val targetMs = smartTargetMs
        val windowStartMs = smartWindowStartMs
        val accumulator = smartAccumulator ?: EpochAccumulator().also { smartAccumulator = it }
        val engine = SmartAlarmEngine(
            sensitivity = alarm.sensitivity,
            windowStartMs = windowStartMs,
            targetMs = targetMs
        )
        val alarmName = alarm.label.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        BridgeLog.log(
            "[스마트 알람] 감시 시작$alarmName — 목표 ${formatTime(targetMs)} · 창 ${formatTime(windowStartMs)}~${formatTime(targetMs)} · " +
                "민감도 ${alarm.sensitivity.label} · ${if (prefs.onlyInWindow) "기상 창에서만 BLE 연결" else "밤새 BLE 연결(기준선 수집)"} · " +
                if (prefs.rawStreamEnabled) "RAW 스트림 ON(심박 같이 보기 ${if (prefs.hrWithRaw) "ON — 창 시작 1회 측정" else "OFF"})"
                else "RAW 스트림 OFF(0xA1 0x03 단발 폴링 · 심박 ${if (prefs.hrWithRaw) "2분 주기" else "OFF"})"
        )
        var nextBoundary = ((System.currentTimeMillis() / SmartAlarmEngine.EPOCH_MS) + 1) * SmartAlarmEngine.EPOCH_MS
        var lastNotificationUpdate = 0L
        var lastPreWindowLogBoundary = 0L
        var lastAccelDiagBoundary = 0L
        var lastSmartPhase: String? = null

        try {
            while (currentCoroutineContext().isActive) {
                val nowWall = System.currentTimeMillis()
                if (nowWall >= targetMs) {
                    BridgeLog.log("[스마트 알람] 목표 시각 도달 — 백업 알람에 맡기고 감시를 종료합니다")
                    break
                }
                val inWindow = nowWall >= windowStartMs
                val onlyInWindow = prefs.onlyInWindow
                val pollNow = !onlyInWindow || inWindow
                val address = prefs.ringAddress

                val phaseText = when {
                    !pollNow -> "기상 창 대기 — ${formatTime(windowStartMs)}부터 R10 연결"
                    address == null -> "R10 주소 없음"
                    inWindow -> "기상 창 평가 중 ($address)"
                    else -> "밤새 기준선 수집 중 ($address)"
                }
                if (lastSmartPhase != phaseText) {
                    lastSmartPhase = phaseText
                    BridgeLog.log("[스마트 알람] $phaseText")
                }

                val pollerActive = smartPollerJob?.isActive == true
                if (pollNow && address != null) {
                    if (!pollerActive || smartPoller?.address != address) {
                        stopSmartPoller()
                        startSmartPoller(address)
                    }
                } else if (pollerActive) {
                    stopSmartPoller()
                }

                // 30초 구간 경계 처리
                if (nowWall - nextBoundary > 10 * SmartAlarmEngine.EPOCH_MS) {
                    // 오래 멈췄다 돌아온 경우(딥슬립 등) 경계를 지금 이후로 재정렬
                    accumulator.clear()
                    engine.resetConsecutive()
                    nextBoundary = ((nowWall / SmartAlarmEngine.EPOCH_MS) + 1) * SmartAlarmEngine.EPOCH_MS
                }
                while (nowWall >= nextBoundary) {
                    val features = accumulator.takeEpoch(nextBoundary - SmartAlarmEngine.EPOCH_MS, nextBoundary)
                    val latestHr = BridgeLog.latestHr.value
                    val hr = latestHr?.let { HrReading(it.value, it.atMs) }
                    val decision = engine.evaluate(features, hr)
                    if (decision.inWindow) {
                        BridgeLog.log("[스마트 알람] ${decision.reason}")
                        // v8.2: 1분마다(=구간 2개마다) 가속도 진단 한 줄 — 링 센서 고정(고유 1개)인지,
                        //       가만히 있어 잡음만 있는지, 실제로 움직였는지 다음 로그에서 바로 구분한다
                        if (decision.valid && nextBoundary - lastAccelDiagBoundary >= ACCEL_DIAG_INTERVAL_MS) {
                            lastAccelDiagBoundary = nextBoundary
                            BridgeLog.log("[스마트 알람] ${features.accelDiagnosticLine()}")
                        }
                    } else if (nextBoundary - lastPreWindowLogBoundary >= 20 * SmartAlarmEngine.EPOCH_MS) {
                        // 창 시작 전에는 10분마다 한 줄(+가속도 진단 한 줄)만 남긴다 (밤새 로그가 창 기록을 밀어내지 않게)
                        lastPreWindowLogBoundary = nextBoundary
                        lastAccelDiagBoundary = nextBoundary
                        BridgeLog.log("[스마트 알람] ${decision.reason}")
                        BridgeLog.log("[스마트 알람] ${features.accelDiagnosticLine()}")
                    }
                    if (decision.shouldTrigger) {
                        fireSmartTrigger(decision, targetMs, windowStartMs, alarm)
                        return
                    }
                    nextBoundary += SmartAlarmEngine.EPOCH_MS
                }

                if (nowWall - lastNotificationUpdate >= 2_000L) {
                    lastNotificationUpdate = nowWall
                    updateSmartStatusAndNotification(inWindow, pollNow, targetMs, windowStartMs)
                }
                delay(500L)
            }
        } finally {
            // v8.6: RAW 스트림 정지 — 알림 '중지'·서비스 종료·자동 동기화 OFF 일 때만 지금 best-effort 정지.
            //       기상 알람 발동·목표 도달은 기상 완료 자동 동기화를 먼저 시도한 뒤 그쪽에서 정지한다.
            stopSmartPoller(stopRawOnExit = stopRawOnSmartExit || !prefs.autoHistorySync)
            releaseSmartWakeLock()
            smartAccumulator = null
            smartJob = null
            if (!smartKeepAliveNext) {
                isTracking = false
                BridgeLog.setTracking(false)
                BridgeLog.setPolling(false)
                BridgeLog.setStatus("대기 중")
                lastNotificationText = null
                if (autoSyncJob?.isActive != true) {
                    try {
                        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    } catch (_: Exception) {
                    }
                    stopSelf()
                }
            }
        }
    }

    private fun startSmartPoller(address: String) {
        val newPoller = RingPoller(
            context = applicationContext,
            address = address,
            log = { message -> BridgeLog.log("[스마트 알람] $message") },
            onSample = { sample ->
                // v8.2: |a| 크기만이 아니라 3축 벡터를 넣어 자세 변경(회전)까지 활동도로 잡는다
                smartAccumulator?.addSample(sample, System.currentTimeMillis())
                lastLatestMagnitude = sample.magnitudeMs2
            },
            healthToggles = {
                HealthToggles(
                    battery = prefs.healthBattery,
                    heartRate = true,
                    spo2 = false,
                    steps = false
                )
            },
            hrFirstDelayMs = SMART_HR_FIRST_DELAY_MS,
            hrIntervalProvider = {
                if (System.currentTimeMillis() >= smartWindowStartMs) SMART_HR_WINDOW_INTERVAL_MS
                else SMART_HR_OVERNIGHT_INTERVAL_MS
            },
            hrMeasureMaxDurationMs = SMART_HR_MEASURE_MAX_MS,
            hrMeasureMaxAttempts = HrMeasurePolicy.SMART_MAX_ATTEMPTS,
            hrMeasureRetryGapMs = HrMeasurePolicy.RETRY_GAP_MS,
            // v8.6: 기상 창 안에서만 RAW 스트림 — 창 시작에 심박 1회(체크 시) → RAW 연속 유지
            rawStreamEnabled = { prefs.rawStreamEnabled },
            hrWithRaw = { prefs.hrWithRaw },
            inWindowProvider = { System.currentTimeMillis() >= smartWindowStartMs },
            onRawStreamState = { active ->
                // v8.6: RAW 스트림이 켜진 채 끝났을 수 있음 → 기상 완료 자동 동기화 뒤에 정지 시도
                prefs.rawStreamMayBeRunning = active
                if (active) prefs.rawWedgeNotice = false
            }
        )
        smartPoller = newPoller
        BridgeLog.setPolling(true)
        smartPollerJob = serviceScope.launch {
            try {
                newPoller.run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BridgeLog.log("[스마트 알람] 폴러 오류: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun stopSmartPoller(stopRawOnExit: Boolean = false) {
        val job = smartPollerJob
        smartPollerJob = null
        val poller = smartPoller
        smartPoller = null
        if (stopRawOnExit) poller?.stopRawOnExit = true
        job?.cancel()
    }

    /**
     * 메인 화면 1줄 요약(BridgeLog.status) + v5.1 최소 알림 문구 갱신 + 주기적 실측 텔레메트리 로그.
     * 자세한 실측값은 로그 화면에서 볼 수 있게 `[스마트 알람] …` 줄로만 남긴다.
     */
    private fun updateSmartStatusAndNotification(
        inWindow: Boolean,
        pollNow: Boolean,
        targetMs: Long,
        windowStartMs: Long
    ) {
        val p = smartPoller
        val battery = BridgeLog.ringBattery.value
        val hr = BridgeLog.latestHr.value
        val summary = when {
            !pollNow -> "스마트 알람 대기 중 · ${formatTime(windowStartMs)}부터 연결 (목표 ${formatTime(targetMs)})"
            p == null -> "스마트 알람 준비 중 · 목표 ${formatTime(targetMs)}"
            inWindow -> "스마트 알람 감시 중 · 목표 ${formatTime(targetMs)}"
            else -> "스마트 알람 기준선 수집 중 · 목표 ${formatTime(targetMs)}"
        }
        BridgeLog.setStatus(summary)

        val now = System.currentTimeMillis()
        val telemetryInterval = if (inWindow) TELEMETRY_LOG_INTERVAL_IN_WINDOW_MS else TELEMETRY_LOG_INTERVAL_OVERNIGHT_MS
        if (p != null && now - lastTelemetryLogAt >= telemetryInterval) {
            lastTelemetryLogAt = now
            val detail = buildString {
                append(
                    String.format(
                        Locale.US,
                        "실측 %.1f Hz · 샘플 %d개 · 최근 %.2f m/s²",
                        p.effectiveHz(), p.samples, lastLatestMagnitude
                    )
                )
                battery?.let { append(" · 배터리 ${it.level}%${if (it.charging) "(충전)" else ""}") }
                hr?.let { append(" · 심박 ${it.value}bpm") }
            }
            BridgeLog.log("[스마트 알람] $detail")
        }

        updateNotificationText(
            NotificationStatus.format(
                paused = false,
                pollNow = pollNow,
                pollingActive = p != null,
                batteryLevel = battery?.level,
                charging = battery?.charging == true
            )
        )
    }

    private fun fireSmartTrigger(
        decision: EpochDecision,
        targetMs: Long,
        windowStartMs: Long,
        alarm: AlarmItem
    ) {
        val now = System.currentTimeMillis()
        val trigger = AlarmTriggerInfo(
            kind = TriggerKind.SMART_LIGHT_SLEEP,
            triggerAtMs = now,
            targetMs = targetMs,
            windowStartMs = windowStartMs,
            score = decision.score,
            movementScore = decision.movementScore,
            hrDelta = decision.hrDelta,
            sensitivity = alarm.sensitivity
        )
        prefs.savePendingTrigger(trigger)
        BridgeLog.log("[스마트 알람] 기상 알람 발동 — ${decision.reason}")
        // v8.1: 소리·진동·WakeLock·fullScreenIntent 알림은 전용 포그라운드 서비스가 담당한다
        //       (잠금·화면 꺼짐 상태에서도 정각에 소리·진동이 울리도록)
        AlarmRingingService.start(
            this,
            AlarmRingRequest(
                kind = AlarmScheduler.KIND_SMART,
                targetMs = targetMs,
                triggerAtMs = now,
                windowStartMs = windowStartMs,
                score = decision.score,
                movementScore = decision.movementScore,
                hrDelta = decision.hrDelta,
                hrBpm = decision.hrBpm,
                sensitivity = alarm.sensitivity.name,
                alarmId = alarm.id
            )
        )
    }

    /** 스마트 알람 대기가 시작되지 못했을 때 서비스만 정리 */
    private fun stopSelfIfIdle() {
        if (autoSyncJob?.isActive == true || smartJob?.isActive == true) return
        isTracking = false
        BridgeLog.setTracking(false)
        BridgeLog.setPolling(false)
        BridgeLog.setStatus("대기 중")
        lastNotificationText = null
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    /** 기상 완료 신호 → R10 이력 자동 동기화 + 기상 검증 */
    private fun startDismissSync() {
        if (!prefs.autoHistorySync) {
            BridgeLog.log("[기상 검증] 설정 OFF — 자동 이력 동기화를 건너뜁니다")
            if (prefs.rawStreamMayBeRunning) {
                BridgeLog.log("[기상 검증] RAW 스트림은 정지하지 않았습니다 — 링이 멈추면 충전기에 잠깐 올려 주세요")
            }
            stopSelfIfIdle()
            return
        }
        acquireWakeLock()
        isTracking = true
        BridgeLog.setTracking(true)
        BridgeLog.log("[기상 검증] 기상 완료 — R10 이력 자동 동기화를 시작합니다")
        autoSyncJob = serviceScope.launch { runAutoHistorySync() }
    }

    private fun acquireSmartWakeLock() {
        if (smartWakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        smartWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "colmi_r10_sleep_bridge:smart_alarm").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L) // 최대 12시간 — 밤새 연결(8시간 + 창)에도 충분, 종료 시 해제
        }
        BridgeLog.log("[스마트 알람] PARTIAL_WAKE_LOCK 획득 (화면 꺼짐에도 감시 유지)")
    }

    private fun releaseSmartWakeLock() {
        try {
            if (smartWakeLock?.isHeld == true) smartWakeLock?.release()
        } catch (_: Exception) {
        }
        smartWakeLock = null
    }

    /** 기상 완료 뒤 동기화한 수면 이력(0x27)으로 알람 시각의 수면 단계를 대조해 검증 기록을 남긴다 */
    private fun performVerificationIfPending() {
        val pending = prefs.loadPendingTrigger() ?: return
        val hrvMs = nearestByTime(pending.triggerAtMs, capturedHrvPlans, HRV_MATCH_WINDOW_MS) { it.timeMs }?.hrvMs
        val tempC = nearestByTime(pending.triggerAtMs, capturedTemperaturePlans, TEMP_MATCH_WINDOW_MS) { it.timeMs }?.celsius
        val record = SmartAlarmVerifier.verify(
            trigger = pending,
            sessions = capturedSleepSessions,
            hrvMs = hrvMs,
            temperatureC = tempC,
            verifiedAtMs = System.currentTimeMillis()
        )
        prefs.saveVerification(record)
        prefs.clearPendingTrigger()
        BridgeLog.setLastVerification(record)
        BridgeLog.log("[기상 검증] ${record.summary}")
    }

    private fun <T> nearestByTime(triggerAtMs: Long, items: List<T>, maxDiffMs: Long, timeOf: (T) -> Long): T? {
        var best: T? = null
        var bestDiff = Long.MAX_VALUE
        for (item in items) {
            val diff = kotlin.math.abs(timeOf(item) - triggerAtMs)
            if (diff <= maxDiffMs && diff < bestDiff) {
                best = item
                bestDiff = diff
            }
        }
        return best
    }

    private fun updateAutoSyncNotification(label: String) {
        val battery = BridgeLog.ringBattery.value
        updateNotificationText(
            NotificationStatus.withBattery(label, battery?.level, battery?.charging == true)
        )
    }

    private fun updateNotificationText(text: String) {
        // v5.1: 같은 문구면 notify() 를 다시 부르지 않는다 (알림 갱신에 따른 링·폰 배터리 소모 방지)
        if (!NotificationStatus.shouldPost(lastNotificationText, text)) return
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(text))
            lastNotificationText = text
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------------
    // v5: 기상 완료 직후 자동 이력 동기화
    // ---------------------------------------------------------------------

    /**
     * 기상 완료 직후 한 번만 자동으로 실행되는 동기화.
     * 전체를 90초로 제한하고, finally 에서 BLE 연결·WakeLock·포그라운드 서비스를 반드시 정리한다.
     * 끝나면 기상 알람 대기 기록이 있으면 [SmartAlarmVerifier] 로 기상 검증을 남긴다.
     */
    private suspend fun runAutoHistorySync() {
        var completed = false
        capturedSleepSessions = emptyList()
        capturedHrvPlans = emptyList()
        capturedTemperaturePlans = emptyList()
        try {
            val result = withTimeoutOrNull(AutoSyncPolicy.TOTAL_TIMEOUT_MS) { autoHistorySyncSteps() }
            completed = result == true
            if (!completed) {
                BridgeLog.log(
                    "[자동 동기화] ${AutoSyncPolicy.TOTAL_TIMEOUT_MS / 1000}초 시간 초과 — 자동 동기화를 중단하고 연결을 해제합니다"
                )
            }
        } catch (e: CancellationException) {
            BridgeLog.log("[자동 동기화] 취소됨 — 연결을 해제합니다")
            throw e
        } catch (e: Exception) {
            BridgeLog.log("[자동 동기화] 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
        } finally {
            // v6: 기상 알람 대기 기록이 있으면 동기화한 수면 이력으로 기상 검증을 남긴다
            try {
                performVerificationIfPending()
            } catch (e: Exception) {
                BridgeLog.log("[기상 검증] 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            }
            val c = autoSyncClient
            autoSyncClient = null
            try {
                c?.close()
            } catch (_: Exception) {
            }
            autoSyncJob = null
            releaseWakeLock()
            isTracking = false
            BridgeLog.setTracking(false)
            BridgeLog.setPolling(false)
            BridgeLog.setStatus("대기 중")
            lastNotificationText = null
            try {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {
            }
            stopSelf()
        }
    }

    /**
     * 자동 동기화 본체. 정상 완료(또는 건너뜀)면 true, 시간 초과·취소로 끝나면 false.
     * v4 의 HistorySync.run 과 같은 순서(수면 → 체온 → SpO2 이력 → HRV → 심박 이력, 항목별 토글 존중) 뒤
     * 오늘 걸음 0x43 → StepsRecord 를 읽는다.
     */
    private suspend fun autoHistorySyncSteps(): Boolean {
        val app = applicationContext

        // v5.1: 자동 동기화 알림도 최소 문구(+ 배터리 %)
        updateAutoSyncNotification(NotificationStatus.AUTO_SYNC_PREPARING)
        BridgeLog.setStatus("기상 완료 — R10 이력 동기화 준비 중…")

        // 스마트 알람 폴러가 남아 있으면 정리한다 (동시 GATT 연결 금지)
        stopSmartPoller()

        delay(AutoSyncPolicy.RECONNECT_GAP_MS)
        val address = prefs.ringAddress
        if (address.isNullOrBlank()) {
            BridgeLog.log("[자동 동기화] R10 주소가 없어 자동 동기화를 건너뜁니다")
            return true
        }
        BridgeLog.log("[자동 동기화] R10에 새로 연결합니다")
        val fresh = ColmiBleClient(app, address, log = { message -> BridgeLog.log("[자동 동기화] $message") })
        autoSyncClient = fresh
        val connected = fresh.connect(timeoutMs = AutoSyncPolicy.RECONNECT_TIMEOUT_MS)
        if (!connected) {
            BridgeLog.log("[자동 동기화] 연결 실패: ${fresh.lastError ?: "알 수 없음"} — 자동 동기화를 건너뜁니다")
            // v8.6: RAW 스트림을 쓰던 밤이었으면 링이 웨지(충전까지 BLE 불통)됐을 수 있다 — 명시적으로 알린다
            if (prefs.rawStreamMayBeRunning) {
                prefs.rawWedgeNotice = true
                BridgeLog.log(
                    "[자동 동기화] 링이 RAW 스트림으로 멈췄을 수 있습니다 — 충전기에 잠깐 올렸다 떼면 리셋됩니다. " +
                        "그 뒤 '링 이력 동기화'를 눌러 다시 동기화하세요"
                )
            }
            return true
        }
        // v8.6: 연결이 됐으니 링이 멈춰 있던 것은 아니다 — 충전 경고는 지우고, RAW 잔여 플래그는 정지 시도 후 지운다
        prefs.rawWedgeNotice = false
        BridgeLog.log(
            "[자동 동기화] 연결됨 ($address) — Big Data=${if (fresh.hasBigData) "있음" else "없음"}"
        )
        val client: ColmiBleClient = fresh

        // 2~3초 쉬었다가 이력 동기화 (링이 응답을 정리할 시간)
        delay(AutoSyncPolicy.SETTLE_DELAY_MS)
        if (!currentCoroutineContext().isActive) return false
        BridgeLog.setStatus("기상 완료 — R10 이력 동기화 중…")
        updateAutoSyncNotification(NotificationStatus.AUTO_SYNC_RUNNING)

        // v4 와 같은 순차 이력 동기화 (항목별 토글 존중) — v6: 읽은 결과를 기상 검증용으로도 모은다
        val toggles = HistoryToggles.from(prefs)
        if (toggles.anyEnabled) {
            HistorySync.run(
                app,
                client,
                toggles,
                onSleepSessions = { sessions -> capturedSleepSessions = sessions },
                onHrvPlans = { plans -> capturedHrvPlans = plans },
                onTemperaturePlans = { plans -> capturedTemperaturePlans = plans }
            )
        } else {
            BridgeLog.log("[자동 동기화] 이력 항목이 모두 OFF — 이력 동기화는 건너뜁니다")
        }
        if (!currentCoroutineContext().isActive) return false

        // 오늘 걸음 0x43 → StepsRecord upsert ('추적 중 오늘 걸음 읽기' 토글 존중)
        if (!client.isConnected) {
            BridgeLog.log("[자동 동기화] 연결이 끊겨 오늘 걸음 읽기는 건너뜁니다")
        } else if (prefs.healthSteps) {
            BridgeLog.log("[자동 동기화] 오늘 걸음(0x43) 읽기")
            HealthPipeline.readSteps(app, client)
        }
        if (!currentCoroutineContext().isActive) return false

        // v8.6: 이력 동기화를 먼저 시도한 뒤 RAW 스트림 정지 — R10/R11/R12 는 정지 프레임(A1 02) 대신
        //       재부팅(08 01)으로 스트림을 끝낸다 (ha-colmi-ble). 종료를 막지 않는 best-effort.
        if (prefs.rawStreamMayBeRunning) {
            if (client.isConnected) {
                BridgeLog.log("[자동 동기화] RAW 스트림 정지 시도 — 실패하면 링이 충전 전까지 BLE 불통일 수 있음")
                val stopped = client.stopRawStreamBestEffort(
                    settleMs = RawStreamPolicy.RAW_STOP_SETTLE_MS,
                    timeoutMs = RawStreamPolicy.RAW_STOP_TIMEOUT_MS
                )
                if (stopped) {
                    prefs.rawStreamMayBeRunning = false
                    prefs.rawWedgeNotice = false
                    BridgeLog.log("[자동 동기화] RAW 스트림 정지(재부팅 08 01) 전송 완료")
                } else {
                    prefs.rawWedgeNotice = true
                    BridgeLog.log("[자동 동기화] RAW 스트림 정지 전송 실패 — 링이 충전 전까지 BLE 불통일 수 있음")
                }
            } else {
                prefs.rawWedgeNotice = true
                BridgeLog.log(
                    "[자동 동기화] 연결이 끊겨 RAW 스트림을 정지하지 못했습니다 — 링이 멈추면 충전기에 잠깐 올렸다 떼 주세요"
                )
            }
        }

        BridgeLog.log("[자동 동기화] 완료 — 수면 · HRV · 체온 · SpO2 · 걸음 이력 동기화 끝")
        return true
    }

    override fun onDestroy() {
        stopRawOnSmartExit = true
        smartJob?.cancel()
        smartJob = null
        stopSmartPoller(stopRawOnExit = true)
        releaseSmartWakeLock()
        autoSyncJob?.cancel()
        autoSyncJob = null
        try {
            autoSyncClient?.close()
        } catch (_: Exception) {
        }
        autoSyncClient = null
        releaseWakeLock()
        isTracking = false
        BridgeLog.setTracking(false)
        BridgeLog.setPolling(false)
        lastNotificationText = null
        serviceScope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------------
    // 알림 · 포그라운드 · WakeLock
    // ---------------------------------------------------------------------

    private fun promoteToForeground(): Boolean {
        // v5.1: 첫 알림도 최소 문구 — "준비 중" (+ 알고 있으면 배터리 %)
        val battery = BridgeLog.ringBattery.value
        val initialText = NotificationStatus.withBattery(
            NotificationStatus.PREPARING,
            battery?.level,
            battery?.charging == true
        )
        val notification = buildNotification(initialText)
        return try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
            // startForeground 가 올린 초기 문구를 캐시에 반영해 첫 루프에서 중복 게시하지 않게 한다
            lastNotificationText = initialText
            true
        } catch (e: Exception) {
            BridgeLog.log("startForeground 실패: ${e.javaClass.simpleName} ${e.message ?: ""}")
            false
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "콜미 R10 스마트 알람",
            NotificationManager.IMPORTANCE_LOW
        )
        channel.description = "콜미 R10 스마트 알람 감시 · 이력 동기화 상태"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BridgeForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("콜미 R10 스마트 알람")
            .setContentText(text)
            .setContentIntent(openIntent)
            .addAction(0, "중지", stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "colmi_r10_sleep_bridge:tracking").apply {
            setReferenceCounted(false)
            acquire(10 * 60 * 60 * 1000L) // 최대 10시간 — 동기화 종료 시 해제
        }
        BridgeLog.log("PARTIAL_WAKE_LOCK 획득 (화면 꺼짐에도 동기화 유지)")
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun formatTime(ms: Long): String {
        if (ms <= 0L) return "?"
        return DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(ms))
    }

    companion object {
        private const val CHANNEL_ID = "bridge_status"
        private const val NOTIFICATION_ID = 1001

        // v6: 스마트 알람 감시 주기
        /** 첫 실시간 심박 측정까지 (연결 직후) */
        const val SMART_HR_FIRST_DELAY_MS: Long = 5_000L
        /** 기상 창 안 심박 재측정 간격 (2분) */
        const val SMART_HR_WINDOW_INTERVAL_MS: Long = 120_000L
        /** 밤새 연결 모드 창 시작 전 심박 재측정 간격 (5분) */
        const val SMART_HR_OVERNIGHT_INTERVAL_MS: Long = 300_000L
        /** 스마트 알람 모드 심박 한 번 측정의 최대 시간 — v8.2: 12초 → 20초 (실기 로그에서 12초는 짧았다) */
        const val SMART_HR_MEASURE_MAX_MS: Long = HrMeasurePolicy.SMART_MAX_DURATION_MS
        /** v8.2: 가속도 진단 로그 간격 (창 안 1분) */
        const val ACCEL_DIAG_INTERVAL_MS: Long = 60_000L
        /** 기상 검증 때 알람 시각과 맞춰 보는 HRV · 체온 기록의 최대 시간차 */
        const val HRV_MATCH_WINDOW_MS: Long = 45 * 60_000L
        const val TEMP_MATCH_WINDOW_MS: Long = 45 * 60_000L
        /** 실측 텔레메트리 로그 간격 (창 안 1분 · 창 전 5분) */
        const val TELEMETRY_LOG_INTERVAL_IN_WINDOW_MS: Long = 60_000L
        const val TELEMETRY_LOG_INTERVAL_OVERNIGHT_MS: Long = 300_000L

        const val ACTION_STOP = "com.colmir10.sleepbridge.action.STOP"
        const val ACTION_SMART_START = "com.colmir10.sleepbridge.action.SMART_ALARM_START"
        const val ACTION_SMART_STOP = "com.colmir10.sleepbridge.action.SMART_ALARM_STOP"
        const val ACTION_ALARM_DISMISSED = "com.colmir10.sleepbridge.action.ALARM_DISMISSED"

        @Volatile
        var isTracking: Boolean = false
            private set

        /** v6/v8: 스마트 알람 감시 시작 (AlarmReceiver · 메인 화면) — [alarmId] 알람의 설정을 쓴다 */
        fun startSmartAlarm(context: Context, targetMs: Long, windowStartMs: Long, alarmId: String) {
            val intent = Intent(context, BridgeForegroundService::class.java).setAction(ACTION_SMART_START)
                .putExtra(AlarmScheduler.EXTRA_TARGET_MS, targetMs)
                .putExtra(AlarmScheduler.EXTRA_WINDOW_START_MS, windowStartMs)
                .putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            ContextCompat.startForegroundService(context, intent)
        }

        /** v6: 스마트 알람 감시 중지 요청 (백업 알람 발동 등) */
        fun stopSmartAlarm(context: Context) {
            if (!isTracking) return
            try {
                context.startService(Intent(context, BridgeForegroundService::class.java).setAction(ACTION_SMART_STOP))
            } catch (e: Exception) {
                BridgeLog.log("[스마트 알람] 감시 중지 요청 실패: ${e.message}")
            }
        }

        /** v6: '기상 완료' — 서비스를 깨워 R10 이력 자동 동기화 + 기상 검증을 실행한다 */
        fun dismissAlarmAndSync(context: Context) {
            val intent = Intent(context, BridgeForegroundService::class.java).setAction(ACTION_ALARM_DISMISSED)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                BridgeLog.log("[기상 검증] 동기화 서비스 시작 실패: ${e.message}")
            }
        }
    }
}
