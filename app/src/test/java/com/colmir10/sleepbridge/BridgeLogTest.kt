package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * v7: 로그 화면(LogActivity)이 공유하는 BridgeLog 버퍼 단위 테스트.
 *  - 300줄 제한 · HH:mm:ss 타임스탬프 접두어 · clear() · setStatus()
 */
class BridgeLogTest {

    @Before
    fun setUp() {
        BridgeLog.clear()
    }

    @Test
    fun log_appendsTimestampedLines() {
        BridgeLog.log("첫 줄")
        BridgeLog.log("둘째 줄")
        val lines = BridgeLog.lines.value
        assertEquals(2, lines.size)
        assertTrue(lines[0], lines[0].matches(Regex("^\\d{2}:\\d{2}:\\d{2}  첫 줄$")))
        assertTrue(lines[1].endsWith("  둘째 줄"))
    }

    @Test
    fun log_keepsOnlyLast300Lines() {
        repeat(305) { index -> BridgeLog.log("줄 $index") }
        val lines = BridgeLog.lines.value
        assertEquals(300, lines.size)
        assertTrue(lines.first().endsWith("  줄 5"))
        assertTrue(lines.last().endsWith("  줄 304"))
    }

    @Test
    fun clear_emptiesBuffer() {
        BridgeLog.log("a")
        BridgeLog.log("b")
        BridgeLog.clear()
        assertTrue(BridgeLog.lines.value.isEmpty())
    }

    @Test
    fun setStatus_updatesStatusFlow() {
        BridgeLog.setStatus("스마트 알람 감시 중 · 목표 06:25")
        assertEquals("스마트 알람 감시 중 · 목표 06:25", BridgeLog.status.value)
    }
}
