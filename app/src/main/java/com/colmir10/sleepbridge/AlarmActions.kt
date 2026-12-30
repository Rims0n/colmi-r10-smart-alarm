package com.colmir10.sleepbridge

import android.content.Context

/**
 * v8.1: 알람 `기상 완료` · `스누즈` 공통 처리.
 *
 *  - [AlarmActivity] 의 `밀어서 기상 완료` 슬라이드 · `스누즈 (N분)` 버튼과
 *  - 알람 알림(잠금화면에서도 보이는 포그라운드 알림)의 `기상 완료` · `스누즈` 액션 버튼([AlarmReceiver] 경유)
 *
 * 이 같은 로직을 쓰도록 모아 두었다. 무엇을 하든 먼저 [AlarmRingingService.stop] 으로 소리·진동·알림·
 * WakeLock 을 즉시 정리한다.
 */
object AlarmActions {

    /** 알림 버튼을 아주 빠르게 두 번 눌렀을 때 예약·동기화가 두 번 실행되지 않게 하는 최소 간격 */
    private const val DOUBLE_TAP_GUARD_MS = 2_000L

    @Volatile
    private var lastCompletedKey: String? = null

    @Volatile
    private var lastCompletedAtMs: Long = 0L

    @Volatile
    private var lastSnoozedKey: String? = null

    @Volatile
    private var lastSnoozedAtMs: Long = 0L

    /**
     * 기상 완료.
     *  - 테스트: 소리·진동·알림만 끄고 끝 (실제 알람 예약 · 자동 이력 동기화는 변경 없음)
     *  - 실제 알람: 남은 스누즈·백업 취소 → (1회성 알람이면 그 알람만 OFF) → 다음 활성 알람 예약 →
     *    [BridgeForegroundService.dismissAlarmAndSync] 로 R10 이력 자동 동기화 + 기상 검증
     */
    fun completeWake(context: Context, request: AlarmRingRequest) {
        val now = System.currentTimeMillis()
        if (lastCompletedKey == request.sessionKey && now - lastCompletedAtMs < DOUBLE_TAP_GUARD_MS) return
        lastCompletedKey = request.sessionKey
        lastCompletedAtMs = now

        AlarmRingingService.stop(context)
        if (request.kind == AlarmScheduler.KIND_TEST) {
            // v7 테스트: 소리·진동만 끄고 닫는다 — 실제 알람 예약·자동 이력 동기화는 건드리지 않는다
            AlarmScheduler.cancelTest(context)
            BridgeLog.log("[스마트 알람] 테스트 알람 닫기 — 실제 알람 예약·이력 동기화는 변경 없음")
            return
        }

        val prefs = BridgePrefs(context)
        val alarm = prefs.findAlarm(request.alarmId)
        val labelSuffix = alarm?.label?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
        AlarmScheduler.cancelSnooze(context)
        AlarmScheduler.cancelBackup(context)
        // v8: 울린 알람이 1회성이면 그 알람만 OFF 처리
        val items = prefs.loadAlarms()
        val updated = AlarmMigration.applyWakeCompleted(items, request.alarmId)
        if (updated != items) {
            prefs.saveAlarms(updated)
            BridgeLog.log("[스마트 알람] 1회성 알람 기상 완료 — 이 알람만 OFF 처리했습니다$labelSuffix")
        }
        // 오늘 목표 시각이 지난 뒤의 다음 활성 알람으로 다시 예약 (기상 완료가 빨라도 같은 알람을 또 잡지 않게)
        val after = maxOf(now, if (request.targetMs > 0L) request.targetMs else now) + 1_000L
        val nextPlan = AlarmScheduler.scheduleNext(context, after)
        if (nextPlan == null) {
            AlarmScheduler.cancelAll(context)
        }
        BridgeLog.log("[스마트 알람] 기상 완료$labelSuffix — R10 이력 자동 동기화 후 기상 검증을 실행합니다")
        BridgeForegroundService.dismissAlarmAndSync(context)
    }

    /**
     * 스누즈.
     *  - 테스트: 실제 N분 스누즈를 잡지 않고 10초 뒤 테스트 알람을 다시 울린다 (예약·이력 동기화 무변경)
     *  - 실제 알람: 남은 백업 알람을 취소하고 그 알람의 스누즈 분(기본 5분) 뒤로 스누즈 알람을 예약
     */
    fun snooze(context: Context, request: AlarmRingRequest) {
        val now = System.currentTimeMillis()
        if (lastSnoozedKey == request.sessionKey && now - lastSnoozedAtMs < DOUBLE_TAP_GUARD_MS) return
        lastSnoozedKey = request.sessionKey
        lastSnoozedAtMs = now

        AlarmRingingService.stop(context)
        if (request.kind == AlarmScheduler.KIND_TEST) {
            AlarmScheduler.scheduleTestAlarm(context, AlarmScheduler.TEST_SNOOZE_MS)
            BridgeLog.log(
                "[스마트 알람] 테스트 스누즈 — ${AlarmScheduler.TEST_SNOOZE_MS / 1000}초 뒤 다시 울립니다 (실제 스누즈 예약·백업 알람·이력 동기화는 변경 없음)"
            )
            return
        }
        val prefs = BridgePrefs(context)
        val alarm = prefs.findAlarm(request.alarmId)
        val minutes = alarm?.snoozeMinutes ?: AlarmItem.DEFAULT_SNOOZE_MINUTES
        val delayMs = minutes * 60_000L
        val baseTarget = if (request.targetMs > 0L) request.targetMs else System.currentTimeMillis()
        val baseWindowStart = if (request.windowStartMs > 0L) request.windowStartMs else baseTarget
        // 스누즈 중에는 목표 시각 백업 알람이 먼저 울리지 않게 취소하고 스누즈 알람만 건다
        AlarmScheduler.cancelBackup(context)
        AlarmScheduler.scheduleSnooze(context, delayMs, baseTarget, baseWindowStart, request.alarmId)
        BridgeLog.log("[스마트 알람] 스누즈(${minutes}분) — 기상 완료는 ${minutes}분 뒤 다시")
    }
}
