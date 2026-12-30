package com.colmir10.sleepbridge

import android.content.Context
import android.content.SharedPreferences

/** 앱 설정 저장소 (SharedPreferences). */
class BridgePrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 선택한 콜미 R10 MAC 주소 (예: AA:BB:CC:DD:EE:FF) */
    var ringAddress: String?
        get() = prefs.getString(KEY_RING_ADDRESS, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString(KEY_RING_ADDRESS, value).apply()
        }

    /** 배터리 절약: 기상 창에서만 R10 연결 (기본 ON) */
    var onlyInWindow: Boolean
        get() = prefs.getBoolean(KEY_ONLY_IN_WINDOW, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ONLY_IN_WINDOW, value).apply()
        }

    // ---------------------------------------------------------------------
    // v8.6 → v8.7: 실험적 RAW 가속도 스트림 (A1 04 04) — v8.7 기본 OFF
    //   2026-12-28 실기에서 `RAW 스트림 10초 테스트` 뒤 링이 GATT 147 로 멈춤(충전해야 리셋) →
    //   기본값을 OFF 로 바꿨다. 키(raw_stream_enabled)는 그대로라 이미 저장된 사용자 값은 덮지 않는다.
    // ---------------------------------------------------------------------

    /**
     * 실험적 RAW 스트림 (실시간 움직임, `A1 04 04`) 사용 — v8.7 기본 OFF.
     * 기본 OFF = 기존 `0xA1 0x03` 단발 폴링 + `0x69` 심박(창 안 2분 주기, `hrWithRaw` 체크 시).
     * 사용자가 토글로 켠 값(v8.6 에서 저장)이 있으면 그대로 유지한다(마이그레이션 없음).
     * R10/R11/R12 는 스트림을 끝낼 때 링이 웨지(GATT 147 · 충전까지 BLE 불통)될 수 있어
     * 토글은 v8.7~v8.9 `진단 · 테스트` 탭 → v9.0 `설정 · 권한` 맨 아래(접힘) `진단 · 테스트` 섹션에만 둔다.
     */
    var rawStreamEnabled: Boolean
        get() = prefs.getBoolean(
            RawStreamPolicy.PREF_KEY_RAW_STREAM_ENABLED,
            RawStreamPolicy.DEFAULT_RAW_STREAM_ENABLED
        )
        set(value) {
            prefs.edit().putBoolean(RawStreamPolicy.PREF_KEY_RAW_STREAM_ENABLED, value).apply()
        }

    /**
     * 심박수도 같이 보기 — 기본 ON.
     * RAW 스트림 ON 이면 창 시작에 `0x69` 심박을 1회(35초) 측정하고 정지(0x6A)한 뒤 RAW 스트림을 켠다(스트림 중엔 0x69 금지).
     * RAW 스트림 OFF(기본) 이면 창 안 2분 주기 심박 스케줄을 따른다(체크 ON 일 때만).
     */
    var hrWithRaw: Boolean
        get() = prefs.getBoolean(RawStreamPolicy.PREF_KEY_HR_WITH_RAW, RawStreamPolicy.DEFAULT_HR_WITH_RAW)
        set(value) {
            prefs.edit().putBoolean(RawStreamPolicy.PREF_KEY_HR_WITH_RAW, value).apply()
        }

    /** v8.6: RAW 스트림이 켜진 채 끝났을 수 있음 — 기상 완료 자동 동기화 뒤에 정지를 시도한다 */
    var rawStreamMayBeRunning: Boolean
        get() = prefs.getBoolean(RawStreamPolicy.PREF_KEY_RAW_STREAM_MAY_BE_RUNNING, false)
        set(value) {
            prefs.edit().putBoolean(RawStreamPolicy.PREF_KEY_RAW_STREAM_MAY_BE_RUNNING, value).apply()
        }

    /** v8.6: RAW 스트림 정지 실패·동기화 연결 실패 → 링이 충전까지 BLE 불통일 수 있음 (화면 경고용) */
    var rawWedgeNotice: Boolean
        get() = prefs.getBoolean(RawStreamPolicy.PREF_KEY_RAW_WEDGE_NOTICE, false)
        set(value) {
            prefs.edit().putBoolean(RawStreamPolicy.PREF_KEY_RAW_WEDGE_NOTICE, value).apply()
        }

    // ---------------------------------------------------------------------
    // v3: 헬스 데이터 토글 (기본 모두 ON)
    // ---------------------------------------------------------------------

    /** 추적 중 R10 배터리 % 읽기 (기본 ON) */
    var healthBattery: Boolean
        get() = prefs.getBoolean(KEY_HEALTH_BATTERY, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HEALTH_BATTERY, value).apply()
        }

    /** 추적 중 심박 측정 (기본 ON — 측정 중 링 LED 켜짐) */
    var healthHeartRate: Boolean
        get() = prefs.getBoolean(KEY_HEALTH_HR, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HEALTH_HR, value).apply()
        }

    /** 추적 중 SpO2 측정 (기본 ON — 측정 중 링 LED 켜짐) */
    var healthSpo2: Boolean
        get() = prefs.getBoolean(KEY_HEALTH_SPO2, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HEALTH_SPO2, value).apply()
        }

    /** 추적 중 오늘 걸음 읽기 (기본 ON) */
    var healthSteps: Boolean
        get() = prefs.getBoolean(KEY_HEALTH_STEPS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HEALTH_STEPS, value).apply()
        }

    /** 읽은 헬스 데이터를 Health Connect(→ 삼성 헬스)에도 기록 (기본 ON, 권한이 있을 때만 실제 기록) */
    var healthConnect: Boolean
        get() = prefs.getBoolean(KEY_HEALTH_CONNECT, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HEALTH_CONNECT, value).apply()
        }

    // Health Connect 기록 누적 횟수 (화면 표시용)
    var hcHrRecords: Long
        get() = prefs.getLong(KEY_HC_HR_RECORDS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_HC_HR_RECORDS, value).apply()
        }

    var hcSpo2Records: Long
        get() = prefs.getLong(KEY_HC_SPO2_RECORDS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_HC_SPO2_RECORDS, value).apply()
        }

    var hcStepRecords: Long
        get() = prefs.getLong(KEY_HC_STEP_RECORDS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_HC_STEP_RECORDS, value).apply()
        }

    // ---------------------------------------------------------------------
    // v4: 링 저장 이력 동기화 (수면·HRV·체온·SpO2·심박) — 항목별 토글 기본 ON
    // ---------------------------------------------------------------------

    var historySleep: Boolean
        get() = prefs.getBoolean(KEY_HISTORY_SLEEP, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HISTORY_SLEEP, value).apply()
        }

    var historyHrv: Boolean
        get() = prefs.getBoolean(KEY_HISTORY_HRV, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HISTORY_HRV, value).apply()
        }

    var historyTemperature: Boolean
        get() = prefs.getBoolean(KEY_HISTORY_TEMP, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HISTORY_TEMP, value).apply()
        }

    var historySpo2: Boolean
        get() = prefs.getBoolean(KEY_HISTORY_SPO2, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HISTORY_SPO2, value).apply()
        }

    var historyHeartRate: Boolean
        get() = prefs.getBoolean(KEY_HISTORY_HR, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HISTORY_HR, value).apply()
        }

    // v4 Health Connect 누적 횟수
    var hcSleepRecords: Long
        get() = prefs.getLong(KEY_HC_SLEEP_RECORDS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_HC_SLEEP_RECORDS, value).apply()
        }

    var hcHrvRecords: Long
        get() = prefs.getLong(KEY_HC_HRV_RECORDS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_HC_HRV_RECORDS, value).apply()
        }

    var hcTempRecords: Long
        get() = prefs.getLong(KEY_HC_TEMP_RECORDS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_HC_TEMP_RECORDS, value).apply()
        }

    var hcSpo2HistoryRecords: Long
        get() = prefs.getLong(KEY_HC_SPO2_HISTORY_RECORDS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_HC_SPO2_HISTORY_RECORDS, value).apply()
        }

    // ---------------------------------------------------------------------
    // v5: 기상 완료 시 자동 이력 동기화
    // ---------------------------------------------------------------------

    /** 기상 완료 직후 링 이력(수면·HRV·체온·SpO2·심박) + 오늘 걸음 자동 동기화 (기본 ON) */
    var autoHistorySync: Boolean
        get() = prefs.getBoolean(KEY_AUTO_HISTORY_SYNC, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_HISTORY_SYNC, value).apply()
        }

    /** 마지막 자동 이력 동기화를 시작한 시각(Unix ms). 0이면 아직 없음 — 5분 쿨다운 판단용 */
    var lastAutoHistorySyncMs: Long
        get() = prefs.getLong(KEY_LAST_AUTO_HISTORY_SYNC_MS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_AUTO_HISTORY_SYNC_MS, value).apply()
        }

    // ---------------------------------------------------------------------
    // v8.9: 밤사이 0x16 심박 로그 기록 간격 — 5분 / 10분 / 30분 / 링 값 유지 (기본 5분)
    // ---------------------------------------------------------------------

    /**
     * 밤사이 링이 저장하는 심박 로그(`0x16`) 간격 선택지.
     * 키가 없는 기존 설치(v8.8 이하)와 허용값 밖의 저장값은 모두 기본 **5분**으로 본다
     * (2026-12-29 07:15 사용자 확정: "그럼 5분을 기본으로하자ㅎㅎ").
     * `링 값 유지` 는 링이 보고한 간격을 그대로 둠(꺼져 있을 때만 기존대로 켬).
     */
    var hrLogIntervalChoice: HrLogIntervalChoice
        get() = HrLogIntervalChoice.fromStoredName(prefs.getString(HrLogIntervalChoice.PREF_KEY, null))
        set(value) {
            prefs.edit().putString(HrLogIntervalChoice.PREF_KEY, value.name).apply()
        }

    // ---------------------------------------------------------------------
    // v8: 다중 알람 목록 (AlarmItem) — 요일·시간·창·민감도·스누즈·소리를 알람마다
    // ---------------------------------------------------------------------

    /**
     * 저장된 알람 목록. 아직 v8 목록이 없으면 v6/v7 단일 알람 설정에서 자동 마이그레이션하고,
     * 기존 설정조차 없으면 기본 알람 1개(`07:00 매일`, OFF)를 만들어 돌려준다.
     */
    fun loadAlarms(): List<AlarmItem> {
        val raw = prefs.getString(KEY_ALARM_ITEMS, null)
        if (raw != null) return AlarmItemCodec.decode(raw)
        val migrated = if (hasLegacyAlarmSettings()) listOf(migrateLegacyAlarm()) else listOf(AlarmMigration.defaultAlarm())
        saveAlarms(migrated)
        BridgeLog.log("[스마트 알람] 알람 목록 초기화 — ${migrated.size}개 (${if (hasLegacyAlarmSettings()) "v6/v7 설정에서 이전" else "기본 알람"})")
        return migrated
    }

    fun saveAlarms(items: List<AlarmItem>) {
        prefs.edit().putString(KEY_ALARM_ITEMS, AlarmItemCodec.encode(items)).apply()
    }

    fun findAlarm(id: String?): AlarmItem? =
        if (id.isNullOrBlank()) null else loadAlarms().firstOrNull { it.id == id }

    /** 같은 ID 가 있으면 바꾸고, 없으면 목록 끝에 추가 */
    fun upsertAlarm(item: AlarmItem) {
        val clean = item.sanitized()
        val items = loadAlarms().toMutableList()
        val index = items.indexOfFirst { it.id == clean.id }
        if (index >= 0) items[index] = clean else items.add(clean)
        saveAlarms(items)
    }

    fun deleteAlarm(id: String) {
        saveAlarms(loadAlarms().filter { it.id != id })
    }

    fun setAlarmEnabled(id: String, enabled: Boolean) {
        saveAlarms(loadAlarms().map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    /** 켜진 알람이 하나라도 있는가 (= 실제로 예약·감시할 알람이 있는가) */
    fun hasEnabledAlarm(): Boolean = loadAlarms().any { it.enabled }

    // ---------------------------------------------------------------------
    // v8.3 → v8.4: 알람 출력 방식 — v8.4 부터는 알람마다 따로 고른다 (AlarmItem.outputMode)
    // ---------------------------------------------------------------------

    /**
     * 전역 출력 방식 = **새 알람의 기본값**(그리고 자기 출력 방식을 저장하지 않은 이전 버전 알람의 폴백).
     * 키가 없는 기존 설치(v8.2 이하)는 [AlarmOutputMode.SOUND_AND_VIBRATE] 로 그대로 동작한다
     * (기존 소리 + 진동 동작 보존). 알 수 없는 값도 기본으로 떨어진다.
     */
    var alarmOutputMode: AlarmOutputMode
        get() = AlarmOutputMode.fromStoredName(prefs.getString(KEY_ALARM_OUTPUT_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_ALARM_OUTPUT_MODE, value.name).apply()
        }

    /** v8.4: 이 알람 항목에 적용할 출력 방식 — 알람별 값이 있으면 그것, 없으면 전역 기본값 */
    fun resolveAlarmOutputMode(item: AlarmItem?): AlarmOutputMode =
        AlarmOutputMode.effectiveFor(item, alarmOutputMode)

    /**
     * 미리보기·소리 테스트에 쓸 알람: 가장 가까운 활성 알람, 활성 알람이 없으면 첫 알람, 알람이 없으면 null.
     * v8.4: 이 알람의 소리와 **이 알람의 출력 방식**을 그대로 미리보기·테스트에 쓴다.
     */
    fun previewAlarm(): AlarmItem? {
        val items = loadAlarms()
        return AlarmPlanMath.upcoming(items, System.currentTimeMillis()).firstOrNull()?.first ?: items.firstOrNull()
    }

    /**
     * 미리보기·소리 테스트에 쓸 소리 URI/이름.
     * 가장 가까운 활성 알람의 소리를 쓰고, 활성 알람이 없으면 첫 알람, 알람이 없으면 기본 알람음.
     */
    fun previewAlarmSound(): Pair<String?, String> {
        val next = previewAlarm()
        return next?.soundUri to (next?.soundDisplayName() ?: DEFAULT_ALARM_SOUND_TITLE)
    }

    private fun hasLegacyAlarmSettings(): Boolean =
        prefs.contains(KEY_SMART_ENABLED) || prefs.contains(KEY_SMART_HOUR) || prefs.contains(KEY_SMART_MINUTE)

    /** v6/v7 단일 알람 설정 한 벌을 그대로 옮긴다 */
    private fun migrateLegacyAlarm(): AlarmItem = AlarmMigration.fromLegacy(
        enabled = prefs.getBoolean(KEY_SMART_ENABLED, false),
        hour = prefs.getInt(KEY_SMART_HOUR, SmartAlarmSchedule.DEFAULT_HOUR),
        minute = prefs.getInt(KEY_SMART_MINUTE, SmartAlarmSchedule.DEFAULT_MINUTE),
        repeatName = prefs.getString(KEY_SMART_REPEAT, RepeatMode.DAILY.name),
        daysMask = prefs.getInt(KEY_SMART_DAYS_MASK, SmartAlarmSchedule.ALL_DAYS_MASK),
        windowMinutes = prefs.getInt(KEY_SMART_WINDOW, AlarmItem.DEFAULT_WINDOW_MINUTES),
        sensitivityName = prefs.getString(KEY_SMART_SENSITIVITY, AlarmSensitivity.NORMAL.name),
        snoozeMinutes = prefs.getInt(KEY_SMART_SNOOZE, AlarmItem.DEFAULT_SNOOZE_MINUTES),
        soundUri = prefs.getString(KEY_SMART_SOUND_URI, null),
        soundTitle = prefs.getString(KEY_SMART_SOUND_TITLE, null)
    )

    /** 이번 밤 알람이 울린 순간의 기록 (기상 완료 뒤 검증에 사용) */
    var smartPendingTrigger: String?
        get() = prefs.getString(KEY_SMART_PENDING_TRIGGER, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString(KEY_SMART_PENDING_TRIGGER, value).apply()
        }

    /** 마지막 기상 검증 기록 */
    var smartLastVerification: String?
        get() = prefs.getString(KEY_SMART_VERIFICATION, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString(KEY_SMART_VERIFICATION, value).apply()
        }

    fun savePendingTrigger(trigger: AlarmTriggerInfo) {
        smartPendingTrigger = SmartAlarmVerifier.encodeTrigger(trigger)
    }

    fun loadPendingTrigger(): AlarmTriggerInfo? = SmartAlarmVerifier.decodeTrigger(smartPendingTrigger)

    fun clearPendingTrigger() {
        prefs.edit().remove(KEY_SMART_PENDING_TRIGGER).apply()
    }

    fun saveVerification(record: VerificationRecord) {
        smartLastVerification = SmartAlarmVerifier.encodeVerification(record)
    }

    fun loadVerification(): VerificationRecord? = SmartAlarmVerifier.decodeVerification(smartLastVerification)

    companion object {
        private const val PREFS_NAME = "colmi_r10_sleep_bridge"
        private const val KEY_RING_ADDRESS = "ring_address"
        private const val KEY_ONLY_IN_WINDOW = "only_in_window"
        private const val KEY_HEALTH_BATTERY = "health_battery"
        private const val KEY_HEALTH_HR = "health_heart_rate"
        private const val KEY_HEALTH_SPO2 = "health_spo2"
        private const val KEY_HEALTH_STEPS = "health_steps"
        private const val KEY_HEALTH_CONNECT = "health_connect"
        private const val KEY_HC_HR_RECORDS = "hc_hr_records"
        private const val KEY_HC_SPO2_RECORDS = "hc_spo2_records"
        private const val KEY_HC_STEP_RECORDS = "hc_step_records"
        private const val KEY_HISTORY_SLEEP = "history_sleep"
        private const val KEY_HISTORY_HRV = "history_hrv"
        private const val KEY_HISTORY_TEMP = "history_temperature"
        private const val KEY_HISTORY_SPO2 = "history_spo2"
        private const val KEY_HISTORY_HR = "history_heart_rate"
        private const val KEY_HC_SLEEP_RECORDS = "hc_sleep_records"
        private const val KEY_HC_HRV_RECORDS = "hc_hrv_records"
        private const val KEY_HC_TEMP_RECORDS = "hc_temp_records"
        private const val KEY_HC_SPO2_HISTORY_RECORDS = "hc_spo2_history_records"
        private const val KEY_AUTO_HISTORY_SYNC = "auto_history_sync"
        private const val KEY_LAST_AUTO_HISTORY_SYNC_MS = "auto_history_sync_last_ms"
        // v8: 다중 알람 목록 (JSON 대신 AlarmItemCodec 문자열)
        private const val KEY_ALARM_ITEMS = "smart_alarm_items_v8"
        // v8.3: 알람 출력 방식 (AlarmOutputMode.name 문자열)
        private const val KEY_ALARM_OUTPUT_MODE = AlarmOutputMode.PREFS_KEY
        // v6 스마트 알람 (v8 마이그레이션 읽기 전용)
        private const val KEY_SMART_ENABLED = "smart_alarm_enabled"
        private const val KEY_SMART_HOUR = "smart_alarm_hour"
        private const val KEY_SMART_MINUTE = "smart_alarm_minute"
        private const val KEY_SMART_WINDOW = "smart_alarm_window_minutes"
        private const val KEY_SMART_SENSITIVITY = "smart_alarm_sensitivity"
        private const val KEY_SMART_REPEAT = "smart_alarm_repeat"
        private const val KEY_SMART_DAYS_MASK = "smart_alarm_days_mask"
        private const val KEY_SMART_SNOOZE = "smart_alarm_snooze_minutes"
        private const val KEY_SMART_SOUND_URI = "smart_alarm_sound_uri"
        private const val KEY_SMART_SOUND_TITLE = "smart_alarm_sound_title"
        private const val KEY_SMART_PENDING_TRIGGER = "smart_alarm_pending_trigger"
        private const val KEY_SMART_VERIFICATION = "smart_alarm_verification"

        /** 알람 소리를 고르지 않았을 때 화면에 보여 줄 이름 */
        const val DEFAULT_ALARM_SOUND_TITLE: String = "기본 알람음"
    }
}
