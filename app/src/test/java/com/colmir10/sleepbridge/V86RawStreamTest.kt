package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v8.6: 실험적 RAW 가속도 스트림 (`A1 04 04`) + 창 시작 심박 1회 순서 + 심박 로그 설정(0x16).
 *
 *  - 프로토콜: 시작 `A1 04 04` · 참고용 `A1 02`(전송 안 함) · 정지용 재부팅 `08 01`
 *  - 정책: 창 안 방식(HR_THEN_RAW / RAW_ONLY / POLL_ONLY) · 단계 순서(HR 먼저 → RAW → 스트림, RAW 중 0x69 금지) ·
 *    폴백 · 10초 테스트 정책 · 기본값
 *  - 결선: 실제 R10 RAW 캡처(ha-colmi-ble testdata/r10-variant-orviwan.jsonl)의 `A1 0x03` 푸시 패킷을
 *    기존 파서 → EpochAccumulator → SmartAlarmEngine 으로 넣으면 M·score 가 실제로 움직이고
 *    움직임만으로 지속 트리거까지 간다 (단발 폴링의 고정값과 대비)
 *  - 0x16 심박 로그 설정 파싱/쓰기 패킷
 */
class V86RawStreamTest {

    private fun hex(s: String): ByteArray =
        s.split(" ").filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

    private fun hexOf(b: ByteArray): String =
        b.joinToString(" ") { String.format("%02x", it.toInt() and 0xFF) }

    // ---------------------------------------------------------------------
    // 프로토콜 패킷
    // ---------------------------------------------------------------------

    @Test
    fun rawStreamStart_isA10404_matchingHaColmiBleAndOrviwanCapture() {
        // ha-colmi-ble testdata/r10-variant-orviwan.jsonl: "# start_frame: a10404000000000000000000000000a9"
        // ha-colmi-ble motion.get_raw_start_packet() = make_packet(0xA1, [4, 4])
        val expected = "a1 04 04 00 00 00 00 00 00 00 00 00 00 00 00 a9"
        assertEquals(expected, hexOf(ColmiProtocol.RAW_STREAM_START))
        assertEquals(16, ColmiProtocol.RAW_STREAM_START.size)
        assertTrue(ColmiProtocol.verifyChecksum(ColmiProtocol.RAW_STREAM_START))
    }

    @Test
    fun rawStopA102_andReboot0801_packetsMatchSources() {
        // ha-colmi-ble motion.get_raw_stop_packet() = make_packet(0xA1, [2]) — R10/R11/R12 에서는 웨지 유발(전송 안 함)
        assertEquals(
            "a1 02 00 00 00 00 00 00 00 00 00 00 00 00 00 a3",
            hexOf(ColmiProtocol.RAW_STREAM_STOP_A1_02)
        )
        // ha-colmi-ble reboot.REBOOT_PACKET = make_packet(0x08, [0x01]) — R10/R11/R12 RAW 스트림의 유일한 정지 경로
        assertEquals(
            "08 01 00 00 00 00 00 00 00 00 00 00 00 00 00 09",
            hexOf(ColmiProtocol.REBOOT_PACKET)
        )
        assertTrue(ColmiProtocol.verifyChecksum(ColmiProtocol.REBOOT_PACKET))
        // 두 패킷은 서로 다르다 — 정지 경로로 A1 02 를 쓰지 않는다
        assertFalse(ColmiProtocol.RAW_STREAM_STOP_A1_02.contentEquals(ColmiProtocol.REBOOT_PACKET))
    }

    // ---------------------------------------------------------------------
    // 기본값 · 모드 선택
    // ---------------------------------------------------------------------

