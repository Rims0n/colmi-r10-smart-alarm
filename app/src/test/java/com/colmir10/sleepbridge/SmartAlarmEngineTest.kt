package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6: 스마트 알람 점수 엔진 · 구간 누적기 (순수 Kotlin — JVM 단위 테스트).
 *
 * 창 = [windowStart, windowStart + 30분], 구간 = 30초.
 * 가속도 활동도(std)는 m/s² — 조용함 0.10, 기준선 상한 0.25, M=1.0 기준 0.60.
 */
class SmartAlarmEngineTest {

    private val windowStart = 1_800_000_000_000L
    private val windowMs = 30 * 60_000L
    private val target = windowStart + windowMs
    private val epochMs = SmartAlarmEngine.EPOCH_MS

    private fun engine(sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL) =
        SmartAlarmEngine(sensitivity = sensitivity, windowStartMs = windowStart, targetMs = target)

    /** 창 시작으로부터 [endOffsetMs] 에 끝나는 30초 구간 */
    private fun epoch(endOffsetMs: Long, std: Double, count: Int = 200): EpochFeatures =
        EpochFeatures(
            startMs = windowStart + endOffsetMs - epochMs,
            endMs = windowStart + endOffsetMs,
            sampleCount = count,
            magnitudeStdMs2 = std
        )

    private fun hr(bpm: Int, atEndOffsetMs: Long): HrReading = HrReading(bpm, windowStart + atEndOffsetMs)

    // ---------------------------------------------------------------------
    // 조용한 구간 · 기본선
    // ---------------------------------------------------------------------

    @Test
    fun quietEpoch_doesNotTrigger_andReportsZeroScore() {
        val e = engine()
        val d = e.evaluate(epoch(30_000, 0.05), hr(56, 30_000))
        assertTrue(d.inWindow)
        assertTrue(d.valid)
        assertFalse(d.shouldTrigger)
        assertEquals(TriggerReason.NONE, d.triggerReason)
        assertEquals(0.0, d.movementScore!!, 1e-9)
        assertEquals(0.0, d.hrDelta!!, 1e-9)
        assertEquals(0.0, d.score!!, 1e-9)
        assertEquals(0.08, d.movementBaselineMs2, 1e-9) // 이력이 없을 때는 바닥값
        assertEquals("보류: score=0.00 (M=0.00, ΔHR=+0.0, 교호작용=0.00) < 임계 0.55", d.reason)
    }

    @Test
    fun baseline_isEstimatedFromEarlyEpochs() {
        val e = engine()
        val first = e.evaluate(epoch(30_000, 0.12), hr(55, 30_000))
        assertEquals(0.08, first.movementBaselineMs2, 1e-9)
        val second = e.evaluate(epoch(60_000, 0.14), hr(55, 60_000))
        assertEquals(0.12, second.movementBaselineMs2, 1e-9)
        // 0.12 기준으로 0.38 → (0.38-0.12)/(0.60-0.12) = 0.5417
        val third = e.evaluate(epoch(90_000, 0.38), hr(55, 90_000))
        assertEquals(0.12, third.movementBaselineMs2, 1e-9)
        assertEquals((0.38 - 0.12) / (0.60 - 0.12), third.movementScore!!, 1e-9)
    }

    @Test
    fun baseline_isCappedSoRestlessNightDoesNotDesensitize() {
        val e = engine()
        for (i in 1..10) {
            e.evaluate(epoch(i * 30_000L, 0.40), hr(58, i * 30_000L))
        }
        val d = e.evaluate(epoch(11 * 30_000L, 0.50), hr(58, 11 * 30_000L))
        assertEquals(0.25, d.movementBaselineMs2, 1e-9)
        assertEquals((0.50 - 0.25) / (0.60 - 0.25), d.movementScore!!, 1e-9)
    }

