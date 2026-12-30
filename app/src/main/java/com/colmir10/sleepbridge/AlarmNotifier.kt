package com.colmir10.sleepbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * v8.1: 스마트 알람 전체 화면 알림.
 *
 * [AlarmRingingService] 가 `startForeground()` 로 이 알림(같은 [NOTIFICATION_ID] 2001)을 올린다.
 * 잠금·화면 꺼짐 상태에서 소리·진동은 서비스가 직접 내고, 이 알림은 `fullScreenIntent` 로
 * 잠금화면 위에 [AlarmActivity] 를 띄우며, `스누즈 (N분)` / `기상 완료` 액션 버튼을 제공한다.
 *
 * v8.1 변경:
 *  - 채널 ID 를 `smart_alarm_fullscreen_v2` 로 새로 만든다 (채널은 만든 뒤 수정할 수 없어
 *    `setBypassDnd(true)` · `VISIBILITY_PUBLIC` · `IMPORTANCE_HIGH` 를 새로 적용). 예전 v6~v8 채널은 삭제.
 *  - 알림 자체는 소리·진동을 내지 않는다 (소리는 서비스의 [AlarmRinger] 가 `USAGE_ALARM` 으로 재생).
 *  - `setForegroundServiceBehavior(IMMEDIATE)` 로 포그라운드 서비스 알림이 지연 없이 즉시 뜬다.
 */
object AlarmNotifier {

    /** v8.1: 방해 금지 우회 · 잠금 화면 공개 · IMPORTANCE_HIGH 를 새로 적용한 채널 */
    const val CHANNEL_ID = "smart_alarm_fullscreen_v2"

    /** v6~v8 이 쓰던 채널 — 새 채널을 만들 때 정리한다 */
    private const val LEGACY_CHANNEL_ID = "smart_alarm_fullscreen"

    const val NOTIFICATION_ID = 2001

    private const val CHANNEL_NAME = "스마트 알람"
    private const val CHANNEL_DESC = "R10 스마트 알람 전체 화면 알림 (방해 금지 우회 · 잠금 화면 공개)"

    private const val REQ_DISMISS = 4201
    private const val REQ_SNOOZE = 4202

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) {
            deleteLegacyChannel(nm)
            return
        }
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
            description = CHANNEL_DESC
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(false)
            setSound(null, null)
            setShowBadge(false)
            // 방해 금지 모드(DND)도 우회 — 알림 정책 접근 권한이 없으면 시스템이 조용히 무시한다
            setBypassDnd(true)
        }
        nm.createNotificationChannel(channel)
        deleteLegacyChannel(nm)
    }

    private fun deleteLegacyChannel(nm: NotificationManager) {
        try {
            if (nm.getNotificationChannel(LEGACY_CHANNEL_ID) != null) nm.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        } catch (_: Exception) {
        }
    }

    fun notificationTitle(request: AlarmRingRequest): String = when (request.kind) {
        AlarmScheduler.KIND_SMART -> "얕은 잠 감지 기상"
        AlarmScheduler.KIND_SNOOZE -> "스누즈 기상"
        AlarmScheduler.KIND_TEST -> "알람 화면 테스트"
        else -> "목표 시각 기상"
    }

    /** v8.4: 이 알람 알림에 적용되는 출력 방식 — 알람별 값(테스트는 미리보기 알람), 없으면 전역 기본값 */
    private fun outputModeFor(context: Context, request: AlarmRingRequest): AlarmOutputMode {
        val prefs = BridgePrefs(context)
        return AlarmOutputMode.effectiveFor(AlarmRingingService.resolveAlarm(prefs, request), prefs.alarmOutputMode)
    }

    fun notificationText(context: Context, request: AlarmRingRequest): String {
        val mode = outputModeFor(context, request)
        return when (request.kind) {
            AlarmScheduler.KIND_SMART -> buildString {
                append("R10이 얕은 잠을 감지했습니다")
                request.score?.let { append(" · 점수 ").append(String.format(java.util.Locale.US, "%.2f", it)) }
                request.hrDelta?.let {
                    append(" · 심박 ").append(String.format(java.util.Locale.US, "%+.0f", it)).append("bpm")
                }
                append(" · 출력 ").append(mode.summary)
            }
            AlarmScheduler.KIND_SNOOZE -> "스누즈 알람이 울렸습니다 · 출력 ${mode.summary}"
            AlarmScheduler.KIND_TEST -> when (mode) {
                AlarmOutputMode.SOUND_ONLY -> "선택한 알람 소리만으로 울립니다 (진동 없음) · 스누즈를 누르면 10초 후 다시 울림"
                AlarmOutputMode.VIBRATE_ONLY -> "진동만으로 울립니다 (소리 없음) · 스누즈를 누르면 10초 후 다시 울림"
                AlarmOutputMode.SOUND_AND_VIBRATE -> "선택한 알람 소리·진동으로 울립니다 · 스누즈를 누르면 10초 후 다시 울림"
            }
            else -> "목표 기상 시각입니다 (백업 알람) · 출력 ${mode.summary}"
        }
    }

    /** 알람 종류별 스누즈 버튼 문구 — 실제 알람은 그 알람의 스누즈 분, 테스트는 10초 */
    private fun snoozeActionLabel(context: Context, request: AlarmRingRequest): String =
        if (request.kind == AlarmScheduler.KIND_TEST) {
            "스누즈 (${AlarmScheduler.TEST_SNOOZE_MS / 1000}초)"
        } else {
            val alarm = BridgePrefs(context).findAlarm(request.alarmId)
            "스누즈 (${alarm?.snoozeMinutes ?: AlarmItem.DEFAULT_SNOOZE_MINUTES}분)"
        }

    /**
     * 알람 알림을 만든다: IMPORTANCE_HIGH · CATEGORY_ALARM · VISIBILITY_PUBLIC · fullScreenIntent →
     * [AlarmActivity] · `스누즈` / `기상 완료` 액션 · 탭하면 [AlarmActivity] 열기.
     */
    fun buildNotification(context: Context, request: AlarmRingRequest): Notification {
        ensureChannel(context)
        val intent = AlarmActivity.createIntent(context, request)
        val pi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val dismissPi = PendingIntent.getBroadcast(
            context,
            REQ_DISMISS,
            AlarmReceiver.notificationActionIntent(context, AlarmReceiver.ACTION_NOTIF_DISMISS, request),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozePi = PendingIntent.getBroadcast(
            context,
            REQ_SNOOZE,
            AlarmReceiver.notificationActionIntent(context, AlarmReceiver.ACTION_NOTIF_SNOOZE, request),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(notificationTitle(request))
            .setContentText(notificationText(context, request))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSound(null)
            .setVibrate(null)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, snoozeActionLabel(context, request), snoozePi)
            .addAction(0, "기상 완료", dismissPi)
            .build()
    }

    /**
     * 서비스 승격 없이 알림만 게시하는 폴백 경로 (서비스의 `startForeground` 와 같은 ID 2001 —
     * 같은 ID 라서 둘 중 먼저 올라간 알림을 나중 것이 그대로 대체한다).
     */
    fun show(context: Context, request: AlarmRingRequest) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(context, request))
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
        // 화면이 켜져 있으면 fullScreenIntent 는 heads-up 으로만 보일 수 있다 → 직접 띄우기도 시도
        try {
            context.startActivity(
                AlarmActivity.createIntent(context, request).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    fun cancel(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }
}