    @Test
    fun prefsDefaults_v87_rawStreamOff_hrWithRawOn() {
        // v8.7: 2026-12-28 실기에서 RAW 스트림 뒤 링이 GATT 147 로 멈춤 → 기본값 OFF
        val defaults = RawStreamPrefs()
        assertFalse(defaults.rawStreamEnabled)
        assertTrue(defaults.hrWithRaw)
        assertFalse(RawStreamPolicy.DEFAULT_RAW_STREAM_ENABLED)
        assertTrue(RawStreamPolicy.DEFAULT_HR_WITH_RAW)
        assertEquals("raw_stream_enabled", RawStreamPolicy.PREF_KEY_RAW_STREAM_ENABLED)
        assertEquals("hr_with_raw", RawStreamPolicy.PREF_KEY_HR_WITH_RAW)
        assertEquals("raw_stream_may_be_running", RawStreamPolicy.PREF_KEY_RAW_STREAM_MAY_BE_RUNNING)
        assertEquals("raw_wedge_notice", RawStreamPolicy.PREF_KEY_RAW_WEDGE_NOTICE)
    }

    @Test
    fun modeFor_selectsHrThenRaw_rawOnly_pollOnly() {
        // RAW ON + 심박 체크 ON → HR 먼저 → RAW
        assertEquals(WakeMotionMode.HR_THEN_RAW, RawStreamPolicy.modeFor(true, true, true))
        // RAW ON + 심박 체크 OFF → 바로 RAW
        assertEquals(WakeMotionMode.RAW_ONLY, RawStreamPolicy.modeFor(true, true, false))
        // RAW OFF → 기존 폴링 (심박 체크와 무관하게 모드는 폴링)
        assertEquals(WakeMotionMode.POLL_ONLY, RawStreamPolicy.modeFor(true, false, true))
        assertEquals(WakeMotionMode.POLL_ONLY, RawStreamPolicy.modeFor(true, false, false))
        // 창 전(밤새 연결 기준선 구간)은 RAW 를 켜지 않는다
        assertEquals(WakeMotionMode.POLL_ONLY, RawStreamPolicy.modeFor(false, true, true))
        assertEquals(WakeMotionMode.POLL_ONLY, RawStreamPolicy.modeFor(false, true, false))
        // 기본값(prefs) 경로: v8.7 부터 RAW 기본 OFF → POLL_ONLY
        assertEquals(WakeMotionMode.POLL_ONLY, RawStreamPolicy.modeFor(true, RawStreamPrefs()))
        assertEquals(
            WakeMotionMode.HR_THEN_RAW,
            RawStreamPolicy.modeFor(true, RawStreamPrefs(rawStreamEnabled = true, hrWithRaw = true))
        )
        assertEquals(
            WakeMotionMode.RAW_ONLY,
            RawStreamPolicy.modeFor(true, RawStreamPrefs(rawStreamEnabled = true, hrWithRaw = false))
        )
        assertEquals(
            WakeMotionMode.POLL_ONLY,
            RawStreamPolicy.modeFor(true, RawStreamPrefs(rawStreamEnabled = false, hrWithRaw = true))
        )
    }

    // ---------------------------------------------------------------------
    // 순서: HR 1회(창 시작) → 정지·대기 → RAW → 스트림 유지 (RAW 중 0x69 금지)
    // ---------------------------------------------------------------------

    @Test
    fun nextStep_hrThenRaw_measuresHrOnceBeforeRaw() {
        // 창 시작: HR 먼저
        assertEquals(
            WakeMotionStep.MEASURE_HR_THEN_RAW,
            RawStreamPolicy.nextStep(WakeMotionMode.HR_THEN_RAW, rawActive = false, hrDoneForWindow = false, fallbackToPolling = false)
        )
        // HR 1회 끝 → RAW 시작
        assertEquals(
            WakeMotionStep.START_RAW,
            RawStreamPolicy.nextStep(WakeMotionMode.HR_THEN_RAW, rawActive = false, hrDoneForWindow = true, fallbackToPolling = false)
        )
        // RAW 시작·스트림 중에는 hrDone 여부와 무관하게 스트림 유지 — HR 단계로 돌아가지 않는다
        assertEquals(
            WakeMotionStep.STREAM_RAW,
            RawStreamPolicy.nextStep(WakeMotionMode.HR_THEN_RAW, rawActive = true, hrDoneForWindow = true, fallbackToPolling = false)
        )
        assertEquals(
            WakeMotionStep.STREAM_RAW,
            RawStreamPolicy.nextStep(WakeMotionMode.HR_THEN_RAW, rawActive = true, hrDoneForWindow = false, fallbackToPolling = false)
        )
    }

