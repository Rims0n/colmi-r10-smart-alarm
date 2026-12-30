/*
 * Colmi R10 BLE 프로토콜 — 가속도(움직임) 부분은 검증된 최소 범위만 구현한다.
 *
 * 이 파일의 가속도 폴링은 0xA1 0x03 "단발 요청-응답 폴링"(요청 1회 → 가속도 1샘플 응답)만 사용한다.
 * 같은 상수·패킷·파싱은 워크스페이스의 colmi-r10-smart-alarm/colmi_r10_alarm.py 와 동일하다.
 *
 * v3에서 추가한 배터리(0x03)·실시간 심박/SpO2(0x69 type 1/3, 0x1E)·걸음(0x43)은
 * ColmiHealthProtocol.kt (ColmiHealth)에 따로 정의되어 있다.
 * v4의 저장 이력(수면 0x27 · 체온 0x25 · SpO2 이력 0x2A · HRV 0x39 · 심박 0x15)은
 * ColmiHistoryProtocol.kt (ColmiHistory)에 따로 정의되어 있다.
 *
 * v8.6: 실험적 RAW 가속도 스트림 (`0xA1 0x04 0x04` 시작) — 사용자가 `설정 · 권한` 탭 맨 아래 `진단 · 테스트` 섹션(v9.0)에서 직접 켜고 끄는 토글.
 * v8.7: 2026-12-28 실기에서 스트림 뒤 링이 `GATT 상태 147`로 멈춘 것이 확인되어 **기본 OFF** (키·값은 그대로).
 *  - 시작: `A1 04 04` → 링이 `A1 01/02/03/05` 를 1 Hz로 푸시한다.
 *    근거: ha-colmi-ble `colmi_codec/motion.py` `get_raw_start_packet()` (= `A1 04 04`) · 같은 저장소
 *    `testdata/r10-variant-orviwan.jsonl` (`# variant: orviwan A1 04 04 push mode`, `# start_frame: a10404…a9`).
 *  - 정지: R10/R11/R12 는 `A1 02`(R02/R06/R07 정지 프레임) 또는 `69 06 04` 를 받으면 링이 웨지된다
 *    (LED 고정 · BLE 불통 · 충전까지 복구 불가 — ha-colmi-ble v0.7.2 필드 보고 2026-12-13,
 *    `const.py` `needs_reboot_on_motion_stop`). 그래서 R10 에서는 정지 프레임(`A1 02`)을 **보내지 않고**
 *    연결이 살아 있을 때 재부팅 `08 01`(ha-colmi-ble `colmi_codec/reboot.py` `REBOOT_PACKET`,
 *    `api.py` `_confirm_motion_stopped` 의 R10/R11/R12 경로)을 best-effort 로 보내 스트림을 끝낸다.
 *    `RAW_STREAM_STOP_A1_02` 는 참고용 상수로만 남긴다 (전송하지 않음).
 *  - 0x69 type-13 (시간제한 RAW 스트림): R10/R11/R12는 ~15초에 1패킷만 온다는 필드 보고(2026-12-10) — 계속 제외.
 */
package com.colmir10.sleepbridge

import java.util.UUID
import kotlin.math.sqrt

/** 0xA1 0x03 응답에서 디코딩한 가속도 1샘플. 각 축 단위는 g, 크기는 m/s² 로도 제공한다. */
data class AccelSample(
    val xG: Double,
    val yG: Double,
    val zG: Double
) {
    val magnitudeG: Double get() = sqrt(xG * xG + yG * yG + zG * zG)

    /** 가속도 크기 단위: m/s² */
    val magnitudeMs2: Float get() = (magnitudeG * ColmiProtocol.STANDARD_GRAVITY).toFloat()
}

object ColmiProtocol {

    // Colmi 커스텀 UART 서비스 (서비스 UUID만 FFF0)
    val SERVICE_UUID: UUID = UUID.fromString("6E40FFF0-B5A3-F393-E0A9-E50E24DCCA9E")
    val RX_CHARACTERISTIC_UUID: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E") // write: 링으로 요청
    val TX_CHARACTERISTIC_UUID: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E") // notify: 링에서 응답

