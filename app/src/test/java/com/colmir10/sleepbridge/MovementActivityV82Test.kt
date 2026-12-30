package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v8.2: 움직임 활동도 수정(3축 벡터 표준편차)과 가속도 진단 통계 테스트.
 *
 * 2026-12-27 실기 로그에서 15분 창 내내 `M=0.00` · `최근 9.99 m/s²` 였다. v8.1 은 활동도로
 * |a| 크기의 표준편차만 썼는데, |a| 는 회전에 불변이라 몸을 돌려도(중력 벡터 방향만 바뀜)
 * 1g 그대로 → σ≈0 이 된다. v8.2 는 3축 벡터 표준편차를 쓰고, 다음 로그에서 센서 고정과
 * 가만히 있음을 구분할 진단 줄을 남긴다.
 */
class MovementActivityV82Test {

    private fun sampleFromRaw(x: Int, y: Int, z: Int): AccelSample =
        AccelSample(x / 512.0, y / 512.0, z / 512.0)

    // ---------------------------------------------------------------------
    // 회전(자세 변경)은 |a| 로는 안 보이지만 3축 σ 로는 잡힌다
    // ---------------------------------------------------------------------

    @Test
    fun rotationAtConstantGravity_isInvisibleToMagnitudeStd_butCaughtByAxisStd() {
        val acc = EpochAccumulator()
        // y-z 평면에서 0° → 57° 천천히 기울인 샘플 30개: |a| 는 항상 1g 근처
        for (i in 0 until 30) {
            val rad = Math.toRadians(i * 2.0)
            val yRaw = Math.round(512 * Math.cos(rad)).toInt()
            val zRaw = Math.round(512 * Math.sin(rad)).toInt()
            acc.addSample(AccelSample(0.0, yRaw / 512.0, zRaw / 512.0), 1_000L + i * 900L)
        }
        val f = acc.takeEpoch(0, 30_000)
        assertEquals(30, f.sampleCount)
        assertTrue(f.hasAxisData)
        // v8.1 활동도(|a| std)는 바닥(0.08) 아래 → M=0.00 이었던 것과 같은 상황
        assertTrue("|a| std=${f.magnitudeStdMs2}", f.magnitudeStdMs2 < SmartAlarmEngine.MAD_FLOOR_MS2)
        // v8.2 활동도(3축 σ)는 M=1.0 기준(0.60)을 크게 넘는다
        assertTrue("축 σ=${f.activityStdMs2}", f.activityStdMs2 > SmartAlarmEngine.MAD_REF_MS2)
        assertTrue("축 변화=${f.maxAxisDeltaMs2}", f.maxAxisDeltaMs2 > 0.1)
        assertTrue("고유=${f.uniqueSampleCount}", f.uniqueSampleCount > 10)
    }

    @Test
    fun turningInBed_withHrRise_triggersOnFirstEpoch() {
        val windowStart = 1_800_000_000_000L
        val epochMs = SmartAlarmEngine.EPOCH_MS
        val engine = SmartAlarmEngine(AlarmSensitivity.NORMAL, windowStart, windowStart + 30 * 60_000L)

        val quiet = EpochFeatures(
            startMs = windowStart,
            endMs = windowStart + epochMs,
            sampleCount = 180,
            magnitudeStdMs2 = 0.02,
            activityStdMs2 = 0.05,
            magnitudeMeanMs2 = 9.81,
            magnitudeMinMs2 = 9.78,
            magnitudeMaxMs2 = 9.84,
            uniqueSampleCount = 60,
            maxAxisDeltaMs2 = 0.04,
            hasAxisData = true
        )
        val d1 = engine.evaluate(quiet, HrReading(55, windowStart + epochMs))
        assertEquals(0.0, d1.movementScore!!, 1e-9)
        assertEquals(0.0, d1.score!!, 1e-9)
        assertFalse(d1.shouldTrigger)

        val acc = EpochAccumulator()
        for (i in 0 until 30) {
            val rad = Math.toRadians(i * 1.5)
            acc.addSample(AccelSample(0.0, Math.cos(rad), Math.sin(rad)), windowStart + epochMs + i * 1000L)
        }
        val turning = acc.takeEpoch(windowStart + epochMs, windowStart + 2 * epochMs)
        assertTrue(turning.magnitudeStdMs2 < SmartAlarmEngine.MAD_FLOOR_MS2) // v8.1 이면 M=0
        assertTrue(turning.activityStdMs2 >= SmartAlarmEngine.MAD_REF_MS2)  // v8.2 는 M=1.0

        val d2 = engine.evaluate(turning, HrReading(63, windowStart + 2 * epochMs))
        assertEquals(1.0, d2.movementScore!!, 1e-9)
        assertEquals(8.0, d2.hrDelta!!, 1e-9)
        assertTrue(d2.shouldTrigger)
        assertEquals(TriggerReason.STRONG_INTERACTION, d2.triggerReason)
        assertTrue(d2.reason.startsWith("score=1.00 (M=1.00, ΔHR=+8.0, 교호작용=+0.40)"))
    }

    // ---------------------------------------------------------------------
    // 잡음은 바닥 아래에 머물러 오작동(헤어트리거) 없음
    // ---------------------------------------------------------------------

