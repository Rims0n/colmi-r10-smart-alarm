package com.colmir10.sleepbridge

/**
 * v8.9: 밤사이 `0x16` 심박 로그 기록 간격 선택지.
 *
 * 2026-12-29 사용자 요청: "응 선택기 넣어주고 기본은 10분으로 해줘, 근데 나는 어쩌피 잠잘때만 쓰니 5분도 괜찮은거아냐?"
 * → 같은 날 07:15 "그럼 5분을 기본으로하자ㅎㅎ" 로 **기본값 5분** 확정.
 *
 *  - 5분 = 하루 288개 · 10분 = 144개 · 30분 = 48개 (24시간 = 1440분 ÷ 간격).
 *  - `링 값 유지` = 링이 보고한 간격을 그대로 둔다 (꺼져 있을 때만 v8.6 처럼 켠다).
 *  - 저장값이 없거나 허용값(5/10/30/링 값 유지) 밖이면 기본 **5분**으로 본다.
 */
enum class HrLogIntervalChoice(val minutes: Int?, val label: String) {
    FIVE(5, "5분"),
    TEN(10, "10분"),
    THIRTY(30, "30분"),
    KEEP(null, "링 값 유지");

    companion object {
        /** SharedPreferences 키 — 저장값은 이 enum 의 name 문자열 */
        const val PREF_KEY: String = "hr_log_interval_choice"

        /** v8.9 기본값 — 사용자 확정: "그럼 5분을 기본으로하자ㅎㅎ" (2026-12-29 07:15 KST) */
        val DEFAULT: HrLogIntervalChoice = FIVE

        /** 선택기 표시 순서 — 5분 / 10분 / 30분 / 링 값 유지 */
        val OPTIONS: List<HrLogIntervalChoice> = listOf(FIVE, TEN, THIRTY, KEEP)

        /** 간격(분)을 가진 선택지 — 5 / 10 / 30 */
        val FIXED_OPTIONS: List<HrLogIntervalChoice> = listOf(FIVE, TEN, THIRTY)

        /** 드롭다운 라벨 목록 */
        fun labels(): List<String> = OPTIONS.map { it.label }

        /** 저장된 이름 → 선택지. null·빈 값·허용 외 값은 모두 기본 5분 */
        fun fromStoredName(name: String?): HrLogIntervalChoice =
            OPTIONS.firstOrNull { it.name == name } ?: DEFAULT

        /** 간격(분) → 선택지. 5/10/30 이 아니면 null */
        fun fromMinutes(minutes: Int?): HrLogIntervalChoice? =
            FIXED_OPTIONS.firstOrNull { it.minutes == minutes }

        /** 드롭다운 위치 — 모르는 선택지는 기본값 위치 */
        fun indexOf(choice: HrLogIntervalChoice): Int =
            OPTIONS.indexOf(choice).let { if (it >= 0) it else OPTIONS.indexOf(DEFAULT) }

        /** 드롭다운 위치 → 선택지. 범위 밖은 기본 5분 */
        fun choiceAt(position: Int): HrLogIntervalChoice = OPTIONS.getOrElse(position) { DEFAULT }
    }
}

/** v8.9: 이번 동기화에서 `0x16` 심박 로그 설정에 대해 할 일 (순수 판정 결과) */
sealed class HrLogIntervalAction {
    /** 쓰기 생략 — 이미 원하는 상태 */
    data class Skip(val reason: String, val message: String) : HrLogIntervalAction()

    /** read-modify-write 쓰기 — `enabled = true`, `targetIntervalMinutes` (읽은 extra 4B echo 유지) */
    data class Write(
        val targetIntervalMinutes: Int,
        val reason: String,
        val message: String
    ) : HrLogIntervalAction()
}

/**
 * v8.9: `0x16` 심박 로그 간격 선택지 → write 필요 여부 판정과 로그 문구 (순수 Kotlin).
 *
 * 실제 BLE 읽기/쓰기와 로그 출력은 `HistorySync.applyHrLogInterval` 이 맡고, 이 객체는
 * "지금 상태이면 무엇을 해야 하는가" 와 문구만 결정해 JVM 단위 테스트로 검증한다.
 */
object HrLogIntervalPolicy {

    /** 선택기 제목 (`알람` 탭 · 3-1 링 저장 이력 동기화 안) */
    const val SETTING_LABEL: String = "밤사이 심박 기록 간격 (0x16)"

    /** 선택기 아래 한 줄 안내 — 기본 5분 기준 */
    const val NOTE_TEXT: String =
        "기본 5분 · 5분 = 하루 288개 · 10분 = 144개 · 30분 = 48개 / 다음 링 연결·동기화 때 반영"

    /** 안내 줄 오른쪽 문구 (선택 변경 로그용) */
    const val APPLIED_LATER_TEXT: String = "다음 링 연결·동기화 때 반영"

    const val REASON_KEEP_ENABLED: String = "KEEP_ENABLED"
    const val REASON_KEEP_OFF_TO_ON: String = "KEEP_OFF_TO_ON"
    const val REASON_ALREADY_MATCHES: String = "ALREADY_MATCHES"
    const val REASON_OFF_TO_ON: String = "OFF_TO_ON"
    const val REASON_OFF_AND_INTERVAL: String = "OFF_AND_INTERVAL"
    const val REASON_INTERVAL_CHANGE: String = "INTERVAL_CHANGE"

    /** 하루 24시간(1440분)을 [minutes]분 슬롯으로 나눈 개수 — 5→288 · 10→144 · 30→48 */
    fun dailySamples(minutes: Int): Int = if (minutes > 0) (24 * 60) / minutes else 0

