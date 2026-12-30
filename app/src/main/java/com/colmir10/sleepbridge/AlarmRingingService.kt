package com.colmir10.sleepbridge

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * v8.1: 알람 울림 전용 포그라운드 서비스 (`foregroundServiceType="mediaPlayback"`).
 *
 * v8 까지는 [AlarmRinger] 를 [AlarmActivity.onCreate] 안에서만 시작했다. 잠금·화면 꺼짐 상태에서
 * 백그라운드 `startActivity` 가 막히거나 `fullScreenIntent` 가 알림으로만 떨어지면 AlarmActivity 가
 * 아예 만들어지지 않아 **잠금을 풀기 전까지 소리도 진동도 나지 않았다.**
 *
 * v8.1 부터는 모든 알람 발동 경로가 이 서비스를 거친다:
 *   - 백업 알람 (`ACTION_BACKUP_ALARM`) · 스누즈 알람 (`ACTION_SNOOZE_ALARM`) · 테스트 (`ACTION_TEST_ALARM`)
 *     → [AlarmReceiver.onReceive] 가 [start] 호출
 *   - 스마트 알람 발동 (`KIND_SMART`) → [BridgeForegroundService.fireSmartTrigger] 가 [start] 호출
 *   - `알람 화면 미리보기 (바로 열기)` → [AlarmActivity] 가 [start] 호출
 *
 * 서비스는 [startForeground] 로 [AlarmNotifier] 와 같은 알림 ID(2001)의 `IMPORTANCE_HIGH` +
 * `CATEGORY_ALARM` + `VISIBILITY_PUBLIC` + `fullScreenIntent` 알림을 올린다. 알림에는 `스누즈 (N분)` /
 * `기상 완료` 액션 버튼이 들어 있어 잠금화면에서도 알람 화면을 열지 않고 바로 처리할 수 있다.
 * 같은 세션([AlarmRingRequest.sessionKey])으로 다시 들어오면 소리를 중복 시작하지 않는다.
 *
 * WakeLock: 알람이 울리는 동안 `PARTIAL_WAKE_LOCK`(최대 30분, 정지 시 해제) + 꺼진 화면을 실제로 깨우는
 * `SCREEN_BRIGHT_WAKE_LOCK | ACQUIRE_CAUSES_WAKEUP | ON_AFTER_RELEASE`(8초 자동 해제, 정지 시 즉시 해제).
 *
 * 안전장치: Android 14/15 에서 `ForegroundServiceStartNotAllowedException` 등으로 서비스 시작·승격이
 * 실패하면 같은 프로세스에서 [AlarmRinger] + [AlarmNotifier.show] 로 폴백한다 ([start] · [onStartCommand]).
 */
class AlarmRingingService : Service() {

    private var ringer: AlarmRinger? = null
    private var partialWakeLock: PowerManager.WakeLock? = null
    private var screenWakeLock: PowerManager.WakeLock? = null
    private var currentRequest: AlarmRingRequest? = null
    private var ringing = false

    override fun onCreate() {
        super.onCreate()
        ringer = AlarmRinger(this)
        AlarmNotifier.ensureChannel(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopRinging()
            return START_NOT_STICKY
        }
        val request = AlarmRingRequest.fromIntent(intent)
        val notification = AlarmNotifier.buildNotification(this, request)
        try {
            ServiceCompat.startForeground(this, AlarmNotifier.NOTIFICATION_ID, notification, foregroundServiceType())
        } catch (e: Exception) {
            // 서비스 승격 실패(권한·타입·시스템 제한) → 프로세스 내 폴백: 알림 + 소리·진동
            BridgeLog.log(
                "[스마트 알람] 알람 포그라운드 승격 실패: ${e.javaClass.simpleName} ${e.message.orEmpty()} — 폴백으로 소리·진동·알림을 울립니다"
            )
            AlarmNotifier.show(this, request)
            fallbackStart(this, request)
            stopSelf()
            return START_NOT_STICKY
        }

        val sameSession = ringing && currentRequest?.sessionKey == request.sessionKey
        if (!sameSession) {
            currentRequest = request
            activeSessionKey = request.sessionKey
            ringing = true
            isRinging = true
            acquireLocks()
            val prefs = BridgePrefs(this)
            val item = resolveAlarm(prefs, request)
            // v8.4: 이 알람의 출력 방식(item.outputMode) — 없으면(이전 알람·알람 없음) 전역 기본값
            val mode = AlarmOutputMode.effectiveFor(item, prefs.alarmOutputMode)
            ringer?.start(item?.soundUri, mode)
            BridgeLog.log(ringStartLogLine(request, item, mode))
            // 새 알람 세션일 때만 직접 화면 띄우기를 시도한다 (같은 세션에서 또 부르면 Activity ↔ Service 왕복이 된다)
            wakeScreenViaActivity(request)
        } else {
            // 같은 알람이 이미 울리는 중 — 소리는 다시 시작하지 않고 알림·포그라운드만 다시 보장한다
            BridgeLog.log("[스마트 알람] 이미 울리는 중인 알람 — 소리 중복 시작 없이 화면만 유지합니다")
        }
        return START_NOT_STICKY
    }

