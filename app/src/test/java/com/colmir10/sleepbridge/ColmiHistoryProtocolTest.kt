package com.colmir10.sleepbridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * v4 저장 이력 프로토콜 JVM 단위 테스트:
 *  - CRC-16/MODBUS, Big Data 프레임 조립/재조립(분할·오염·CRC 불량·길이 손상)
 *  - 수면 0x27 · 체온 0x25 · SpO2 0x2A (Big Data) 파서
 *  - HRV 0x39 · 심박 0x15 요청/파서
 */
class ColmiHistoryProtocolTest {

    private val zone = ZoneId.of("Asia/Seoul")
    private val today = LocalDate.of(2026, 12, 25)

    // ---------------------------------------------------------------------
    // CRC-16/MODBUS · 요청 프레임
    // ---------------------------------------------------------------------

    @Test
    fun crc16Modbus_matchesStandardCheckValue() {
        assertEquals(0x4B37, ColmiHistory.crc16Modbus("123456789".toByteArray()))
        assertEquals(0x813E, ColmiHistory.crc16Modbus(byteArrayOf(0x02)))
        assertEquals(0xB881, ColmiHistory.crc16Modbus(byteArrayOf(0x00, 0x1E)))
    }

    @Test
    fun bigDataRequest_matchesHaColmiBleVerifiedR09Frame() {
        // ha-colmi-ble big_data.py docstring: R09 실측 0x25 요청(daysAgo=2) = bc 25 01 00 3e 81 02
        val req = ColmiHistory.buildBigDataRequest(ColmiHistory.TYPE_TEMPERATURE, byteArrayOf(2))
        assertArrayEquals(
            byteArrayOf(0xBC.toByte(), 0x25, 0x01, 0x00, 0x3E, 0x81.toByte(), 0x02),
            req
        )
    }

    @Test
    fun bigDataRequestCandidates_primaryIsCrcOverDaysAgo_thenGadgetbridgeFallback() {
        val cands = ColmiHistory.bigDataRequestCandidates(ColmiHistory.TYPE_SLEEP, 0)
        assertEquals(2, cands.size)
        // 1차: CRC-16/MODBUS(payload=[0]) = 0x40BF → bc 27 01 00 bf 40 00
        assertArrayEquals(
            byteArrayOf(0xBC.toByte(), 0x27, 0x01, 0x00, 0xBF.toByte(), 0x40, 0x00),
            cands[0]
        )
        // 2차: Gadgetbridge ColmiR0xDeviceSupport.fetchHistorySleep = bc 27 01 00 ff 00 ff
        assertArrayEquals(
            byteArrayOf(0xBC.toByte(), 0x27, 0x01, 0x00, 0xFF.toByte(), 0x00, 0xFF.toByte()),
            cands[1]
        )
        val spo2 = ColmiHistory.bigDataRequestCandidates(ColmiHistory.TYPE_SPO2, 0)
        assertArrayEquals(
            byteArrayOf(0xBC.toByte(), 0x2A, 0x01, 0x00, 0xFF.toByte(), 0x00, 0xFF.toByte()),
            spo2[1]
        )
    }

    // ---------------------------------------------------------------------
    // BigDataReassembler
    // ---------------------------------------------------------------------

    @Test
    fun reassembler_parsesDocumentedEmptyTemperatureReply() {
        // ha-colmi-ble big_data.py docstring: 빈 0x25 응답 = bc 25 02 00 81 b8 00 1e
        val r = BigDataReassembler()
        val frames = r.feed(byteArrayOf(0xBC.toByte(), 0x25, 0x02, 0x00, 0x81.toByte(), 0xB8.toByte(), 0x00, 0x1E))
        assertEquals(1, frames.size)
        assertEquals(0x25, frames[0].type)
        assertArrayEquals(byteArrayOf(0x00, 0x1E), frames[0].payload)
        assertEquals(0, r.badCrcFrames)
    }

    @Test
    fun reassembler_concatenatesFragmentedFrameAcrossManyNotifications() {
        val payload = ByteArray(70) { (it % 50).toByte() }
        val frame = ColmiHistory.buildBigDataRequest(ColmiHistory.TYPE_SLEEP, payload)
        val r = BigDataReassembler()
        val got = ArrayList<BigDataFrame>()
        var off = 0
        while (off < frame.size) {
            val end = minOf(off + 20, frame.size)
            got.addAll(r.feed(frame.copyOfRange(off, end)))
            off = end
        }
        assertEquals(1, got.size)
        assertEquals(ColmiHistory.TYPE_SLEEP, got[0].type)
        assertArrayEquals(payload, got[0].payload)
    }

