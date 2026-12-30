package com.colmir10.sleepbridge

import java.util.Locale
import kotlin.math.sqrt

/**
 * v6: 스마트 알람 민감도 프리셋.
 *
 * 점수식(모든 프리셋 공통 가중치):
 *
 * ```
 *   M          = clamp((움직임 활동도 - 조용한 기준선) / (MAD_REF - 기준선), 0, 1)   // 0..1
 *   H          = clamp(ΔHR / hrDeltaRefBpm, 0, 1)                                // 0..1, ΔHR<=0 이면 0
 *   교호작용    = W_INT * M * H   (M >= MIN_M_FOR_INTERACTION && ΔHR >= 2bpm 일 때만)
 *   score      = W_M * M + W_H * H + 교호작용
 * ```
 *
 *  - 움직임만 커지고 심박이 그대로(ΔHR<=0)면 교호작용이 0이라 score 최대 0.40 →
 *    임계(0.45~0.66)를 넘지 못한다. 그래서 "움직임만↑" 흔들림 한 번으로는 깨지 않고,
 *    같은 움직임이 여러 구간 이어질 때만 지속 트리거가 된다.
 *  - **v8.8 지속 판정(슬라이딩 창)**: 연속 카운트를 한 구간 잠잠하다고 0으로 지우지 않고,
 *    **최근 4구간(30초 × 4 = 약 2분)** 안에 필요한 횟수 이상 초과하면 깨운다.
 *    (보통: 심박 있음 2회 / 없음 3회, 낮음: 3회/4회, 높음: 2회/2회, 심박 억제: 4회)
 *    고립된 한 번의 흔들림은 1회 < 필요 횟수라 여전히 깨지 않는다.
 *  - 움직임↑ + 심박↑(ΔHR >= fastHrDeltaBpm)이면 교호작용이 커서 첫 구간에서 바로 깨운다.
 *  - 심박이 기준선보다 **낮으면**(ΔHR <= -2bpm) 억제 구간으로 보고, 움직임이 매우 강하고
 *    (M >= 0.85) 최근 4구간 창이 모두 초과일 때만 깨운다(꿈/렘 흔들림·깊은 잠 자세 변경 오탐 방지).
 *  - 창 끝(progress → 1)에 가까우면 임계를 완화해(threshold × (1 - relaxFraction × progress))
 *    얕은 잠 탈출 기회를 놓치지 않는다.
 *
 * 프리셋 차이: [SensitivityProfile] 참고 (낮음 = 임계 높음·필요 횟수 많음 / 높음 = 임계 낮음·필요 횟수 적음).
 */
enum class AlarmSensitivity(val label: String, val profile: SensitivityProfile) {
    LOW(
        "낮음",
        SensitivityProfile(
            threshold = 0.66,
            hrDeltaRefBpm = 10.0,
            fastHrDeltaBpm = 5.0,
            relaxFraction = 0.20,
            persistenceWithHr = 3,
            persistenceWithoutHr = 4
        )
    ),
    NORMAL(
        "보통",
        SensitivityProfile(
            threshold = 0.55,
            hrDeltaRefBpm = 8.0,
            fastHrDeltaBpm = 4.0,
            relaxFraction = 0.25,
            persistenceWithHr = 2,
            persistenceWithoutHr = 3
        )
    ),
    HIGH(
        "높음",
        SensitivityProfile(
            threshold = 0.45,
            hrDeltaRefBpm = 6.0,
            fastHrDeltaBpm = 3.0,
            relaxFraction = 0.30,
            persistenceWithHr = 2,
            persistenceWithoutHr = 2
        )
    );

