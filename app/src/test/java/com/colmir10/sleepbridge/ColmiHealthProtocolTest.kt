package com.colmir10.sleepbridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3 헬스 프로토콜 JVM 단위 테스트 — 배터리(0x03), 실시간 심박/SpO2(0x69/0x6A), 0x1E 조회, 걸음(0x43).
 * ColmiHealth 는 Android API를 쓰지 않는 순수 Kotlin 이다.
 */
class ColmiHealthProtocolTest {

    // ---------------------------------------------------------------------
    // 배터리 0x03
    // ---------------------------------------------------------------------

    @Test
    fun batteryRequest_is16Bytes_03WithChecksum03() {
        val packet = ColmiHealth.BATTERY_REQUEST
        assertEquals(16, packet.size)
        assertEquals(0x03, packet[0].toInt() and 0xFF)
        for (i in 1..14) assertEquals("byte[$i] must be 0", 0, packet[i].toInt())
        assertEquals(0x03, packet[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(packet))
    }

    @Test
    fun parseBattery_decodesLevelAndCharging() {
        val discharging = byteArrayOf(0x03, 0x40, 0x00) + ByteArray(13)
        val info = ColmiHealth.parseBattery(discharging)
        assertNotNull(info)
        assertEquals(64, info!!.level)
        assertFalse(info.charging)

        val charging = byteArrayOf(0x03, 82, 0x01) + ByteArray(13)
        val info2 = ColmiHealth.parseBattery(charging)!!
        assertEquals(82, info2.level)
        assertTrue(info2.charging)

        val full = byteArrayOf(0x03, 100, 0x00) + ByteArray(13)
        assertEquals(100, ColmiHealth.parseBattery(full)!!.level)
        val empty = byteArrayOf(0x03, 0, 0x00) + ByteArray(13)
        assertEquals(0, ColmiHealth.parseBattery(empty)!!.level)
    }

    @Test
    fun parseBattery_rejectsGarbage() {
        assertNull(ColmiHealth.parseBattery(byteArrayOf(0x03, 101, 0))) // 100 초과
        assertNull(ColmiHealth.parseBattery(byteArrayOf(0x04, 50, 0)))  // 다른 명령
        assertNull(ColmiHealth.parseBattery(byteArrayOf(0x03, 50)))     // 너무 짧음
        assertNull(ColmiHealth.parseBattery(ByteArray(0)))
    }

    // ---------------------------------------------------------------------
    // 실시간 측정 0x69 / 0x6A / 0x1E
    // ---------------------------------------------------------------------

    @Test
    fun heartRateStartPacket_is69_01_01_withChecksum6B() {
        val packet = ColmiHealth.heartRateStartPacket()
        assertEquals(16, packet.size)
        assertEquals(0x69, packet[0].toInt() and 0xFF)
        assertEquals(0x01, packet[1].toInt() and 0xFF)
        assertEquals(0x01, packet[2].toInt() and 0xFF)
        for (i in 3..14) assertEquals(0, packet[i].toInt())
        assertEquals(0x6B, packet[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(packet))
    }

    @Test
    fun spo2StartPacket_supportsVendor0x25AndAction0x01() {
        val vendor = ColmiHealth.spo2StartPacket(ColmiHealth.RT_VENDOR_START)
        assertEquals(0x69, vendor[0].toInt() and 0xFF)
        assertEquals(0x03, vendor[1].toInt() and 0xFF)
        assertEquals(0x25, vendor[2].toInt() and 0xFF)
        assertEquals(0x91, vendor[15].toInt() and 0xFF) // 0x69 + 0x03 + 0x25
        assertTrue(ColmiProtocol.verifyChecksum(vendor))

        val action = ColmiHealth.spo2StartPacket(ColmiHealth.RT_ACTION_START)
        assertEquals(0x6D, action[15].toInt() and 0xFF) // 0x69 + 0x03 + 0x01
        assertTrue(ColmiProtocol.verifyChecksum(action))
    }

    @Test
    fun stopPacket_is6A_type_0_0() {
        val hr = ColmiHealth.realTimeStopPacket(ColmiHealth.RT_TYPE_HEART_RATE)
        assertEquals(0x6A, hr[0].toInt() and 0xFF)
        assertEquals(0x01, hr[1].toInt() and 0xFF)
        assertEquals(0x00, hr[2].toInt())
        assertEquals(0x00, hr[3].toInt())
        assertEquals(0x6B, hr[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(hr))

        val spo2 = ColmiHealth.realTimeStopPacket(ColmiHealth.RT_TYPE_SPO2)
        assertEquals(0x03, spo2[1].toInt() and 0xFF)
        assertEquals(0x6D, spo2[15].toInt() and 0xFF)
    }

    @Test
    fun realtimeHrQuery_is1E_03_withChecksum21() {
        val packet = ColmiHealth.REALTIME_HR_QUERY
        assertEquals(16, packet.size)
        assertEquals(0x1E, packet[0].toInt() and 0xFF)
        assertEquals(0x03, packet[1].toInt() and 0xFF)
        assertEquals(0x21, packet[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(packet))
    }

    @Test
    fun parseRealTimeFrame_readsProgressFrames() {
        val reading = byteArrayOf(0x69, 0x01, 0x00, 62) + ByteArray(12)
        val r = ColmiHealth.parseRealTimeFrame(reading)
        assertTrue(r is ColmiHealth.RealTimeFrame.Reading)
        r as ColmiHealth.RealTimeFrame.Reading
        assertEquals(1, r.type)
        assertEquals(62, r.value)

        // value 0 = 아직 측정 전 (오류 아님)
        val warming = byteArrayOf(0x69, 0x01, 0x00, 0x00) + ByteArray(12)
        val w = ColmiHealth.parseRealTimeFrame(warming) as ColmiHealth.RealTimeFrame.Reading
        assertEquals(0, w.value)

        // error != 0 → Failure (예: 2 = temporary error / no data yet)
        val failure = byteArrayOf(0x69, 0x03, 0x02, 0x00) + ByteArray(12)
        val f = ColmiHealth.parseRealTimeFrame(failure)
        assertTrue(f is ColmiHealth.RealTimeFrame.Failure)
        f as ColmiHealth.RealTimeFrame.Failure
        assertEquals(3, f.type)
        assertEquals(2, f.code)

        // SpO2 값
        val spo2 = byteArrayOf(0x69, 0x03, 0x00, 97) + ByteArray(12)
        assertEquals(97, (ColmiHealth.parseRealTimeFrame(spo2) as ColmiHealth.RealTimeFrame.Reading).value)
    }

    @Test
    fun parseRealTimeFrame_rejectsOtherCommandsAndShortPackets() {
        assertNull(ColmiHealth.parseRealTimeFrame(byteArrayOf(0x6A, 0x01, 0x00, 62)))
        assertNull(ColmiHealth.parseRealTimeFrame(byteArrayOf(0xA1.toByte(), 0x03, 0x00, 62)))
        assertNull(ColmiHealth.parseRealTimeFrame(byteArrayOf(0x69, 0x01, 0x00)))
        assertNull(ColmiHealth.parseRealTimeFrame(ByteArray(0)))
    }

    @Test
    fun parseRealTimeStopFrame_valueAndErrorAreSwappedVsProgress() {
        // [0x6A, type, value, error]
        val ok = byteArrayOf(0x6A, 0x03, 96, 0x00) + ByteArray(12)
        val r = ColmiHealth.parseRealTimeStopFrame(ok)
        assertTrue(r is ColmiHealth.RealTimeFrame.Reading)
        r as ColmiHealth.RealTimeFrame.Reading
        assertEquals(3, r.type)
        assertEquals(96, r.value)

        // 단순 ack (모두 0)
        val ack = byteArrayOf(0x6A, 0x01, 0x00, 0x00) + ByteArray(12)
        assertEquals(0, (ColmiHealth.parseRealTimeStopFrame(ack) as ColmiHealth.RealTimeFrame.Reading).value)

        // 오류
        val err = byteArrayOf(0x6A, 0x01, 0x00, 0x03) + ByteArray(12)
        val f = ColmiHealth.parseRealTimeStopFrame(err)
        assertTrue(f is ColmiHealth.RealTimeFrame.Failure)
        assertEquals(3, (f as ColmiHealth.RealTimeFrame.Failure).code)

        assertNull(ColmiHealth.parseRealTimeStopFrame(byteArrayOf(0x69, 0x03, 96, 0x00)))
        assertNull(ColmiHealth.parseRealTimeStopFrame(byteArrayOf(0x6A, 0x03)))
    }

    @Test
    fun parseRealtimeHr_readsBpmFrom0x1E_and0x9EReply() {
        val ok = byteArrayOf(0x1E, 64) + ByteArray(14)
        assertEquals(64, ColmiHealth.parseRealtimeHr(ok))

        // v8.5: 링은 0x1E 조회에 0x9E(최상위 비트=회신 플래그)로 답한다 (lukr-99 ring-set CMD_HR_POLL_RSP)
        val reply9E = byteArrayOf(0x9E.toByte(), 64) + ByteArray(14)
        assertEquals(64, ColmiHealth.parseRealtimeHr(reply9E))

        val notReady = byteArrayOf(0x1E, 0) + ByteArray(14)
        assertEquals(0, ColmiHealth.parseRealtimeHr(notReady))
        assertEquals(0, ColmiHealth.parseRealtimeHr(byteArrayOf(0x9E.toByte(), 0) + ByteArray(14)))

        // 0xEE = 웜업 중(아직 BPM 아님) → 238 bpm 으로 오인하지 않고 0 (lukr-99 handleLivePoll)
        assertEquals(0, ColmiHealth.parseRealtimeHr(byteArrayOf(0x9E.toByte(), 0xEE.toByte()) + ByteArray(14)))
        assertEquals(0, ColmiHealth.parseRealtimeHr(byteArrayOf(0x1E, 0xEE.toByte()) + ByteArray(14)))

        assertNull(ColmiHealth.parseRealtimeHr(byteArrayOf(0x9E.toByte())))
        assertNull(ColmiHealth.parseRealtimeHr(byteArrayOf(0x2E, 60) + ByteArray(14)))
        assertNull(ColmiHealth.parseRealtimeHr(byteArrayOf(0x1E)))
        assertNull(ColmiHealth.parseRealtimeHr(ByteArray(0)))
    }

    @Test
    fun heartRateVendorStartPacket_is69_01_00_withChecksum6A() {
        // v8.5: QRing/Oudmon SDK 시작 패킷 — 0x69 0x01 0x00, 체크섬 0x6A
        val packet = ColmiHealth.realTimeStartPacket(
            ColmiHealth.RT_TYPE_HEART_RATE, ColmiHealth.RT_HR_START_VENDOR
        )
        assertEquals(0x69, packet[0].toInt() and 0xFF)
        assertEquals(0x01, packet[1].toInt() and 0xFF)
        assertEquals(0x00, packet[2].toInt() and 0xFF)
        assertEquals(0x6A, packet[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(packet))
    }

    @Test
    fun valueValidityRanges() {
        assertFalse(ColmiHealth.isValidHeartRate(0))
        assertFalse(ColmiHealth.isValidHeartRate(24))
        assertTrue(ColmiHealth.isValidHeartRate(25))
        assertTrue(ColmiHealth.isValidHeartRate(62))
        assertTrue(ColmiHealth.isValidHeartRate(250))
        assertFalse(ColmiHealth.isValidHeartRate(251))
        assertFalse(ColmiHealth.isValidHeartRate(255))

        assertFalse(ColmiHealth.isValidSpo2(0))
        assertFalse(ColmiHealth.isValidSpo2(69))
        assertTrue(ColmiHealth.isValidSpo2(70))
        assertTrue(ColmiHealth.isValidSpo2(98))
        assertTrue(ColmiHealth.isValidSpo2(100))
        assertFalse(ColmiHealth.isValidSpo2(101))
    }

    // ---------------------------------------------------------------------
    // 걸음 0x43
    // ---------------------------------------------------------------------

    @Test
    fun stepsRequest_is43_00_0F_00_5F_01_withChecksumB2() {
        val packet = ColmiHealth.stepsRequest(0)
        assertEquals(16, packet.size)
        assertEquals(0x43, packet[0].toInt() and 0xFF)
        assertEquals(0x00, packet[1].toInt())
        assertEquals(0x0F, packet[2].toInt())
        assertEquals(0x00, packet[3].toInt())
        assertEquals(0x5F, packet[4].toInt())
        assertEquals(0x01, packet[5].toInt())
        assertEquals(0xB2, packet[15].toInt() and 0xFF) // 0x43+0x0F+0x5F+0x01
        assertTrue(ColmiProtocol.verifyChecksum(packet))

        val yesterday = ColmiHealth.stepsRequest(1)
        assertEquals(0x01, yesterday[1].toInt())
        assertEquals(0xB3, yesterday[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(yesterday))
    }

    @Test
    fun bcdHelpers_roundTrip() {
        assertEquals(23, ColmiHealth.bcdToDecimal(0x23))
        assertEquals(59, ColmiHealth.bcdToDecimal(0x59))
        assertEquals(0, ColmiHealth.bcdToDecimal(0x00))
        assertEquals(0x23, ColmiHealth.toBcd(23))
        assertEquals(0x59, ColmiHealth.toBcd(59))
        assertEquals(0x05, ColmiHealth.toBcd(5))
        for (n in listOf(0, 1, 9, 10, 25, 31, 59, 99)) {
            assertEquals(n, ColmiHealth.bcdToDecimal(ColmiHealth.toBcd(n)))
        }
    }

    @Test
    fun stepsParser_noDataPacket() {
        val parser = ColmiHealth.StepsLogParser()
        val result = parser.parse(ColmiHealth.packStepNoData())
        assertTrue(result is ColmiHealth.StepsParseResult.NoData)
        assertTrue(parser.currentSlots().isEmpty())
    }

    @Test
    fun stepsParser_collectsSlotsAndFinishesOnLastIndex() {
        val parser = ColmiHealth.StepsLogParser()
        // 헤더 없는 보통 칼로리 규격
        val p1 = ColmiHealth.packStepSlot(
            year = 2026, month = 12, day = 25, timeIndex = 16, index = 0, total = 2,
            steps = 48, calories = 200, distanceM = 27
        )
        val p2 = ColmiHealth.packStepSlot(
            year = 2026, month = 12, day = 25, timeIndex = 20, index = 1, total = 2,
            steps = 100, calories = 500, distanceM = 70
        )
        assertTrue(parser.parse(p1) is ColmiHealth.StepsParseResult.InProgress)
        assertEquals(1, parser.currentSlots().size)

        val done = parser.parse(p2)
        assertTrue(done is ColmiHealth.StepsParseResult.Done)
        val slots = (done as ColmiHealth.StepsParseResult.Done).slots
        assertEquals(2, slots.size)

        val s1 = slots[0]
        assertEquals(2026, s1.year)
        assertEquals(12, s1.month)
        assertEquals(25, s1.day)
        assertEquals(16, s1.timeIndex)
        assertEquals(4, s1.hour)
        assertEquals(0, s1.minute)
        assertEquals(48, s1.steps)
        assertEquals(200, s1.calories)
        assertEquals(27, s1.distanceM)

        val s2 = slots[1]
        assertEquals(20, s2.timeIndex)
        assertEquals(5, s2.hour)
        assertEquals(0, s2.minute)
        assertEquals(100, s2.steps)

        // Done 후에는 파서가 초기화돼 다음 버스트를 새로 받는다
        assertTrue(parser.currentSlots().isEmpty())
        assertTrue(parser.parse(ColmiHealth.packStepNoData()) is ColmiHealth.StepsParseResult.NoData)
    }

    @Test
    fun stepsParser_newCalorieProtocolMultipliesCaloriesBy10() {
        val parser = ColmiHealth.StepsLogParser()
        assertTrue(parser.parse(ColmiHealth.packStepHeader(newCalorieProtocol = true)) is ColmiHealth.StepsParseResult.InProgress)
        val p1 = ColmiHealth.packStepSlot(
            year = 2026, month = 12, day = 25, timeIndex = 0, index = 0, total = 1,
            steps = 10, calories = 25, distanceM = 8
        )
        val done = parser.parse(p1)
        assertTrue(done is ColmiHealth.StepsParseResult.Done)
        val slot = (done as ColmiHealth.StepsParseResult.Done).slots.single()
        assertEquals(250, slot.calories) // 25 × 10
        assertEquals(10, slot.steps)
    }

    @Test
    fun stepsParser_headerWithoutFlagKeepsCalories() {
        val parser = ColmiHealth.StepsLogParser()
        parser.parse(ColmiHealth.packStepHeader(newCalorieProtocol = false))
        val p1 = ColmiHealth.packStepSlot(
            year = 2026, month = 12, day = 25, timeIndex = 0, index = 0, total = 1,
            steps = 10, calories = 25, distanceM = 8
        )
        val done = parser.parse(p1) as ColmiHealth.StepsParseResult.Done
        assertEquals(25, done.slots.single().calories)
    }

    @Test
    fun stepsParser_ignoresOtherCommandsAndShortPackets() {
        val parser = ColmiHealth.StepsLogParser()
        val other = byteArrayOf(0xA1.toByte(), 0x03, 0x00, 0x00) + ByteArray(12)
        assertTrue(parser.parse(other) is ColmiHealth.StepsParseResult.InProgress)
        assertTrue(parser.parse(ByteArray(5)) is ColmiHealth.StepsParseResult.InProgress)
        assertTrue(parser.currentSlots().isEmpty())
    }

    @Test
    fun packStepSlot_matchesTahnokExampleLayout() {
        // tahnok steps.py 예시: 43 23 08 13 10 00 05 c8 00 30 00 1b 00 00 00 a9
        val packet = ColmiHealth.packStepSlot(
            year = 2023, month = 8, day = 13, timeIndex = 0x10, index = 0, total = 5,
            steps = 0x30, calories = 0xC8, distanceM = 0x1B
        )
        assertArrayEquals(
            byteArrayOf(
                0x43, 0x23, 0x08, 0x13, 0x10, 0x00, 0x05, 0xC8.toByte(), 0x00,
                0x30, 0x00, 0x1B, 0x00, 0x00, 0x00, 0xA9.toByte()
            ),
            packet
        )
    }
}