    @Test
    fun reassembler_resyncsAfterGarbageAndSplitsBackToBackFrames() {
        val f1 = ColmiHistory.buildBigDataRequest(ColmiHistory.TYPE_SPO2, ByteArray(49) { it.toByte() })
        val f2 = ColmiHistory.buildBigDataRequest(ColmiHistory.TYPE_TEMPERATURE, ByteArray(50) { (it + 1).toByte() })
        val stream = byteArrayOf(0x11, 0x22, 0x33.toByte()) + f1 + f2
        val r = BigDataReassembler()
        val got = r.feed(stream)
        assertEquals(2, got.size)
        assertEquals(ColmiHistory.TYPE_SPO2, got[0].type)
        assertEquals(ColmiHistory.TYPE_TEMPERATURE, got[1].type)
        assertEquals(3, r.droppedBytes)
    }

    @Test
    fun reassembler_dropsBadCrcFrameAndKeepsGoing() {
        val good = ColmiHistory.buildBigDataRequest(ColmiHistory.TYPE_TEMPERATURE, byteArrayOf(0x05, 0x06))
        val bad = good.copyOf()
        bad[bad.size - 1] = (bad[bad.size - 1].toInt() xor 0xFF).toByte()
        val r = BigDataReassembler()
        val none = r.feed(bad)
        assertTrue(none.isEmpty())
        assertEquals(1, r.badCrcFrames)
        val got = r.feed(good)
        assertEquals(1, got.size)
        assertArrayEquals(byteArrayOf(0x05, 0x06), got[0].payload)
    }

    @Test
    fun reassembler_recoversFromAbsurdLengthHeader() {
        val good = ColmiHistory.buildBigDataRequest(ColmiHistory.TYPE_SLEEP, byteArrayOf(0x00, 0x01))
        val corruptHeader = byteArrayOf(0xBC.toByte(), 0x27, 0xFF.toByte(), 0xFF.toByte(), 0x00, 0x00)
        val r = BigDataReassembler()
        val got = r.feed(corruptHeader + good)
        assertEquals(1, got.size)
        assertEquals(ColmiHistory.TYPE_SLEEP, got[0].type)
    }

    // ---------------------------------------------------------------------
    // 수면 0x27
    // ---------------------------------------------------------------------