    companion object {
        fun fromName(name: String?): AlarmSensitivity = entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

/**
 * 민감도 프리셋 한 벌.
 *
 * [threshold]           기본 임계 점수 (progress 0 기준, 창 끝에서 [relaxFraction] 만큼 낮아짐)
 * [hrDeltaRefBpm]       ΔHR 1.0 정규화 기준(bpm)
 * [fastHrDeltaBpm]      교호작용 즉시(1구간) 트리거에 필요한 최소 ΔHR
 * [relaxFraction]       창 끝에서 임계를 낮추는 비율 (0.25 = 25% 완화)
 * [persistenceWithHr]   심박을 읽는 중 움직임만↑ 일 때 필요한 연속 구간 수
 * [persistenceWithoutHr] 심박이 없을 때(움직임만으로 판정) 필요한 연속 구간 수
 */
data class SensitivityProfile(
    val threshold: Double,
    val hrDeltaRefBpm: Double,
    val fastHrDeltaBpm: Double,
    val relaxFraction: Double,
    val persistenceWithHr: Int,
    val persistenceWithoutHr: Int
)

/** 한 번의 심박 측정값 (bpm, 벽시계 시각) */
data class HrReading(val bpm: Int, val atMs: Long)

/**
 * 한 구간(기본 30초)의 가속도 특징.
 *
 * v8.2: 움직임 활동도는 [activityStdMs2] — 구간 안 3축 가속도 벡터의 축별 표준편차를 합친
 * `sqrt(σx² + σy² + σz²)` (모집단, ÷n).
 *
 *  - v8.1 까지는 [magnitudeStdMs2] (|a| 크기의 표준편차) 하나만 활동도로 썼는데, |a| 는
 *    **회전에 불변**이라 몸을 돌리거나 손 자세가 바뀌어 중력 벡터 방향이 바뀌어도 크기는 1g
 *    그대로라 σ ≈ 0 → M=0.00 이 됐다(2026-12-27 10:08~10:11 실기 로그).
 *  - 축 정보 없이 |a| 만 넣은 샘플(예전 테스트 경로)은 [activityStdMs2] 기본값이 [magnitudeStdMs2]
 *    와 같아 예전 동작 그대로다.
 *  - 나머지 필드는 v8.2 진단용: 링 센서가 멈췄는지(고유 1개) 실제로 가만히 있었는지(고유 많음·σ 작음)
 *    움직였는지(σ 큼)를 로그만으로 구분한다([accelDiagnosticLine]).
 */
data class EpochFeatures(
    val startMs: Long,
    val endMs: Long,
    val sampleCount: Int,
    /** 구간 안 가속도 크기 |a| (m/s²) 의 표준편차 — 진단·비교용 */
    val magnitudeStdMs2: Double,
    /** v8.2: 움직임 활동도 σ (m/s²) — 3축 벡터 표준편차 sqrt(σx²+σy²+σz²), 축 정보 없으면 [magnitudeStdMs2] */
    val activityStdMs2: Double = magnitudeStdMs2,
    /** v8.2 진단: |a| 평균·최소·최대 (m/s²) */
    val magnitudeMeanMs2: Double = 0.0,
    val magnitudeMinMs2: Double = 0.0,
    val magnitudeMaxMs2: Double = 0.0,
    /** v8.2 진단: 서로 다른 (x,y,z) 12비트 원값 조합 수 — 1이면 센서 값이 고정(프리즈) */
    val uniqueSampleCount: Int = sampleCount,
    /** v8.2 진단: 연속 샘플 사이 가장 큰 단일 축 변화 (m/s²) */
    val maxAxisDeltaMs2: Double = 0.0,
    /** v8.2 진단: 3축 표준편차가 실제로 계산됐는지 */
    val hasAxisData: Boolean = false
)

/**
 * v8.2: 구간 가속도 진단 한 줄. 링이 응답은 하는데 값이 고정됐는지(고유 1개), 가만히 있어
 * 잡음만 있는지(고유 많음 · σ 작음), 실제로 움직였는지(σ 큼)를 다음 로그에서 바로 읽게 한다.
 */
fun EpochFeatures.accelDiagnosticLine(): String {
    if (sampleCount == 0) return "가속도 진단: 샘플 0개 (수신 없음)"
    val sigma = if (hasAxisData) {
        String.format(
            Locale.US,
            "σ3축 %.3f · σ|a| %.3f · 최대 축변화 %.2f",
            activityStdMs2, magnitudeStdMs2, maxAxisDeltaMs2
        )
    } else {
        String.format(Locale.US, "σ|a| %.3f", magnitudeStdMs2)
    }
    return String.format(
        Locale.US,
        "가속도 진단: 샘플 %d개 · 고유 %d개 · |a| %.2f~%.2f (평균 %.2f) · %s m/s²",
        sampleCount, uniqueSampleCount, magnitudeMinMs2, magnitudeMaxMs2, magnitudeMeanMs2, sigma
    ) + if (hasAxisData && sampleCount >= 2 && uniqueSampleCount == 1) " · 센서 고정(0xA1 0x03 캐시값)" else ""
}

enum class TriggerReason { NONE, STRONG_INTERACTION, PERSISTENCE }

/** 엔진이 구간 하나를 평가한 결과 — 이유 문구([reason])까지 함께 남긴다. */
data class EpochDecision(
    val epochStartMs: Long,
    val epochEndMs: Long,
    val inWindow: Boolean,
    val progress: Double,
    val valid: Boolean,
    val movementStdMs2: Double,
    val movementBaselineMs2: Double,
    val movementScore: Double?,
    val hrBpm: Int?,
    val hrBaselineBpm: Double?,
    val hrDelta: Double?,
    val normDeltaHr: Double?,
    /** 가중치를 곱한 교호작용 기여분 W_INT * M * H (0.0 = 비활성) */
    val interaction: Double,
    val score: Double?,
    val threshold: Double,
    /** 연속으로 초과한 구간 수 (진단용 — 지속 판정은 v8.8 부터 [recentHits] 로 한다) */
    val consecutiveElevated: Int,
    /** v8.8: 최근 2분(4구간) 슬라이딩 창 안의 초과 횟수 */
    val recentHits: Int,
    /** v8.8: 슬라이딩 창에 들어 있는 최근 평가 수 (1..4) */
    val recentEvaluations: Int,
    val persistenceRequired: Int,
    val shouldTrigger: Boolean,
    val triggerReason: TriggerReason,
    val suppressedByLowHr: Boolean,
    val reason: String
)

/**
 * v6: 순수 Kotlin 스마트 알람 점수 엔진 (JVM 단위 테스트 대상).
 *
 *  - 기상 창 [windowStartMs, targetMs] 안의 30초 구간마다 [evaluate] 를 호출한다.
 *  - 창 시작 전 구간(밤새 연결 모드)은 트리거 없이 기준선(움직임 p25 · 안정 심박 기준선)만 쌓는다.
 *  - 상태(기준선 이력 · 연속 상승 구간 수)는 엔진 인스턴스에 남는다.
 */
class SmartAlarmEngine(
    val sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL,
    val windowStartMs: Long,
    val targetMs: Long
) {
    private val profile = sensitivity.profile
    private val movementHistory = ArrayDeque<Double>()
    private var hrBaseline: Double? = null
    private var belowBaselineStreak = 0
    private var consecutiveElevated = 0

    // v8.8: 최근 PERSISTENCE_WINDOW_EPOCHS(4) 구간의 초과 여부 — 슬라이딩 창 지속 판정용
    private val elevatedHistory = ArrayDeque<Boolean>()

    /** 마지막으로 계산한 연속 상승(고움직임/점수 초과) 구간 수 */
    val consecutiveElevatedCount: Int get() = consecutiveElevated

    /** v8.8: 최근 2분(4구간) 슬라이딩 창 안의 초과 횟수 */
    val recentHitCount: Int get() = elevatedHistory.count { it }

    /** 연속 카운트와 슬라이딩 창을 초기화 (BLE 끊김 등으로 엔진을 건너뛴 구간이 있을 때) */
    fun resetConsecutive() {
        consecutiveElevated = 0
        elevatedHistory.clear()
    }

    private fun recordElevation(elevated: Boolean) {
        elevatedHistory.addLast(elevated)
        while (elevatedHistory.size > PERSISTENCE_WINDOW_EPOCHS) elevatedHistory.removeFirst()
    }

    /** 창 안 진행률 0..1 에서의 완화된 임계 점수 */
    fun effectiveThreshold(progress: Double): Double =
        profile.threshold * (1.0 - profile.relaxFraction * progress.coerceIn(0.0, 1.0))

    /**
     * 구간 하나를 평가한다.
     * @param features 이번 30초 구간의 가속도 특징 (샘플이 없으면 sampleCount=0)
     * @param hr 이번 구간 끝 시점에 알고 있는 가장 최근 심박 (없거나 오래됐으면 null)
     */
    fun evaluate(features: EpochFeatures, hr: HrReading?): EpochDecision {
        val inWindow = features.endMs > windowStartMs && features.startMs < targetMs
        val span = (targetMs - windowStartMs).toDouble()
        val progress = if (span > 0.0) {
            ((features.endMs - windowStartMs).toDouble() / span).coerceIn(0.0, 1.0)
        } else {
            1.0
        }

        // v8.2: 움직임 활동도는 3축 벡터 표준편차(축 정보가 없으면 |a| 표준편차와 같음)
        val std = if (features.activityStdMs2.isFinite()) features.activityStdMs2 else 0.0
        val valid = features.sampleCount >= MIN_SAMPLES_PER_EPOCH

        val baselineBefore = movementBaseline()
        val baseM = baselineBefore ?: MAD_FLOOR_MS2
        val normM: Double? = if (valid) {
            ((std - baseM) / (MAD_REF_MS2 - baseM)).coerceIn(0.0, 1.0)
        } else {
            null
        }

        // 심박: 이번 구간 끝 기준 HR_MAX_AGE_MS 이내의 측정만 유효
        val freshHr: HrReading? = hr?.takeIf {
            it.bpm in HR_MIN_BPM..HR_MAX_BPM &&
                features.endMs - it.atMs in -HR_AGE_FUTURE_TOLERANCE_MS..HR_MAX_AGE_MS
        }
        if (freshHr != null) updateHrBaseline(freshHr.bpm)
        val hrBaseline = this.hrBaseline
        val hrDelta: Double? = if (freshHr != null && hrBaseline != null) {
            freshHr.bpm - hrBaseline
        } else {
            null
        }
        val normH = if (hrDelta != null) (hrDelta / profile.hrDeltaRefBpm).coerceIn(0.0, 1.0) else 0.0
        val interaction = if (normM != null && normM >= MIN_M_FOR_INTERACTION && hrDelta != null && hrDelta >= HR_RISE_MIN_BPM) {
            W_INTERACTION * normM * normH
        } else {
            0.0
        }
        val score: Double? = if (normM != null) {
            W_MOVEMENT * normM + W_HR * normH + interaction
        } else {
            null
        }
        val threshold = effectiveThreshold(progress)
        val hrBpmForDecision = freshHr?.bpm

        // ---- 창 시작 전: 기준선만 쌓고 트리거 없음 ----
        if (!inWindow) {
            if (valid) addMovementHistory(std)
            consecutiveElevated = 0
            elevatedHistory.clear()
            val reason = "기준선 수집 — M=${fmt2(std)} (기준 ${fmt2(baseM)}) · " +
                "심박 ${hrBpmForDecision?.toString() ?: "-"}(기준 ${hrBaseline?.let { fmt1(it) } ?: "-"})"
            return EpochDecision(
                epochStartMs = features.startMs,
                epochEndMs = features.endMs,
                inWindow = false,
                progress = progress,
                valid = valid,
                movementStdMs2 = std,
                movementBaselineMs2 = baseM,
                movementScore = normM,
                hrBpm = hrBpmForDecision,
                hrBaselineBpm = hrBaseline,
                hrDelta = hrDelta,
                normDeltaHr = if (hrDelta != null) normH else null,
                interaction = interaction,
                score = score,
                threshold = threshold,
                consecutiveElevated = 0,
                recentHits = 0,
                recentEvaluations = 0,
                persistenceRequired = profile.persistenceWithHr,
                shouldTrigger = false,
                triggerReason = TriggerReason.NONE,
                suppressedByLowHr = false,
                reason = reason
            )
        }

        // ---- 창 안: 데이터 없음 ----
        if (normM == null || score == null) {
            consecutiveElevated = 0
            // v8.8: 데이터 없는 구간은 "초과 아님" 하나로 슬라이딩 창에 남긴다 (창 밖으로 밀려날 때까지 최대 2분)
            recordElevation(false)
            return EpochDecision(
                epochStartMs = features.startMs,
                epochEndMs = features.endMs,
                inWindow = true,
                progress = progress,
                valid = false,
                movementStdMs2 = std,
                movementBaselineMs2 = baseM,
                movementScore = null,
                hrBpm = hrBpmForDecision,
                hrBaselineBpm = hrBaseline,
                hrDelta = hrDelta,
                normDeltaHr = if (hrDelta != null) normH else null,
                interaction = interaction,
                score = null,
                threshold = threshold,
                consecutiveElevated = 0,
                recentHits = elevatedHistory.count { it },
                recentEvaluations = elevatedHistory.size,
                persistenceRequired = profile.persistenceWithHr,
                shouldTrigger = false,
                triggerReason = TriggerReason.NONE,
                suppressedByLowHr = false,
                reason = "보류: 가속도 데이터 없음 (샘플 ${features.sampleCount}개 < 최소 $MIN_SAMPLES_PER_EPOCH)"
            )
        }

        val m = normM
        val elevatedByScore = score >= threshold
        val hrRising = hrDelta != null && hrDelta >= HR_RISE_MIN_BPM
        val movementOnly = m >= MOVEMENT_ONLY_MIN_NORM && !hrRising
        val elevated = elevatedByScore || movementOnly
        consecutiveElevated = if (elevated) consecutiveElevated + 1 else 0
        recordElevation(elevated)
        val recentHits = elevatedHistory.count { it }
        val recentEvaluations = elevatedHistory.size

        val fastTrigger = elevatedByScore &&
            hrDelta != null &&
            hrDelta >= profile.fastHrDeltaBpm &&
            m >= FAST_MIN_M
        val lowHrSuppressed = hrDelta != null && hrDelta <= SUPPRESSED_HR_DELTA_BPM
        var required = if (hrDelta == null) profile.persistenceWithoutHr else profile.persistenceWithHr
        if (lowHrSuppressed) required = SUPPRESSED_PERSISTENCE
        // v8.8: 연속 카운트 대신 최근 4구간(약 2분) 슬라이딩 창의 초과 횟수로 판정한다.
        //       한 구간 잠잠했다고 바로 0으로 지우지 않으며, 고립된 한 번(1회)은 필요 횟수에 못 미쳐 발동하지 않는다.
        val persistenceTrigger = elevated &&
            recentHits >= required &&
            (!lowHrSuppressed || m >= SUPPRESSED_MIN_M)

        val shouldTrigger = fastTrigger || persistenceTrigger
        val triggerReason = when {
            fastTrigger -> TriggerReason.STRONG_INTERACTION
            persistenceTrigger -> TriggerReason.PERSISTENCE
            else -> TriggerReason.NONE
        }

        val sp = scorePart(score, m, hrDelta, interaction)
        val hitText = "최근 2분 ${recentHits}/${required}회"
        val reason = when {
            fastTrigger -> "$sp → 기상 트리거 (강한 교호작용: 움직임↑+심박↑)"
            persistenceTrigger && lowHrSuppressed ->
                "$sp → 기상 트리거 (강한 움직임 $hitText · 심박 기준 이하)"
            persistenceTrigger -> "$sp → 기상 트리거 ($hitText — 기상 발동)"
            lowHrSuppressed && elevated ->
                "보류: 움직임만↑ 심박 기준 이하 (ΔHR=${signed1(hrDelta!!)} · 억제 $hitText, M=${fmt2(m)}) · $sp"
            movementOnly ->
                "보류: 움직임만↑ 심박 변화 없음 ($hitText) · $sp"
            elevated ->
                "보류: 점수 초과·지속 부족 ($hitText) · $sp"
            else -> "보류: $sp < 임계 ${fmt2(threshold)}" +
                if (hrDelta == null) " · 심박 없음(움직임만)" else ""
        }

        addMovementHistory(std)

        return EpochDecision(
            epochStartMs = features.startMs,
            epochEndMs = features.endMs,
            inWindow = true,
            progress = progress,
            valid = true,
            movementStdMs2 = std,
            movementBaselineMs2 = baseM,
            movementScore = m,
            hrBpm = hrBpmForDecision,
            hrBaselineBpm = hrBaseline,
            hrDelta = hrDelta,
            normDeltaHr = if (hrDelta != null) normH else null,
            interaction = interaction,
            score = score,
            threshold = threshold,
            consecutiveElevated = consecutiveElevated,
            recentHits = recentHits,
            recentEvaluations = recentEvaluations,
            persistenceRequired = required,
            shouldTrigger = shouldTrigger,
            triggerReason = triggerReason,
            suppressedByLowHr = lowHrSuppressed,
            reason = reason
        )
    }

    // ---------------------------------------------------------------------
    // 기준선 계산
    // ---------------------------------------------------------------------

    /** 움직임 기준선: 지금까지 관측한 구간 활동도의 25번째 백분위, [MAD_FLOOR_MS2]~[MAD_BASELINE_CAP_MS2] 로 제한 */
    private fun movementBaseline(): Double? {
        if (movementHistory.isEmpty()) return null
        val sorted = movementHistory.sorted()
        val idx = ((sorted.size - 1) * 25) / 100
        return sorted[idx].coerceIn(MAD_FLOOR_MS2, MAD_BASELINE_CAP_MS2)
    }

    /**
     * 심박 기준선(안정 시 심박) 갱신.
     *
     *  - 첫 측정은 그대로 기준선. 기준선은 **올라가지 않는다**.
     *  - 기준선보다 낮은 측정이 [HR_BASELINE_ADAPT_STREAK]번(6번 — 창 안 HR 주기 2분이면 12분)
     *    연속 이어질 때만 그 값으로 내려간다 (꿈/일시적 하강을 쫓아 내려가지 않게).
     */
    private fun updateHrBaseline(bpm: Int) {
        val current = hrBaseline
        if (current == null) {
            hrBaseline = bpm.toDouble()
            belowBaselineStreak = 0
            return
        }
        if (bpm < current) {
            belowBaselineStreak++
            if (belowBaselineStreak >= HR_BASELINE_ADAPT_STREAK) {
                hrBaseline = bpm.toDouble()
                belowBaselineStreak = 0
            }
        } else {
            belowBaselineStreak = 0
        }
    }

    private fun addMovementHistory(std: Double) {
        movementHistory.addLast(std)
        while (movementHistory.size > MOVEMENT_HISTORY_MAX) movementHistory.removeFirst()
    }

    private fun scorePart(score: Double, m: Double, hrDelta: Double?, interaction: Double): String {
        val hrText = if (hrDelta == null) "ΔHR=없음" else "ΔHR=${signed1(hrDelta)}"
        val intText = if (interaction > 0.0) "교호작용=${signed2(interaction)}" else "교호작용=0.00"
        return String.format(Locale.US, "score=%.2f (M=%.2f, %s, %s)", score, m, hrText, intText)
    }

    private fun fmt1(value: Double): String = String.format(Locale.US, "%.1f", value)

    private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)

    private fun signed1(value: Double): String = String.format(Locale.US, "%+.1f", value)

    private fun signed2(value: Double): String = String.format(Locale.US, "%+.2f", value)

    companion object {
        /** 한 구간 길이(30초) */
        const val EPOCH_MS: Long = 30_000L

        /** 한 구간을 유효로 인정하는 최소 가속도 샘플 수 (≈8Hz에서 30초면 ~240개) */
        const val MIN_SAMPLES_PER_EPOCH: Int = 10

        // ---- 점수식 가중치 (합 = 1.00) ----
        const val W_MOVEMENT: Double = 0.40
        const val W_HR: Double = 0.20
        const val W_INTERACTION: Double = 0.40

        // ---- 움직임 정규화 (단위: m/s², 3축 가속도 벡터 표준편차) ----
        /** 조용한 기준선의 최소값 (3축 활동도 잡음 바닥 — 12비트 양자화 1LSB≈0.019 m/s² 의 4배) */
        const val MAD_FLOOR_MS2: Double = 0.08
        /** 기준선 상한 — 밤새 뒤척여도 기준선이 이보다 높아지지 않게 */
        const val MAD_BASELINE_CAP_MS2: Double = 0.25
        /** M=1.0 이 되는 활동도 (≈0.06 g) — 3축 벡터 σ 기준 */
        const val MAD_REF_MS2: Double = 0.60

        // ---- 심박 정규화 ----
        /** 유효 심박 범위 (bpm) */
        const val HR_MIN_BPM: Int = 25
        const val HR_MAX_BPM: Int = 250
        /** 이보다 오래된 심박 측정은 이번 구간 판정에 쓰지 않는다 (스마트 알람 모드 HR 측정 주기 2분 기준) */
        const val HR_MAX_AGE_MS: Long = 240_000L
        /** 구간 경계 직후 도착한 심박 측정을 버리지 않기 위한 허용 오차 */
        const val HR_AGE_FUTURE_TOLERANCE_MS: Long = 5_000L
        /** "심박 상승"으로 세는 최소 ΔHR (bpm) — 이 미만은 평탄으로 본다 */
        const val HR_RISE_MIN_BPM: Double = 2.0
        /** 교호작용 항이 켜지는 최소 M */
        const val MIN_M_FOR_INTERACTION: Double = 0.25

        // ---- 지속 · 억제 ----
        /** 교호작용 즉시 트리거에 필요한 최소 M */
        const val FAST_MIN_M: Double = 0.50
        /** 움직임만↑ 로 지속 판정할 최소 M */
        const val MOVEMENT_ONLY_MIN_NORM: Double = 0.60
        /** 심박이 기준선보다 이만큼 낮으면(ΔHR <= -2) 억제 구간 */
        const val SUPPRESSED_HR_DELTA_BPM: Double = -2.0
        /** 억제 구간에서도 강한 움직임이 계속되면 깨우는 데 필요한 연속 구간 수 */
        const val SUPPRESSED_PERSISTENCE: Int = 4
        /** 억제 구간에서 예외 트리거에 필요한 최소 M */
        const val SUPPRESSED_MIN_M: Double = 0.85

        /** v8.8: 지속 판정 슬라이딩 창 길이 (구간 수) — 30초 × 4 = 약 2분 */
        const val PERSISTENCE_WINDOW_EPOCHS: Int = 4

        /** 기준선 이력 최대 구간 수 (30초 × 120 = 1시간) */
        const val MOVEMENT_HISTORY_MAX: Int = 120
        /** 기준선보다 낮은 심박이 이만큼 연속될 때만 기준선을 내린다 (2분 주기면 12분) */
        const val HR_BASELINE_ADAPT_STREAK: Int = 6
    }
}

/**
 * v6: 30초 구간 가속도 샘플을 모아 [EpochFeatures] 로 잘라 주는 누적기 (순수 Kotlin).
 * 서비스가 [addSample] 로 샘플을 넣고, 30초 경계가 지날 때마다 [takeEpoch] 를 부른다.
 *
 * v8.2: 3축 샘플([AccelSample])을 받으면 축별 표준편차를 합친 σ3축을 움직임 활동도로 쓰고,
 * 진단 통계(|a| 범위 · 고유 샘플 수 · 최대 축변화)를 함께 계산한다.
 */
class EpochAccumulator(private val maxPendingSamples: Int = 4_000) {