    /**
     * 지금 읽은 `0x16` 설정 [current] 과 사용자가 고른 [choice] 로 이번 동기화에서 할 일을 정한다.
     *
     *  - `링 값 유지`: 켜져 있으면 **쓰기 생략**(기존 간격 유지), 꺼져 있으면 기존 v8.6 처럼
     *    `hrLogEnableInterval`(읽은 간격이 5~255면 그대로, 아니면 10분)로 **켜기만** 한다.
     *  - `5분`/`10분`/`30분`: 꺼져 있거나 간격이 다르면 **쓰기**(`enabled = true`, 원하는 간격),
     *    이미 켜짐 + 같은 간격이면 **쓰기 생략**.
     */
    fun plan(current: HrLogSettings, choice: HrLogIntervalChoice): HrLogIntervalAction {
        val desired = choice.minutes
        if (desired == null) {
            if (current.enabled) {
                return HrLogIntervalAction.Skip(
                    reason = REASON_KEEP_ENABLED,
                    message = "심박 로그 설정(0x16): 기록 켜짐 · 간격 ${current.intervalMinutes}분 — '링 값 유지' 선택이라 그대로 둠 (쓰기 생략)"
                )
            }
            val interval = ColmiHealth.hrLogEnableInterval(current)
            return HrLogIntervalAction.Write(
                targetIntervalMinutes = interval,
                reason = REASON_KEEP_OFF_TO_ON,
                message = "심박 로그 설정(0x16): 기록 꺼짐 · 간격 ${current.intervalMinutes}분 — '링 값 유지' · 켜기만 함 (간격 ${interval}분)"
            )
        }
        if (current.enabled && current.intervalMinutes == desired) {
            return HrLogIntervalAction.Skip(
                reason = REASON_ALREADY_MATCHES,
                message = "심박 로그 설정(0x16): 기록 켜짐 · 간격 ${current.intervalMinutes}분 — 원하는 값이라 쓰기 생략"
            )
        }
        val reason: String
        val detail: String
        when {
            !current.enabled && current.intervalMinutes == desired -> {
                reason = REASON_OFF_TO_ON
                detail = "꺼짐 → 켜기 (간격 ${desired}분)"
            }
            !current.enabled -> {
                reason = REASON_OFF_AND_INTERVAL
                detail = "꺼짐·${current.intervalMinutes}분 → 켜기·${desired}분"
            }
            else -> {
                reason = REASON_INTERVAL_CHANGE
                detail = "${current.intervalMinutes}분 → ${desired}분"
            }
        }
        return HrLogIntervalAction.Write(
            targetIntervalMinutes = desired,
            reason = reason,
            message = "심박 로그 설정(0x16): $detail 쓰기"
        )
    }

    /** 재조회로 원하는 값이 반영된 것을 확인한 로그 — `0x16 심박 간격: 30분 → 5분 반영 확인` 등 */
    fun appliedMessage(before: HrLogSettings, after: HrLogSettings): String = when {
        before.enabled -> "0x16 심박 간격: ${before.intervalMinutes}분 → ${after.intervalMinutes}분 반영 확인"
        before.intervalMinutes == after.intervalMinutes ->
            "0x16 심박 간격: 꺼짐 → 켜짐 · ${after.intervalMinutes}분 반영 확인"
        else ->
            "0x16 심박 간격: 꺼짐·${before.intervalMinutes}분 → 켜짐·${after.intervalMinutes}분 반영 확인"
    }

    /** 보낸 값과 재조회 값이 다를 때 */
    fun mismatchMessage(before: HrLogSettings, requestedMinutes: Int, after: HrLogSettings): String =
        "0x16 심박 간격: ${before.intervalMinutes}분 → ${requestedMinutes}분 요청 · 재조회 ${after.intervalMinutes}분" +
            "(${if (after.enabled) "켜짐" else "꺼짐"}) — 링이 반영하지 않았습니다"

    /** 0x16 쓰기 자체가 실패 */
    fun writeFailedMessage(): String =
        "심박 로그 설정(0x16): 쓰기 실패 — 다음 동기화에서 다시 시도합니다 (다른 이력 동기화는 계속)"

    /** 쓰기는 보냈지만 재조회 응답이 없음 */
    fun confirmUnavailableMessage(requestedMinutes: Int): String =
        "0x16 심박 간격: ${requestedMinutes}분 요청을 보냈지만 재조회 응답 없음 — 반영 여부는 다음 동기화에서 확인"

    /** 0x16 조회 응답 자체가 없음 (이 펌웨어가 0x16 을 지원하지 않는 경우) */
    fun responseMissingMessage(): String =
        "심박 로그 설정(0x16): 응답 없음 — 이 펌웨어는 0x16 설정 명령에 답하지 않았습니다 (0x15가 0xFF인 이유는 로그만으로는 모름)"

    /** `0x15` 가 0xFF(기록 없음)일 때 — 이번 동기화에서 확인된 0x16 최종 상태 안내 */
    fun statusAfterNoData(settings: HrLogSettings?): String = when {
        settings == null -> responseMissingMessage()
        settings.enabled ->
            "심박 로그 설정(0x16): 기록 켜짐 · 간격 ${settings.intervalMinutes}분 — 링은 저장 중이고 어제 밤 기록이 아직 없거나 비어 있음"
        else ->
            "심박 로그 설정(0x16): 기록 꺼짐 · 간격 ${settings.intervalMinutes}분 — 켜기/간격 쓰기가 반영되지 않았습니다 (이 펌웨어는 0x16 쓰기를 받지 않을 수 있음)"
    }
}
