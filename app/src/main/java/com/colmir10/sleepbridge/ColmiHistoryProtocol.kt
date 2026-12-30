/*
 * 콜미 R10 저장 이력 프로토콜 (v4) — 공개 저장소에서 배선 형식이 확인된 것만 구현한다.
 * Android API를 쓰지 않는 순수 Kotlin 이라 JVM 단위 테스트로 검증한다.
 *
 * ── Big Data 채널 (서비스 de5bf728…, 쓰기 de5bf72a…, 알림 de5bf729…) ──────────────
 *   프레임:  BC <type> <len LE16> <crc16 LE16> <payload…>   (전체 길이 = 6 + len)
 *   CRC-16/MODBUS (poly 0xA001, init 0xFFFF) 를 payload 에만 계산해 LE 로 싣는다.
 *   - 수면 0x27 : payload = <세션 수 u8> { <daysAgo u8> <dayBytes u8> <start분 u16> <end분 u16>
 *                                          (<단계 u8> <분 u8>)* }  (5분 슬롯, 2=가벼움 3=깊음 4=REM 5=깨어있음)
 *                 (Gadgetbridge ColmiR0xPacketHandler.historicalSleep / ha-colmi-ble sleep.py — R09 실측)
 *   - 체온 0x25 : payload = <daysAgo u8> <슬롯분 u8=30> <48개 raw> ; °C = raw / 10 + 20 (raw 0 = 없음)
 *                 (ha-colmi-ble temperature.py — R09 실측: raw 0xA9 → 36.9°C)
 *   - SpO2 0x2A : payload = <daysAgo u8> <24 × (a, b)> ; a·b 는 그 시간대의 min/max(퍼센트), 0/0 = 없음
 *                 → 두 값의 평균(반올림). 어느 쪽이 min 인지는 구현마다 다르지만 평균은 같다.
 *                 (Gadgetbridge historicalSpo2 / ha-colmi-ble spo2.py / ring-set parseSpo2)
 *   요청: 1차로 ha-colmi-ble 이 R09 실측으로 확인한 "CRC 를 payload[daysAgo] 로 계산" 형식
 *         (BC type 01 00 <crc LE> <daysAgo>), 응답이 없으면 Gadgetbridge 가 쓰는
 *         BC type 01 00 FF 00 FF 형식으로 한 번 더 시도한다.
 *
 * ── 일반 명령 채널(16바이트, ColmiProtocol.makePacket) ───────────────────────────
 *   - HRV 이력 0x39 : [0x39, daysAgo LE32, 0…] 요청.
 *       응답 [0x39, 패킷번호, …]: 0xFF = 없음, 0x00 = 헤더([2]=데이터 패킷 수),
 *       1번 패킷 = [3..14] 값 12개(슬롯 0..11, [2]는 시작 슬롯=0), 2..4번 패킷 = [2..14] 값 13개
 *       (슬롯 12 + (nr-2)*13 부터). 슬롯 간격 30분, 하루 48슬롯. 4번 패킷이 마지막.
 *       (Gadgetbridge historicalHRV / ha-colmi-ble hrv_history.py — R09·R06 실측)
 *   - 심박 이력 0x15 : [0x15, 로컬자정 epoch LE32, 0…] 요청. epoch 는 UTC 가 아니라
 *       "폰 로컬 벽시계를 UTC 인 것처럼" 표현한 값 (예: KST 00:00 → 2026-12-25T00:00Z epoch).
 *       응답 [0x15, sub, …]: 0xFF = 없음, 0 = 헤더([2]=패킷 수, [3]=슬롯 간격(분, 기본 5)),
 *       sub 1 = [2..5] epoch echo + [6..14] 값 9개, sub ≥2 = [2..14] 값 13개.
 *       마지막은 sub == 패킷수-1 (오늘이면 sub 23 종료 표시도 옴).
 *       (tahnok hr.py / Gadgetbridge historicalHeartRate / ring-set RingProtocol — 실측)
 *
 * 안전: 이 파일에는 스트리밍/RAW 명령(0xA1 0x04, 0x69 type 13)이 없다. 이력 "조회"만 한다.
 */
package com.colmir10.sleepbridge

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 빅데이터(0xBC) 프레임 하나. type = 0x25/0x27/0x2A, payload = CRC 검증을 통과한 본문. */
class BigDataFrame(val type: Int, val payload: ByteArray)