    @Test
    fun nextStep_rawOnly_startsRawWithoutAnyHrStep() {
        assertEquals(
            WakeMotionStep.START_RAW,
            RawStreamPolicy.nextStep(WakeMotionMode.RAW_ONLY, rawActive = false, hrDoneForWindow = false, fallbackToPolling = false)
        )
        assertEquals(
            WakeMotionStep.STREAM_RAW,
            RawStreamPolicy.nextStep(WakeMotionMode.RAW_ONLY, rawActive = true, hrDoneForWindow = false, fallbackToPolling = false)
        )
    }

    @Test
    fun nextStep_pollOnly_andFallback_stayOnPolling() {
        assertEquals(
            WakeMotionStep.POLL,
            RawStreamPolicy.nextStep(WakeMotionMode.POLL_ONLY, rawActive = false, hrDoneForWindow = false, fallbackToPolling = false)
        )
        // RAW 시작 실패·끊김 폴백: HR_THEN_RAW 여도 HR 을 다시 켜지 않고 폴링으로 남은 창을 보낸다
        assertEquals(
            WakeMotionStep.POLL,
            RawStreamPolicy.nextStep(WakeMotionMode.HR_THEN_RAW, rawActive = false, hrDoneForWindow = false, fallbackToPolling = true)
        )
        assertEquals(
            WakeMotionStep.POLL,
            RawStreamPolicy.nextStep(WakeMotionMode.RAW_ONLY, rawActive = true, hrDoneForWindow = false, fallbackToPolling = true)
        )
    }

    @Test
    fun hrNeverStartsWhileRawStreamActive() {
        assertFalse(RawStreamPolicy.canStartHrSession(rawActive = true))
        assertTrue(RawStreamPolicy.canStartHrSession(rawActive = false))
    }

    @Test
    fun hrScheduleInWindow_onlyWhenRawOffAndCheckboxOn() {
        assertTrue(RawStreamPolicy.hrScheduledInWindow(rawEnabled = false, hrWithRaw = true))
        assertFalse(RawStreamPolicy.hrScheduledInWindow(rawEnabled = false, hrWithRaw = false))
        assertFalse(RawStreamPolicy.hrScheduledInWindow(rawEnabled = true, hrWithRaw = true))
        assertFalse(RawStreamPolicy.hrScheduledInWindow(rawEnabled = true, hrWithRaw = false))
    }

    @Test
    fun fallbackAndTimeoutThresholds() {
        assertFalse(RawStreamPolicy.shouldFallbackToPolling(false, false))
        assertTrue(RawStreamPolicy.shouldFallbackToPolling(true, false))
        assertTrue(RawStreamPolicy.shouldFallbackToPolling(false, true))

        assertEquals(6_000L, RawStreamPolicy.RAW_START_CONFIRM_MS)
        assertFalse(RawStreamPolicy.rawStartConfirmTimedOut(5_999L))
        assertTrue(RawStreamPolicy.rawStartConfirmTimedOut(6_000L))

        assertEquals(30_000L, RawStreamPolicy.RAW_SILENCE_FALLBACK_MS)
        assertFalse(RawStreamPolicy.rawSilenceFallbackExceeded(29_999L))
        assertTrue(RawStreamPolicy.rawSilenceFallbackExceeded(30_000L))

        assertEquals(800L, RawStreamPolicy.HR_STOP_SETTLE_MS)
        assertEquals(30_000L, RawStreamPolicy.RAW_DIAG_INTERVAL_MS)
        assertTrue(RawStreamPolicy.RAW_STOP_TIMEOUT_MS <= 3_000L)
    }

    // ---------------------------------------------------------------------
    // RAW 10초 테스트 정책
    // ---------------------------------------------------------------------