    /** fullScreenIntent 가 지연·차단돼도 화면이 켜져 있으면 직접 알람 화면을 띄워 본다 (실패는 무시) */
    private fun wakeScreenViaActivity(request: AlarmRingRequest) {
        try {
            startActivity(
                AlarmActivity.createIntent(this, request)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    private fun foregroundServiceType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }

    // ---------------------------------------------------------------------
    // WakeLock — 꺼진 화면 깨우기 · 소리 유지
    // ---------------------------------------------------------------------

    private fun acquireLocks() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        try {
            if (partialWakeLock?.isHeld != true) {
                partialWakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "colmi_r10_sleep_bridge:alarm_ring"
                ).apply {
                    setReferenceCounted(false)
                    acquire(ALARM_PARTIAL_WAKE_LOCK_TIMEOUT_MS)
                }
                BridgeLog.log("[스마트 알람] PARTIAL_WAKE_LOCK 획득 (화면 꺼짐에도 알람 소리·진동 유지)")
            }
        } catch (_: Exception) {
        }
        // 꺼진 화면을 실제로 깨운다 — 8초 뒤 자동 해제, 정지 시 즉시 해제
        try {
            releaseScreenWakeLock()
            @Suppress("DEPRECATION")
            val flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE
            screenWakeLock = pm.newWakeLock(flags, "colmi_r10_sleep_bridge:alarm_wake_screen").apply {
                setReferenceCounted(false)
                acquire(SCREEN_WAKE_LOCK_TIMEOUT_MS)
            }
            BridgeLog.log("[스마트 알람] 화면 깨우기 WakeLock 획득 (${SCREEN_WAKE_LOCK_TIMEOUT_MS / 1000}초)")
        } catch (_: Exception) {
        }
    }

    private fun releaseLocks() {
        try {
            if (partialWakeLock?.isHeld == true) partialWakeLock?.release()
        } catch (_: Exception) {
        } finally {
            partialWakeLock = null
        }
        releaseScreenWakeLock()
    }

    private fun releaseScreenWakeLock() {
        try {
            if (screenWakeLock?.isHeld == true) screenWakeLock?.release()
        } catch (_: Exception) {
        } finally {
            screenWakeLock = null
        }
    }

    // ---------------------------------------------------------------------
    // 정지
    // ---------------------------------------------------------------------

    private fun stopRinging() {
        ringing = false
        isRinging = false
        activeSessionKey = null
        currentRequest = null
        try {
            ringer?.stop()
        } catch (_: Exception) {
        }
        stopFallback()
        AlarmNotifier.cancel(this)
        releaseLocks()
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        // 포그라운드 승격 실패 후 폴백으로 넘긴 경우(ringing=false)에는 방금 띄운 폴백 알림을 지우지 않는다
        val wasRinging = ringing
        ringing = false
        isRinging = false
        if (wasRinging) activeSessionKey = null
        currentRequest = null
        try {
            ringer?.stop()
        } catch (_: Exception) {
        }
        if (wasRinging) AlarmNotifier.cancel(this)
        releaseLocks()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.colmir10.sleepbridge.action.ALARM_RING_STOP"

        /** 알람이 안 꺼져도 이 시간 뒤 WakeLock 은 자동 해제된다 */
        private const val ALARM_PARTIAL_WAKE_LOCK_TIMEOUT_MS = 30 * 60_000L
        /** 꺼진 화면 깨우기 WakeLock 유지 시간 */
        private const val SCREEN_WAKE_LOCK_TIMEOUT_MS = 8_000L

        @Volatile
        var isRinging: Boolean = false
            private set

        /** 지금 울리고 있는 알람 세션 키 — 같은 세션이면 [start] 도 아무 일도 하지 않는다 */
        @Volatile
        private var activeSessionKey: String? = null

        /** 서비스 없이 프로세스 안에서만 우는 폴백 [AlarmRinger] */
        private var fallbackRinger: AlarmRinger? = null

        /**
         * 알람 울림 시작 — 항상 포그라운드 서비스로 소리·진동·알림·WakeLock 을 올린다.
         * 서비스 시작 자체가 막히면(Android 14/15 `ForegroundServiceStartNotAllowedException` 등)
         * 같은 프로세스에서 [AlarmNotifier.show] + [AlarmRinger] 로 폴백한다.
         * @return 포그라운드 서비스 시작을 요청했으면 true, 폴백으로 울렸으면 false
         */
        fun start(context: Context, request: AlarmRingRequest): Boolean {
            // 같은 알람이 이미 울리는 중이면 서비스 시작·소리 재생·알림 재게시를 하지 않는다
            if (isRinging && activeSessionKey == request.sessionKey) return true
            val intent = request.writeTo(Intent(context, AlarmRingingService::class.java))
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                BridgeLog.log(
                    "[스마트 알람] 알람 서비스 시작 불가(${e.javaClass.simpleName} ${e.message.orEmpty()}) — 폴백으로 소리·진동·알림을 직접 실행"
                )
                AlarmNotifier.show(context, request)
                fallbackStart(context, request)
                false
            }
        }

