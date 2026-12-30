package com.colmir10.sleepbridge

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * v6/v8: 스마트 알람 예약 (AlarmManager.setAlarmClock).
 *
 * setAlarmClock 은 Doze 를 뚫고 정확한 시각에 깨우며, 상태바에 알람 아이콘을 띄운다.
 * v8 부터는 켜진 알람 여러 개 중 **가장 먼저 다가오는 알람 1건**만 예약하고, 그 알람 ID
 * ([EXTRA_ALARM_ID]) 를 함께 실어 보낸다. 알람을 추가·수정·삭제·토글하거나 기상 완료하면
 * 매번 [scheduleNext] 로 다시 계산한다.
 *
 * 예약하는 알람은 세 가지다:
 *
 *  1) 감시 시작 — 기상 창 시작([target - windowMinutes]) 또는 밤새 연결 시작(창 시작 - 8시간).
 *     [AlarmReceiver] 가 [BridgeForegroundService] 를 스마트 알람 모드로 깨운다.
 *  2) 백업 알람 — 목표 시각 정각. BLE 가 끊겼거나 링 배터리가 0%여도 무조건 울린다.
 *  3) 스누즈 / 10초 테스트 알람.
 *
 * 예약 시각 계산 자체는 순수 Kotlin 인 [AlarmPlanMath] 가 담당한다.
 */
object AlarmScheduler {

    // ---- 액션 ----
    const val ACTION_WAKE_WINDOW_START = "com.colmir10.sleepbridge.action.ALARM_WAKE_WINDOW_START"
    const val ACTION_OVERNIGHT_START = "com.colmir10.sleepbridge.action.ALARM_OVERNIGHT_START"
    const val ACTION_BACKUP_ALARM = "com.colmir10.sleepbridge.action.ALARM_BACKUP"
    const val ACTION_SNOOZE_ALARM = "com.colmir10.sleepbridge.action.ALARM_SNOOZE"
    const val ACTION_TEST_ALARM = "com.colmir10.sleepbridge.action.ALARM_TEST"

    // ---- 리시버 → 서비스/액티비티 엑스트라 ----
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_TARGET_MS = "target_ms"
    const val EXTRA_WINDOW_START_MS = "window_start_ms"
    const val EXTRA_TRIGGER_AT_MS = "trigger_at_ms"
    const val EXTRA_KIND = "alarm_kind"
    const val EXTRA_SCORE = "score"
    const val EXTRA_MOVEMENT_SCORE = "movement_score"
    const val EXTRA_HR_DELTA = "hr_delta"
    const val EXTRA_HR_BPM = "hr_bpm"
    const val EXTRA_SENSITIVITY = "sensitivity"

    // ---- 알람 종류 (AlarmActivity 표시용) ----
    const val KIND_SMART = "smart"
    const val KIND_BACKUP = "backup"
    const val KIND_SNOOZE = "snooze"
    const val KIND_TEST = "test"

    // ---- 요청 코드 ----
    private const val REQ_WAKE = 4101
    private const val REQ_OVERNIGHT = 4102
    private const val REQ_BACKUP = 4104
    private const val REQ_SNOOZE = 4105
    private const val REQ_TEST = 4106

    /** 알람 소리 테스트까지 기다리는 시간 */
    const val TEST_DELAY_MS: Long = 10_000L

    /** v7: 테스트 화면에서 `스누즈 (N분)`을 눌렀을 때 다시 울리는 간격 (실제 N분 대신 10초 체험 — AlarmActivity 안에서 카운트다운) */
    const val TEST_SNOOZE_MS: Long = 10_000L

    // ---------------------------------------------------------------------
    // 권한 확인 · 설정 화면 열기
    // ---------------------------------------------------------------------

    /** Android 12(S)+ 정확한 알람 권한. 12/12L 은 기본 허용, 13+ 는 USE_EXACT_ALARM 으로 자동 부여된다. */
    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    /** Android 14+(34) 전체 화면 인텐트 권한. 알람 앱은 기본 부여되지만 설정에서 꺼져 있을 수 있다. */
    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        return nm.canUseFullScreenIntent()
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------------
    // 예약
    // ---------------------------------------------------------------------

    /**
     * v8: 켜진 알람 전체 중 가장 먼저 다가오는 알람 1건의 감시 시작 + 백업 알람을 예약한다.
     *  - 먼저 이전 스마트 알람 예약(감시 시작·백업)을 취소한다.
     *  - 감시 시작이 이미 지났으면(기상 창 안 등) 서비스를 지금 바로 시작한다.
     *  - [afterMs] 는 "이 시각보다 뒤"의 목표 시각을 고른다 (기상 완료 뒤 다음 알람 예약용).
     * @return 예약한 계획 (켜진 알람이 없으면 null)
     */
    fun scheduleNext(context: Context, afterMs: Long = System.currentTimeMillis()): AlarmPlanMath.Planned? {
        val prefs = BridgePrefs(context)
        cancelScheduled(context)
        val now = System.currentTimeMillis()
        val plan = AlarmPlanMath.planNext(prefs.loadAlarms(), maxOf(now, afterMs), prefs.onlyInWindow) ?: return null
        schedulePlan(context, plan)
        return plan
    }

    /** 설정 변경 없이 지금 설정의 다음 알람을 다시 잡는다 */
    fun reschedule(context: Context) {
        scheduleNext(context)
    }