    private val r10RawAccelPackets: List<ByteArray> = listOf(
        // ha-colmi-ble testdata/r10-variant-orviwan.jsonl 의 A1 04 04 RAW 스트림 푸시 A1 0x03 샘플 24개 (1 Hz)
        "a1 03 ed b0 fb c4 19 bc 00 00 00 00 00 00 00 d5",
        "a1 03 ef 50 fc f8 1a 74 00 00 00 00 00 00 00 65",
        "a1 03 e2 70 f6 6c 07 90 00 00 00 00 00 00 00 ef",
        "a1 03 ec 8c f8 98 0d c4 00 00 00 00 00 00 00 7d",
        "a1 03 e9 04 fb f0 15 e4 00 00 00 00 00 00 00 75",
        "a1 03 e9 d8 fa c8 16 60 00 00 00 00 00 00 00 9d",
        "a1 03 e8 90 f9 94 15 24 00 00 00 00 00 00 00 e2",
        "a1 03 e8 cc fb 74 16 74 00 00 00 00 00 00 00 51",
        "a1 03 e9 90 fb 5c 14 d8 00 00 00 00 00 00 00 60",
        "a1 03 e9 f0 fb bc 17 2c 00 00 00 00 00 00 00 77",
        "a1 03 ec 20 fa f0 25 d4 00 00 00 00 00 00 00 93",
        "a1 03 df a8 f8 c4 06 74 00 00 00 00 00 00 00 61",
        "a1 03 ea 34 fb c8 17 8c 00 00 00 00 00 00 00 28",
        "a1 03 e9 c8 fb 64 16 5c 00 00 00 00 00 00 00 26",
        "a1 03 e8 f4 fb 74 15 40 00 00 00 00 00 00 00 44",
        "a1 03 e8 7c fa a0 14 f0 00 00 00 00 00 00 00 a6",
        "a1 03 e9 9c fb 90 15 fc 00 00 00 00 00 00 00 c5",
        "a1 03 e9 9c fb 90 15 fc 00 00 00 00 00 00 00 c5",
        "a1 03 e9 9c fb 90 15 fc 00 00 00 00 00 00 00 c5",
        "a1 03 dd 4c ff 54 06 f0 00 00 00 00 00 00 00 16",
        "a1 03 e9 54 f8 64 1f a8 00 00 00 00 00 00 00 04",
        "a1 03 ea 64 fc 60 16 dc 00 00 00 00 00 00 00 40",
        "a1 03 1a 78 ef cc 0a 04 00 00 00 00 00 00 00 ff",
        "a1 03 21 48 eb f4 fb 78 00 00 00 00 00 00 00 5f"
    ).map { hex(it) }

    // 같은 스트림의 다른 subtype 첫 패킷 (A1 01 / A1 02 / A1 05)
    private val r10RawOtherPackets: Map<Int, ByteArray> = mapOf(
        0x01 to hex("a1 01 00 00 3f 22 01 32 3d f0 01 00 00 00 00 64"),
        0x02 to hex("a1 02 00 00 00 00 00 00 00 00 00 00 00 00 00 a3"),
        0x05 to hex("a1 05 00 7e 00 00 00 00 00 00 00 01 00 00 00 25")
    )

    @Test
    fun rawTestPolicy_runsTenSeconds() {
        assertEquals(10_000L, RawStreamPolicy.RAW_TEST_DURATION_MS)
        assertFalse(RawStreamPolicy.rawTestFinished(0L))
        assertFalse(RawStreamPolicy.rawTestFinished(9_999L))
        assertTrue(RawStreamPolicy.rawTestFinished(10_000L))
        assertTrue(RawStreamPolicy.rawTestFinished(12_345L))
    }

