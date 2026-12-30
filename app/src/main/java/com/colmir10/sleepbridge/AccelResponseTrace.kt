package com.colmir10.sleepbridge

import java.util.Locale

/**
 * v8.5: `0xA1` 원시 센서 응답 추적기 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 * 2026-12-28 실기 로그에서 `0xA1 0x03` 폴링 응답이 15분 내내 `9.54 m/s² · 고유 1개 · σ3축 0.000`
 * 으로 완전히 고정돼 있었다(2026-12-27 은 `9.99 m/s²`). 파서 레이아웃(Y/Z/X 12비트, g=raw/512)은
 * 공개 자료(ATC RF03 Writer · CitizenOneX · orviwan · ringlab)와 일치하고, ha-colmi-ble이 실제
 * R10에서 캡처한 RAW 스트림(testdata/r10-variant-*.jsonl)의 `A1 0x03` 패킷을 같은 파서로 풀면
 * 1 Hz로 값이 계속 변한다. 즉 링은 `0xA1 0x03` **단발 폴링**에는 마지막 캐시 벡터만 돌려주고,
 * 실시간 값은 `A1 04 04` RAW 스트림을 켜야 푸시로 온다 — 다만 R10/R11/R12는 그 스트림을 끝낼 때
 * 링이 웨지된다는 필드 보고가 있어 자동으로 켜지 않는다.
 *
 * 그래서 다음 실기 로그에서 바로 판단할 수 있도록 **첫 2개의 `0xA1 0x03` 응답 원본 hex** 와
 * 서로 다른 축값 조합 수(고유 수), 그리고 `0xA1` 의 다른 subtype(0x01/0x02/0x05 등)이 오는지까지
 * 한 곳에 기록한다.
 */
class AccelResponseTrace(
    private val maxFirstHex: Int = 2,
    private val maxHexBytes: Int = 16
) {
    /** 받은 0xA1 패킷 전체 수 (모든 subtype) */
    var packetCount: Int = 0
        private set
    /** 그중 0xA1 0x03(가속도) 패킷 수 */
    var sampleCount: Int = 0
        private set
    /** 0xA1 이지만 subtype 이 0x03 이 아니거나 너무 짧아 파싱할 수 없는 패킷 수 */
    var otherSubtypeCount: Int = 0
        private set

    private val firstSamples = ArrayList<String>()
    private val uniqueAxisKeys = HashSet<String>()
    private val otherFirstHex = LinkedHashMap<Int, String>()

    /** 0xA1 0x03 응답에서 본 서로 다른 (Y,Z,X) 바이트 조합 수 — 1이면 값이 고정(프리즈) */
    val uniqueSampleCount: Int get() = uniqueAxisKeys.size

    /** 첫 `maxFirstHex` 개 `0xA1 0x03` 응답의 원본 hex */
    fun firstHexSummary(): String =
        if (firstSamples.isEmpty()) "(0xA1 0x03 응답 없음)" else firstSamples.joinToString(" | ")

    fun reset() {
        packetCount = 0
        sampleCount = 0
        otherSubtypeCount = 0
        firstSamples.clear()
        uniqueAxisKeys.clear()
        otherFirstHex.clear()
    }

    fun record(packet: ByteArray) {
        if (packet.isEmpty()) return
        if ((packet[0].toInt() and 0xFF) != ColmiProtocol.CMD_RAW_SENSOR) return
        packetCount++
        val subtype = if (packet.size >= 2) packet[1].toInt() and 0xFF else -1
        if (subtype == ColmiProtocol.SUBTYPE_ACCELEROMETER && packet.size >= 8) {
            sampleCount++
            if (firstSamples.size < maxFirstHex) {
                firstSamples.add(RealtimeFrameTrace.hexPrefix(packet, maxHexBytes))
            }
            val key = StringBuilder(12)
            for (i in 2..7) {
                key.append(String.format(Locale.US, "%02x", packet[i].toInt() and 0xFF))
            }
            uniqueAxisKeys.add(key.toString())
        } else {
            otherSubtypeCount++
            if (!otherFirstHex.containsKey(subtype)) {
                otherFirstHex[subtype] = RealtimeFrameTrace.hexPrefix(packet, maxHexBytes)
            }
        }
    }

    fun summary(): String {
        if (packetCount == 0) return "0xA1 수신 없음"
        val s = StringBuilder()
        s.append(
            String.format(
                Locale.US,
                "A1 0x03 %d개(고유 %d개)",
                sampleCount, uniqueSampleCount
            )
        )
        if (otherSubtypeCount > 0) {
            s.append(" · 기타 subtype ").append(otherSubtypeCount)
            val parts = otherFirstHex.entries.map { (sub, hex) ->
                val subLabel = if (sub >= 0) String.format(Locale.US, "0x%02X ", sub) else ""
                subLabel + hex
            }
            if (parts.isNotEmpty()) s.append(" [").append(parts.joinToString(" | ")).append("]")
        }
        return s.toString()
    }
}