        /** 소리·진동·알림·WakeLock·포그라운드 서비스를 즉시 정리한다 (기상 완료 · 스누즈) */
        fun stop(context: Context) {
            stopFallback()
            try {
                context.stopService(Intent(context, AlarmRingingService::class.java))
            } catch (_: Exception) {
            }
            AlarmNotifier.cancel(context)
            isRinging = false
            activeSessionKey = null
        }

        @Synchronized
        private fun fallbackStart(context: Context, request: AlarmRingRequest) {
            stopFallback()
            val app = context.applicationContext
            val r = AlarmRinger(app)
            val prefs = BridgePrefs(app)
            val item = resolveAlarm(prefs, request)
            // v8.4: 이 알람의 출력 방식(item.outputMode) — 없으면 전역 기본값
            val mode = AlarmOutputMode.effectiveFor(item, prefs.alarmOutputMode)
            r.start(item?.soundUri, mode)
            fallbackRinger = r
            isRinging = true
            activeSessionKey = request.sessionKey
            BridgeLog.log(ringFallbackLogLine(mode, item?.label))
        }

        /**
         * v8.3 → v8.4: 알람 울림 로그 한 줄 — 종류 · 알람 라벨 · 그 알람의 출력 방식에 맞게 쓴다 (순수 Kotlin).
         * 예: `[스마트 알람] 알람 울림 시작 — 얕은 잠 감지 기상 · 알람 평일 출근 · 출력 진동만 · 소리 없음 · 진동 · 포그라운드 서비스(...)`
         */
        fun ringStartLogLine(request: AlarmRingRequest, item: AlarmItem?, mode: AlarmOutputMode): String =
            buildString {
                append("[스마트 알람] 알람 울림 시작 — ").append(kindLabel(request.kind))
                item?.label?.takeIf { it.isNotBlank() }?.let { append(" · 알람 ").append(it) }
                append(" · 출력 ").append(mode.summary)
                if (mode.shouldPlaySound) {
                    append(" · 소리 ").append(item?.soundDisplayName() ?: AlarmItem.DEFAULT_SOUND_TITLE)
                    append(" · 45초 페이드인")
                } else {
                    append(" · 소리 없음")
                }
                if (mode.shouldVibrate) append(" · 진동") else append(" · 진동 없음")
                append(" · 포그라운드 서비스(").append(request.sessionKey).append(")")
            }

        /** v8.3 → v8.4: 서비스 시작 실패 → 프로세스 내 폴백 로그 (알람 라벨이 있으면 함께 남긴다) */
        fun ringFallbackLogLine(mode: AlarmOutputMode, label: String? = null): String =
            "[스마트 알람] 폴백 울림 — " +
                (label?.takeIf { it.isNotBlank() }?.let { "알람 $it · " } ?: "") +
                "출력 ${mode.statusText}"

        @Synchronized
        private fun stopFallback() {
            try {
                fallbackRinger?.stop()
            } catch (_: Exception) {
            }
            fallbackRinger = null
        }

        /**
         * v8.4: 알람 목록에서 이 요청이 울리는 알람 항목을 고른다 (순수 Kotlin — JVM 단위 테스트 대상).
         *  - 실제 알람(스마트·백업·스누즈): 그 알람 ID 의 항목 — 스누즈도 같은 ID 를 그대로 쓰므로 같은 출력 방식을 유지한다.
         *  - 테스트: 가장 가까운 활성 알람 → 첫 알람 (그 알람의 소리·출력 방식을 그대로 미리본다).
         *  - 그 알람이 삭제됐거나 ID 가 없으면 null → 호출부가 전역 기본값으로 폴백한다.
         */
        fun resolveAlarmFrom(items: List<AlarmItem>, request: AlarmRingRequest, nowMs: Long): AlarmItem? =
            if (request.kind == AlarmScheduler.KIND_TEST) {
                AlarmPlanMath.upcoming(items, nowMs).firstOrNull()?.first ?: items.firstOrNull()
            } else {
                items.firstOrNull { it.id == request.alarmId }
            }