    @Test
    fun rawTestSummary_listsCountsSigmaUniqueAndFirstHexPerSubtype() {
        val acc = EpochAccumulator()
        val trace = AccelResponseTrace()
        // 10초 테스트: A1 01/02/03/05 가 섞여 1 Hz 로 온다
        r10RawOtherPackets.forEach { (_, p) -> trace.record(p) }
        r10RawAccelPackets.forEachIndexed { i, p ->
            trace.record(p)
            val sample = ColmiProtocol.parseAccelerometer(p)
            if (sample != null) acc.addSample(sample, 1_000L * (i + 1))
        }
        val features = acc.takeEpoch(0, Long.MAX_VALUE)
        val lines = RawStreamPolicy.rawTestSummaryLines(features, trace)
        val text = lines.joinToString("\n")
        assertTrue(text, text.contains("RAW 스트림: 샘플 24개 · σ3축 5.536 · 고유 22개"))
        val s = trace.summary()
        assertTrue(s, s.contains("A1 0x03 24개(고유 22개)"))
        assertTrue(s, s.contains("0x01 a1 01 00 00 3f 22"))
        assertTrue(s, s.contains("0x02 a1 02 00 00 00 00"))
        assertTrue(s, s.contains("0x05 a1 05 00 7e 00 00"))
        assertTrue(text, text.contains("A1 0x03 첫 hex: a1 03 ed b0 fb c4 19 bc"))
    }

    @Test
    fun rawTestSummary_whenNoSamplesArrive_saysZero() {
        val features = EpochAccumulator().takeEpoch(0, Long.MAX_VALUE)
        val lines = RawStreamPolicy.rawTestSummaryLines(features, AccelResponseTrace())
        assertEquals("RAW 스트림: 샘플 0개 (A1 04 04 뒤 수신 없음 — 링이 RAW 스트림을 보내지 않았습니다)", lines[0])
        assertTrue(lines.joinToString("\n").contains("0xA1 수신 없음"))
    }

    // ---------------------------------------------------------------------
    // RAW 패킷 → 움직임 지표 결선 (파서 → EpochAccumulator → SmartAlarmEngine)
    // ---------------------------------------------------------------------

    @Test
    fun rawPushPackets_feedMovementMetric_andDriveSmartAlarmPersistenceTrigger() {
        val engine = SmartAlarmEngine(
            sensitivity = AlarmSensitivity.NORMAL,
            windowStartMs = 0L,
            targetMs = 3_600_000L
        )
        val acc = EpochAccumulator()
        var lastDecision: EpochDecision? = null
        for (epoch in 0 until 3) {
            val base = epoch * 30_000L
            r10RawAccelPackets.forEachIndexed { i, p ->
                val sample = ColmiProtocol.parseAccelerometer(p)!!
                acc.addSample(sample, base + 1_000L * (i + 1))
            }
            val features = acc.takeEpoch(base, base + 30_000L)
            assertEquals(24, features.sampleCount)
            assertEquals(22, features.uniqueSampleCount)
            assertTrue(features.hasAxisData)
            assertTrue("σ3축=${features.activityStdMs2}", features.activityStdMs2 > 1.0)
            lastDecision = engine.evaluate(features, hr = null)
        }
        val d1 = lastDecision!!
        assertEquals(1.0, d1.movementScore!!, 1e-6)
        assertEquals(0.40, d1.score!!, 1e-6) // 심박 없음 → W_MOVEMENT × M = 0.40
        assertTrue(d1.shouldTrigger)
        assertEquals(TriggerReason.PERSISTENCE, d1.triggerReason)
    }

    @Test
    fun frozenSingleShotPoll_cannotMoveTheMetric() {
        // 0xA1 0x03 단발 폴링이 캐시된 같은 패킷만 돌려주는 경우 → σ3축 0 · 고유 1 → M=0
        val frozen = r10RawAccelPackets[0]
        val acc = EpochAccumulator()
        val sample = ColmiProtocol.parseAccelerometer(frozen)!!
        for (i in 0 until 30) acc.addSample(sample, 1_000L * (i + 1))
        val features = acc.takeEpoch(0, 30_000L)
        assertEquals(1, features.uniqueSampleCount)
        assertEquals(0.0, features.activityStdMs2, 1e-9)
        val engine = SmartAlarmEngine(AlarmSensitivity.NORMAL, 0L, 3_600_000L)
        val decision = engine.evaluate(features, hr = null)
        assertEquals(0.0, decision.movementScore!!, 1e-9)
        assertEquals(0.0, decision.score!!, 1e-9)
        assertFalse(decision.shouldTrigger)
    }

