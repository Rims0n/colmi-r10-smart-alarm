package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v8.9: 밤사이 `0x16` 심박 로그 기록 간격 선택기 — 5분 / 10분 / 30분 / 링 값 유지 (기본 **5분**).
 *
 *  - 기본값 5분 (2026-12-29 07:15 사용자 확정: "그럼 5분을 기본으로하자ㅎㅎ") · 미설정·허용값 밖 저장값 → 5분
 *  - 선택지 순서·라벨·분 매핑 · 드롭다운 위치 왕복
 *  - 쓰기 필요 여부: 꺼짐 → 쓰기 · 켜짐+간격 불일치 → 쓰기 · 켜짐+일치 → 생략 · `링 값 유지`+켜짐 → 생략
 *  - read-modify-write 패킷(extra 4B echo · 체크섬) · 반영 확인/불일치/실패 로그 문구
 *  - 실기 2026-12-29 아침(켜짐 · 30분)에서 기본 5분 선택 → 쓰기 → 반영 확인 → 다음엔 생략
 */
class V89HrLogIntervalSelectorTest {

    private fun hex(s: String): ByteArray =
        s.split(" ").filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()

    private fun hexOf(b: ByteArray): String =
        b.joinToString(" ") { String.format("%02x", it.toInt() and 0xFF) }

    private val extra5001: List<Byte> = listOf(0x05, 0x00, 0x00, 0x01)

    // ---------------------------------------------------------------------
    // 1) 선택지 · 기본값 5분 · 허용값 검증
    // ---------------------------------------------------------------------

    @Test
    fun defaultChoice_isFiveMinutes_andMissingOrUnknownFallsBackToFive() {
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.DEFAULT)
        assertEquals(5, HrLogIntervalChoice.DEFAULT.minutes)
        assertEquals("5분", HrLogIntervalChoice.DEFAULT.label)

