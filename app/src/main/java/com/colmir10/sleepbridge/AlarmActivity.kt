package com.colmir10.sleepbridge

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * v6/v7/v8/v8.1: 잠금화면/전체 화면 스마트 알람.
 *
 *  - v8.1 부터 **소리·진동·WakeLock·알림은 [AlarmRingingService] 가 담당한다.** 이 화면은 열릴 때
 *    서비스에 같은 [AlarmRingRequest] 로 "울려 주세요"를 다시 알릴 뿐이고, 이미 같은 세션으로 울리는
 *    중이면 서비스가 소리를 중복 시작하지 않는다. 테스트 미리보기(KIND_TEST)도 같은 서비스로 울린다.
 *  - [AlarmNotifier] 의 fullScreenIntent 로 잠금화면 위에 뜬다 (showWhenLocked + turnScreenOn).
 *    v8.1: `KeyguardManager.requestDismissKeyguard()` 를 완전히 제거했다 — 삼성 One UI 보안 잠금화면
 *    (PIN/패턴/지문)에서 잠금 해제 프롬프트를 띄우고 화면이 뒤로 가버리던 원인이었다.
 *    이제 `setShowWhenLocked(true)` + `setTurnScreenOn(true)` + `FLAG_KEEP_SCREEN_ON` +
 *    `FLAG_ALLOW_LOCK_WHILE_SCREEN_ON` 만 유지해 잠금화면 '위'에 그대로 뜬다.
 *  - v8 오터치 방지 UI:
 *      · **기상 완료** = 커스텀 [SlideToDismissView] — 핸들을 오른쪽으로 80% 이상 밀어야 실행된다.
 *      · **스누즈 (N분)** = 슬라이드 위의 작고 낮은 알약 버튼 — 폰을 집다가 실수로 눌릴 확률을 줄였다.
 *      · 스누즈 → 소리 정지 + 남은 백업 알람 취소 + 이 알람의 스누즈 분으로 스누즈 알람 예약([AlarmActions.snooze]).
 *      · 기상 완료 → 소리 정지 + 남은 알람 취소 + (1회성 알람이면 그 알람만 OFF) + 다음 활성 알람 예약 +
 *        [BridgeForegroundService] 에 기상 완료 신호 ([AlarmActions.completeWake]).
 *      · 알림(잠금화면)의 `기상 완료` / `스누즈` 버튼도 같은 [AlarmActions] 를 쓰고, 이 화면이 떠 있으면
 *        [finishIfActive] 로 닫는다.
 *  - v8 예약 intent 에는 [AlarmScheduler.EXTRA_ALARM_ID] 가 실려 그 알람의 스누즈·소리·민감도·라벨을 쓴다.
 *  - v8.4: 소리 줄·테스트 설명은 **그 알람의 출력 방식**(`AlarmItem.outputMode` — 없으면 전역 기본값)을 보여 준다.
 *  - v7 테스트 모드(KIND_TEST): 메인 화면의 `알람 화면 미리보기 (바로 열기)` · `알람 소리 테스트 (10초 후)`
 *    모두 이 화면을 실제 알람과 똑같이(같은 슬라이드 바 + 작은 스누즈 버튼) 보여 주고, 상단에 `[테스트]` 배지를 띄운다.
 *      · 스누즈를 누르면 실제 N분 스누즈를 잡지 않고, 이 화면에서 카운트다운 뒤 **10초 후 다시 울린다**
 *        (`AlarmScheduler.TEST_SNOOZE_MS`). 카운트다운 중에도 슬라이드로 바로 기상 완료할 수 있다.
 *      · 기상 완료(슬라이드)를 하면 소리·진동만 끄고 닫는다 — 실제 알람 예약·자동 이력 동기화는 건드리지 않는다.
 *      · 자동으로 닫히지 않는다 (스누즈·기상 완료를 직접 체험).
 */
class AlarmActivity : AppCompatActivity() {

    private lateinit var prefs: BridgePrefs
    private lateinit var tvAlarmTestBadge: TextView
    private lateinit var tvAlarmLabel: TextView
    private lateinit var tvAlarmClock: TextView
    private lateinit var tvAlarmReason: TextView
    private lateinit var tvAlarmDetail: TextView
    private lateinit var tvAlarmSound: TextView
    private lateinit var btnAlarmSnooze: Button
    private lateinit var slideToDismiss: SlideToDismissView