    // v4: Big Data 채널 (수면 0x27 · 체온 0x25 · SpO2 이력 0x2A) — 서비스 de5bf728…
    //  write(de5bf72a…) 로 0xBC 요청 프레임을 보내고 notify(de5bf729…) 로 조각 응답을 받는다.
    //  (Gadgetbridge ColmiR0xConstants, ha-colmi-ble const.py, openring bigData.ts — 실기 확인)
    val BIG_DATA_SERVICE_UUID: UUID = UUID.fromString("DE5BF728-D711-4E47-AF26-65E3012A5DC7")
    val BIG_DATA_WRITE_CHARACTERISTIC_UUID: UUID = UUID.fromString("DE5BF72A-D711-4E47-AF26-65E3012A5DC7")
    val BIG_DATA_NOTIFY_CHARACTERISTIC_UUID: UUID = UUID.fromString("DE5BF729-D711-4E47-AF26-65E3012A5DC7")

    const val PACKET_LEN: Int = 16
    const val CMD_RAW_SENSOR: Int = 0xA1
    const val SUBTYPE_ACCELEROMETER: Int = 0x03

    // v8.6: RAW 가속도 스트림 · 재부팅
    /** `0xA1` subtype 0x04 (RAW 스트림 켜기 프레임의 두 번째 바이트) — A1 04 04 */
    const val SUBTYPE_RAW_STREAM_ON: Int = 0x04
    /** `0xA1` subtype 0x02 (R02/R06/R07 정지 프레임) — R10/R11/R12 에서는 웨지 유발, 전송하지 않음 */
    const val SUBTYPE_RAW_STREAM_OFF: Int = 0x02
    /** 재부팅 명령 `0x08` (ha-colmi-ble reboot.py) — R10/R11/R12 RAW 스트림의 유일한 소프트웨어 정지 경로 */
    const val CMD_REBOOT: Int = 0x08

    /** v8.6: RAW 스트림 시작 `A1 04 04` — a1 04 04 00*12 a9 (ha-colmi-ble motion.get_raw_start_packet, orviwan) */
    val RAW_STREAM_START: ByteArray =
        makePacket(CMD_RAW_SENSOR, byteArrayOf(SUBTYPE_RAW_STREAM_ON.toByte(), SUBTYPE_RAW_STREAM_ON.toByte()))

    /** v8.6: 참고용 — `A1 02` 정지 프레임(a1 02 00*13 a3). R10/R11/R12 에서 링을 웨지시키므로 전송하지 않는다 */
    val RAW_STREAM_STOP_A1_02: ByteArray =
        makePacket(CMD_RAW_SENSOR, byteArrayOf(SUBTYPE_RAW_STREAM_OFF.toByte()))

    /** v8.6: 재부팅 `08 01` — 08 01 00*12 09 (ha-colmi-ble reboot.REBOOT_PACKET). R10 RAW 스트림 정지(재부팅)용 */
    val REBOOT_PACKET: ByteArray =
        makePacket(CMD_REBOOT, byteArrayOf(0x01))

    /** 12비트 signed 원값 ±2048 → ±4g. g = raw / 512.0 */
    const val ACCEL_SCALE: Double = 512.0
    const val STANDARD_GRAVITY: Double = 9.80665

    // R10 특성 대응 (유휴 후 연결 20~40초, ~20~40초마다 링크 끊김, 연결 1개만 허용)
    const val CONNECT_TIMEOUT_MS: Long = 45_000L
    const val POLL_INTERVAL_MS: Long = 120L
    const val RESPONSE_TIMEOUT_MS: Long = 1_000L
    const val MISS_LIMIT: Int = 10
    const val BACKOFF_INITIAL_MS: Long = 1_500L
    const val BACKOFF_MAX_MS: Long = 15_000L

    /** 패킷 앞 15바이트의 합 & 0xFF. (생성 시 마지막 바이트는 0이므로 전체 합과 같다) */
    fun computeChecksum(packet: ByteArray): Int {
        var sum = 0
        val n = minOf(PACKET_LEN - 1, packet.size)
        for (i in 0 until n) {
            sum += packet[i].toInt() and 0xFF
        }
        return sum and 0xFF
    }