    private fun u16le(v: Int): ByteArray = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())

    private fun sleepSession(daysAgo: Int, startMin: Int, endMin: Int, stages: List<Pair<Int, Int>>): ByteArray {
        val body = ArrayList<Byte>()
        body.addAll(u16le(startMin).toList())
        body.addAll(u16le(endMin).toList())
        for ((type, minutes) in stages) {
            body.add(type.toByte())
            body.add(minutes.toByte())
        }
        val out = ArrayList<Byte>()
        out.add(daysAgo.toByte())
        out.add(body.size.toByte())
        out.addAll(body)
        return out.toByteArray()
    }

    private fun sleepPayload(vararg sessions: ByteArray): ByteArray {
        val out = ArrayList<Byte>()
        out.add(sessions.size.toByte())
        for (s in sessions) out.addAll(s.toList())
        return out.toByteArray()
    }

    @Test
    fun sleepParser_decodesRealQringStyleNightWithStages() {
        // QRing 화면(2026-12-25): 01:49 ~ 10:27 (8시간 38분 = 518분)
        val payload = sleepPayload(
            sleepSession(
                daysAgo = 0, startMin = 109, endMin = 627,
                stages = listOf(2 to 200, 3 to 150, 4 to 120, 5 to 48) // 가벼움·깊음·REM·깨어있음 = 518분
            )
        )
        val sessions = SleepHistoryParser.parse(payload, zone, today)
        assertEquals(1, sessions.size)
        val s = sessions[0]
        assertEquals(0, s.daysAgo)
        assertEquals(today.atTime(1, 49).atZone(zone).toInstant().toEpochMilli(), s.startMs)
        assertEquals(today.atTime(10, 27).atZone(zone).toInstant().toEpochMilli(), s.endMs)
        assertEquals(4, s.stages.size)
        assertEquals(
            listOf(
                ColmiHistory.HC_STAGE_LIGHT,
                ColmiHistory.HC_STAGE_DEEP,
                ColmiHistory.HC_STAGE_REM,
                ColmiHistory.HC_STAGE_AWAKE
            ),
            s.stages.map { it.hcStageType }
        )
        assertEquals(200 * 60_000L, s.stages[0].endMs - s.stages[0].startMs)
        assertEquals(48 * 60_000L, s.stages[3].endMs - s.stages[3].startMs)
        assertEquals(s.endMs, s.stages.last().endMs)
        // 단계는 끊김 없이 이어진다
        for (i in 1 until s.stages.size) assertEquals(s.stages[i - 1].endMs, s.stages[i].startMs)
    }

    @Test
    fun sleepParser_sessionThatStartedBeforeMidnightAnchorsToPreviousDay() {
        // 23:00 ~ 07:00 (start > end) → 시작은 어제 23:00
        val payload = sleepPayload(
            sleepSession(daysAgo = 0, startMin = 1380, endMin = 420, stages = listOf(2 to 300, 3 to 180))
        )
        val s = SleepHistoryParser.parse(payload, zone, today).single()
        assertEquals(today.minusDays(1).atTime(23, 0).atZone(zone).toInstant().toEpochMilli(), s.startMs)
        assertEquals(today.atTime(7, 0).atZone(zone).toInstant().toEpochMilli(), s.endMs)
        assertEquals(480 * 60_000L, s.endMs - s.startMs)
        assertEquals(2, s.stages.size)
    }

    @Test
    fun sleepParser_dropsUnknownAndZeroMinuteStagesAndClampsToSessionEnd() {
        val payload = sleepPayload(
            sleepSession(
                daysAgo = 1, startMin = 600, endMin = 660,
                stages = listOf(0 to 0, 9 to 30, 2 to 30, 3 to 999)
            )
        )
        val s = SleepHistoryParser.parse(payload, zone, today).single()
        assertEquals(1, s.daysAgo)
        // 9(미지) · 0분은 빠지고, 가벼움 30분 + 깊음은 세션 끝(660분)에서 잘린다
        assertEquals(2, s.stages.size)
        assertEquals(ColmiHistory.HC_STAGE_LIGHT, s.stages[0].hcStageType)
        assertEquals(ColmiHistory.HC_STAGE_DEEP, s.stages[1].hcStageType)
        assertEquals(s.endMs, s.stages[1].endMs)
    }

    @Test
    fun sleepParser_handlesEmptyTruncatedAndTooOldPayloads() {
        assertTrue(SleepHistoryParser.parse(ByteArray(0), zone, today).isEmpty())
        assertTrue(SleepHistoryParser.parse(byteArrayOf(0), zone, today).isEmpty())
        assertTrue(SleepHistoryParser.parse(byteArrayOf(1), zone, today).isEmpty())
        assertTrue(SleepHistoryParser.parse(byteArrayOf(1, 0, 10, 109), zone, today).isEmpty())
        // daysAgo > MAX_DAYS_AGO(14) 은 시계 오류로 보고 버린다
        val tooOld = sleepPayload(sleepSession(daysAgo = 20, startMin = 0, endMin = 480, stages = listOf(2 to 480)))
        assertTrue(SleepHistoryParser.parse(tooOld, zone, today).isEmpty())
        // 너무 짧은 세션(10분)도 버린다
        val tooShort = sleepPayload(sleepSession(daysAgo = 0, startMin = 100, endMin = 110, stages = listOf(2 to 10)))
        assertTrue(SleepHistoryParser.parse(tooShort, zone, today).isEmpty())
    }

    // ---------------------------------------------------------------------
    // SpO2 이력 0x2A
    // ---------------------------------------------------------------------

    private fun spo2Block(daysAgo: Int, pairs: Map<Int, Pair<Int, Int>>): ByteArray {
        val b = ByteArray(49)
        b[0] = daysAgo.toByte()
        for ((hour, p) in pairs) {
            b[1 + hour * 2] = p.first.toByte()
            b[2 + hour * 2] = p.second.toByte()
        }
        return b
    }

    @Test
    fun spo2HistoryParser_averagesMinMaxPairsAndSkipsEmptyOrInvalid() {
        val payload = spo2Block(
            0,
            mapOf(
                2 to (95 to 97),  // 96
                4 to (98 to 0),   // 한쪽만 있으면 그 값 → 98
                5 to (0 to 0),    // 없음
                6 to (69 to 69)   // 70 미만 → 버림
            )
        ) + spo2Block(1, mapOf(23 to (97 to 99))) // 어제 23시 → 98
        val samples = Spo2HistoryParser.parse(payload)
        assertEquals(3, samples.size)
        assertEquals(Spo2HistorySample(0, 2, 96), samples[0])
        assertEquals(Spo2HistorySample(0, 4, 98), samples[1])
        assertEquals(Spo2HistorySample(1, 23, 98), samples[2])
    }

    @Test
    fun spo2HistoryParser_shortPayloadYieldsNothing() {
        assertTrue(Spo2HistoryParser.parse(ByteArray(0)).isEmpty())
        assertTrue(Spo2HistoryParser.parse(ByteArray(48)).isEmpty())
        // daysAgo 가 범위 밖이면 버린다
        assertTrue(Spo2HistoryParser.parse(spo2Block(30, mapOf(0 to (97 to 97)))).isEmpty())
    }

    // ---------------------------------------------------------------------
    // 체온 이력 0x25
    // ---------------------------------------------------------------------

    private fun tempBlock(daysAgo: Int, slotMinutes: Int, values: Map<Int, Int>): ByteArray {
        val b = ByteArray(50)
        b[0] = daysAgo.toByte()
        b[1] = slotMinutes.toByte()
        for ((slot, raw) in values) b[2 + slot] = raw.toByte()
        return b
    }

    @Test
    fun temperatureHistoryParser_decodesR09FieldValueAndFilters() {
        // ha-colmi-ble 실측: raw 0xA9(169) 슬롯 29 → 36.9°C, 슬롯 간격 30분
        val payload = tempBlock(
            daysAgo = 0, slotMinutes = 30,
            values = mapOf(0 to 0, 29 to 0xA9, 30 to 0xFF, 31 to 0x8F) // 0=없음, 0xFF→45.5(>42 버림), 0x8F→34.3
        )
        val days = TemperatureHistoryParser.parse(payload)
        assertEquals(1, days.size)
        assertEquals(30, days[0].slotMinutes)
        assertEquals(2, days[0].samples.size)
        assertEquals(TemperatureSlotSample(29, 36.9), days[0].samples[0])
        assertEquals(34.3, days[0].samples[1].celsius, 1e-9)
        assertEquals(36.9, TemperatureHistoryParser.rawToCelsius(0xA9), 1e-9)
        assertEquals(20.0, TemperatureHistoryParser.rawToCelsius(0), 1e-9)
    }

    @Test
    fun temperatureHistoryParser_multipleDaysAndStepFallback() {
        val payload = tempBlock(0, 0, mapOf(1 to 0x9F)) + tempBlock(2, 30, mapOf(47 to 0xA0))
        val days = TemperatureHistoryParser.parse(payload)
        assertEquals(2, days.size)
        assertEquals(30, days[1].slotMinutes)
        assertEquals(0, days[0].daysAgo)
        assertEquals(2, days[1].daysAgo)
        assertEquals(0x9F / 10.0 + 20.0, days[0].samples.single().celsius, 1e-9) // 35.9
        assertEquals(TemperatureSlotSample(47, 36.0), days[1].samples.single())
    }

    // ---------------------------------------------------------------------
    // HRV 이력 0x39
    // ---------------------------------------------------------------------

    private fun hrvPacket(payload: List<Int>): ByteArray {
        val p = ByteArray(16)
        p[0] = 0x39
        for (i in payload.indices) p[1 + i] = payload[i].toByte()
        p[15] = ColmiProtocol.computeChecksum(p).toByte()
        return p
    }

    @Test
    fun hrvRequest_is39WithLittleEndianDaysAgo() {
        val today0 = ColmiHistory.hrvHistoryRequest(0)
        assertEquals(16, today0.size)
        assertArrayEquals(
            byteArrayOf(0x39, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x39),
            today0
        )
        assertTrue(ColmiProtocol.verifyChecksum(today0))

        val yesterday = ColmiHistory.hrvHistoryRequest(1)
        assertEquals(0x39, yesterday[0].toInt() and 0xFF)
        assertEquals(0x01, yesterday[1].toInt() and 0xFF)
        assertEquals(0x3A, yesterday[15].toInt() and 0xFF)
    }

    @Test
    fun hrvParser_mapsFourPacketBurstToFortyEightThirtyMinuteSlots() {
        val parser = HrvHistoryParser()
        // 헤더: 데이터 패킷 4개
        assertTrue(parser.parse(hrvPacket(listOf(0x00, 0x04))) is HrvHistoryParseResult.InProgress)
        // 패킷 1: [2]=시작 슬롯 0, [3..14] 값 12개 → 슬롯 0..11
        val p1 = hrvPacket(listOf(0x01, 0x00) + (1..12).toList())
        assertTrue(parser.parse(p1) is HrvHistoryParseResult.InProgress)
        // 패킷 2: [2..14] 값 13개 → 슬롯 12..24
        assertTrue(parser.parse(hrvPacket(listOf(0x02) + (20..32).toList())) is HrvHistoryParseResult.InProgress)
        // 패킷 3: 전부 0 (값 없음)
        assertTrue(parser.parse(hrvPacket(listOf(0x03) + List(13) { 0 })) is HrvHistoryParseResult.InProgress)
        // 패킷 4: 값 13개 → 슬롯 38..50 이지만 48개까지만
        val done = parser.parse(hrvPacket(listOf(0x04) + (40..52).toList()))
        assertTrue(done is HrvHistoryParseResult.Done)
        val values = (done as HrvHistoryParseResult.Done).values
        assertEquals(48, values.size)
        assertEquals((1..12).toList(), values.subList(0, 12))
        assertEquals((20..32).toList(), values.subList(12, 25))
        assertEquals(List(13) { 0 }, values.subList(25, 38))
        assertEquals((40..49).toList(), values.subList(38, 48))
    }

    @Test
    fun hrvParser_emptyAndZeroHeaderAreNoData() {
        assertTrue(HrvHistoryParser().parse(hrvPacket(listOf(0xFF))) is HrvHistoryParseResult.NoData)
        assertTrue(HrvHistoryParser().parse(hrvPacket(listOf(0x00, 0x00))) is HrvHistoryParseResult.NoData)
        // 다른 명령 패킷은 무시
        assertTrue(HrvHistoryParser().parse(hrvPacket(listOf(0x00, 0x04)).also { it[0] = 0x15 }) is HrvHistoryParseResult.InProgress)
    }

    // ---------------------------------------------------------------------
    // 심박 이력 0x15
    // ---------------------------------------------------------------------

    private fun hrPacket(sub: Int, payload: List<Int>): ByteArray {
        val p = ByteArray(16)
        p[0] = 0x15
        p[1] = sub.toByte()
        for (i in payload.indices) p[2 + i] = payload[i].toByte()
        p[15] = ColmiProtocol.computeChecksum(p).toByte()
        return p
    }

    @Test
    fun hrHistoryRequest_usesLocalWallMidnightEpoch() {
        // KST 2026-12-25 00:00 을 UTC 인 것처럼 = 2026-12-25T00:00:00Z = 1798156800 = 0x6B2DB200
        assertEquals(1798156800L, ColmiHistory.localWallMidnightEpochSec(LocalDate.of(2026, 12, 25)))
        val req = ColmiHistory.hrHistoryRequest(LocalDate.of(2026, 12, 25))
        assertEquals(16, req.size)
        assertArrayEquals(
            byteArrayOf(
                0x15, 0x00, 0xB2.toByte(), 0x2D, 0x6B, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x5F
            ),
            req
        )
        assertTrue(ColmiProtocol.verifyChecksum(req))
    }

    @Test
    fun hrParser_collectsHeaderFirstPacketAndFinalPacket() {
        val parser = HrHistoryParser()
        // 헤더: 패킷 3개, 슬롯 간격 5분
        assertTrue(parser.parse(hrPacket(0, listOf(0x03, 0x05))) is HrHistoryParseResult.InProgress)
        // sub 1: [2..5] epoch echo + [6..14] 값 9개
        val first = hrPacket(1, listOf(0, 0, 0, 0) + (1..9).toList())
        assertTrue(parser.parse(first) is HrHistoryParseResult.InProgress)
        // sub 2 == 패킷수-1 → 마지막: [2..14] 값 13개
        val done = parser.parse(hrPacket(2, (10..22).toList()))
        assertTrue(done is HrHistoryParseResult.Done)
        done as HrHistoryParseResult.Done
        assertEquals(5, done.rangeMinutes)
        assertEquals((1..22).toList(), done.values)
    }

    @Test
    fun hrParser_handlesNoDataTodayEndMarkerAndImplausibleRange() {
        assertTrue(HrHistoryParser().parse(hrPacket(0xFF, emptyList())) is HrHistoryParseResult.NoData)

        val p = HrHistoryParser()
        p.parse(hrPacket(0, listOf(0x18, 0x00))) // 간격 0 → 기본 5분
        p.parse(hrPacket(1, listOf(0, 0, 0, 0) + List(9) { 70 }))
        val done = p.parse(hrPacket(23, emptyList())) as HrHistoryParseResult.Done
        assertEquals(5, done.rangeMinutes)
        assertEquals(9, done.values.size)
    }

    @Test
    fun hrParser_ignoresChecksumByte() {
        val p = HrHistoryParser()
        p.parse(hrPacket(0, listOf(0x02, 0x05)))
        val done = p.parse(hrPacket(1, listOf(0, 0, 0, 0) + List(9) { 60 })) as HrHistoryParseResult.Done
        // [6..14] 9개만 들어가고 [15] checksum 은 값에 들어가지 않는다
        assertEquals(9, done.values.size)
        assertTrue(done.values.all { it == 60 })
    }
}