    private var kind: String = AlarmScheduler.KIND_BACKUP
    private var targetMs: Long = 0L
    private var triggerAtMs: Long = 0L
    private var windowStartMs: Long = 0L
    private var score: Double? = null
    private var movementScore: Double? = null
    private var hrDelta: Double? = null
    private var hrBpm: Int? = null
    private var sensitivity: String? = null
    private var alarmId: String? = null
    private var alarm: AlarmItem? = null
    private var snoozeJob: Job? = null
    private var testSnoozeRemainingSec: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm)
        prefs = BridgePrefs(this)
        activeRef = WeakReference(this)

        tvAlarmTestBadge = findViewById(R.id.tvAlarmTestBadge)
        tvAlarmLabel = findViewById(R.id.tvAlarmLabel)
        tvAlarmClock = findViewById(R.id.tvAlarmClock)
        tvAlarmReason = findViewById(R.id.tvAlarmReason)
        tvAlarmDetail = findViewById(R.id.tvAlarmDetail)
        tvAlarmSound = findViewById(R.id.tvAlarmSound)
        btnAlarmSnooze = findViewById(R.id.btnAlarmSnooze)
        slideToDismiss = findViewById(R.id.slideToDismiss)

        setupLockScreenWindow()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // 뒤로가기로는 알람을 끌 수 없다 — 슬라이드(기상 완료)·스누즈만 사용
            }
        })

        btnAlarmSnooze.setOnClickListener { snooze() }
        slideToDismiss.label = "밀어서 기상 완료 >>>"
        slideToDismiss.onDismissed = { completeWake() }

        bindFromIntent(intent)
        ensureRinging()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        snoozeJob?.cancel()
        snoozeJob = null
        testSnoozeRemainingSec = 0
        slideToDismiss.reset()
        bindFromIntent(intent)
        ensureRinging()
    }

    /**
     * v8.1: 잠금화면 '위'에 뜨는 것만 맞춘다.
     * `requestDismissKeyguard()` 는 절대 호출하지 않는다 — 보안 잠금화면에서 잠금 해제 프롬프트를 띄우고
     * 화면이 뒤로 가버려 "해제해야 알람이 보이는" 문제를 만들었다.
     */
    private fun setupLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
        )
    }

    private fun bindFromIntent(intent: Intent) {
        kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND) ?: AlarmScheduler.KIND_BACKUP
        targetMs = intent.getLongExtra(AlarmScheduler.EXTRA_TARGET_MS, 0L)
        triggerAtMs = intent.getLongExtra(AlarmScheduler.EXTRA_TRIGGER_AT_MS, 0L)
        windowStartMs = intent.getLongExtra(AlarmScheduler.EXTRA_WINDOW_START_MS, 0L)
        score = if (intent.hasExtra(AlarmScheduler.EXTRA_SCORE)) intent.getDoubleExtra(AlarmScheduler.EXTRA_SCORE, 0.0) else null
        movementScore = if (intent.hasExtra(AlarmScheduler.EXTRA_MOVEMENT_SCORE)) {
            intent.getDoubleExtra(AlarmScheduler.EXTRA_MOVEMENT_SCORE, 0.0)
        } else null
        hrDelta = if (intent.hasExtra(AlarmScheduler.EXTRA_HR_DELTA)) intent.getDoubleExtra(AlarmScheduler.EXTRA_HR_DELTA, 0.0) else null
        hrBpm = if (intent.hasExtra(AlarmScheduler.EXTRA_HR_BPM)) intent.getIntExtra(AlarmScheduler.EXTRA_HR_BPM, 0) else null
        sensitivity = intent.getStringExtra(AlarmScheduler.EXTRA_SENSITIVITY)
        alarmId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
        alarm = prefs.findAlarm(alarmId)
        if (alarm == null && kind != AlarmScheduler.KIND_TEST) {
            // 알람이 삭제·변경됐어도 울린 알람 자체는 기본값으로 계속 울린다
            alarm = null
        }
        testSnoozeRemainingSec = 0
        if (triggerAtMs <= 0L) triggerAtMs = System.currentTimeMillis()
        render()
    }

    /** 이 알람에 적용할 스누즈 분 */
    private fun snoozeMinutes(): Int = when (kind) {
        AlarmScheduler.KIND_TEST -> previewAlarm()?.snoozeMinutes ?: AlarmItem.DEFAULT_SNOOZE_MINUTES
        else -> alarm?.snoozeMinutes ?: AlarmItem.DEFAULT_SNOOZE_MINUTES
    }

    /** 테스트 미리보기에 쓸 알람 (가장 가까운 활성 알람 → 첫 알람 → 없음) */
    private fun previewAlarm(): AlarmItem? {
        val items = prefs.loadAlarms()
        return AlarmPlanMath.upcoming(items, System.currentTimeMillis()).firstOrNull()?.first ?: items.firstOrNull()
    }

    private fun soundTitleForDisplay(): String = when (kind) {
        AlarmScheduler.KIND_TEST -> previewAlarm()?.soundDisplayName() ?: AlarmItem.DEFAULT_SOUND_TITLE
        else -> alarm?.soundDisplayName() ?: AlarmItem.DEFAULT_SOUND_TITLE
    }

    /**
     * v8.4: 이 화면의 알람에 실제로 적용되는 출력 방식.
     *  - 실제 알람(스마트·백업·스누즈): 그 알람의 `outputMode` — 없으면(이전 알람·삭제된 알람) 전역 기본값.
     *  - 테스트: 미리보기 중인 가장 가까운 활성 알람의 `outputMode` — 알람이 없으면 전역 기본값.
     */
    private fun outputModeForDisplay(): AlarmOutputMode = when (kind) {
        AlarmScheduler.KIND_TEST -> previewAlarm()?.effectiveOutputMode(prefs.alarmOutputMode) ?: prefs.alarmOutputMode
        else -> alarm?.effectiveOutputMode(prefs.alarmOutputMode) ?: prefs.alarmOutputMode
    }

    private fun labelSuffix(): String {
        val label = alarm?.label?.takeIf { it.isNotBlank() } ?: return ""
        return " · $label"
    }

    private fun repeatSuffix(): String {
        val a = alarm ?: return ""
        return if (kind == AlarmScheduler.KIND_TEST) "" else " · ${a.repeatSummary()}"
    }

    private fun render() {
        val zone = ZoneId.systemDefault()
        // v8.4: 이 알람의 출력 방식(알람별 값 — 없으면 전역 기본값)에 따라 소리 줄을 바꿔 보여 준다
        val outputMode = outputModeForDisplay()
        tvAlarmClock.text = HHMM.withZone(zone).format(Instant.ofEpochMilli(triggerAtMs))
        tvAlarmSound.text = when (outputMode) {
            AlarmOutputMode.VIBRATE_ONLY -> "알람 출력: 진동만 (소리 없음) · 진동 패턴 반복"
            AlarmOutputMode.SOUND_ONLY -> "알람 출력: 소리만 (진동 없음) · 알람 소리: ${soundTitleForDisplay()} · 45초 동안 점점 커짐"
            AlarmOutputMode.SOUND_AND_VIBRATE -> "알람 출력: 소리 + 진동 · 알람 소리: ${soundTitleForDisplay()} · 45초 동안 점점 커짐"
        }
        val snoozeMin = snoozeMinutes()

        // 테스트 배지는 테스트 모드에서만 보인다
        tvAlarmTestBadge.visibility = if (kind == AlarmScheduler.KIND_TEST) View.VISIBLE else View.GONE
        tvAlarmTestBadge.text = if (testSnoozeRemainingSec > 0) {
            "[테스트] · 스누즈됨 — ${testSnoozeRemainingSec}초 뒤 다시 울립니다"
        } else {
            "[테스트] · 스누즈 누르면 10초 후 다시 울림"
        }

        when (kind) {
            AlarmScheduler.KIND_SMART -> {
                tvAlarmLabel.text = "콜미 R10 스마트 알람${labelSuffix()}"
                tvAlarmReason.text = "얕은 잠 감지 기상"
                tvAlarmDetail.text = buildString {
                    triggerAtMs.takeIf { it > 0L }?.let { append(HHMM.withZone(zone).format(Instant.ofEpochMilli(it))) }
                    append(" 기상")
                    if (targetMs > 0L) append(" · 목표 ${HHMM.withZone(zone).format(Instant.ofEpochMilli(targetMs))}")
                    append(repeatSuffix())
                    score?.let { append(String.format(Locale.US, " · 점수 %.2f", it)) }
                    val parts = ArrayList<String>()
                    movementScore?.let { parts.add(String.format(Locale.US, "움직임 %.2f", it)) }
                    hrDelta?.let { parts.add(String.format(Locale.US, "심박 %+.0fbpm", it)) }
                    if (parts.isNotEmpty()) append(" (${parts.joinToString(" · ")})")
                    hrBpm?.let { append(" · 현재 ${it}bpm") }
                    val sensName = sensitivity ?: alarm?.sensitivity?.name
                    sensName?.let { AlarmSensitivity.fromName(it) }?.let { append(" · 민감도 ${it.label}") }
                    append(rawStreamHint())
                }
            }

            AlarmScheduler.KIND_SNOOZE -> {
                tvAlarmLabel.text = "콜미 R10 스마트 알람${labelSuffix()}"
                tvAlarmReason.text = "스누즈 기상"
                tvAlarmDetail.text = buildString {
                    append("스누즈 알람이 울렸습니다")
                    if (targetMs > 0L) append(" · 목표 ${HHMM.withZone(zone).format(Instant.ofEpochMilli(targetMs))}")
                    append(repeatSuffix())
                }
            }

            AlarmScheduler.KIND_TEST -> {
                tvAlarmLabel.text = "콜미 R10 스마트 알람"
                tvAlarmReason.text = if (testSnoozeRemainingSec > 0) "테스트 스누즈 — 잠시 후 다시 울립니다" else "알람 화면 테스트"
                val testOutputDesc = when (outputMode) {
                    AlarmOutputMode.SOUND_AND_VIBRATE -> "소리 + 진동 · 45초 페이드인"
                    AlarmOutputMode.SOUND_ONLY -> "소리만 (진동 없음) · 45초 페이드인"
                    AlarmOutputMode.VIBRATE_ONLY -> "진동만 (소리 없음)"
                }
                tvAlarmDetail.text =
                    "실제 알람과 같은 화면 · ${testOutputDesc}입니다.\n" +
                        "`스누즈 (${snoozeMin}분)`을 누르면 이 테스트에서는 10초 뒤 이 화면에서 다시 울립니다.\n" +
                        "오른쪽으로 밀어 `기상 완료`하면 알람 출력만 끄고 닫습니다 (알람 예약·자동 이력 동기화는 그대로)."
            }

            else -> {
                tvAlarmLabel.text = "콜미 R10 스마트 알람${labelSuffix()}"
                tvAlarmReason.text = "목표 시각 기상"
                tvAlarmDetail.text = buildString {
                    if (targetMs > 0L) append("목표 시각 ${HHMM.withZone(zone).format(Instant.ofEpochMilli(targetMs))} · ")
                    append("백업 알람 (R10 연결이나 배터리와 무관하게 무조건 울립니다)")
                    append(repeatSuffix())
                    append(rawStreamHint())
                }
            }
        }
        btnAlarmSnooze.text = "스누즈 (${snoozeMin}분)"
        btnAlarmSnooze.contentDescription = "스누즈 ${snoozeMin}분 뒤 다시 울림"
    }

    /**
     * v8.6: 이번 기상 창에서 RAW 스트림(A1 04 04)을 쓴 밤이면 알람 화면에 안내 한 줄 —
     * 기상 완료 뒤 자동 동기화를 먼저 시도하고, 링이 멈췄으면 충전기에 올려야 복구된다.
     */
    private fun rawStreamHint(): String {
        if (kind == AlarmScheduler.KIND_TEST) return ""
        if (!prefs.rawStreamMayBeRunning && !prefs.rawWedgeNotice) return ""
        return "\n⚠ RAW 스트림 사용 — 기상 완료 시 이력 동기화를 먼저 시도한 뒤 스트림을 정지합니다. " +
            "링이 반응하지 않으면 충전기에 잠깐 올렸다 떼 주세요."
    }

    /** 지금 화면이 나타내는 알람 세션 — 서비스·알림·기상 완료/스누즈가 모두 이 값을 공유한다 */
    private fun ringRequest(): AlarmRingRequest = AlarmRingRequest(
        kind = kind,
        targetMs = targetMs,
        triggerAtMs = triggerAtMs,
        windowStartMs = windowStartMs,
        score = score,
        movementScore = movementScore,
        hrDelta = hrDelta,
        hrBpm = hrBpm,
        sensitivity = sensitivity,
        alarmId = alarmId
    )

    /**
     * v8.1: 소리·진동·알림은 항상 [AlarmRingingService] 가 낸다. 이미 같은 세션으로 울리는 중이면
     * 서비스가 소리를 다시 시작하지 않으므로 중복 재생이 없다. (테스트 미리보기도 같은 서비스로 울린다)
     */
    private fun ensureRinging() {
        AlarmRingingService.start(this, ringRequest())
    }

    private fun snooze() {
        if (kind == AlarmScheduler.KIND_TEST) {
            // v7 테스트 스누즈: 실제 스누즈(N분) 예약 없이 이 화면에서 10초 뒤 다시 울린다
            startTestSnooze()
            return
        }
        AlarmActions.snooze(this, ringRequest())
        finish()
    }

    private fun completeWake() {
        snoozeJob?.cancel()
        snoozeJob = null
        testSnoozeRemainingSec = 0
        AlarmActions.completeWake(this, ringRequest())
        finish()
    }

    override fun onDestroy() {
        snoozeJob?.cancel()
        snoozeJob = null
        if (activeRef?.get() === this) activeRef = null
        // v8.1: 소리·진동·알림은 AlarmRingingService 소유다 — 이 화면이 닫혀도(시스템이 화면을 정리해도)
        //       사용자가 기상 완료/스누즈를 누르기 전까지 알람은 계속 울린다.
        super.onDestroy()
    }

    /** v7 테스트 스누즈: 소리를 끄고 10초 카운트다운 뒤 같은 화면에서 다시 울린다 (실제 알람 예약·이력 동기화 무변경) */
    private fun startTestSnooze() {
        AlarmRingingService.stop(this)
        snoozeJob?.cancel()
        slideToDismiss.reset()
        val totalSec = (AlarmScheduler.TEST_SNOOZE_MS / 1000L).toInt().coerceAtLeast(1)
        testSnoozeRemainingSec = totalSec
        render()
        BridgeLog.log(
            "[스마트 알람] 테스트 스누즈 — ${totalSec}초 뒤 이 화면에서 다시 울립니다 (실제 스누즈 예약·백업 알람·이력 동기화는 변경 없음)"
        )
        snoozeJob = lifecycleScope.launch {
            for (remaining in totalSec downTo 1) {
                testSnoozeRemainingSec = remaining
                render()
                delay(1_000L)
            }
            testSnoozeRemainingSec = 0
            slideToDismiss.reset()
            render()
            ensureRinging()
            BridgeLog.log("[스마트 알람] 테스트 스누즈(${totalSec}초) 재알람")
        }
    }

    companion object {
        private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** 화면이 떠 있을 때 알림 액션(기상 완료·스누즈)이 이 화면을 바로 닫을 수 있게 하는 약한 참조 */
        @Volatile
        private var activeRef: WeakReference<AlarmActivity>? = null

        /** 알림의 `기상 완료` / `스누즈` 버튼으로 처리했을 때 떠 있는 알람 화면을 닫는다 */
        fun finishIfActive() {
            val activity = activeRef?.get() ?: return
            activity.runOnUiThread {
                try {
                    if (!activity.isFinishing) activity.finish()
                } catch (_: Exception) {
                }
            }
        }

        fun createIntent(context: Context, request: AlarmRingRequest): Intent = createIntent(
            context = context,
            kind = request.kind,
            targetMs = request.targetMs,
            triggerAtMs = request.triggerAtMs,
            score = request.score,
            movementScore = request.movementScore,
            hrDelta = request.hrDelta,
            hrBpm = request.hrBpm,
            sensitivity = request.sensitivity,
            windowStartMs = request.windowStartMs,
            alarmId = request.alarmId
        )

        fun createIntent(
            context: Context,
            kind: String,
            targetMs: Long,
            triggerAtMs: Long,
            score: Double?,
            movementScore: Double?,
            hrDelta: Double?,
            hrBpm: Int?,
            sensitivity: String?,
            windowStartMs: Long = 0L,
            alarmId: String? = null
        ): Intent {
            val intent = Intent(context, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(AlarmScheduler.EXTRA_KIND, kind)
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
    }
}