    @Test
    fun baseline_floorIsApplied() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.01), hr(55, 30_000))
        val d = e.evaluate(epoch(60_000, 0.01), hr(55, 60_000))
        assertEquals(0.08, d.movementBaselineMs2, 1e-9)
        assertEquals(0.0, d.movementScore!!, 1e-9)
    }

    // ---------------------------------------------------------------------
    // 교호작용 (움직임 ↑ × 심박 ↑)
    // ---------------------------------------------------------------------

    @Test
    fun strongInteraction_triggersOnFirstEpoch() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(55, 60_000))
        // M = (0.55-0.10)/(0.60-0.10) = 0.90, ΔHR=+7 (기준 55), H=7/8=0.875
        // 교호작용 = 0.4*0.9*0.875 = 0.315, score = 0.36+0.175+0.315 = 0.85
        val d = e.evaluate(epoch(90_000, 0.55), hr(62, 90_000))
        assertTrue(d.shouldTrigger)
        assertEquals(TriggerReason.STRONG_INTERACTION, d.triggerReason)
        assertEquals(1, d.consecutiveElevated)
        assertEquals(0.90, d.movementScore!!, 1e-9)
        assertEquals(7.0, d.hrDelta!!, 1e-9)
        assertEquals(0.4 * 0.9 * 0.875, d.interaction, 1e-9)
        assertEquals(0.85, d.score!!, 1e-9)
        assertTrue(d.reason.startsWith("score=0.85 (M=0.90, ΔHR=+7.0, 교호작용=+0.3"))
        assertTrue(d.reason.endsWith("→ 기상 트리거 (강한 교호작용: 움직임↑+심박↑)"))
    }

    @Test
    fun maxMovementAndMaxHrDelta_scoresOne() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(55, 60_000))
        val d = e.evaluate(epoch(90_000, 0.60), hr(63, 90_000)) // ΔHR=+8 → H=1.0, M=1.0
        assertEquals(1.0, d.movementScore!!, 1e-9)
        assertEquals(1.0, d.normDeltaHr!!, 1e-9)
        assertEquals(0.40, d.interaction, 1e-9)
        assertEquals(1.0, d.score!!, 1e-9)
        assertTrue(d.shouldTrigger)
        assertEquals(TriggerReason.STRONG_INTERACTION, d.triggerReason)
        assertEquals(
            "score=1.00 (M=1.00, ΔHR=+8.0, 교호작용=+0.40) → 기상 트리거 (강한 교호작용: 움직임↑+심박↑)",
            d.reason
        )
    }

    @Test
    fun interactionIsZeroWhenHrFlat() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(55, 60_000))
        val d = e.evaluate(epoch(90_000, 0.60), hr(55, 90_000))
        assertEquals(1.0, d.movementScore!!, 1e-9)
        assertEquals(0.0, d.hrDelta!!, 1e-9)
        assertEquals(0.0, d.interaction, 1e-9)
        assertEquals(0.40, d.score!!, 1e-9) // 움직임만으로는 임계(0.55) 미만
        assertFalse(d.shouldTrigger)
    }

    @Test
    fun hrAloneWithoutMovement_cannotTrigger() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(55, 60_000))
        // 움직임 없음(M=0), 심박 +8 → score = 0.20
        val d = e.evaluate(epoch(90_000, 0.10), hr(63, 90_000))
        assertEquals(0.0, d.movementScore!!, 1e-9)
        assertEquals(0.20, d.score!!, 1e-9)
        assertEquals(0.0, d.interaction, 1e-9)
        assertFalse(d.shouldTrigger)
    }

    @Test
    fun smallHrRise_belowInteractionFloor_isFlatForInteraction() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(55, 60_000))
        // ΔHR=+1 (< 2bpm) → 교호작용 비활성, H=1/8
        val d = e.evaluate(epoch(90_000, 0.60), hr(56, 90_000))
        assertEquals(1.0, d.hrDelta!!, 1e-9)
        assertEquals(0.0, d.interaction, 1e-9)
        assertEquals(0.40 + 0.025, d.score!!, 1e-9)
    }

    // ---------------------------------------------------------------------
    // 움직임만 ↑ — 지속 필요 · 심박 낮음 억제
    // ---------------------------------------------------------------------

    @Test
    fun singleTwitchWithFlatHr_holdsOnFirstEpoch_triggersOnSecond() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(56, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(56, 60_000))
        val first = e.evaluate(epoch(90_000, 0.55), hr(56, 90_000))
        assertFalse(first.shouldTrigger)
        assertEquals(1, first.consecutiveElevated)
        assertEquals(1, first.recentHits)
        assertEquals(3, first.recentEvaluations) // [기준선, 기준선, 이번 초과]
        assertEquals(2, first.persistenceRequired)
        assertFalse(first.suppressedByLowHr)
        assertEquals(
            "보류: 움직임만↑ 심박 변화 없음 (최근 2분 1/2회) · score=0.36 (M=0.90, ΔHR=+0.0, 교호작용=0.00)",
            first.reason
        )
        val second = e.evaluate(epoch(120_000, 0.55), hr(56, 120_000))
        assertTrue(second.shouldTrigger)
        assertEquals(TriggerReason.PERSISTENCE, second.triggerReason)
        assertEquals(2, second.consecutiveElevated)
        assertEquals(2, second.recentHits)
        assertEquals(4, second.recentEvaluations)
        assertEquals(
            "score=0.36 (M=0.90, ΔHR=+0.0, 교호작용=0.00) → 기상 트리거 (최근 2분 2/2회 — 기상 발동)",
            second.reason
        )
    }

    @Test
    fun singleQuietEpochResetsConsecutiveStreak_butSlidingWindowHoldsTheEarlierHit() {
        // v8.8: 연속 카운트는 0으로 돌아가지만, 최근 4구간(약 2분) 슬라이딩 창에 앞선 초과가 남아
        //       한 구간 잠잠한 뒤의 두 번째 초과에서 발동한다.
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(56, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(56, 60_000))
        val hit1 = e.evaluate(epoch(90_000, 0.55), hr(56, 90_000))
        assertEquals(1, hit1.consecutiveElevated)
        assertEquals(1, hit1.recentHits)
        assertFalse(hit1.shouldTrigger)
        val quiet = e.evaluate(epoch(120_000, 0.10), hr(56, 120_000))
        assertEquals(0, quiet.consecutiveElevated) // 연속은 0
        assertEquals(1, quiet.recentHits) // 슬라이딩 창에는 남아 있다
        assertEquals(4, quiet.recentEvaluations) // [miss, miss, hit, miss] → 창(4)이 가득 참
        assertFalse(quiet.shouldTrigger)
        val again = e.evaluate(epoch(150_000, 0.55), hr(56, 150_000))
        assertEquals(1, again.consecutiveElevated)
        assertEquals(2, again.recentHits)
        assertTrue(again.shouldTrigger)
        assertEquals(TriggerReason.PERSISTENCE, again.triggerReason)
        assertTrue(again.reason.contains("최근 2분 2/2회 — 기상 발동"))
    }

    @Test
    fun noDataEpoch_countsAsNonHit_inSlidingWindow() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(56, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(56, 60_000))
        assertEquals(1, e.evaluate(epoch(90_000, 0.55), hr(56, 90_000)).recentHits)
        val missing = e.evaluate(epoch(120_000, 0.0, count = 0), hr(56, 120_000))
        assertFalse(missing.valid)
        assertFalse(missing.shouldTrigger)
        assertEquals(0, missing.consecutiveElevated)
        assertEquals(1, missing.recentHits) // 데이터 없는 구간은 "초과 아님"으로 기록
        assertEquals(4, missing.recentEvaluations)
        assertEquals("보류: 가속도 데이터 없음 (샘플 0개 < 최소 10)", missing.reason)
        val again = e.evaluate(epoch(150_000, 0.55), hr(56, 150_000))
        assertEquals(1, again.consecutiveElevated)
        assertEquals(2, again.recentHits) // [hit, miss, hit] → 2회
        assertTrue(again.shouldTrigger)
    }

    @Test
    fun minimumSampleCountBoundary() {
        val e = engine()
        val tooFew = e.evaluate(epoch(30_000, 0.55, count = 9), hr(56, 30_000))
        assertFalse(tooFew.valid)
        assertFalse(tooFew.shouldTrigger)
        val enough = e.evaluate(epoch(60_000, 0.55, count = 10), hr(56, 60_000))
        assertTrue(enough.valid)
        assertNotNull(enough.score)
    }

    @Test
    fun withoutHr_requiresThreeConsecutiveEpochs() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), null)
        e.evaluate(epoch(60_000, 0.10), null)
        val d1 = e.evaluate(epoch(90_000, 0.60), null)
        val d2 = e.evaluate(epoch(120_000, 0.60), null)
        val d3 = e.evaluate(epoch(150_000, 0.60), null)
        assertFalse("epoch 1 should not trigger without HR", d1.shouldTrigger)
        assertFalse(d2.shouldTrigger)
        assertTrue(d3.shouldTrigger)
        assertEquals(TriggerReason.PERSISTENCE, d3.triggerReason)
        assertEquals(3, d3.persistenceRequired)
        assertTrue(d1.reason.contains("ΔHR=없음"))
        assertTrue(d2.reason.contains("최근 2분 2/3회"))
        assertEquals(2, d2.recentHits)
        assertEquals(
            "score=0.40 (M=1.00, ΔHR=없음, 교호작용=0.00) → 기상 트리거 (최근 2분 3/3회 — 기상 발동)",
            d3.reason
        )
    }

    @Test
    fun staleHr_isIgnored_andFallsBackToMovementOnly() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(55, 60_000))
        // 4분(240초)보다 오래된 심박 → 이번 구간 판정에 쓰지 않음
        val stale = HrReading(70, windowStart + 90_000 - 240_001)
        val d = e.evaluate(epoch(90_000, 0.55), stale)
        assertNull(d.hrDelta)
        assertNull(d.hrBpm)
        assertEquals(3, d.persistenceRequired) // 심박 없음 모드
        assertFalse(d.shouldTrigger)
        assertTrue(d.reason.contains("ΔHR=없음"))
    }

    @Test
    fun hrBelowBaseline_suppressesNormalMovementPersistence() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(58, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(58, 60_000))
        // ΔHR = -4 → 억제, M=0.78 (< 0.85) → 4구간이 넘어도 트리거 안 됨
        var last: EpochDecision? = null
        for (i in 1..5) {
            val off = 60_000L + i * 30_000L
            last = e.evaluate(epoch(off, 0.49), hr(54, off))
            assertFalse("epoch $i should not trigger while HR is below baseline", last.shouldTrigger)
            assertTrue(last.suppressedByLowHr)
            assertEquals(4, last!!.persistenceRequired)
        }
        assertTrue(last!!.reason.contains("심박 기준 이하"))
        assertTrue(last.reason.contains("억제 최근 2분 4/4회"))
    }

    @Test
    fun hrBelowBaseline_triggersOnlyWithStrongSustainedMovement() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(58, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(58, 60_000))
        // M=0.90 (>= 0.85) 4구간 연속 + ΔHR=-4 → 4구간째에 트리거
        val offsets = listOf(90_000L, 120_000L, 150_000L, 180_000L)
        val decisions = offsets.map { e.evaluate(epoch(it, 0.55), hr(54, it)) }
        assertFalse(decisions[0].shouldTrigger)
        assertFalse(decisions[1].shouldTrigger)
        assertFalse(decisions[2].shouldTrigger)
        assertTrue(decisions[3].shouldTrigger)
        assertEquals(TriggerReason.PERSISTENCE, decisions[3].triggerReason)
        assertTrue(decisions[3].suppressedByLowHr)
        assertTrue(decisions[3].reason.contains("강한 움직임 최근 2분 4/4회"))
    }

    @Test
    fun hrBaseline_adaptsDownOnlyAfterSixConsecutiveLowerReadings() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(58, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(58, 60_000))
        var last: EpochDecision? = null
        for (i in 1..5) {
            val off = 60_000L + i * 30_000L
            last = e.evaluate(epoch(off, 0.10), hr(54, off))
            assertEquals(58.0, last.hrBaselineBpm!!, 1e-9)
            assertEquals(-4.0, last.hrDelta!!, 1e-9)
        }
        val off6 = 60_000L + 6 * 30_000L
        val sixth = e.evaluate(epoch(off6, 0.10), hr(54, off6))
        assertEquals(54.0, sixth.hrBaselineBpm!!, 1e-9)
        assertEquals(0.0, sixth.hrDelta!!, 1e-9)
    }

    // ---------------------------------------------------------------------
    // 창 진행률 완화 · 민감도 프리셋
    // ---------------------------------------------------------------------

    @Test
    fun thresholdRelaxesTowardWindowEnd() {
        val e = engine()
        val early = e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        val half = e.evaluate(epoch(900_000, 0.10), hr(55, 900_000))
        val end = e.evaluate(epoch(1_800_000, 0.10), hr(55, 1_800_000))
        assertEquals(30_000.0 / 1_800_000.0, early.progress, 1e-9)
        assertEquals(0.55 * (1 - 0.25 * early.progress), early.threshold, 1e-9)
        assertEquals(0.5, half.progress, 1e-6)
        assertEquals(0.55 * (1 - 0.25 * 0.5), half.threshold, 1e-9)
        assertEquals(1.0, end.progress, 1e-6)
        assertEquals(0.55 * 0.75, end.threshold, 1e-9)
    }

    @Test
    fun moderateEpoch_belowThresholdEarly_triggersLaterWhenRelaxed() {
        val e = engine()
        e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        e.evaluate(epoch(60_000, 0.10), hr(55, 60_000))
        // 첫 구간(progress ≈ 1/60)에선 완화가 거의 없어 score 0.4875 < 0.54 → 보류
        val early = e.evaluate(epoch(90_000, 0.475), hr(58, 90_000))
        assertEquals((0.475 - 0.10) / 0.50, early.movementScore!!, 1e-9)
        assertEquals(0.4875, early.score!!, 1e-9)
        assertFalse(early.shouldTrigger)
        assertEquals(0, early.consecutiveElevated)
        assertTrue(early.reason.contains("< 임계"))
        // 창 중반(progress 0.5)에선 임계 0.48125 → score 0.4875 초과, 1구간째는 보류
        val mid1 = e.evaluate(epoch(900_000, 0.475), hr(58, 900_000))
        assertFalse(mid1.shouldTrigger)
        assertEquals(1, mid1.consecutiveElevated)
        assertEquals(1, mid1.recentHits)
        assertTrue(mid1.reason.contains("점수 초과·지속 부족 (최근 2분 1/2회)"))
        // 2구간째 → 지속 트리거
        val mid2 = e.evaluate(epoch(930_000, 0.475), hr(58, 930_000))
        assertTrue(mid2.shouldTrigger)
        assertEquals(TriggerReason.PERSISTENCE, mid2.triggerReason)
    }

    @Test
    fun sensitivityPresets_haveOrderedThresholds() {
        val low = AlarmSensitivity.LOW.profile
        val normal = AlarmSensitivity.NORMAL.profile
        val high = AlarmSensitivity.HIGH.profile
        assertTrue(low.threshold > normal.threshold)
        assertTrue(normal.threshold > high.threshold)
        assertTrue(low.persistenceWithHr >= normal.persistenceWithHr)
        assertTrue(normal.persistenceWithHr >= high.persistenceWithHr)
        assertTrue(low.persistenceWithoutHr > normal.persistenceWithoutHr)
        assertTrue(normal.persistenceWithoutHr >= high.persistenceWithoutHr)
        assertEquals("낮음", AlarmSensitivity.LOW.label)
        assertEquals("보통", AlarmSensitivity.NORMAL.label)
        assertEquals("높음", AlarmSensitivity.HIGH.label)
        assertEquals(AlarmSensitivity.NORMAL, AlarmSensitivity.fromName("???"))
        assertEquals(AlarmSensitivity.HIGH, AlarmSensitivity.fromName("HIGH"))
    }

    @Test
    fun highSensitivity_triggersWhereNormalAndLowHold() {
        fun run(s: AlarmSensitivity): EpochDecision {
            val e = engine(s)
            e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
            e.evaluate(epoch(60_000, 0.10), hr(55, 60_000))
            return e.evaluate(epoch(90_000, 0.45), hr(58, 90_000)) // M=0.70, ΔHR=+3
        }
        val high = run(AlarmSensitivity.HIGH)
        val normal = run(AlarmSensitivity.NORMAL)
        val low = run(AlarmSensitivity.LOW)
        assertTrue(high.shouldTrigger)
        assertEquals(TriggerReason.STRONG_INTERACTION, high.triggerReason)
        assertFalse(normal.shouldTrigger)
        assertFalse(low.shouldTrigger)
        val lowAgain = run(AlarmSensitivity.LOW)
        assertEquals(0, lowAgain.consecutiveElevated) // HR가 올라 유지 카운트도 안 됨
    }

    @Test
    fun lowSensitivity_printsLowerThresholdHold() {
        val e = engine(AlarmSensitivity.LOW)
        val d = e.evaluate(epoch(30_000, 0.10), hr(55, 30_000))
        assertEquals(0.66 * (1 - 0.20 * d.progress), d.threshold, 1e-9)
        assertTrue(d.reason.contains("< 임계 0.66"))
    }

    // ---------------------------------------------------------------------
    // 창 전 기준선 수집 · 창 밖 구간
    // ---------------------------------------------------------------------

    @Test
    fun preWindowEpoch_collectsBaselineWithoutTriggering() {
        val e = engine()
        val pre = EpochFeatures(
            startMs = windowStart - 30_000,
            endMs = windowStart,
            sampleCount = 200,
            magnitudeStdMs2 = 0.55
        )
        val d = e.evaluate(pre, HrReading(80, windowStart - 1_000))
        assertFalse(d.inWindow)
        assertFalse(d.shouldTrigger)
        assertEquals(TriggerReason.NONE, d.triggerReason)
        assertTrue(d.reason.startsWith("기준선 수집"))
        // 창으로 들어와서 같은 활동도면 기준선(상한 0.25) 대비 M = (0.55-0.25)/0.35 = 0.857
        val inWindow = e.evaluate(epoch(30_000, 0.55), HrReading(80, windowStart + 29_000))
        assertTrue(inWindow.inWindow)
        assertEquals(0.25, inWindow.movementBaselineMs2, 1e-9)
        assertEquals((0.55 - 0.25) / (0.60 - 0.25), inWindow.movementScore!!, 1e-9)
    }

    @Test
    fun epochAtOrAfterTarget_isNotEvaluatedAsWindow() {
        val e = engine()
        val after = EpochFeatures(
            startMs = target,
            endMs = target + 30_000,
            sampleCount = 200,
            magnitudeStdMs2 = 0.60
        )
        val d = e.evaluate(after, HrReading(90, target + 20_000))
        assertFalse(d.inWindow)
        assertFalse(d.shouldTrigger)
        assertEquals(1.0, d.progress, 1e-9)
    }

    @Test
    fun epochSpanningWindowStart_isInWindow_andProgressClamped() {
        val e = engine()
        val spanning = EpochFeatures(
            startMs = windowStart - 10_000,
            endMs = windowStart + 20_000,
            sampleCount = 200,
            magnitudeStdMs2 = 0.10
        )
        val d = e.evaluate(spanning, hr(55, windowStart + 20_000))
        assertTrue(d.inWindow)
        assertEquals(20_000.0 / 1_800_000.0, d.progress, 1e-9)

        val beyond = EpochFeatures(
            startMs = target - 10_000,
            endMs = target + 20_000,
            sampleCount = 200,
            magnitudeStdMs2 = 0.10
        )
        val d2 = e.evaluate(beyond, HrReading(55, target + 10_000))
        assertTrue(d2.inWindow)
        assertEquals(1.0, d2.progress, 1e-9)
        assertEquals(0.55 * 0.75, d2.threshold, 1e-9)
    }

    @Test
    fun constants_matchDocumentedFormula() {
        assertEquals(30_000L, SmartAlarmEngine.EPOCH_MS)
        assertEquals(1.0, SmartAlarmEngine.W_MOVEMENT + SmartAlarmEngine.W_HR + SmartAlarmEngine.W_INTERACTION, 1e-12)
        assertEquals(30, 30)
        assertEquals(0.55, AlarmSensitivity.NORMAL.profile.threshold, 1e-12)
        assertEquals(0.08, SmartAlarmEngine.MAD_FLOOR_MS2, 1e-12)
        assertEquals(0.25, SmartAlarmEngine.MAD_BASELINE_CAP_MS2, 1e-12)
        assertEquals(0.60, SmartAlarmEngine.MAD_REF_MS2, 1e-12)
        assertEquals(10, SmartAlarmEngine.MIN_SAMPLES_PER_EPOCH)
        assertEquals(240_000L, SmartAlarmEngine.HR_MAX_AGE_MS)
        assertEquals(4, SmartAlarmEngine.PERSISTENCE_WINDOW_EPOCHS)
        assertEquals(4 * 30_000L, SmartAlarmEngine.PERSISTENCE_WINDOW_EPOCHS * SmartAlarmEngine.EPOCH_MS) // 약 2분
    }

    // ---------------------------------------------------------------------
    // EpochAccumulator
    // ---------------------------------------------------------------------

    @Test
    fun accumulator_computesPopulationStdPerEpoch() {
        val acc = EpochAccumulator()
        acc.addSample(9.8, 1_000)
        acc.addSample(9.9, 20_000)
        acc.addSample(10.0, 31_000)
        acc.addSample(10.4, 40_000)
        val e1 = acc.takeEpoch(0, 30_000)
        assertEquals(2, e1.sampleCount)
        assertEquals(0.05, e1.magnitudeStdMs2, 1e-9) // 9.8, 9.9 → 평균 9.85, std 0.05
        assertEquals(2, acc.pendingSamples)
        val e2 = acc.takeEpoch(30_000, 60_000)
        assertEquals(2, e2.sampleCount)
        assertEquals(0.2, e2.magnitudeStdMs2, 1e-9) // 10.0, 10.4 → 평균 10.2, std 0.2
        assertEquals(0, acc.pendingSamples)
    }

    @Test
    fun accumulator_emptyOrSingleSampleEpoch() {
        val acc = EpochAccumulator()
        val empty = acc.takeEpoch(0, 30_000)
        assertEquals(0, empty.sampleCount)
        assertEquals(0.0, empty.magnitudeStdMs2, 1e-12)
        acc.addSample(9.81, 35_000)
        val single = acc.takeEpoch(30_000, 60_000)
        assertEquals(1, single.sampleCount)
        assertEquals(0.0, single.magnitudeStdMs2, 1e-12)
    }

    @Test
    fun accumulator_dropsSamplesOlderThanEpoch_andIgnoresNonFinite() {
        val acc = EpochAccumulator()
        acc.addSample(9.8, 1_000)
        acc.addSample(Double.NaN, 2_000)
        acc.addSample(Double.POSITIVE_INFINITY, 3_000)
        acc.addSample(9.9, 40_000)
        val skipped = acc.takeEpoch(30_000, 60_000)
        assertEquals(1, skipped.sampleCount)
        assertEquals(0, acc.pendingSamples)
        acc.addSample(9.7, 100_000)
        acc.clear()
        assertEquals(0, acc.pendingSamples)
    }

    @Test
    fun accumulator_keepsSamplesForNextEpoch() {
        val acc = EpochAccumulator()
        for (i in 0 until 100) acc.addSample(9.8 + (i % 5) * 0.01, 1_000 + i * 260L)
        for (i in 0 until 100) acc.addSample(9.8 + (i % 5) * 0.01, 31_000 + i * 260L)
        val e1 = acc.takeEpoch(0, 30_000)
        val e2 = acc.takeEpoch(30_000, 60_000)
        assertEquals(100, e1.sampleCount)
        assertEquals(100, e2.sampleCount)
        assertEquals(0, acc.pendingSamples)
        assertEquals(0.0141421, e1.magnitudeStdMs2, 1e-6) // 분산 0.0002 → std 0.0141421
        assertEquals(e1.magnitudeStdMs2, e2.magnitudeStdMs2, 1e-9)
    }
}