        // 미설정(null·빈 값·공백) → 기본 5분
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.fromStoredName(null))
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.fromStoredName(""))
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.fromStoredName("   "))
        // 허용값 밖(오타·이전/미래 이름·대소문자/공백 불일치) → 기본 5분
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.fromStoredName("SEVEN"))
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.fromStoredName("five"))
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.fromStoredName("TEN "))
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.fromStoredName("KEEP_MINUTES"))
        // 저장 이름은 정확히 일치해야 하고, 모든 선택지가 이름으로 왕복한다
        for (c in HrLogIntervalChoice.OPTIONS) {
            assertEquals(c, HrLogIntervalChoice.fromStoredName(c.name))
        }
        assertEquals("hr_log_interval_choice", HrLogIntervalChoice.PREF_KEY)
    }

    @Test
    fun options_areFiveTenThirtyKeepInOrder_withKoreanLabelsAndMinutes() {
        assertEquals(
            listOf(
                HrLogIntervalChoice.FIVE,
                HrLogIntervalChoice.TEN,
                HrLogIntervalChoice.THIRTY,
                HrLogIntervalChoice.KEEP
            ),
            HrLogIntervalChoice.OPTIONS
        )
        assertEquals(listOf("5분", "10분", "30분", "링 값 유지"), HrLogIntervalChoice.labels())
        assertEquals(listOf(5, 10, 30, null), HrLogIntervalChoice.OPTIONS.map { it.minutes })
        assertEquals(
            listOf(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.TEN, HrLogIntervalChoice.THIRTY),
            HrLogIntervalChoice.FIXED_OPTIONS
        )
        // 분 → 선택지는 5/10/30 만
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.fromMinutes(5))
        assertEquals(HrLogIntervalChoice.TEN, HrLogIntervalChoice.fromMinutes(10))
        assertEquals(HrLogIntervalChoice.THIRTY, HrLogIntervalChoice.fromMinutes(30))
        assertEquals(null, HrLogIntervalChoice.fromMinutes(15))
        assertEquals(null, HrLogIntervalChoice.fromMinutes(0))
        assertEquals(null, HrLogIntervalChoice.fromMinutes(null))
    }

    @Test
    fun dropdownPositions_roundTrip_andOutOfRangeFallsBackToFive() {
        for ((i, c) in HrLogIntervalChoice.OPTIONS.withIndex()) {
            assertEquals(i, HrLogIntervalChoice.indexOf(c))
            assertEquals(c, HrLogIntervalChoice.choiceAt(i))
        }
        // 기본 5분이 첫 자리(0) → 새 설치에서 드롭다운이 5분으로 열린다
        assertEquals(0, HrLogIntervalChoice.indexOf(HrLogIntervalChoice.DEFAULT))
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.choiceAt(-1))
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.choiceAt(4))
        assertEquals(HrLogIntervalChoice.FIVE, HrLogIntervalChoice.choiceAt(99))
    }

    // ---------------------------------------------------------------------
    // 2) UI 문구 · 하루 개수 (기본 5분 기준)
    // ---------------------------------------------------------------------

    @Test
    fun uiLabelAndNote_areFiveMinuteDefault_matchingDailySampleCounts() {
        assertEquals("밤사이 심박 기록 간격 (0x16)", HrLogIntervalPolicy.SETTING_LABEL)
        assertEquals(
            "기본 5분 · 5분 = 하루 288개 · 10분 = 144개 · 30분 = 48개 / 다음 링 연결·동기화 때 반영",
            HrLogIntervalPolicy.NOTE_TEXT
        )
        assertTrue(HrLogIntervalPolicy.NOTE_TEXT.startsWith("기본 5분"))
        assertEquals("다음 링 연결·동기화 때 반영", HrLogIntervalPolicy.APPLIED_LATER_TEXT)
        assertTrue(HrLogIntervalPolicy.NOTE_TEXT.contains(HrLogIntervalPolicy.APPLIED_LATER_TEXT))

        assertEquals(288, HrLogIntervalPolicy.dailySamples(5))
        assertEquals(144, HrLogIntervalPolicy.dailySamples(10))
        assertEquals(48, HrLogIntervalPolicy.dailySamples(30))
        assertEquals(0, HrLogIntervalPolicy.dailySamples(0))
        assertEquals(0, HrLogIntervalPolicy.dailySamples(-5))
        // 안내 문구의 개수가 실제 계산과 맞는다 (5분 = 하루 288개 · 10분 = 144개 · 30분 = 48개)
        for (c in HrLogIntervalChoice.FIXED_OPTIONS) {
            assertTrue(c.label, HrLogIntervalPolicy.NOTE_TEXT.contains(c.label))
            assertTrue(
                "${c.label} → ${HrLogIntervalPolicy.dailySamples(c.minutes!!)}개",
                HrLogIntervalPolicy.NOTE_TEXT.contains("${HrLogIntervalPolicy.dailySamples(c.minutes!!)}개")
            )
        }
        assertTrue(HrLogIntervalPolicy.NOTE_TEXT.contains("5분 = 하루 288개"))
        assertTrue(HrLogIntervalPolicy.NOTE_TEXT.contains("10분 = 144개"))
        assertTrue(HrLogIntervalPolicy.NOTE_TEXT.contains("30분 = 48개"))
    }

    // ---------------------------------------------------------------------
    // 3) write 필요 여부 판정
    // ---------------------------------------------------------------------

    @Test
    fun plan_offSettings_alwaysWriteEnabledWithChosenInterval() {
        for (choice in HrLogIntervalChoice.FIXED_OPTIONS) {
            val desired = choice.minutes!!

            // 꺼짐 · 간격이 이미 같음 → 켜기만
            val same = HrLogIntervalPolicy.plan(HrLogSettings(enabled = false, intervalMinutes = desired), choice)
            assertTrue(same is HrLogIntervalAction.Write)
            same as HrLogIntervalAction.Write
            assertEquals(desired, same.targetIntervalMinutes)
            assertEquals(HrLogIntervalPolicy.REASON_OFF_TO_ON, same.reason)
            assertEquals("심박 로그 설정(0x16): 꺼짐 → 켜기 (간격 ${desired}분) 쓰기", same.message)

            // 꺼짐 · 다른 간격(0/30/255) → 켜기 + 원하는 간격
            for (old in listOf(0, 30, 255)) {
                if (old == desired) continue
                val off = HrLogIntervalPolicy.plan(HrLogSettings(enabled = false, intervalMinutes = old), choice)
                assertTrue(off is HrLogIntervalAction.Write)
                off as HrLogIntervalAction.Write
                assertEquals(desired, off.targetIntervalMinutes)
                assertEquals(HrLogIntervalPolicy.REASON_OFF_AND_INTERVAL, off.reason)
                assertEquals("심박 로그 설정(0x16): 꺼짐·${old}분 → 켜기·${desired}분 쓰기", off.message)
            }
        }
    }

    @Test
    fun plan_onWithDifferentInterval_writesIntervalChange() {
        val toFive = HrLogIntervalPolicy.plan(HrLogSettings(enabled = true, intervalMinutes = 30), HrLogIntervalChoice.FIVE)
        assertTrue(toFive is HrLogIntervalAction.Write)
        toFive as HrLogIntervalAction.Write
        assertEquals(5, toFive.targetIntervalMinutes)
        assertEquals(HrLogIntervalPolicy.REASON_INTERVAL_CHANGE, toFive.reason)
        assertEquals("심박 로그 설정(0x16): 30분 → 5분 쓰기", toFive.message)

        val toTen = HrLogIntervalPolicy.plan(HrLogSettings(true, 30), HrLogIntervalChoice.TEN) as HrLogIntervalAction.Write
        assertEquals(10, toTen.targetIntervalMinutes)
        assertEquals("심박 로그 설정(0x16): 30분 → 10분 쓰기", toTen.message)

        val toThirty = HrLogIntervalPolicy.plan(HrLogSettings(true, 5), HrLogIntervalChoice.THIRTY) as HrLogIntervalAction.Write
        assertEquals(30, toThirty.targetIntervalMinutes)
        assertEquals("심박 로그 설정(0x16): 5분 → 30분 쓰기", toThirty.message)
    }

    @Test
    fun plan_onWithSameInterval_skipsWrite() {
        for (choice in HrLogIntervalChoice.FIXED_OPTIONS) {
            val action = HrLogIntervalPolicy.plan(
                HrLogSettings(enabled = true, intervalMinutes = choice.minutes!!),
                choice
            )
            assertTrue(action is HrLogIntervalAction.Skip)
            action as HrLogIntervalAction.Skip
            assertEquals(HrLogIntervalPolicy.REASON_ALREADY_MATCHES, action.reason)
            assertEquals(
                "심박 로그 설정(0x16): 기록 켜짐 · 간격 ${choice.minutes}분 — 원하는 값이라 쓰기 생략",
                action.message
            )
        }
    }

    @Test
    fun plan_keepChoice_skipsWhenOn_andOnlyTurnsOnWhenOff_withLegacyInterval() {
        // 링 값 유지 + 켜짐 → 기존 간격을 건드리지 않음 (어떤 간격이어도 쓰기 생략)
        for (m in listOf(0, 5, 10, 30, 60, 255)) {
            val keepOn = HrLogIntervalPolicy.plan(HrLogSettings(true, m), HrLogIntervalChoice.KEEP)
            assertTrue("간격 $m", keepOn is HrLogIntervalAction.Skip)
            keepOn as HrLogIntervalAction.Skip
            assertEquals(HrLogIntervalPolicy.REASON_KEEP_ENABLED, keepOn.reason)
            assertEquals(
                "심박 로그 설정(0x16): 기록 켜짐 · 간격 ${m}분 — '링 값 유지' 선택이라 그대로 둠 (쓰기 생략)",
                keepOn.message
            )
        }

        // 링 값 유지 + 꺼짐 → v8.6 그대로 켜기만: 링이 보고한 간격이 5~255면 그대로
        val off30 = HrLogIntervalPolicy.plan(HrLogSettings(false, 30), HrLogIntervalChoice.KEEP)
        assertTrue(off30 is HrLogIntervalAction.Write)
        off30 as HrLogIntervalAction.Write
        assertEquals(30, off30.targetIntervalMinutes)
        assertEquals(HrLogIntervalPolicy.REASON_KEEP_OFF_TO_ON, off30.reason)
        assertEquals(
            "심박 로그 설정(0x16): 기록 꺼짐 · 간격 30분 — '링 값 유지' · 켜기만 함 (간격 30분)",
            off30.message
        )
        assertEquals(5, (HrLogIntervalPolicy.plan(HrLogSettings(false, 5), HrLogIntervalChoice.KEEP) as HrLogIntervalAction.Write).targetIntervalMinutes)
        // 5~255 밖(0·4)이면 v8.6 처럼 보수적 10분
        assertEquals(10, (HrLogIntervalPolicy.plan(HrLogSettings(false, 0), HrLogIntervalChoice.KEEP) as HrLogIntervalAction.Write).targetIntervalMinutes)
        assertEquals(10, (HrLogIntervalPolicy.plan(HrLogSettings(false, 4), HrLogIntervalChoice.KEEP) as HrLogIntervalAction.Write).targetIntervalMinutes)
    }

    // ---------------------------------------------------------------------
    // 4) read-modify-write 패킷 — extra 4B echo · 체크섬
    // ---------------------------------------------------------------------

    @Test
    fun writePacket_encodesChosenInterval_echoesExtra4Bytes_andKeepsChecksum() {
        val current = HrLogSettings(enabled = true, intervalMinutes = 30, extra = extra5001)

        // 30분 → 5분 (기본값) · 30분 → 10분
        val p5 = ColmiHealth.hrLogSettingsWritePacket(current, enabled = true, intervalMinutes = 5)
        assertEquals("16 02 01 05 05 00 00 01 00 00 00 00 00 00 00 24", hexOf(p5))
        assertTrue(ColmiProtocol.verifyChecksum(p5))
        val p10 = ColmiHealth.hrLogSettingsWritePacket(current, enabled = true, intervalMinutes = 10)
        assertEquals("16 02 01 0a 05 00 00 01 00 00 00 00 00 00 00 29", hexOf(p10))
        assertTrue(ColmiProtocol.verifyChecksum(p10))

        // 꺼짐·간격 0 → 켜짐·30분
        val p30 = ColmiHealth.hrLogSettingsWritePacket(
            HrLogSettings(enabled = false, intervalMinutes = 0, extra = extra5001),
            enabled = true,
            intervalMinutes = 30
        )
        assertEquals("16 02 01 1e 05 00 00 01 00 00 00 00 00 00 00 3d", hexOf(p30))
        assertTrue(ColmiProtocol.verifyChecksum(p30))

        for (m in listOf(5, 10, 30)) {
            val packet = ColmiHealth.hrLogSettingsWritePacket(current, enabled = true, intervalMinutes = m)
            assertEquals(16, packet.size)
            assertTrue(ColmiProtocol.verifyChecksum(packet))
            assertEquals(0x16, packet[0].toInt() and 0xFF)
            assertEquals(0x02, packet[1].toInt() and 0xFF)
            assertEquals(0x01, packet[2].toInt() and 0xFF) // 켜짐 = 1
            assertEquals(m, packet[3].toInt() and 0xFF)
            // 링이 보고한 extra 4바이트는 간격을 바꿔도 그대로 echo (0으로 덮어쓰지 않음)
            assertEquals(extra5001, (4..7).map { packet[it] })
            val parsed = ColmiHealth.parseHrLogSettings(packet)!!
            assertTrue(parsed.enabled)
            assertEquals(m, parsed.intervalMinutes)
            assertEquals(extra5001, parsed.extra)
        }

        // 원본 설정 객체는 그대로 (read-modify-write 는 새 패킷만 만든다)
        assertEquals(30, current.intervalMinutes)
        assertEquals(extra5001, current.extra)
        assertTrue(current.enabled)
    }

    // ---------------------------------------------------------------------
    // 5) 로그 문구 — 반영 확인 · 불일치 · 실패 · 0x15 없음 상태
    // ---------------------------------------------------------------------

    @Test
    fun appliedMessage_showsIntervalArrow_andOffToOnForms() {
        assertEquals(
            "0x16 심박 간격: 30분 → 5분 반영 확인",
            HrLogIntervalPolicy.appliedMessage(HrLogSettings(true, 30), HrLogSettings(true, 5))
        )
        assertEquals(
            "0x16 심박 간격: 30분 → 10분 반영 확인",
            HrLogIntervalPolicy.appliedMessage(HrLogSettings(true, 30), HrLogSettings(true, 10))
        )
        assertEquals(
            "0x16 심박 간격: 10분 → 30분 반영 확인",
            HrLogIntervalPolicy.appliedMessage(HrLogSettings(true, 10), HrLogSettings(true, 30))
        )
        // 꺼짐이었다가 켜짐 — 간격도 바뀜 / 간격은 그대로
        assertEquals(
            "0x16 심박 간격: 꺼짐·30분 → 켜짐·5분 반영 확인",
            HrLogIntervalPolicy.appliedMessage(HrLogSettings(false, 30), HrLogSettings(true, 5))
        )
        assertEquals(
            "0x16 심박 간격: 꺼짐 → 켜짐 · 5분 반영 확인",
            HrLogIntervalPolicy.appliedMessage(HrLogSettings(false, 5), HrLogSettings(true, 5))
        )
    }

    @Test
    fun mismatchAndFailureMessages_areExplicit() {
        assertEquals(
            "0x16 심박 간격: 30분 → 5분 요청 · 재조회 30분(켜짐) — 링이 반영하지 않았습니다",
            HrLogIntervalPolicy.mismatchMessage(HrLogSettings(true, 30), 5, HrLogSettings(true, 30))
        )
        assertEquals(
            "0x16 심박 간격: 30분 → 5분 요청 · 재조회 30분(꺼짐) — 링이 반영하지 않았습니다",
            HrLogIntervalPolicy.mismatchMessage(HrLogSettings(true, 30), 5, HrLogSettings(false, 30))
        )
        assertEquals(
            "심박 로그 설정(0x16): 쓰기 실패 — 다음 동기화에서 다시 시도합니다 (다른 이력 동기화는 계속)",
            HrLogIntervalPolicy.writeFailedMessage()
        )
        assertEquals(
            "0x16 심박 간격: 5분 요청을 보냈지만 재조회 응답 없음 — 반영 여부는 다음 동기화에서 확인",
            HrLogIntervalPolicy.confirmUnavailableMessage(5)
        )
        assertTrue(HrLogIntervalPolicy.responseMissingMessage().contains("응답 없음"))
        assertTrue(HrLogIntervalPolicy.responseMissingMessage().contains("0x16"))
        assertTrue(HrLogIntervalPolicy.writeFailedMessage().contains("다른 이력 동기화는 계속"))
    }

    @Test
    fun statusAfterNoData_reportsFinalSettingsState() {
        assertEquals(HrLogIntervalPolicy.responseMissingMessage(), HrLogIntervalPolicy.statusAfterNoData(null))
        assertEquals(
            "심박 로그 설정(0x16): 기록 켜짐 · 간격 5분 — 링은 저장 중이고 어제 밤 기록이 아직 없거나 비어 있음",
            HrLogIntervalPolicy.statusAfterNoData(HrLogSettings(true, 5))
        )
        val off = HrLogIntervalPolicy.statusAfterNoData(HrLogSettings(false, 30))
        assertTrue(off.contains("기록 꺼짐 · 간격 30분"))
        assertTrue(off.contains("0x16 쓰기를 받지 않을 수 있음"))
    }

    // ---------------------------------------------------------------------
    // 6) 실기 2026-12-29 아침 시나리오 — 켜짐 · 30분 → 기본 5분 선택
    // ---------------------------------------------------------------------

    @Test
    fun realScenario_ringOn30min_withFiveMinuteDefault_writesOnceThenSkips() {
        // 2026-12-29 00:00~06:00 0x15 13개 = 360분 ÷ 30분 + 1 → 링의 0x16 은 켜짐 · 30분
        val current = HrLogSettings(enabled = true, intervalMinutes = 30, extra = extra5001)
        // 새 설치·키 없음 → 기본 5분 (v8.9 기본값)
        val choice = HrLogIntervalChoice.fromStoredName(null)
        assertEquals(HrLogIntervalChoice.FIVE, choice)

        val action = HrLogIntervalPolicy.plan(current, choice)
        assertTrue(action is HrLogIntervalAction.Write)
        action as HrLogIntervalAction.Write
        assertEquals(5, action.targetIntervalMinutes)
        assertEquals("심박 로그 설정(0x16): 30분 → 5분 쓰기", action.message)

        val packet = ColmiHealth.hrLogSettingsWritePacket(current, enabled = true, intervalMinutes = action.targetIntervalMinutes)
        assertEquals("16 02 01 05 05 00 00 01 00 00 00 00 00 00 00 24", hexOf(packet))

        // 링이 받아 5분으로 보고 → 반영 확인 로그
        val after = ColmiHealth.parseHrLogSettings(
            hex("16 01 01 05 05 00 00 01 00 00 00 00 00 00 00 00")
        )!!
        assertTrue(after.enabled)
        assertEquals(5, after.intervalMinutes)
        assertEquals("0x16 심박 간격: 30분 → 5분 반영 확인", HrLogIntervalPolicy.appliedMessage(current, after))

        // 다음 동기화에서 같은 5분 → 불필요한 쓰기 생략
        val next = HrLogIntervalPolicy.plan(after, choice)
        assertTrue(next is HrLogIntervalAction.Skip)
        assertFalse(next is HrLogIntervalAction.Write)

        // 사용자가 10분으로 바꾸면 다음 동기화에서 5분 → 10분 쓰기
        val toTen = HrLogIntervalPolicy.plan(after, HrLogIntervalChoice.TEN) as HrLogIntervalAction.Write
        assertEquals(10, toTen.targetIntervalMinutes)
        assertEquals("심박 로그 설정(0x16): 5분 → 10분 쓰기", toTen.message)
    }
}
