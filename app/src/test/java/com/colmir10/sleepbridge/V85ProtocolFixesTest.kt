package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v8.5: 2026-12-28 실기 로그의 두 프로토콜 실패(가속도 고정 · 심박 0)에 대한 수정 검증.
 *
 *  - HrQueryPolicy: `0x1E 0x03` 조회는 시작 1.5초 뒤부터 1초마다, 필요한 개수를 모을 때까지 보낸다.
 *  - AccelResponseTrace: `0xA1` 첫 2개 `0x03` 응답 원본 hex · 고유 축값 수 · 다른 subtype 기록.
 *  - 실제 R10 RAW 스트림 캡처(ha-colmi-ble testdata/r10-variant-orviwan.jsonl)의 `A1 0x03` 패킷은
 *    기존 파서로 풀면 값이 변한다(파서 레이아웃은 정상, 단발 폴링 응답이 캐시값이라는 근거).
 */
class V85ProtocolFixesTest {

    // ---------------------------------------------------------------------
    // HrQueryPolicy — 1초 간격 keepalive/조회, 필요한 만큼 모을 때까지 계속
    // ---------------------------------------------------------------------

    @Test
    fun hrQueryPolicy_waitsFirstDelay_thenQueriesEverySecond() {
        assertFalse(HrQueryPolicy.shouldQuery(true, 0, 3, elapsedSinceStartMs = 1_499L, sinceLastQueryMs = 9_999L))
        assertTrue(HrQueryPolicy.shouldQuery(true, 0, 3, elapsedSinceStartMs = 1_500L, sinceLastQueryMs = 9_999L))
        assertFalse(HrQueryPolicy.shouldQuery(true, 0, 3, elapsedSinceStartMs = 2_000L, sinceLastQueryMs = 500L))
        assertTrue(HrQueryPolicy.shouldQuery(true, 0, 3, elapsedSinceStartMs = 2_500L, sinceLastQueryMs = 1_000L))
    }

    @Test
    fun hrQueryPolicy_keepsPollingAfterFirstValue_untilNeededSamples() {
        // v8.4 는 values.isEmpty() 조건 때문에 값 1개를 받으면 조회를 멈췄다 → 고쳐짐
        assertTrue(HrQueryPolicy.shouldQuery(true, 1, 3, elapsedSinceStartMs = 5_000L, sinceLastQueryMs = 1_000L))
        assertTrue(HrQueryPolicy.shouldQuery(true, 2, 3, elapsedSinceStartMs = 6_000L, sinceLastQueryMs = 1_000L))
        assertFalse(HrQueryPolicy.shouldQuery(true, 3, 3, elapsedSinceStartMs = 7_000L, sinceLastQueryMs = 1_000L))
        assertFalse(HrQueryPolicy.shouldQuery(false, 0, 3, elapsedSinceStartMs = 7_000L, sinceLastQueryMs = 9_999L))
    }

    @Test
    fun hrQueryPolicy_constantsMatchQringKeepaliveCadence() {
        assertEquals(1_500L, HrQueryPolicy.FIRST_DELAY_MS)
        assertEquals(1_000L, HrQueryPolicy.INTERVAL_MS)
    }

    // ---------------------------------------------------------------------
    // AccelResponseTrace — 첫 2개 0xA1 0x03 원본 hex · 고유 수 · 다른 subtype
    // ---------------------------------------------------------------------

    private fun hex(s: String): ByteArray =
        s.split(" ").filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

    // ha-colmi-ble testdata/r10-variant-orviwan.jsonl 의 실제 R10 RAW 스트림 패킷
    private val r10Accel1 = hex("a1 03 e9 f0 fb bc 17 2c 00 00 00 00 00 00 00 77")
    private val r10Accel2 = hex("a1 03 ea 34 fb c8 17 8c 00 00 00 00 00 00 00 28")

    @Test
    fun accelTrace_keepsFirstTwoRawHexAndCountsUniqueAxisValues() {
        val trace = AccelResponseTrace()
        trace.record(r10Accel1)
        trace.record(r10Accel2)
        trace.record(r10Accel2)
        trace.record(r10Accel1)
        assertEquals(4, trace.packetCount)
        assertEquals(4, trace.sampleCount)
        assertEquals(2, trace.uniqueSampleCount)
        assertEquals(0, trace.otherSubtypeCount)
        assertEquals(
            "a1 03 e9 f0 fb bc 17 2c 00 00 00 00 00 00 00 77 | " +
                "a1 03 ea 34 fb c8 17 8c 00 00 00 00 00 00 00 28",
            trace.firstHexSummary()
        )
        val s = trace.summary()
        assertTrue(s, s.contains("A1 0x03 4개(고유 2개)"))
    }

