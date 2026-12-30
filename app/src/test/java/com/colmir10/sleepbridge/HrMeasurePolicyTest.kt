package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v8.2 → v8.5: 심박 측정 정책(HrMeasurePolicy · HrQueryPolicy) · 실시간 패킷 요약(RealtimeFrameTrace) 테스트.
 */
class HrMeasurePolicyTest {

    @Test
    fun smartPolicy_is35sSingleAttempt() {
        // v8.5: 웜업(~25초)을 넘기려고 20초 → 35초, 재시도하면 웜업이 리셋되므로 1회 시도
        assertEquals(35_000L, HrMeasurePolicy.SMART_MAX_DURATION_MS)
        assertEquals(1, HrMeasurePolicy.SMART_MAX_ATTEMPTS)
        assertEquals(800L, HrMeasurePolicy.RETRY_GAP_MS)
        assertTrue(HrMeasurePolicy.shouldRetry(attempt = 1, maxAttempts = 2, valueCount = 0, connected = true))
    }

    @Test
    fun noRetry_whenValuesExist_orLastAttempt_orDisconnected() {
        assertFalse(HrMeasurePolicy.shouldRetry(1, 2, valueCount = 1, connected = true))
        assertFalse(HrMeasurePolicy.shouldRetry(2, 2, valueCount = 0, connected = true))
        assertFalse(HrMeasurePolicy.shouldRetry(1, 2, valueCount = 0, connected = false))
        assertFalse(HrMeasurePolicy.shouldRetry(1, 1, valueCount = 0, connected = true))
    }

    // ---------------------------------------------------------------------
    // RealtimeFrameTrace
    // ---------------------------------------------------------------------

    private fun packet(cmd: Int, vararg bytes: Int): ByteArray {
        val out = ByteArray(16)
        out[0] = cmd.toByte()
        for (i in bytes.indices) out[1 + i] = bytes[i].toByte()
        return out
    }

    @Test
    fun trace_ofNothingSaysNoPacketsReceived() {
        val trace = RealtimeFrameTrace(ColmiHealth.RT_TYPE_HEART_RATE)
        assertEquals(0, trace.totalPackets)
        assertEquals("수신 패킷 없음", trace.summary())
    }

    @Test
    fun trace_countsZeroReadingsHrQueryRepliesAndStopFrame() {
        val trace = RealtimeFrameTrace(ColmiHealth.RT_TYPE_HEART_RATE)
        trace.record(packet(0x69, 0x01, 0x00, 0x00)) // 측정 전 값 0
        trace.record(packet(0x69, 0x01, 0x00, 0x00))
        trace.record(packet(0x1E, 0x00))             // 0x1E 조회 응답 값 0
        trace.record(packet(0x6A, 0x01, 0x00, 0x00)) // 정지 ack
        assertEquals(2, trace.frame69Count)
        assertEquals(2, trace.zeroReadingCount)
        assertEquals(0, trace.nonzeroReadingCount)
        assertEquals(0, trace.errorFrameCount)
        assertEquals(1, trace.hrQueryReplyCount)
        assertEquals(0, trace.hrQueryNonzeroCount)
        assertEquals(0, trace.hrQueryWarmupCount)
        assertEquals(1, trace.stopFrameCount)
        val s = trace.summary()
        assertTrue(s, s.contains("0x69 2(값0 2·유효값 0·오류 0)"))
        assertTrue(s, s.contains("0x1E/0x9E 1(값0 1·유효값 0·웜업 0"))
        assertTrue(s, s.contains("0x6A 1"))
        assertTrue(s, s.contains("첫 69 01 00 00 00 00 00 00 00 00 … | 69 01 00 00 00 00 00 00 00 00 …"))
    }

    @Test
    fun trace_countsErrorFramesValidValuesAndOtherTypes() {
        val trace = RealtimeFrameTrace(ColmiHealth.RT_TYPE_HEART_RATE)
        trace.record(packet(0x69, 0x01, 0x02, 0x00)) // 오류 2 = 아직 값 없음
        trace.record(packet(0x69, 0x01, 0x00, 0x62)) // 98 bpm
        trace.record(packet(0x69, 0x03, 0x00, 0x00)) // 다른 type(SpO2) → 기타
        trace.record(packet(0x1E, 0x3A))             // 58 bpm
        trace.record(packet(0x6A, 0x01, 0x62, 0x00)) // 정지 프레임에 값
        assertEquals(2, trace.frame69Count)
        assertEquals(1, trace.errorFrameCount)
        assertEquals(2, trace.lastErrorCode)
        assertEquals(0, trace.zeroReadingCount)
        assertEquals(1, trace.nonzeroReadingCount)
        assertEquals(1, trace.otherCount)
        assertEquals(1, trace.hrQueryReplyCount)
        assertEquals(1, trace.hrQueryNonzeroCount)
        assertEquals(1, trace.stopFrameCount)
        val s = trace.summary()
        assertTrue(s, s.contains("0x69 2(값0 0·유효값 1·오류 1·마지막 오류 2)"))
        assertTrue(s, s.contains("0x1E/0x9E 1(값0 0·유효값 1·웜업 0"))
        assertTrue(s, s.contains("기타 1 [69 03 00 00 00 00 00 00 00 00 …]"))
    }

    @Test
    fun trace_counts0x9EReply_warmup0xEE_andOtherHex() {
        // v8.5: 0x1E 조회에 0x9E로 답한 실기 상황 — 유효 BPM / 웜업(0xEE) / 0 구분 + 0x9E 원본 hex 기록
        val trace = RealtimeFrameTrace(ColmiHealth.RT_TYPE_HEART_RATE)
        trace.record(packet(0x9E, 0xEE))             // 웜업 중
        trace.record(packet(0x9E, 0x00))             // 아직 계산 안 됨
        trace.record(packet(0x9E, 0x45))             // 69 bpm
        trace.record(packet(0x9E, 0x46))             // 70 bpm
        trace.record(packet(0x73, 0x12, 0x01))       // 기타(알림) 패킷
        assertEquals(4, trace.hrQueryReplyCount)
        assertEquals(2, trace.hrQueryNonzeroCount)
        assertEquals(1, trace.hrQueryWarmupCount)
        assertEquals(1, trace.hrQueryInvalidCount)
        assertEquals(1, trace.otherCount)
        val s = trace.summary()
        assertTrue(s, s.contains("0x1E/0x9E 4(값0 1·유효값 2·웜업 1"))
        assertTrue(s, s.contains("회신 9e ee 00 00 00 00 00 00 00 00 … | 9e 00 00 00 00 00 00 00 00 00 …"))
        assertTrue(s, s.contains("기타 1 [73 12 01 00 00 00 00 00 00 00 …]"))
    }

    @Test
    fun trace_hexPrefixTruncatesLongPackets() {
        assertEquals("69 01 00 00", RealtimeFrameTrace.hexPrefix(byteArrayOf(0x69, 0x01, 0x00, 0x00), 10))
        val long = ByteArray(16) { 0x0A }
        assertEquals("0a 0a 0a 0a 0a 0a 0a 0a 0a 0a …", RealtimeFrameTrace.hexPrefix(long, 10))
    }

    @Test
    fun trace_ignoresEmptyPackets() {
        val trace = RealtimeFrameTrace(ColmiHealth.RT_TYPE_HEART_RATE)
        trace.record(ByteArray(0))
        assertEquals(0, trace.totalPackets)
        assertEquals("수신 패킷 없음", trace.summary())
    }
}
