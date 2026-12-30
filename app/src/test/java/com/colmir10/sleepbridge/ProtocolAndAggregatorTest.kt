package com.colmir10.sleepbridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * JVM 단위 테스트 (Android 기기 불필요) — `gradle test` 로 실행.
 * ColmiProtocol / MotionAggregator / WakeWindow 는 Android API를 쓰지 않는 순수 Kotlin 이다.
 */
class ProtocolAndAggregatorTest {

    // ---------------------------------------------------------------------
    // ColmiProtocol — 패킷 / 체크섬 / 12비트 디코딩 / g → m/s²
    // ---------------------------------------------------------------------

    @Test
    fun rawSensorRequest_is16Bytes_a103WithChecksumA4() {
        val packet = ColmiProtocol.RAW_SENSOR_REQUEST
        assertEquals(16, packet.size)
        assertEquals(0xA1, packet[0].toInt() and 0xFF)
        assertEquals(0x03, packet[1].toInt() and 0xFF)
        for (i in 2..14) {
            assertEquals("byte[$i] must be 0", 0, packet[i].toInt())
        }
        assertEquals(0xA4, packet[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(packet))
    }

    @Test
    fun rawSensorRequest_equalsMakePacket() {
        val expected = ColmiProtocol.makePacket(0xA1, byteArrayOf(0x03))
        assertArrayEquals(expected, ColmiProtocol.RAW_SENSOR_REQUEST)
    }

    @Test
    fun makePacket_putsSumOfFirst15BytesInLastByte() {
        val packet = ColmiProtocol.makePacket(0x08, byteArrayOf(0x01))
        assertEquals(16, packet.size)
        assertEquals(0x08, packet[0].toInt())
        assertEquals(0x01, packet[1].toInt())
        assertEquals(0x09, packet[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(packet))
    }

    @Test
    fun makePacket_checksumWrapsAt8Bits() {
        val sub = ByteArray(14) { 0xFF.toByte() }
        val packet = ColmiProtocol.makePacket(0xFF, sub)
        val expectedSum = (0xFF + 14 * 0xFF) and 0xFF
        assertEquals(expectedSum, packet[15].toInt() and 0xFF)
        assertTrue(ColmiProtocol.verifyChecksum(packet))
    }

    @Test
    fun makePacket_rejectsInvalidCommandOrTooLongSubData() {
        assertThrows(IllegalArgumentException::class.java) {
            ColmiProtocol.makePacket(0x100)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColmiProtocol.makePacket(-1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColmiProtocol.makePacket(0xA1, ByteArray(15))
        }
    }

    @Test
    fun verifyChecksum_rejectsWrongLengthOrCorruptedByte() {
        val valid = ColmiProtocol.RAW_SENSOR_REQUEST
        assertFalse(ColmiProtocol.verifyChecksum(valid.copyOf(15)))
        val corruptLast = valid.copyOf().also { it[15] = (it[15] + 1).toByte() }
        assertFalse(ColmiProtocol.verifyChecksum(corruptLast))
        val corruptBody = valid.copyOf().also { it[1] = 0x01 }
        assertFalse(ColmiProtocol.verifyChecksum(corruptBody))
    }

    @Test
    fun toInt12_handlesSignBit() {
        assertEquals(0, ColmiProtocol.toInt12(0x000))
        assertEquals(2047, ColmiProtocol.toInt12(0x7FF))
        assertEquals(-2048, ColmiProtocol.toInt12(0x800))
        assertEquals(-512, ColmiProtocol.toInt12(0xE00))
        assertEquals(-1, ColmiProtocol.toInt12(0xFFF))
        // 상위 비트가 들어와도 12비트만 본다
        assertEquals(-1, ColmiProtocol.toInt12(0xFFFF))
    }

    @Test
    fun parseAccelerometer_decodesYzxOrderAndScale() {
        // 응답 레이아웃: [2..3]=Y, [4..5]=Z, [6..7]=X
        val packet = ColmiProtocol.packAccelerometer(xRaw = 256, yRaw = -512, zRaw = 512)
        val sample = ColmiProtocol.parseAccelerometer(packet)
        assertNotNull(sample)
        sample!!
        assertEquals(0.5, sample.xG, 1e-9)   // 256 / 512
        assertEquals(-1.0, sample.yG, 1e-9)  // -512 / 512
        assertEquals(1.0, sample.zG, 1e-9)   // 512 / 512

        val expectedMagG = Math.sqrt(0.25 + 1.0 + 1.0)
        assertEquals(expectedMagG, sample.magnitudeG, 1e-9)
        // g → m/s² : g * 9.80665
        assertEquals(expectedMagG * 9.80665, sample.magnitudeMs2.toDouble(), 1e-4)
    }

    @Test
    fun parseAccelerometer_restingRingOnZAxisGivesAbout9Point81Ms2() {
        val packet = ColmiProtocol.packAccelerometer(xRaw = 0, yRaw = 0, zRaw = 512) // z = +1g
        val sample = ColmiProtocol.parseAccelerometer(packet)!!
        assertEquals(1.0, sample.magnitudeG, 1e-9)
        assertEquals(9.80665, sample.magnitudeMs2.toDouble(), 1e-4)
    }

    @Test
    fun parseAccelerometer_extremeRawValuesWrapCorrectly() {
        val packet = ColmiProtocol.packAccelerometer(xRaw = 2047, yRaw = -2048, zRaw = 0)
        val sample = ColmiProtocol.parseAccelerometer(packet)!!
        assertEquals(2047 / 512.0, sample.xG, 1e-9)
        assertEquals(-2048 / 512.0, sample.yG, 1e-9)
        assertEquals(0.0, sample.zG, 1e-9)
    }

    @Test
    fun parseAccelerometer_returnsNullForWrongHeaderOrShortPacket() {
        val valid = ColmiProtocol.packAccelerometer(xRaw = 0, yRaw = 0, zRaw = 512)
        val wrongCmd = valid.copyOf().also { it[0] = 0x27 }
        val wrongSubtype = valid.copyOf().also { it[1] = 0x01 }
        assertNull(ColmiProtocol.parseAccelerometer(wrongCmd))
        assertNull(ColmiProtocol.parseAccelerometer(wrongSubtype))
        assertNull(ColmiProtocol.parseAccelerometer(valid.copyOf(7)))
        assertNull(ColmiProtocol.parseAccelerometer(ByteArray(0)))
    }

    @Test
    fun protocolUuids_matchColmiUartService() {
        assertEquals("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e", ColmiProtocol.SERVICE_UUID.toString())
        assertEquals("6e400002-b5a3-f393-e0a9-e50e24dcca9e", ColmiProtocol.RX_CHARACTERISTIC_UUID.toString())
        assertEquals("6e400003-b5a3-f393-e0a9-e50e24dcca9e", ColmiProtocol.TX_CHARACTERISTIC_UUID.toString())
    }

    // ---------------------------------------------------------------------
    // MotionAggregator — 10초 최댓값 집계 / 배치 방출 / pause 0.0f
    // ---------------------------------------------------------------------

    private fun newAggregator(batchSeconds: Long = 120L): Pair<MutableList<FloatArray>, MotionAggregator> {
        val batches = mutableListOf<FloatArray>()
        return batches to MotionAggregator(batchSeconds) { batches.add(it) }
    }

    @Test
    fun aggregator_defaultBatchIs12IntervalsOf10Seconds() {
        val (_, agg) = newAggregator()
        assertEquals(12, agg.targetIntervals())
        assertEquals(120L, agg.getBatchSeconds())
    }

    @Test
    fun aggregator_takesMaxPer10sIntervalAndEmitsBatchOf12() {
        val (batches, agg) = newAggregator()

        agg.addSample(9.80f)
        agg.addSample(12.50f)
        agg.addSample(10.10f)
        assertEquals(12.50f, agg.endInterval(true), 0f) // 1구간: 최댓값 12.50
        assertTrue("12구간 전에는 방출되지 않아야 한다", batches.isEmpty())
        assertEquals(0f, agg.currentIntervalMaxMs2, 0f)   // 구간 리셋

        for (i in 0 until 11) {
            agg.endInterval(false) // 샘플 없는 구간 → 0.0f
            if (i < 10) assertTrue(batches.isEmpty())
        }
        assertEquals(1, batches.size)
        val batch = batches[0]
        assertEquals(12, batch.size)
        assertEquals(12.50f, batch[0], 0f)
        for (i in 1 until 12) assertEquals(0f, batch[i], 0f)
        assertEquals(0, agg.pendingCount)
    }

    @Test
    fun aggregator_endIntervalReturnsZeroAndIgnoresSamplesWhenNotPolled() {
        val (batches, agg) = newAggregator(10L) // 1구간 = 1배치
        agg.addSample(99.0f)
        assertEquals(0f, agg.endInterval(false), 0f) // pause 또는 기상 창 대기
        assertEquals(1, batches.size)
        assertEquals(1, batches[0].size)
        assertEquals(0f, batches[0][0], 0f)
        assertEquals(0f, agg.currentIntervalMaxMs2, 0f) // 버려진 샘플이 다음 구간으로 새지 않는다
    }

    @Test
    fun aggregator_emitsZeroBatchesWhilePausedAcrossWholeBatch() {
        val (batches, agg) = newAggregator(120L)
        repeat(12) { agg.endInterval(false) }
        assertEquals(1, batches.size)
        assertEquals(12, batches[0].size)
        for (v in batches[0]) assertEquals(0f, v, 0f)
    }

    @Test
    fun aggregator_ignoresNonFiniteSamples() {
        val (_, agg) = newAggregator(10L)
        agg.addSample(Float.NaN)
        agg.addSample(Float.POSITIVE_INFINITY)
        agg.addSample(5.5f)
        assertEquals(5.5f, agg.currentIntervalMaxMs2, 0f)
    }

    @Test
    fun aggregator_respectsBatchSizeChangeMidBatch() {
        val (batches, agg) = newAggregator(120L)
        agg.endInterval(true) // 1
        agg.endInterval(true) // 2
        assertTrue(batches.isEmpty())

        agg.setBatchSeconds(30L) // 3구간 배치로 축소 (이미 2개 모임)
        assertEquals(3, agg.targetIntervals())
        assertTrue(batches.isEmpty())

        agg.endInterval(true) // 3 → 방출
        assertEquals(1, batches.size)
        assertEquals(3, batches[0].size)

        // 배치 크기 늘리고 4구간 모은 뒤 더 작게 바꾸면 이미 모인 것은 즉시 방출
        agg.setBatchSeconds(120L)
        repeat(4) { agg.endInterval(true) }
        assertEquals(1, batches.size)
        assertEquals(4, agg.pendingCount)

        agg.setBatchSeconds(20L)
        assertEquals(2, agg.targetIntervals())
        assertEquals(2, batches.size)
        assertEquals(4, batches[1].size)
        assertEquals(0, agg.pendingCount)
    }

    @Test
    fun aggregator_flushSendsPendingPartialBatch_resetClearsEverything() {
        val (batches, agg) = newAggregator(120L)
        agg.addSample(5.0f)
        agg.endInterval(true)
        agg.addSample(7.0f)
        agg.flush() // 추적 중지 시 남은 1구간 전송
        assertEquals(1, batches.size)
        assertArrayEquals(floatArrayOf(5.0f), batches[0], 0f)
        assertEquals(0, agg.pendingCount)
        assertEquals(7.0f, agg.currentIntervalMaxMs2, 0f)

        agg.flush() // 비어 있으면 아무 것도 안 함
        assertEquals(1, batches.size)

        agg.reset()
        assertEquals(0f, agg.currentIntervalMaxMs2, 0f)
        assertEquals(0, agg.pendingCount)
    }

    @Test
    fun aggregator_batchSizeIsClampedTo10Through600Seconds() {
        val (_, agg) = newAggregator(120L)
        agg.setBatchSeconds(5L)
        assertEquals(10L, agg.getBatchSeconds())
        assertEquals(1, agg.targetIntervals())
        agg.setBatchSeconds(9999L)
        assertEquals(600L, agg.getBatchSeconds())
        assertEquals(60, agg.targetIntervals())
        agg.setBatchSeconds(125L)
        assertEquals(120L, agg.getBatchSeconds())
        assertEquals(12, agg.targetIntervals())
    }

    // ---------------------------------------------------------------------
    // WakeWindow — 기상 창 진입 판단
    // ---------------------------------------------------------------------

    @Test
    fun wakeWindow_optionOffPollsImmediately() {
        val alarm = 1_800_000_000_000L
        assertTrue(WakeWindow.shouldPollNow(alarm - 10 * 3_600_000L, alarm, 45, onlyInWindow = false))
    }

    @Test
    fun wakeWindow_unknownAlarmPollsImmediately() {
        assertTrue(WakeWindow.shouldPollNow(1_000L, 0L, 45, onlyInWindow = true))
        assertTrue(WakeWindow.shouldPollNow(1_000L, -1L, 45, onlyInWindow = true))
    }

    @Test
    fun wakeWindow_defaultWindowIs45MinutesAndBoundaryIsInclusive() {
        assertEquals(45, WakeWindow.DEFAULT_WINDOW_MINUTES)
        val alarm = 1_800_000_000_000L
        val start = WakeWindow.windowStartMs(alarm, 45)
        assertEquals(45 * 60_000L, alarm - start)

        assertFalse("창 시작 1ms 전은 대기", WakeWindow.shouldPollNow(start - 1L, alarm, 45, true))
        assertTrue("창 시작 정각부터 폴링", WakeWindow.shouldPollNow(start, alarm, 45, true))
        assertTrue(WakeWindow.shouldPollNow(alarm - 1L, alarm, 45, true))
        assertTrue("알람 시각이 지난 뒤에도 계속 폴링", WakeWindow.shouldPollNow(alarm + 60_000L, alarm, 45, true))
    }

    @Test
    fun wakeWindow_supports30And60MinuteWindows() {
        assertEquals(listOf(30, 45, 60), WakeWindow.WINDOW_OPTIONS)
        val alarm = 1_800_000_000_000L
        assertFalse(WakeWindow.shouldPollNow(alarm - 31 * 60_000L, alarm, 30, true))
        assertTrue(WakeWindow.shouldPollNow(alarm - 30 * 60_000L, alarm, 30, true))
        assertFalse(WakeWindow.shouldPollNow(alarm - 61 * 60_000L, alarm, 60, true))
        assertTrue(WakeWindow.shouldPollNow(alarm - 60 * 60_000L, alarm, 60, true))
    }

    @Test
    fun wakeWindow_resolveAlarmTimestampPrefersGivenTimestamp() {
        val now = 1_800_000_000_000L
        assertEquals(123_456_789L, WakeWindow.resolveAlarmTimestamp(123_456_789L, 7, 0, now))
    }

    @Test
    fun wakeWindow_resolveAlarmTimestampFallsBackToHourMinute() {
        val cal = Calendar.getInstance()
        cal.set(2026, Calendar.DECEMBER, 25, 5, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val now = cal.timeInMillis

        // 같은 날 07:00
        val sameDay = WakeWindow.resolveAlarmTimestamp(0L, 7, 0, now)
        val c1 = Calendar.getInstance().apply { timeInMillis = sameDay }
        assertEquals(2026, c1.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, c1.get(Calendar.MONTH))
        assertEquals(25, c1.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, c1.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, c1.get(Calendar.MINUTE))

        // 이미 지난 01:00 → 다음 날
        val nextDay = WakeWindow.resolveAlarmTimestamp(0L, 1, 0, now)
        val c2 = Calendar.getInstance().apply { timeInMillis = nextDay }
        assertEquals(26, c2.get(Calendar.DAY_OF_MONTH))
        assertEquals(1, c2.get(Calendar.HOUR_OF_DAY))

        // HOUR/MINUTE도 없으면 0 (알 수 없음)
        assertEquals(0L, WakeWindow.resolveAlarmTimestamp(0L, -1, -1, now))
        assertEquals(0L, WakeWindow.resolveAlarmTimestamp(0L, 24, 0, now))
    }
}