    private class Sample(
        val atMs: Long,
        val hasAxis: Boolean,
        val xMs2: Double,
        val yMs2: Double,
        val zMs2: Double,
        val key: Long,
        val magnitudeMs2: Double
    )

    private val samples = ArrayList<Sample>()

    val pendingSamples: Int get() = samples.size

    /** |a| 크기만 넣는 경로(축 정보 없음) — 활동도는 |a| 표준편차 그대로 */
    fun addSample(magnitudeMs2: Double, atMs: Long) {
        if (!magnitudeMs2.isFinite()) return
        push(Sample(atMs, false, 0.0, 0.0, 0.0, 0L, magnitudeMs2))
    }

    /** v8.2: 3축 가속도 샘플 — 회전·자세 변경까지 잡는 활동도와 진단 통계용 */
    fun addSample(sample: AccelSample, atMs: Long) {
        val mag = sample.magnitudeMs2.toDouble()
        val g = ColmiProtocol.STANDARD_GRAVITY
        val x = sample.xG * g
        val y = sample.yG * g
        val z = sample.zG * g
        if (!mag.isFinite() || !x.isFinite() || !y.isFinite() || !z.isFinite()) return
        val key = (raw12(sample.xG).toLong() shl 24) or
            (raw12(sample.yG).toLong() shl 12) or
            raw12(sample.zG).toLong()
        push(Sample(atMs, true, x, y, z, key, mag))
    }

