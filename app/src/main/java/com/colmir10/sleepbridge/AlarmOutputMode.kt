package com.colmir10.sleepbridge

/**
 * v8.3: 알람 출력 방식 — **소리 / 진동 / 둘 다** (순수 Kotlin — JVM 단위 테스트 대상).
 *
 *  - [SOUND_AND_VIBRATE] (기본): v6~v8.2 와 같은 동작 — 알람 소리(45초 페이드인) + 약→강 진동.
 *  - [SOUND_ONLY]: 알람 소리만 재생하고 진동은 울리지 않는다.
 *  - [VIBRATE_ONLY]: 진동만 울리고 소리는 재생하지 않는다. 알림·잠금화면 전체 화면 알람 화면은 그대로 뜬다.
 *
 * **v8.4 부터는 알람마다 따로 고른다** — [AlarmItem.outputMode] 에 저장되고, 값이 없는
 * 이전 버전(v8.3 이하) 알람은 전역 기본값(`BridgePrefs.alarmOutputMode`)을 따른다.
 * 전역 값은 이제 **새 알람의 기본값**이고, 키가 없거나(v8.2 이하에서 올라온 기존 설치)
 * 알 수 없는 값이면 [DEFAULT] = [SOUND_AND_VIBRATE] 로 안전하게 기본 처리한다.
 */
enum class AlarmOutputMode(
    /** 선택 버튼에 보이는 짧은 이름 — `소리` / `진동` / `둘 다` */
    val label: String,
    /** 화면 아래 안내 한 줄 */
    val note: String
) {
    SOUND_ONLY(
        label = "소리",
        note = "소리만 선택됨 — 진동 없이 알람 소리만 45초 동안 점점 커지며 울립니다."
    ),
    VIBRATE_ONLY(
        label = "진동",
        note = "진동만 선택됨 — 소리는 재생하지 않고 진동만 울립니다. 알람 화면·알림은 그대로 뜹니다."
    ),
    SOUND_AND_VIBRATE(
        label = "둘 다",
        note = "둘 다 선택됨 (기본) — 알람 소리와 진동이 함께 울립니다."
    );

    /** 알람 소리를 재생하는가 */
    val shouldPlaySound: Boolean get() = this != VIBRATE_ONLY

    /** 진동을 울리는가 */
    val shouldVibrate: Boolean get() = this != SOUND_ONLY

    /** 로그·요약용: `소리만` / `진동만` / `소리 + 진동` */
    val summary: String
        get() = when (this) {
            SOUND_ONLY -> "소리만"
            VIBRATE_ONLY -> "진동만"
            SOUND_AND_VIBRATE -> "소리 + 진동"
        }

    /** 알람 화면·테스트 안내용: `소리만 (진동 없음)` / `진동만 (소리 없음)` / `소리 + 진동` */
    val statusText: String
        get() = when (this) {
            SOUND_ONLY -> "소리만 (진동 없음)"
            VIBRATE_ONLY -> "진동만 (소리 없음)"
            SOUND_AND_VIBRATE -> "소리 + 진동"
        }

    companion object {
        /** SharedPreferences 키 이름 */
        const val PREFS_KEY: String = "alarm_output_mode"

        /** 기본값 — v8.2 이하의 기존 동작(소리 + 진동)을 그대로 보존한다 */
        val DEFAULT: AlarmOutputMode = SOUND_AND_VIBRATE

        /** 저장된 문자열 → 모드. null·빈 값·알 수 없는 값이면 [DEFAULT] */
        fun fromStoredName(name: String?): AlarmOutputMode {
            if (name.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull { it.name == name } ?: DEFAULT
        }

        /** v8.4: 알람 항목 저장값 파싱 — null·빈 값·알 수 없는 이름이면 null(→ 전역 기본값으로 폴백) */
        fun parseOrNull(name: String?): AlarmOutputMode? {
            if (name.isNullOrBlank()) return null
            return entries.firstOrNull { it.name == name }
        }

        /**
         * v8.4: 이 알람에 실제로 적용할 출력 방식.
         *  - 알람에 자기 방식([AlarmItem.outputMode])이 있으면 그것을 쓴다 (다른 알람·전역 기본값과 무관).
         *  - 없으면(이전 버전에서 올라온 알람) 전역 [globalDefault] 를 따른다.
         *  - 알람 항목 자체가 없으면(울린 알람이 삭제됐거나 알람 ID 없는 테스트) [globalDefault].
         */
        fun effectiveFor(item: AlarmItem?, globalDefault: AlarmOutputMode): AlarmOutputMode =
            item?.outputMode ?: globalDefault
    }
}