    @Test
    fun accelTrace_frozenSamePacket_isUnique1() {
        val trace = AccelResponseTrace()
        repeat(50) { trace.record(r10Accel1) }
        assertEquals(50, trace.sampleCount)
        assertEquals(1, trace.uniqueSampleCount)
        assertEquals(
            "a1 03 e9 f0 fb bc 17 2c 00 00 00 00 00 00 00 77 | " +
                "a1 03 e9 f0 fb bc 17 2c 00 00 00 00 00 00 00 77",
            trace.firstHexSummary()
        )
        val f = AccelResponseTrace().also { it.record(r10Accel1) }
        assertEquals(1, f.uniqueSampleCount)
    }

    @Test
    fun accelTrace_recordsOtherSubtypesAndIgnoresNonA1() {
        val trace = AccelResponseTrace()
        val spO2 = hex("a1 01 06 45 05 e1 00 00 02 f0 01 00 00 00 00 c6")
        val ppg = hex("a1 02 00 01 00 00 00 00 00 00 00 00 00 00 00 a4")
        val battery = hex("03 64 00 00 00 00 00 00 00 00 00 00 00 00 00 67")
        trace.record(spO2)
        trace.record(ppg)
        trace.record(ppg)
        trace.record(battery)
        trace.record(ByteArray(0))
        assertEquals(3, trace.packetCount) // 0xA1 3개만
        assertEquals(0, trace.sampleCount)
        assertEquals(3, trace.otherSubtypeCount)
        assertEquals(0, trace.uniqueSampleCount)
        val s = trace.summary()
        assertTrue(s, s.contains("A1 0x03 0개(고유 0개)"))
        assertTrue(s, s.contains("기타 subtype 3"))
        assertTrue(s, s.contains("0x01 a1 01 06 45"))
        assertTrue(s, s.contains("0x02 a1 02 00 01"))
        assertEquals("(0xA1 0x03 응답 없음)", trace.firstHexSummary())
    }

    @Test
    fun accelTrace_emptyAndReset() {
        val trace = AccelResponseTrace()
        assertEquals("0xA1 수신 없음", trace.summary())
        trace.record(r10Accel1)
        trace.reset()
        assertEquals(0, trace.packetCount)
        assertEquals(0, trace.uniqueSampleCount)
        assertEquals("0xA1 수신 없음", trace.summary())
    }

    // ---------------------------------------------------------------------
    // 파서 레이아웃 확인 — 실제 R10 RAW 캡처 패킷이 변하는 값으로 풀린다
    // ---------------------------------------------------------------------

    @Test
    fun realR10CapturePackets_decodeToVaryingNearGravitySamples() {
        val s1 = ColmiProtocol.parseAccelerometer(r10Accel1)!!
        val s2 = ColmiProtocol.parseAccelerometer(r10Accel2)!!
        // 두 패킷은 서로 다른 실제 R10 RAW 스트림 샘플 — 값이 달라야 한다
        assertTrue(s1.xG != s2.xG || s1.yG != s2.yG || s1.zG != s2.zG)
        // 둘 다 중력(1g ≈ 9.81 m/s²) 근처
        assertTrue("|a|1=${s1.magnitudeMs2}", s1.magnitudeMs2 in 7.0f..13.0f)
        assertTrue("|a|2=${s2.magnitudeMs2}", s2.magnitudeMs2 in 7.0f..13.0f)
        // 3축 σ 계산에서도 고유 2개로 잡힌다
        val acc = EpochAccumulator()
        acc.addSample(s1, 1_000L)
        acc.addSample(s2, 2_000L)
        val f = acc.takeEpoch(0, 30_000)
        assertEquals(2, f.sampleCount)
        assertEquals(2, f.uniqueSampleCount)
        assertTrue(f.maxAxisDeltaMs2 > 0.05)
        assertTrue(f.activityStdMs2 > 0.0)
    }
}