    /** g 값을 12비트 원값(0..4095)으로 되돌린다 — 서로 다른 샘플 조합 세기용 */
    private fun raw12(gValue: Double): Int =
        Math.round(gValue * ColmiProtocol.ACCEL_SCALE).toInt() and 0xFFF

    private fun push(sample: Sample) {
        if (samples.size >= maxPendingSamples) samples.removeAt(0)
        samples.add(sample)
    }

    /**
     * [startMs, endMs) 구간에 든 샘플만으로 [EpochFeatures] 를 만들고 그 샘플들은 버린다.
     * [endMs] 보다 앞선 구간 밖(이전) 샘플도 함께 버린다. 남은 샘플은 다음 구간용으로 남는다.
     */
    fun takeEpoch(startMs: Long, endMs: Long): EpochFeatures {
        var n = 0
        var meanMag = 0.0
        var m2Mag = 0.0
        var minMag = Double.POSITIVE_INFINITY
        var maxMag = Double.NEGATIVE_INFINITY
        var nAxis = 0
        var meanX = 0.0
        var m2X = 0.0
        var meanY = 0.0
        var m2Y = 0.0
        var meanZ = 0.0
        var m2Z = 0.0
        var prev: Sample? = null
        var maxAxisDelta = 0.0
        val keys = HashSet<Long>()
        val it = samples.iterator()
        while (it.hasNext()) {
            val s = it.next()
            if (s.atMs < endMs) {
                if (s.atMs >= startMs) {
                    n++
                    val dMag = s.magnitudeMs2 - meanMag
                    meanMag += dMag / n
                    m2Mag += dMag * (s.magnitudeMs2 - meanMag)
                    if (s.magnitudeMs2 < minMag) minMag = s.magnitudeMs2
                    if (s.magnitudeMs2 > maxMag) maxMag = s.magnitudeMs2
                    if (s.hasAxis) {
                        nAxis++
                        val dx = s.xMs2 - meanX
                        meanX += dx / nAxis
                        m2X += dx * (s.xMs2 - meanX)
                        val dy = s.yMs2 - meanY
                        meanY += dy / nAxis
                        m2Y += dy * (s.yMs2 - meanY)
                        val dz = s.zMs2 - meanZ
                        meanZ += dz / nAxis
                        m2Z += dz * (s.zMs2 - meanZ)
                        keys.add(s.key)
                        val p = prev
                        if (p != null && p.hasAxis) {
                            val delta = maxOf(
                                kotlin.math.abs(s.xMs2 - p.xMs2),
                                kotlin.math.abs(s.yMs2 - p.yMs2),
                                kotlin.math.abs(s.zMs2 - p.zMs2)
                            )
                            if (delta > maxAxisDelta) maxAxisDelta = delta
                        }
                        prev = s
                    }
                }
                it.remove()
            }
        }
        val magnitudeStd = if (n >= 2) sqrt(m2Mag / n) else 0.0
        // v8.2: 3축 벡터 표준편차 — 축 정보가 없으면 |a| 표준편차(= v8.1 동작)로 떨어진다
        val activityStd = if (nAxis >= 2) sqrt(m2X / nAxis + m2Y / nAxis + m2Z / nAxis) else magnitudeStd
        return EpochFeatures(
            startMs = startMs,
            endMs = endMs,
            sampleCount = n,
            magnitudeStdMs2 = magnitudeStd,
            activityStdMs2 = activityStd,
            magnitudeMeanMs2 = if (n > 0) meanMag else 0.0,
            magnitudeMinMs2 = if (n > 0) minMag else 0.0,
            magnitudeMaxMs2 = if (n > 0) maxMag else 0.0,
            uniqueSampleCount = if (nAxis > 0) keys.size else n,
            maxAxisDeltaMs2 = maxAxisDelta,
            hasAxisData = nAxis > 0
        )
    }

    fun clear() {
        samples.clear()
    }
}