/** Big Data 조회 한 번의 결과 (ColmiBleClient.readBigData 반환) */
sealed class BigDataReadOutcome {
    /** CRC 까지 통과한 완성 프레임이 하나 이상 왔다 */
    data class Frames(val frames: List<BigDataFrame>, val chunks: Int, val badCrc: Int) : BigDataReadOutcome()

    /** 조각은 왔지만 완성/CRC 통과 프레임이 없다 */
    data class Unparsed(val chunks: Int, val badCrc: Int) : BigDataReadOutcome()

    /** 링에 Big Data 서비스(de5bf728…)가 없다 */
    object NoService : BigDataReadOutcome()

    /** 응답 없음/시간 초과 */
    object Timeout : BigDataReadOutcome()

    /** 요청 쓰기 실패 */
    object WriteFailed : BigDataReadOutcome()

    /** 링크가 끊겼다 */
    object Disconnected : BigDataReadOutcome()
}

/** 일반 명령 채널(0x39/0x15)의 다중 패킷 응답 결과 */
sealed class HistoryBurst<out T> {
    data class Done<T>(val data: T) : HistoryBurst<T>()
    object NoData : HistoryBurst<Nothing>()
    object Timeout : HistoryBurst<Nothing>()
    object WriteFailed : HistoryBurst<Nothing>()
    object Disconnected : HistoryBurst<Nothing>()
}

/** HRV 이력 하루치 (30분 슬롯 48개, 0 = 값 없음) */
data class HrvHistoryDone(val values: List<Int>)

/** 심박 이력 하루치 (raw 슬롯 값들 + 슬롯 간격 분) */
data class HrHistoryDone(val rangeMinutes: Int, val values: List<Int>)

/** 수면 단계 하나 — hcStageType 은 Health Connect SleepSessionRecord.STAGE_TYPE_* 값 */
data class SleepStageData(val hcStageType: Int, val startMs: Long, val endMs: Long)

/** 수면 세션 하나 (시작/끝은 절대 epoch ms, 로컬 자정 기준으로 환산 완료) */
data class SleepSessionData(val daysAgo: Int, val startMs: Long, val endMs: Long, val stages: List<SleepStageData>)

/** SpO2 이력 한 시간대 (daysAgo 일 전, hour 시, percent %) */
data class Spo2HistorySample(val daysAgo: Int, val hour: Int, val percent: Int)

/** 체온 이력 한 슬롯 (°C) */
data class TemperatureSlotSample(val slot: Int, val celsius: Double)

/** 체온 이력 하루치 */
data class TemperatureDayData(val daysAgo: Int, val slotMinutes: Int, val samples: List<TemperatureSlotSample>)

/** HRV/심박 이력 파싱 진행 상태 */
sealed class HrvHistoryParseResult {
    object InProgress : HrvHistoryParseResult()
    object NoData : HrvHistoryParseResult()
    data class Done(val values: List<Int>) : HrvHistoryParseResult()
}

sealed class HrHistoryParseResult {
    object InProgress : HrHistoryParseResult()
    object NoData : HrHistoryParseResult()
    data class Done(val rangeMinutes: Int, val values: List<Int>) : HrHistoryParseResult()
}

object ColmiHistory {

    const val BIG_DATA_LEAD: Int = 0xBC
    const val BIG_DATA_HEADER_LEN: Int = 6

    /** 말도 안 되는 길이(손상된 헤더)로 버퍼가 잠기지 않게 하는 상한 */
    const val BIG_DATA_MAX_PAYLOAD: Int = 4096

    const val TYPE_TEMPERATURE: Int = 0x25
    const val TYPE_SLEEP: Int = 0x27
    const val TYPE_SPO2: Int = 0x2A

    const val CMD_HR_HISTORY: Int = 0x15
    const val CMD_HRV_HISTORY: Int = 0x39

    // sleep stage (wire) → Health Connect SleepSessionRecord.STAGE_TYPE_*
    const val SLEEP_STAGE_LIGHT: Int = 2
    const val SLEEP_STAGE_DEEP: Int = 3
    const val SLEEP_STAGE_REM: Int = 4
    const val SLEEP_STAGE_AWAKE: Int = 5