    private fun schedulePlan(context: Context, plan: AlarmPlanMath.Planned) {
        val now = System.currentTimeMillis()
        val name = plan.label.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        if (plan.monitoringStartMs > now + 2_000L) {
            val action = if (plan.onlyInWindow) ACTION_WAKE_WINDOW_START else ACTION_OVERNIGHT_START
            val req = if (plan.onlyInWindow) REQ_WAKE else REQ_OVERNIGHT
            setAlarmClock(context, plan.monitoringStartMs, action, req, plan.targetMs, plan.windowStartMs, plan.alarmId)
            BridgeLog.log(
                "[스마트 알람] 예약: ${if (plan.onlyInWindow) "기상 창 시작" else "밤새 연결 시작"} " +
                    "${formatClock(plan.monitoringStartMs)} · 목표 ${formatClock(plan.targetMs)}$name"
            )
        } else if (plan.targetMs > now) {
            // 기상 창 안(또는 밤새 연결 시작 시각이 이미 지남) → 감시를 지금 시작
            try {
                BridgeForegroundService.startSmartAlarm(context, plan.targetMs, plan.windowStartMs, plan.alarmId)
                BridgeLog.log("[스마트 알람] 감시 시작 시각이 이미 지나 바로 시작합니다 · 목표 ${formatClock(plan.targetMs)}$name")
            } catch (e: Exception) {
                BridgeLog.log("[스마트 알람] 서비스 시작 실패: ${e.javaClass.simpleName} ${e.message ?: ""}")
            }
        }
        if (plan.targetMs > now) {
            setAlarmClock(context, plan.targetMs, ACTION_BACKUP_ALARM, REQ_BACKUP, plan.targetMs, plan.windowStartMs, plan.alarmId)
            BridgeLog.log("[스마트 알람] 백업 알람 예약: 목표 시각 ${formatClock(plan.targetMs)}$name")
        }
    }

    /** 스누즈 알람 한 번 예약 (지금부터 [delayMs] 뒤) */
    fun scheduleSnooze(
        context: Context,
        delayMs: Long,
        targetMs: Long,
        windowStartMs: Long,
        alarmId: String? = null
    ): Boolean {
        val at = System.currentTimeMillis() + delayMs.coerceAtLeast(1_000L)
        val ok = setAlarmClock(context, at, ACTION_SNOOZE_ALARM, REQ_SNOOZE, targetMs, windowStartMs, alarmId)
        BridgeLog.log(
            if (ok) "[스마트 알람] 스누즈 예약: ${formatClock(at)}"
            else "[스마트 알람] 스누즈 예약 실패"
        )
        return ok
    }

    /** [delayMs] 뒤 테스트 알람 (기본 10초 — 알람 소리 테스트 · 잠금화면 전체 화면 확인). 실제 스마트 알람 예약은 건드리지 않는다 */
    fun scheduleTestAlarm(context: Context, delayMs: Long = TEST_DELAY_MS): Boolean {
        val at = System.currentTimeMillis() + delayMs.coerceAtLeast(1_000L)
        return setAlarmClock(context, at, ACTION_TEST_ALARM, REQ_TEST, 0L, 0L, null)
    }

    private fun setAlarmClock(
        context: Context,
        triggerAtMs: Long,
        action: String,
        requestCode: Int,
        targetMs: Long,
        windowStartMs: Long,
        alarmId: String?
    ): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).setAction(action)
            .putExtra(EXTRA_TARGET_MS, targetMs)
            .putExtra(EXTRA_WINDOW_START_MS, windowStartMs)
        if (!alarmId.isNullOrBlank()) intent.putExtra(EXTRA_ALARM_ID, alarmId)
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showIntent = PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMs, showIntent), pi)
            true
        } catch (e: SecurityException) {
            // v8.1: 정확한 알람 권한이 없을 때도 Doze 중 가능한 빨리 깨도록 setAndAllowWhileIdle 로 대신 예약한다
            BridgeLog.log("[스마트 알람] 정확한 알람 권한 없음 — setAndAllowWhileIdle 로 대신 예약합니다")
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    // ---------------------------------------------------------------------
    // 취소
    // ---------------------------------------------------------------------

    private fun cancel(context: Context, action: String, requestCode: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, AlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        try {
            am.cancel(pi)
            pi.cancel()
        } catch (_: Exception) {
        }
    }

    /** 감시 시작 · 백업 예약 취소 */
    fun cancelScheduled(context: Context) {
        cancel(context, ACTION_WAKE_WINDOW_START, REQ_WAKE)
        cancel(context, ACTION_OVERNIGHT_START, REQ_OVERNIGHT)
        cancel(context, ACTION_BACKUP_ALARM, REQ_BACKUP)
    }

    fun cancelWakeAndOvernight(context: Context) {
        cancel(context, ACTION_WAKE_WINDOW_START, REQ_WAKE)
        cancel(context, ACTION_OVERNIGHT_START, REQ_OVERNIGHT)
    }

    fun cancelBackup(context: Context) {
        cancel(context, ACTION_BACKUP_ALARM, REQ_BACKUP)
    }

    fun cancelSnooze(context: Context) {
        cancel(context, ACTION_SNOOZE_ALARM, REQ_SNOOZE)
    }

    fun cancelTest(context: Context) {
        cancel(context, ACTION_TEST_ALARM, REQ_TEST)
    }

    /** 스마트 알람 스위치를 끌 때: 모든 예약 취소 */
    fun cancelAll(context: Context) {
        cancelScheduled(context)
        cancelSnooze(context)
        cancelTest(context)
    }

    private fun formatClock(ms: Long): String {
        if (ms <= 0L) return "?"
        return java.time.format.DateTimeFormatter.ofPattern("HH:mm")
            .withZone(java.time.ZoneId.systemDefault())
            .format(java.time.Instant.ofEpochMilli(ms))
    }
}
