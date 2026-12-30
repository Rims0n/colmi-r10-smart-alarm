package com.colmir10.sleepbridge

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 기상 알람이 왜 울렸는지 (스마트 트리거 vs 목표 시각 백업) */
enum class TriggerKind(val label: String) {
    SMART_LIGHT_SLEEP("얕은 잠 감지 기상"),
    BACKUP_DEADLINE("목표 시각 기상")
}

/**
 * 알람이 울린 순간의 기록. `기상 완료` 뒤 R10 수면 이력(0x27)과 대조해 검증한다.
 * [SmartAlarmVerifier.encodeTrigger] 로 한 줄 문자열에 담아 BridgePrefs 에 보관한다.
 */
data class AlarmTriggerInfo(
    val kind: TriggerKind,
    val triggerAtMs: Long,
    val targetMs: Long,
    val windowStartMs: Long,
    val score: Double? = null,
    val movementScore: Double? = null,
    val hrDelta: Double? = null,
    val sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL
)

/**
 * 기상 검증 결과 — 기상 알람이 실제로 어느 수면 단계에서 울렸는지와 민감도 조언.
 * [SmartAlarmVerifier.encodeVerification] 로 한 줄 문자열에 담아 BridgePrefs 에 보관한다.
 */
data class VerificationRecord(
    val triggerKind: TriggerKind,
    val triggerAtMs: Long,
    val targetMs: Long,
    val verifiedAtMs: Long,
    /** R10 0x27 수면 단계의 Health Connect 단계 코드 (1 깨어 있음 / 4 얕은 잠 / 5 깊은 잠 / 6 렘) */
    val stageHcType: Int?,
    val stageName: String,
    val score: Double?,
    val movementScore: Double?,
    val hrDelta: Double?,
    val hrvMs: Double?,
    val temperatureC: Double?,
    val sensitivity: AlarmSensitivity,
    val hint: String,
    val summary: String
)

/**
 * v6: 기상 알람 사후 검증 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 *  - 알람이 울린 정확한 시각([AlarmTriggerInfo.triggerAtMs])을 동기화한 R10 수면 이력(0x27)의
 *    단계 구간 [startMs, endMs) 과 대조한다.
 *  - 0x27 이 없거나 알람 시각이 수면 세션 밖이면 단계는 "알 수 없음".
 *  - 민감도 조언:
 *      · 목표 시각 백업으로 울렸다(스마트 트리거 없음)  → "민감도 높이기 고려"
 *      · 깊은 잠 구간에서 스마트 트리거로 울렸다        → "민감도 낮추기 고려"
 *      · 그 외(얕은 잠·렘·깨어 있음·알 수 없음)         → "유지 추천"
 */
object SmartAlarmVerifier {

    const val STAGE_UNKNOWN = "알 수 없음"
    const val HINT_KEEP = "유지 추천"
    const val HINT_LOWER = "민감도 낮추기 고려"
    const val HINT_HIGHER = "민감도 높이기 고려"

    private const val SEP = "|"
    private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** [triggerAtMs] 를 포함하는 수면 단계 구간 (시작 포함, 끝 제외) */
    fun stageAt(triggerAtMs: Long, sessions: List<SleepSessionData>): SleepStageData? {
        for (session in sessions) {
            for (stage in session.stages) {
                if (triggerAtMs >= stage.startMs && triggerAtMs < stage.endMs) return stage
            }
        }
        return null
    }

    fun stageName(hcType: Int?): String = when (hcType) {
        ColmiHistory.HC_STAGE_AWAKE -> "깨어 있음"
        ColmiHistory.HC_STAGE_LIGHT -> "얕은 잠"
        ColmiHistory.HC_STAGE_DEEP -> "깊은 잠"
        ColmiHistory.HC_STAGE_REM -> "렘 수면"
        else -> STAGE_UNKNOWN
    }

    fun sensitivityHint(kind: TriggerKind, stageHcType: Int?, sensitivity: AlarmSensitivity): String = when {
        kind == TriggerKind.BACKUP_DEADLINE -> HINT_HIGHER
        stageHcType == ColmiHistory.HC_STAGE_DEEP -> HINT_LOWER
        else -> HINT_KEEP
    }

    /**
     * 기상 알람 한 번을 검증한다.
     * @param hrvMs 알람 시각과 가장 가까운 HRV 기록(0x39, 30분 슬롯) — 없으면 null
     * @param temperatureC 알람 시각과 가장 가까운 체온 기록(0x25, 30분 슬롯) — 없으면 null
     */
    fun verify(
        trigger: AlarmTriggerInfo,
        sessions: List<SleepSessionData>,
        hrvMs: Double? = null,
        temperatureC: Double? = null,
        verifiedAtMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): VerificationRecord {
        val stage = stageAt(trigger.triggerAtMs, sessions)
        val hc = stage?.hcStageType
        val name = stageName(hc)
        val hint = sensitivityHint(trigger.kind, hc, trigger.sensitivity)
        val summary = buildSummary(trigger, name, hrvMs, temperatureC, hint, zone)
        return VerificationRecord(
            triggerKind = trigger.kind,
            triggerAtMs = trigger.triggerAtMs,
            targetMs = trigger.targetMs,
            verifiedAtMs = verifiedAtMs,
            stageHcType = hc,
            stageName = name,
            score = trigger.score,
            movementScore = trigger.movementScore,
            hrDelta = trigger.hrDelta,
            hrvMs = hrvMs,
            temperatureC = temperatureC,
            sensitivity = trigger.sensitivity,
            hint = hint,
            summary = summary
        )
    }