    @Test
    fun sensorNoiseAtRest_staysBelowFloor_soStillRingScoresZero() {
        val acc = EpochAccumulator()
        // 정지: z≈512 ± 1LSB, x/y ± 1LSB — 아주 작은 잡음만 있는 180개
        val noise = intArrayOf(-1, 0, 1, 2)
        for (i in 0 until 180) {
            val n = noise[i % noise.size]
            acc.addSample(sampleFromRaw(n, -n, 512 + n), 1_000L + i * 160L)
        }
        val f = acc.takeEpoch(0, 30_000)
        assertEquals(180, f.sampleCount)
        assertTrue("잡음 σ=${f.activityStdMs2}", f.activityStdMs2 < SmartAlarmEngine.MAD_FLOOR_MS2)
        assertEquals(4, f.uniqueSampleCount) // 고유값은 여러 개 → 센서는 살아 있음
        assertTrue(f.maxAxisDeltaMs2 > 0.0)

        val engine = SmartAlarmEngine(AlarmSensitivity.NORMAL, 0, 30 * 60_000L)
        val d = engine.evaluate(f, null)
        assertEquals(0.0, d.movementScore!!, 1e-9)
        assertEquals(0.0, d.score!!, 1e-9)
        assertFalse(d.shouldTrigger)
    }

    // ---------------------------------------------------------------------
    // 진단 통계 — 센서 고정 vs 가만히 있음 vs 움직임
    // ---------------------------------------------------------------------

    @Test
    fun frozenSensor_isUnmistakableInDiagnosticLine() {
        val acc = EpochAccumulator()
        for (i in 0 until 180) {
            acc.addSample(sampleFromRaw(3, 521, 0), 1_000L + i * 160L)
        }
        val f = acc.takeEpoch(0, 30_000)
        assertEquals(180, f.sampleCount)
        assertEquals(1, f.uniqueSampleCount) // 같은 원값 180번 → 센서 값 고정
        assertEquals(f.magnitudeMinMs2, f.magnitudeMaxMs2, 1e-12)
        assertEquals(0.0, f.activityStdMs2, 1e-12)
        assertEquals(0.0, f.maxAxisDeltaMs2, 1e-12)
        val line = f.accelDiagnosticLine()
        assertTrue(line, line.contains("샘플 180개"))
        assertTrue(line, line.contains("고유 1개"))
        assertTrue(line, line.contains("σ3축 0.000"))
        assertTrue(line, line.contains("최대 축변화 0.00"))
        // |a| 값도 한 값만 반복됨 (예: 9.98~9.98)
        assertTrue(line, Regex("\\|a\\| (\\d\\.\\d\\d)~\\1").containsMatchIn(line))
    }

    @Test
    fun stillRingWithNoise_diagnosticShowsManyUniqueValuesAndSmallSigma() {
        val acc = EpochAccumulator()
        val noise = intArrayOf(-1, 0, 1, 2)
        for (i in 0 until 120) {
            val n = noise[i % noise.size]
            acc.addSample(sampleFromRaw(n, -n, 512 + n), i * 250L)
        }
        val f = acc.takeEpoch(0, 30_000)
        val line = f.accelDiagnosticLine()
        assertTrue(line, line.contains("샘플 120개"))
        assertTrue(line, line.contains("고유 4개"))
        assertTrue(line, line.contains("σ3축 0.0"))
        assertTrue(line, line.contains("최대 축변화 0.06")) // 2→-1 로 돌아갈 때 3LSB(0.0575) → 0.06
        assertFalse(line, line.contains("고유 1개"))
    }

    @Test
    fun maxAxisDelta_isLargestSingleAxisStep() {
        val acc = EpochAccumulator()
        acc.addSample(sampleFromRaw(0, 0, 512), 1_000L)
        acc.addSample(sampleFromRaw(0, 0, 522), 2_000L) // z +10 raw = 0.1915 m/s²
        acc.addSample(sampleFromRaw(3, 0, 522), 3_000L) // x +3 raw = 0.0575 m/s²
        val f = acc.takeEpoch(0, 30_000)
        assertEquals(10 / 512.0 * ColmiProtocol.STANDARD_GRAVITY, f.maxAxisDeltaMs2, 1e-9)
    }

    @Test
    fun emptyEpochDdiagnosticLineSaysNoSamples() {
        val f = EpochAccumulator().takeEpoch(0, 30_000)
        assertEquals(0, f.sampleCount)
        assertEquals("가속도 진단: 샘플 0개 (수신 없음)", f.accelDiagnosticLine())
    }

    @Test
    fun legacyMagnitudeOnlySamples_keepV81ActivityAndReportScale() {
        val acc = EpochAccumulator()
        acc.addSample(9.8, 1_000)
        acc.addSample(10.4, 2_000)
        val f = acc.takeEpoch(0, 30_000)
        assertEquals(0.3, f.magnitudeStdMs2, 1e-9)
        assertEquals(f.magnitudeStdMs2, f.activityStdMs2, 1e-12)
        assertFalse(f.hasAxisData)
        assertEquals(2, f.uniqueSampleCount)
        assertTrue(f.accelDiagnosticLine().contains("σ|a| 0.300"))
    }
}