    /** 16바이트 패킷 생성. packet[15] = sum(packet[0..14]) & 0xFF */
    fun makePacket(command: Int, subData: ByteArray = ByteArray(0)): ByteArray {
        require(command in 0..0xFF) { "command must be 0..255" }
        require(subData.size <= PACKET_LEN - 2) { "sub_data must be at most 14 bytes" }
        val packet = ByteArray(PACKET_LEN)
        packet[0] = (command and 0xFF).toByte()
        System.arraycopy(subData, 0, packet, 1, subData.size)
        packet[PACKET_LEN - 1] = computeChecksum(packet).toByte()
        return packet
    }

    /** 16바이트 패킷의 마지막 바이트가 앞 15바이트 합 & 0xFF 인지. */
    fun verifyChecksum(packet: ByteArray): Boolean {
        if (packet.size != PACKET_LEN) return false
        return (packet[PACKET_LEN - 1].toInt() and 0xFF) == computeChecksum(packet)
    }

    /** 0xA1 0x03 요청 패킷: A1 03 00*13 A4 */
    val RAW_SENSOR_REQUEST: ByteArray =
        makePacket(CMD_RAW_SENSOR, byteArrayOf(SUBTYPE_ACCELEROMETER.toByte()))

    /** 12비트 signed 값 해석 (0x800 이상이면 음수). */
    fun toInt12(value: Int): Int {
        val v = value and 0xFFF
        return if (v and 0x800 != 0) v - 4096 else v
    }

    /**
     * `0xA1 0x03` 패킷을 가속도 1샘플로 디코딩. 아니면 null.
     *
     * v8.6: 이 파서는 `A1 04 04` RAW 스트림이 1 Hz로 **푸시**하는 `A1 03` 패킷에도 그대로 쓴다
     * (ha-colmi-ble `testdata/r10-variant-orviwan.jsonl` 의 푸시 패킷과 단발 폴링 응답의 레이아웃이 같다).
     *
     * 응답 레이아웃: [0]=0xA1, [1]=0x03,
     *   Y = int12(d[2] << 4 | d[3] & 0x0F)
     *   Z = int12(d[4] << 4 | d[5] & 0x0F)
     *   X = int12(d[6] << 4 | d[7] & 0x0F)
     *
     * python 구현과 같이 헤더와 최소 길이만 확인한다(응답 체크섬은 재검증하지 않음).
     */
    fun parseAccelerometer(packet: ByteArray): AccelSample? {
        if (packet.size < 8) return null
        if ((packet[0].toInt() and 0xFF) != CMD_RAW_SENSOR) return null
        if ((packet[1].toInt() and 0xFF) != SUBTYPE_ACCELEROMETER) return null

        val rawY = toInt12(((packet[2].toInt() and 0xFF) shl 4) or (packet[3].toInt() and 0x0F))
        val rawZ = toInt12(((packet[4].toInt() and 0xFF) shl 4) or (packet[5].toInt() and 0x0F))
        val rawX = toInt12(((packet[6].toInt() and 0xFF) shl 4) or (packet[7].toInt() and 0x0F))

        return AccelSample(
            xG = rawX / ACCEL_SCALE,
            yG = rawY / ACCEL_SCALE,
            zG = rawZ / ACCEL_SCALE
        )
    }

    /** 테스트/시뮬레이션용: raw 12비트 값을 0xA1 0x03 응답 패킷으로 조립 (python pack_accelerometer과 동일). */
    fun packAccelerometer(xRaw: Int, yRaw: Int, zRaw: Int): ByteArray {
        val packet = ByteArray(PACKET_LEN)
        packet[0] = CMD_RAW_SENSOR.toByte()
        packet[1] = SUBTYPE_ACCELEROMETER.toByte()
        val raws = intArrayOf(yRaw, zRaw, xRaw)
        for (i in raws.indices) {
            val raw = raws[i] and 0xFFF
            val base = 2 + i * 2
            packet[base] = ((raw shr 4) and 0xFF).toByte()
            packet[base + 1] = (raw and 0x0F).toByte()
        }
        packet[PACKET_LEN - 1] = computeChecksum(packet).toByte()
        return packet
    }
}