    const val HC_STAGE_AWAKE: Int = 1
    const val HC_STAGE_LIGHT: Int = 4
    const val HC_STAGE_DEEP: Int = 5
    const val HC_STAGE_REM: Int = 6

    const val HRV_EMPTY_PACKET: Int = 0xFF
    const val HRV_HEADER_PACKET: Int = 0x00
    const val HRV_FIRST_DATA_PACKET: Int = 0x01
    const val HRV_FALLBACK_LAST_PACKET: Int = 4
    const val HRV_SLOTS_PER_DAY: Int = 48
    const val HRV_SLOT_MINUTES: Int = 30

    /** HRV 값 유효 범위(ms) — Health Connect HeartRateVariabilityRmssdRecord 가 1..200 만 허용한다 */
    const val HRV_MIN_MS: Double = 1.0
    const val HRV_MAX_MS: Double = 200.0

    const val SPO2_BLOCK_LEN: Int = 49
    const val SPO2_SLOTS_PER_DAY: Int = 24

    const val TEMP_BLOCK_LEN: Int = 50
    const val TEMP_SLOTS_PER_DAY: Int = 48
    const val TEMP_DEFAULT_SLOT_MINUTES: Int = 30
    const val TEMP_MIN_C: Double = 30.0
    const val TEMP_MAX_C: Double = 42.0

    /** 링이 들고 있는 이력 일수 상한 — 그보다 오래된 daysAgo 는 시계 오류로 본다 */
    const val MAX_DAYS_AGO: Int = 14

    const val MIN_SLEEP_MINUTES: Int = 15
    const val MAX_SLEEP_MINUTES: Int = 24 * 60

    const val HR_DEFAULT_RANGE_MINUTES: Int = 5
    const val HR_END_PACKET_TODAY: Int = 23

