package com.colmir10.sleepbridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * v6/v8/v8.1: 스마트 알람 예약(`AlarmManager.setAlarmClock`)을 받는 리시버.
 *
 * v8 부터는 예약마다 [AlarmScheduler.EXTRA_ALARM_ID] 로 알람 항목 ID 가 함께 온다 — 그 알람의
 * 민감도·창·스누즈·소리를 정확히 사용한다.
 *
 * v8.1 부터 **모든 알람 발동 경로가 [AlarmRingingService](포그라운드 서비스)를 거친다**:
 *   - 백업 알람(`ACTION_BACKUP_ALARM`) · 스누즈 알람(`ACTION_SNOOZE_ALARM`) · 테스트(`ACTION_TEST_ALARM`)
 *     → [AlarmRingingService.start] 로 소리·진동·WakeLock·fullScreenIntent 알림을 즉시 올린다.
 *     잠금·화면 꺼짐 상태에서 AlarmActivity 가 바로 뜨지 않아도 **정각에 소리·진동이 울린다.**
 *     (`setAlarmClock` 은 Doze 를 뚫고 정확히 깨어나며, 이 브로드캐스트 처리 중의 포그라운드 서비스
 *      시작은 시스템이 허용한다. 그래도 막히면 서비스 쪽에서 [AlarmRinger]+[AlarmNotifier] 로 폴백.)
 *   - 알림 액션 `기상 완료` / `스누즈`(`ACTION_NOTIF_DISMISS` / `ACTION_NOTIF_SNOOZE`)
 *     → [AlarmActions.completeWake] / [AlarmActions.snooze] (+ 열려 있는 [AlarmActivity] 닫기)
 *   - `ACTION_WAKE_WINDOW_START` / `ACTION_OVERNIGHT_START`
 *     → 해당 알람이 켜져 있으면 [BridgeForegroundService] 를 스마트 알람 모드로 시작.
 *   - `BOOT_COMPLETED` / `TIME_SET` / `TIMEZONE_CHANGED` / `MY_PACKAGE_REPLACED`
 *     → 켜진 알람 중 가장 가까운 알람을 다시 예약한다.
 *
 * onReceive 는 [goAsync] 로 감싸 짧은 처리(예약 갱신·서비스 시작·알림 예약)가 끝날 때까지 프로세스
 * 우선순위를 유지한 뒤 반드시 `finish()` 한다.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pendingResult = goAsync()
        try {
            handle(context.applicationContext, action, intent)
        } catch (e: Exception) {
            BridgeLog.log("[스마트 알람] 수신 처리 오류($action): ${e.javaClass.simpleName} ${e.message.orEmpty()}")
        } finally {
            try {
                pendingResult.finish()
            } catch (_: Exception) {
            }
        }
    }

    private fun handle(context: Context, action: String, intent: Intent) {
        val prefs = BridgePrefs(context)

        when (action) {
            AlarmScheduler.ACTION_WAKE_WINDOW_START,
            AlarmScheduler.ACTION_OVERNIGHT_START -> {
                val alarmId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
                val alarm = prefs.findAlarm(alarmId)
                if (alarm == null || !alarm.enabled) {
                    BridgeLog.log("[스마트 알람] 꺼졌거나 삭제된 알람(${alarmId ?: "?"}) — 감시를 시작하지 않고 다음 알람을 다시 예약합니다")
                    try {
                        AlarmScheduler.scheduleNext(context)
                    } catch (_: Exception) {
                    }
                    return
                }
                val targetMs = intent.getLongExtra(AlarmScheduler.EXTRA_TARGET_MS, 0L)
                val windowStartMs = intent.getLongExtra(AlarmScheduler.EXTRA_WINDOW_START_MS, 0L)
                if (prefs.ringAddress.isNullOrBlank()) {
                    BridgeLog.log("[스마트 알람] R10 주소가 없어 감시를 시작할 수 없습니다")
                    return
                }
                if (targetMs <= System.currentTimeMillis()) {
                    BridgeLog.log("[스마트 알람] 이미 지난 목표 시각 — 감시 시작 건너뜀")
                    return
                }
                try {
                    BridgeForegroundService.startSmartAlarm(context, targetMs, windowStartMs, alarm.id)
                } catch (e: Exception) {
                    BridgeLog.log("[스마트 알람] 서비스 시작 실패: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
                }
            }

            AlarmScheduler.ACTION_BACKUP_ALARM,
            AlarmScheduler.ACTION_SNOOZE_ALARM -> {
                BridgeForegroundService.stopSmartAlarm(context)
                val isSnooze = action == AlarmScheduler.ACTION_SNOOZE_ALARM
                val now = System.currentTimeMillis()
                val targetMs = intent.getLongExtra(AlarmScheduler.EXTRA_TARGET_MS, 0L)
                val windowStartMs = intent.getLongExtra(AlarmScheduler.EXTRA_WINDOW_START_MS, 0L)
                val alarmId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
                val alarm = prefs.findAlarm(alarmId)
                val sensitivity = alarm?.sensitivity ?: AlarmSensitivity.NORMAL
                val existing = prefs.loadPendingTrigger()
                val keepSmart = existing != null &&
                    existing.kind == TriggerKind.SMART_LIGHT_SLEEP &&
                    (targetMs <= 0L || existing.targetMs == targetMs)
                if (!keepSmart && (!isSnooze || existing == null)) {
                    // 백업 · 스누즈 알람도 기상 검증용 기록을 남긴다 (스마트 감지 기록이 있으면 그대로 유지)
                    prefs.savePendingTrigger(
                        AlarmTriggerInfo(
                            kind = TriggerKind.BACKUP_DEADLINE,
                            triggerAtMs = now,
                            targetMs = if (targetMs > 0L) targetMs else now,
                            windowStartMs = if (windowStartMs > 0L) windowStartMs else now,
                            sensitivity = sensitivity
                        )
                    )
                }
                val pending = prefs.loadPendingTrigger()
                val alarmName = alarm?.label?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                BridgeLog.log(
                    "[스마트 알람] ${if (isSnooze) "스누즈" else "백업"} 알람 발동$alarmName — " +
                        "${if (isSnooze) "스누즈 기상" else "목표 시각 기상"}"
                )
                AlarmRingingService.start(
                    context,
                    AlarmRingRequest(
                        kind = if (isSnooze) AlarmScheduler.KIND_SNOOZE else AlarmScheduler.KIND_BACKUP,
                        targetMs = if (targetMs > 0L) targetMs else now,
                        triggerAtMs = now,
                        windowStartMs = windowStartMs,
                        score = pending?.score,
                        movementScore = pending?.movementScore,
                        hrDelta = pending?.hrDelta,
                        hrBpm = null,
                        sensitivity = (pending?.sensitivity ?: sensitivity).name,
                        alarmId = alarmId
                    )
                )
            }

            AlarmScheduler.ACTION_TEST_ALARM -> {
                BridgeLog.log("[스마트 알람] 알람 소리 테스트 발동")
                AlarmRingingService.start(
                    context,
                    AlarmRingRequest(
                        kind = AlarmScheduler.KIND_TEST,
                        targetMs = 0L,
                        triggerAtMs = System.currentTimeMillis()
                    )
                )
            }

            // v8.1: 알람 알림의 액션 버튼 (잠금화면에서 알람 화면을 열지 않고 바로 처리)
            ACTION_NOTIF_DISMISS -> {
                AlarmActions.completeWake(context, AlarmRingRequest.fromIntent(intent))
                AlarmActivity.finishIfActive()
            }

            ACTION_NOTIF_SNOOZE -> {
                AlarmActions.snooze(context, AlarmRingRequest.fromIntent(intent))
                AlarmActivity.finishIfActive()
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (prefs.hasEnabledAlarm()) {
                    BridgeLog.log("[스마트 알람] 부팅/시각 변경 — 다음 알람을 다시 예약합니다")
                    try {
                        AlarmScheduler.scheduleNext(context)
                    } catch (e: Exception) {
                        BridgeLog.log("[스마트 알람] 재예약 실패: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
                    }
                }
            }
        }
    }

    companion object {
        /** v8.1: 알람 알림 `기상 완료` 버튼 */
        const val ACTION_NOTIF_DISMISS = "com.colmir10.sleepbridge.action.ALARM_NOTIF_DISMISS"

        /** v8.1: 알람 알림 `스누즈` 버튼 */
        const val ACTION_NOTIF_SNOOZE = "com.colmir10.sleepbridge.action.ALARM_NOTIF_SNOOZE"

        /** 알림 액션 버튼이 보내는 명시적 브로드캐스트 (울린 알람 정보를 그대로 실어 보낸다) */
        fun notificationActionIntent(context: Context, action: String, request: AlarmRingRequest): Intent =
            request.writeTo(Intent(context, AlarmReceiver::class.java).setAction(action))
    }
}