    /**
     * 화면 표시용 한 줄 요약.
     * 예: `최근 기상 검증: 06:12 (목표 06:25, 13분 전) · R10 단계: 얕은 잠 · 점수 0.71 (움직임↑ · 심박 +6bpm) · 민감도 보통 · 유지 추천`
     */
    fun buildSummary(
        trigger: AlarmTriggerInfo,
        stageName: String,
        hrvMs: Double?,
        temperatureC: Double?,
        hint: String,
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val triggerTime = HM.withZone(zone).format(Instant.ofEpochMilli(trigger.triggerAtMs))
        val targetTime = HM.withZone(zone).format(Instant.ofEpochMilli(trigger.targetMs))
        val earlyMin = ((trigger.targetMs - trigger.triggerAtMs) / 60_000L).coerceAtLeast(0L)

        val sb = StringBuilder()
        sb.append("최근 기상 검증: ").append(triggerTime).append(" (목표 ").append(targetTime)
        if (trigger.kind == TriggerKind.SMART_LIGHT_SLEEP && earlyMin > 0L) {
            sb.append(", ").append(earlyMin).append("분 전")
        }
        sb.append(") · R10 단계: ").append(stageName)

        if (trigger.kind == TriggerKind.SMART_LIGHT_SLEEP) {
            trigger.score?.let { score ->
                sb.append(" · 점수 ").append(String.format(Locale.US, "%.2f", score))
                val parts = ArrayList<String>()
                trigger.movementScore?.let { m ->
                    parts.add(if (m >= MIN_MOVEMENT_ARROW) "움직임↑" else String.format(Locale.US, "움직임 %.2f", m))
                }
                trigger.hrDelta?.let { d ->
                    parts.add("심박 " + String.format(Locale.US, "%+.0f", d) + "bpm")
                }
                if (parts.isNotEmpty()) sb.append(" (").append(parts.joinToString(" · ")).append(")")
            }
        } else {
            sb.append(" · 백업(목표 시각) 기상")
        }

        hrvMs?.let { sb.append(String.format(Locale.US, " · HRV %.0fms", it)) }
        temperatureC?.let { sb.append(String.format(Locale.US, " · 체온 %.1f°C", it)) }
        sb.append(" · 민감도 ").append(trigger.sensitivity.label).append(" · ").append(hint)
        return sb.toString()
    }

    // ---------------------------------------------------------------------
    // 저장용 문자열 인코딩 (BridgePrefs 에 한 줄로 보관)
    // ---------------------------------------------------------------------

    fun encodeTrigger(t: AlarmTriggerInfo): String = listOf(
        t.kind.name,
        t.triggerAtMs.toString(),
        t.targetMs.toString(),
        t.windowStartMs.toString(),
        t.score?.toString() ?: "",
        t.movementScore?.toString() ?: "",
        t.hrDelta?.toString() ?: "",
        t.sensitivity.name
    ).joinToString(SEP)

    fun decodeTrigger(text: String?): AlarmTriggerInfo? {
        if (text.isNullOrBlank()) return null
        val p = text.split(SEP)
        if (p.size < 8) return null
        return try {
            AlarmTriggerInfo(
                kind = TriggerKind.entries.firstOrNull { it.name == p[0] } ?: return null,
                triggerAtMs = p[1].toLong(),
                targetMs = p[2].toLong(),
                windowStartMs = p[3].toLong(),
                score = p[4].toDoubleOrNull(),
                movementScore = p[5].toDoubleOrNull(),
                hrDelta = p[6].toDoubleOrNull(),
                sensitivity = AlarmSensitivity.fromName(p[7])
            )
        } catch (_: Exception) {
            null
        }
    }

    fun encodeVerification(r: VerificationRecord): String = listOf(
        r.triggerKind.name,
        r.triggerAtMs.toString(),
        r.targetMs.toString(),
        r.verifiedAtMs.toString(),
        r.stageHcType?.toString() ?: "",
        r.stageName,
        r.score?.toString() ?: "",
        r.movementScore?.toString() ?: "",
        r.hrDelta?.toString() ?: "",
        r.hrvMs?.toString() ?: "",
        r.temperatureC?.toString() ?: "",
        r.sensitivity.name,
        r.hint,
        r.summary
    ).joinToString(SEP)

    fun decodeVerification(text: String?): VerificationRecord? {
        if (text.isNullOrBlank()) return null
        val p = text.split(SEP, limit = 14)
        if (p.size < 14) return null
        return try {
            VerificationRecord(
                triggerKind = TriggerKind.entries.firstOrNull { it.name == p[0] } ?: return null,
                triggerAtMs = p[1].toLong(),
                targetMs = p[2].toLong(),
                verifiedAtMs = p[3].toLong(),
                stageHcType = p[4].toIntOrNull(),
                stageName = p[5],
                score = p[6].toDoubleOrNull(),
                movementScore = p[7].toDoubleOrNull(),
                hrDelta = p[8].toDoubleOrNull(),
                hrvMs = p[9].toDoubleOrNull(),
                temperatureC = p[10].toDoubleOrNull(),
                sensitivity = AlarmSensitivity.fromName(p[11]),
                hint = p[12],
                summary = p[13]
            )
        } catch (_: Exception) {
            null
        }
    }

    private const val MIN_MOVEMENT_ARROW = 0.25
}