    /** CRC-16/MODBUS (poly 0xA001, init 0xFFFF). "123456789" → 0x4B37 */
    fun crc16Modbus(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            for (i in 0 until 8) {
                crc = if ((crc and 0x0001) != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    /** 빅데이터 요청 프레임: BC <type> <len LE16> <crc LE16> <payload…> */
    fun buildBigDataRequest(type: Int, payload: ByteArray): ByteArray {
        val out = ByteArray(BIG_DATA_HEADER_LEN + payload.size)
        out[0] = BIG_DATA_LEAD.toByte()
        out[1] = (type and 0xFF).toByte()
        val len = payload.size
        out[2] = (len and 0xFF).toByte()
        out[3] = ((len shr 8) and 0xFF).toByte()
        val crc = crc16Modbus(payload)
        out[4] = (crc and 0xFF).toByte()
        out[5] = ((crc shr 8) and 0xFF).toByte()
        System.arraycopy(payload, 0, out, BIG_DATA_HEADER_LEN, payload.size)
        return out
    }

    /**
     * 빅데이터 요청 후보 (앞에서부터 시도).
     *  1) ha-colmi-ble(R09 실측) 형식: CRC-16/MODBUS(payload=[daysAgo]) → BC type 01 00 <crc LE> <daysAgo>
     *     예) daysAgo=2, type 0x25 → bc 25 01 00 3e 81 02
     *  2) Gadgetbridge 형식: BC type 01 00 FF 00 FF (펌웨어가 요청 CRC·날짜를 무시하는 경우 대비)
     */
    fun bigDataRequestCandidates(type: Int, daysAgo: Int = 0): List<ByteArray> {
        val primary = buildBigDataRequest(type, byteArrayOf((daysAgo and 0xFF).toByte()))
        val gadgetbridge = byteArrayOf(
            BIG_DATA_LEAD.toByte(),
            (type and 0xFF).toByte(),
            0x01,
            0x00,
            0xFF.toByte(),
            0x00,
            0xFF.toByte()
        )
        return if (primary.contentEquals(gadgetbridge)) listOf(primary) else listOf(primary, gadgetbridge)
    }

    /** HRV 이력 요청: 39 <daysAgo LE32> 0… checksum */
    fun hrvHistoryRequest(daysAgo: Int = 0): ByteArray {
        val sub = byteArrayOf(
            (daysAgo and 0xFF).toByte(),
            ((daysAgo shr 8) and 0xFF).toByte(),
            ((daysAgo shr 16) and 0xFF).toByte(),
            ((daysAgo shr 24) and 0xFF).toByte()
        )
        return ColmiProtocol.makePacket(CMD_HRV_HISTORY, sub)
    }

    /**
     * 하루의 로컬 자정을 "로컬 벽시계를 UTC 인 것처럼" 표현한 epoch 초.
     * (R10 시각 요청 규격 — ring-set RingProtocol.localWallEpoch, 2026-07-26 실기 확인)
     */
    fun localWallMidnightEpochSec(date: LocalDate): Long =
        date.atStartOfDay(ZoneOffset.UTC).toEpochSecond()

    /** 심박 이력 요청: 15 <epoch LE32> 0… checksum (date = 폰 로컬 날짜) */
    fun hrHistoryRequest(date: LocalDate): ByteArray =
        hrHistoryRequestByEpochSec(localWallMidnightEpochSec(date))

    fun hrHistoryRequestByEpochSec(epochSec: Long): ByteArray {
        val sub = byteArrayOf(
            (epochSec and 0xFF).toByte(),
            ((epochSec shr 8) and 0xFF).toByte(),
            ((epochSec shr 16) and 0xFF).toByte(),
            ((epochSec shr 24) and 0xFF).toByte()
        )
        return ColmiProtocol.makePacket(CMD_HR_HISTORY, sub)
    }

    /** 로그용 hex 미리보기 (앞 max 바이트 + 남은 길이) */
    fun hexPreview(bytes: ByteArray, max: Int = 40): String {
        val n = minOf(bytes.size, max)
        val sb = StringBuilder(n * 3)
        for (i in 0 until n) {
            if (i > 0) sb.append(' ')
            sb.append(String.format("%02x", bytes[i].toInt() and 0xFF))
        }
        if (bytes.size > max) sb.append(" …(+").append(bytes.size - max).append("B)")
        return sb.toString()
    }
}

/**
 * 빅데이터 프레임 재조립기.
 *
 * 링은 한 프레임(6 + len 바이트)을 여러 알림 조각으로 나눠 보낸다(기본 MTU 23 → 조각 20바이트).
 * 조각을 순서대로 feed 하면, 완성되어 CRC 까지 맞는 프레임마다 BigDataFrame 을 돌려준다.
 *  - 앞이 0xBC 가 아니면 다음 0xBC 까지 버리고 재동기화
 *  - 길이가 BIG_DATA_MAX_PAYLOAD 보다 크면 손상된 헤더로 보고 첫 바이트만 버리고 재동기화
 *  - CRC 가 틀린 프레임은 버리고 badCrcFrames 를 올린다 (버퍼가 잠기지 않게)
 */
class BigDataReassembler {

    private var buf: ByteArray = ByteArray(0)

    var badCrcFrames: Int = 0
        private set

    var droppedBytes: Int = 0
        private set

    fun reset() {
        buf = ByteArray(0)
    }

    fun feed(chunk: ByteArray): List<BigDataFrame> {
        if (chunk.isEmpty()) return emptyList()
        val merged = ByteArray(buf.size + chunk.size)
        System.arraycopy(buf, 0, merged, 0, buf.size)
        System.arraycopy(chunk, 0, merged, buf.size, chunk.size)
        buf = merged

        val out = ArrayList<BigDataFrame>()
        while (true) {
            if (buf.size < ColmiHistory.BIG_DATA_HEADER_LEN) break
            if ((buf[0].toInt() and 0xFF) != ColmiHistory.BIG_DATA_LEAD) {
                val next = indexOfLead(buf, 1)
                if (next < 0) {
                    droppedBytes += buf.size
                    buf = ByteArray(0)
                    break
                }
                droppedBytes += next
                buf = buf.copyOfRange(next, buf.size)
                continue
            }
            val len = (buf[2].toInt() and 0xFF) or ((buf[3].toInt() and 0xFF) shl 8)
            if (len > ColmiHistory.BIG_DATA_MAX_PAYLOAD) {
                // 손상된 길이 — 이 0xBC 를 버리고 다음 0xBC 부터 다시 찾는다
                val next = indexOfLead(buf, 1)
                if (next < 0) {
                    droppedBytes += buf.size
                    buf = ByteArray(0)
                    break
                }
                droppedBytes += next
                buf = buf.copyOfRange(next, buf.size)
                continue
            }
            val total = ColmiHistory.BIG_DATA_HEADER_LEN + len
            if (buf.size < total) break

            val type = buf[1].toInt() and 0xFF
            val payload = buf.copyOfRange(ColmiHistory.BIG_DATA_HEADER_LEN, total)
            val expected = (buf[4].toInt() and 0xFF) or ((buf[5].toInt() and 0xFF) shl 8)
            if (expected == ColmiHistory.crc16Modbus(payload)) {
                out.add(BigDataFrame(type, payload))
            } else {
                badCrcFrames += 1
            }
            buf = buf.copyOfRange(total, buf.size)
        }
        return out
    }

    private fun indexOfLead(b: ByteArray, from: Int): Int {
        for (i in from until b.size) {
            if ((b[i].toInt() and 0xFF) == ColmiHistory.BIG_DATA_LEAD) return i
        }
        return -1
    }
}

/** 빅데이터 0x27 수면 이력 파서 (payload 만 — BC 헤더/CRC 제외) */
object SleepHistoryParser {

    fun hcStageType(wireStage: Int): Int? = when (wireStage) {
        ColmiHistory.SLEEP_STAGE_LIGHT -> ColmiHistory.HC_STAGE_LIGHT
        ColmiHistory.SLEEP_STAGE_DEEP -> ColmiHistory.HC_STAGE_DEEP
        ColmiHistory.SLEEP_STAGE_REM -> ColmiHistory.HC_STAGE_REM
        ColmiHistory.SLEEP_STAGE_AWAKE -> ColmiHistory.HC_STAGE_AWAKE
        else -> null
    }

    /**
     * payload: <세션 수 u8> { <daysAgo u8> <dayBytes u8> <start분 u16 LE> <end분 u16 LE>
     *                         (<단계 u8> <분 u8>)* }
     * start분 > end분 이면 자정 전에 시작한 밤 → 시작을 하루 전으로 잡는다.
     * 단계는 세션 시작부터 분을 누적해 이어 붙이고, 세션 끝을 넘는 부분은 잘라낸다.
     */
    fun parse(payload: ByteArray, zone: ZoneId, today: LocalDate): List<SleepSessionData> {
        if (payload.isEmpty()) return emptyList()
        val days = payload[0].toInt() and 0xFF
        if (days == 0) return emptyList()

        val out = ArrayList<SleepSessionData>()
        var index = 1
        for (d in 0 until days) {
            if (index + 6 > payload.size) break
            val daysAgo = payload[index].toInt() and 0xFF
            val dayBytes = payload[index + 1].toInt() and 0xFF
            if (dayBytes < 4) break
            val startMin = readU16Le(payload, index + 2)
            val endMin = readU16Le(payload, index + 4)
            val recordEnd = minOf(index + 2 + dayBytes, payload.size)
            val stagesStart = index + 6
            val nextIndex = index + 2 + dayBytes

            if (daysAgo <= ColmiHistory.MAX_DAYS_AGO && startMin <= 1440 && endMin <= 1440) {
                val baseDate = today.minusDays(daysAgo.toLong())
                val startDate = if (startMin > endMin) baseDate.minusDays(1) else baseDate
                val baseStartMs = baseDate.atStartOfDay(zone).toInstant().toEpochMilli()
                val startMs = startDate.atStartOfDay(zone).toInstant().toEpochMilli() + startMin * 60_000L
                val endMs = baseStartMs + endMin * 60_000L
                val durationMin = (endMs - startMs) / 60_000L
                if (durationMin >= ColmiHistory.MIN_SLEEP_MINUTES && durationMin <= ColmiHistory.MAX_SLEEP_MINUTES) {
                    val stages = ArrayList<SleepStageData>()
                    var cursor = stagesStart
                    var clock = startMs
                    while (cursor + 1 < recordEnd) {
                        val wireType = payload[cursor].toInt() and 0xFF
                        val minutes = payload[cursor + 1].toInt() and 0xFF
                        cursor += 2
                        val hcType = hcStageType(wireType)
                        if (hcType == null || minutes <= 0) continue
                        if (clock >= endMs) break
                        val stageEnd = minOf(clock + minutes * 60_000L, endMs)
                        if (stageEnd > clock) {
                            stages.add(SleepStageData(hcType, clock, stageEnd))
                            clock = stageEnd
                        }
                    }
                    if (stages.isNotEmpty()) {
                        out.add(SleepSessionData(daysAgo, startMs, endMs, stages))
                    }
                }
            }
            if (nextIndex <= index) break
            index = nextIndex
        }
        return out
    }
}

/** 빅데이터 0x2A SpO2 이력 파서 (49바이트 = 하루 블록) */
object Spo2HistoryParser {

    fun parse(payload: ByteArray): List<Spo2HistorySample> {
        val out = ArrayList<Spo2HistorySample>()
        var base = 0
        while (base + ColmiHistory.SPO2_BLOCK_LEN <= payload.size) {
            val daysAgo = payload[base].toInt() and 0xFF
            if (daysAgo <= ColmiHistory.MAX_DAYS_AGO) {
                for (hour in 0 until ColmiHistory.SPO2_SLOTS_PER_DAY) {
                    val a = payload[base + 1 + hour * 2].toInt() and 0xFF
                    val b = payload[base + 2 + hour * 2].toInt() and 0xFF
                    if (a == 0 && b == 0) continue
                    val percent = when {
                        a > 0 && b > 0 -> Math.round((a + b) / 2.0).toInt()
                        a > 0 -> a
                        else -> b
                    }
                    if (ColmiHealth.isValidSpo2(percent)) {
                        out.add(Spo2HistorySample(daysAgo, hour, percent))
                    }
                }
            }
            base += ColmiHistory.SPO2_BLOCK_LEN
        }
        return out
    }
}

/** 빅데이터 0x25 체온 이력 파서 (50바이트 = 하루 블록) */
object TemperatureHistoryParser {

    /** 링의 체온 인코딩: °C = raw / 10 + 20 (raw 0 = 값 없음) */
    fun rawToCelsius(raw: Int): Double = raw / 10.0 + 20.0

    fun parse(payload: ByteArray): List<TemperatureDayData> {
        val out = ArrayList<TemperatureDayData>()
        var base = 0
        while (base + ColmiHistory.TEMP_BLOCK_LEN <= payload.size) {
            val daysAgo = payload[base].toInt() and 0xFF
            val step = payload[base + 1].toInt() and 0xFF
            if (daysAgo <= ColmiHistory.MAX_DAYS_AGO) {
                val slotMinutes = if (step in 1..120) step else ColmiHistory.TEMP_DEFAULT_SLOT_MINUTES
                val samples = ArrayList<TemperatureSlotSample>()
                for (slot in 0 until ColmiHistory.TEMP_SLOTS_PER_DAY) {
                    val raw = payload[base + 2 + slot].toInt() and 0xFF
                    if (raw == 0) continue
                    val c = rawToCelsius(raw)
                    if (c >= ColmiHistory.TEMP_MIN_C && c <= ColmiHistory.TEMP_MAX_C) {
                        samples.add(TemperatureSlotSample(slot, c))
                    }
                }
                out.add(TemperatureDayData(daysAgo, slotMinutes, samples))
            }
            base += ColmiHistory.TEMP_BLOCK_LEN
        }
        return out
    }
}

/**
 * HRV 이력(0x39) 응답 파서 — 상태 있음(버스트 하나 동안 순서대로 먹인다).
 *
 *  - [1] = 0xFF → NoData
 *  - [1] = 0x00 → 헤더: [2] = 데이터 패킷 수 (0이면 NoData)
 *  - [1] = 0x01 → [3..14] 값 12개 (슬롯 0..11)
 *  - [1] = 2..4 → [2..14] 값 13개 (슬롯 12 + (nr-2)*13 부터)
 *  - 마지막: nr ≥ 패킷 수 (헤더 값이 1..4 밖이면 4)
 */
class HrvHistoryParser {

    private val slots = IntArray(ColmiHistory.HRV_SLOTS_PER_DAY)
    private var totalPackets = 0

    fun reset() {
        slots.fill(0)
        totalPackets = 0
    }

    fun parse(packet: ByteArray): HrvHistoryParseResult {
        if (packet.size < 3) return HrvHistoryParseResult.InProgress
        if ((packet[0].toInt() and 0xFF) != ColmiHistory.CMD_HRV_HISTORY) return HrvHistoryParseResult.InProgress
        val nr = packet[1].toInt() and 0xFF

        if (nr == ColmiHistory.HRV_EMPTY_PACKET) {
            reset()
            return HrvHistoryParseResult.NoData
        }
        if (nr == ColmiHistory.HRV_HEADER_PACKET) {
            reset()
            totalPackets = packet[2].toInt() and 0xFF
            if (totalPackets == 0) return HrvHistoryParseResult.NoData
            return HrvHistoryParseResult.InProgress
        }

        val end = minOf(packet.size, ColmiProtocol.PACKET_LEN)
        if (nr == ColmiHistory.HRV_FIRST_DATA_PACKET) {
            for (i in 0 until 12) {
                val idx = 3 + i
                if (idx < end) slots[i] = packet[idx].toInt() and 0xFF
            }
        } else {
            val base = 12 + (nr - 2) * 13
            for (i in 0 until 13) {
                val idx = 2 + i
                if (idx < end) {
                    val slot = base + i
                    if (slot in 0 until ColmiHistory.HRV_SLOTS_PER_DAY) {
                        slots[slot] = packet[idx].toInt() and 0xFF
                    }
                }
            }
        }

        val last = if (totalPackets in 1..ColmiHistory.HRV_FALLBACK_LAST_PACKET) {
            totalPackets
        } else {
            ColmiHistory.HRV_FALLBACK_LAST_PACKET
        }
        if (nr >= last) {
            val out = slots.toList()
            reset()
            return HrvHistoryParseResult.Done(out)
        }
        return HrvHistoryParseResult.InProgress
    }
}

/**
 * 심박 이력(0x15) 응답 파서 — 상태 있음.
 *
 *  - [1] = 0xFF → NoData
 *  - [1] = 0x00 → 헤더: [2] = 패킷 수, [3] = 슬롯 간격(분)
 *  - [1] = 0x01 → [6..14] 값 9개
 *  - [1] ≥ 0x02 → [2..14] 값 13개
 *  - 마지막: sub ≥ 패킷 수-1, 또는 오늘 로그의 종료 표시 sub 23
 *  - 값 0 = 그 슬롯에 측정 없음 (거르는 건 매핑 단계에서)
 */
class HrHistoryParser {

    private val values = ArrayList<Int>()
    private var totalPackets = 0
    private var rangeMinutes = ColmiHistory.HR_DEFAULT_RANGE_MINUTES
    private var headerSeen = false

    fun reset() {
        values.clear()
        totalPackets = 0
        rangeMinutes = ColmiHistory.HR_DEFAULT_RANGE_MINUTES
        headerSeen = false
    }

    fun parse(packet: ByteArray): HrHistoryParseResult {
        if (packet.size < 3) return HrHistoryParseResult.InProgress
        if ((packet[0].toInt() and 0xFF) != ColmiHistory.CMD_HR_HISTORY) return HrHistoryParseResult.InProgress
        val sub = packet[1].toInt() and 0xFF
        val end = minOf(packet.size, ColmiProtocol.PACKET_LEN) - 1 // 마지막 바이트는 checksum

        if (sub == 0xFF) {
            reset()
            return HrHistoryParseResult.NoData
        }
        if (sub == ColmiHistory.HR_END_PACKET_TODAY) {
            if (headerSeen || values.isNotEmpty()) return finish()
            return HrHistoryParseResult.InProgress
        }
        if (sub == 0) {
            reset()
            headerSeen = true
            totalPackets = packet[2].toInt() and 0xFF
            val r = if (packet.size > 3) packet[3].toInt() and 0xFF else 0
            rangeMinutes = if (r in 1..1440) r else ColmiHistory.HR_DEFAULT_RANGE_MINUTES
            return HrHistoryParseResult.InProgress
        }
        if (sub == 1) {
            for (i in 6 until minOf(end, 15)) values.add(packet[i].toInt() and 0xFF)
        } else {
            for (i in 2 until minOf(end, 15)) values.add(packet[i].toInt() and 0xFF)
        }
        if (totalPackets > 0 && sub >= totalPackets - 1) return finish()
        return HrHistoryParseResult.InProgress
    }

    private fun finish(): HrHistoryParseResult {
        val out = HrHistoryParseResult.Done(rangeMinutes, values.toList())
        reset()
        return out
    }
}

/** 리틀엔디언 u16 읽기 (파서 공용) */
internal fun readU16Le(b: ByteArray, off: Int): Int =
    (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