        /** 알람 종류별 설정 항목 (테스트는 가장 가까운 활성 알람 → 첫 알람) */
        fun resolveAlarm(prefs: BridgePrefs, request: AlarmRingRequest): AlarmItem? =
            resolveAlarmFrom(prefs.loadAlarms(), request, System.currentTimeMillis())

        fun kindLabel(kind: String): String = when (kind) {
            AlarmScheduler.KIND_SMART -> "얕은 잠 감지 기상"
            AlarmScheduler.KIND_SNOOZE -> "스누즈 기상"
            AlarmScheduler.KIND_TEST -> "알람 소리 테스트"
            else -> "목표 시각 기상(백업)"
        }
    }
}

/**
 * v8.1: 알람 울림 한 세션의 내용 (리시버 → [AlarmRingingService] → 알림 → [AlarmActivity] 로 그대로 전달).
 *
 * [sessionKey] 가 같으면 같은 알람이 이어서 울리는 중이라는 뜻이라 서비스가 소리를 다시 시작하지 않는다.
 */
data class AlarmRingRequest(
    val kind: String,
    val targetMs: Long,
    val triggerAtMs: Long,
    val windowStartMs: Long = 0L,
    val score: Double? = null,
    val movementScore: Double? = null,
    val hrDelta: Double? = null,
    val hrBpm: Int? = null,
    val sensitivity: String? = null,
    val alarmId: String? = null
) {
    val sessionKey: String get() = sessionKeyOf(kind, triggerAtMs, alarmId)

    fun writeTo(intent: Intent): Intent {
        intent.putExtra(AlarmScheduler.EXTRA_KIND, kind)
            .putExtra(AlarmScheduler.EXTRA_TARGET_MS, targetMs)
            .putExtra(AlarmScheduler.EXTRA_TRIGGER_AT_MS, triggerAtMs)
            .putExtra(AlarmScheduler.EXTRA_WINDOW_START_MS, windowStartMs)
        if (score != null) intent.putExtra(AlarmScheduler.EXTRA_SCORE, score)
        if (movementScore != null) intent.putExtra(AlarmScheduler.EXTRA_MOVEMENT_SCORE, movementScore)
        if (hrDelta != null) intent.putExtra(AlarmScheduler.EXTRA_HR_DELTA, hrDelta)
        if (hrBpm != null) intent.putExtra(AlarmScheduler.EXTRA_HR_BPM, hrBpm)
        if (sensitivity != null) intent.putExtra(AlarmScheduler.EXTRA_SENSITIVITY, sensitivity)
        if (!alarmId.isNullOrBlank()) intent.putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        return intent
    }

    companion object {
        fun sessionKeyOf(kind: String, triggerAtMs: Long, alarmId: String?): String =
            "$kind|$triggerAtMs|${alarmId.orEmpty()}"

        fun fromIntent(intent: Intent, nowMs: Long = System.currentTimeMillis()): AlarmRingRequest {
            val triggerAt = intent.getLongExtra(AlarmScheduler.EXTRA_TRIGGER_AT_MS, 0L).let { if (it > 0L) it else nowMs }
            return AlarmRingRequest(
                kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND) ?: AlarmScheduler.KIND_BACKUP,
                targetMs = intent.getLongExtra(AlarmScheduler.EXTRA_TARGET_MS, 0L),
                triggerAtMs = triggerAt,
                windowStartMs = intent.getLongExtra(AlarmScheduler.EXTRA_WINDOW_START_MS, 0L),
                score = if (intent.hasExtra(AlarmScheduler.EXTRA_SCORE)) {
                    intent.getDoubleExtra(AlarmScheduler.EXTRA_SCORE, 0.0)
                } else null,
                movementScore = if (intent.hasExtra(AlarmScheduler.EXTRA_MOVEMENT_SCORE)) {
                    intent.getDoubleExtra(AlarmScheduler.EXTRA_MOVEMENT_SCORE, 0.0)
                } else null,
                hrDelta = if (intent.hasExtra(AlarmScheduler.EXTRA_HR_DELTA)) {
                    intent.getDoubleExtra(AlarmScheduler.EXTRA_HR_DELTA, 0.0)
                } else null,
                hrBpm = if (intent.hasExtra(AlarmScheduler.EXTRA_HR_BPM)) {
                    intent.getIntExtra(AlarmScheduler.EXTRA_HR_BPM, 0)
                } else null,
                sensitivity = intent.getStringExtra(AlarmScheduler.EXTRA_SENSITIVITY),
                alarmId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
            )
        }
    }
}