    @Test
    fun rawDiagLine_formatAndZeroCase() {
        assertEquals(
            "RAW 스트림: 샘플 30개 · σ3축 0.084 · 고유 28개",
            RawStreamPolicy.rawDiagLine(30, 0.084, 28)
        )
        assertEquals(
            "RAW 스트림: 샘플 30개 · σ3축 0.084 · 고유 28개 · 평균 9.82 m/s²",
            RawStreamPolicy.rawDiagLine(30, 0.084, 28, 9.82)
        )
        assertTrue(RawStreamPolicy.rawDiagLine(0, 0.0, 0).startsWith("RAW 스트림: 샘플 0개"))
    }

    // ---------------------------------------------------------------------
    // v8.6: 0x16 심박 로그 설정 (0x15가 0xFF인 이유 확인 · 꺼져 있으면 켜기)
    // ---------------------------------------------------------------------

    @Test
    fun hrLogSettings_readPacketAndParse() {
        assertEquals("16 01 00 00 00 00 00 00 00 00 00 00 00 00 00 17", hexOf(ColmiHealth.HR_LOG_SETTINGS_READ))
        // ha-colmi-ble hr_settings.parse: 16 01 01 3C + extra 4바이트 → 켜짐 · 60분
        val on = ColmiHealth.parseHrLogSettings(
            hex("16 01 01 3c 05 00 00 01 00 00 00 00 00 00 00 00")
        )!!
        assertTrue(on.enabled)
        assertEquals(60, on.intervalMinutes)
        assertEquals(listOf<Byte>(5, 0, 0, 1), on.extra)
        // 꺼짐(2) · 간격 0 → 기록 꺼짐
        val off = ColmiHealth.parseHrLogSettings(
            hex("16 01 02 00 00 00 00 00 00 00 00 00 00 00 00 00")
        )!!
        assertFalse(off.enabled)
        assertEquals(0, off.intervalMinutes)
        // 다른 명령·짧은 패킷은 null
        assertEquals(null, ColmiHealth.parseHrLogSettings(hex("15 ff 00 00 00 00 00 00")))
        assertEquals(null, ColmiHealth.parseHrLogSettings(hex("16 01 01 3c")))
    }

    @Test
    fun hrLogSettings_writePacket_isReadModifyWrite_echoingExtra() {
        val settings = HrLogSettings(enabled = false, intervalMinutes = 0, extra = listOf(0x05, 0x00, 0x00, 0x01))
        val interval = ColmiHealth.hrLogEnableInterval(settings)
        assertEquals(10, interval) // 쓸 수 없는 간격(0) → 보수적 10분
        val packet = ColmiHealth.hrLogSettingsWritePacket(settings, enabled = true, intervalMinutes = interval)
        assertEquals(16, packet.size)
        assertTrue(ColmiProtocol.verifyChecksum(packet))
        assertEquals(0x16, packet[0].toInt() and 0xFF)
        assertEquals(0x02, packet[1].toInt() and 0xFF)
        assertEquals(0x01, packet[2].toInt() and 0xFF) // 켜짐 = 1
        assertEquals(10, packet[3].toInt() and 0xFF)
        // extra 4바이트는 링이 보고한 값을 그대로 echo (0으로 덮어쓰지 않음)
        assertEquals(listOf<Byte>(0x05, 0x00, 0x00, 0x01), (4..7).map { packet[it] })
        // 링이 보고한 간격이 5~255면 그대로 쓴다
        assertEquals(30, ColmiHealth.hrLogEnableInterval(HrLogSettings(false, 30)))
        assertEquals(5, ColmiHealth.hrLogEnableInterval(HrLogSettings(false, 5)))
        assertEquals(10, ColmiHealth.hrLogEnableInterval(HrLogSettings(false, 4)))
    }
}
