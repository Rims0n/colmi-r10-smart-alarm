/*
 * 콜미 R10 헬스 데이터 프로토콜 (v3) — 공개 저장소에서 배선 형식이 확인된 명령만 구현한다.
 *
 * 구현한 명령 (모두 16바이트 패킷, [15] = sum([0..14]) & 0xFF — ColmiProtocol.makePacket):
 *  - 배터리            0x03                     : tahnok/colmi_r02_client battery.py, DavidWAbrahams/ha-colmi-ble battery.py
 *  - 실시간 심박       0x69 type 0x01 action 1  : tahnok real_time.py, ha-colmi-ble api.py, jalmanz/ring-stats colmi.py
 *  - 실시간 SpO2       0x69 type 0x03           : tahnok real_time.py / openring / ring-stats(시작 바이트 0x01),
 *                                                 ha-colmi-ble(QRing 앱이 쓰는 시작 바이트 0x25) → 둘 다 시도
 *  - 실시간 심박 조회  0x1E [0x03]              : Puxtril colmi-docs ID 30, robinojw/openring realTimeHr.ts, ring-stats
 *  - 오늘 걸음         0x43 [day,0x0F,0x00,0x5F,0x01] : tahnok steps.py, ha-colmi-ble steps.py
 *  - v8.6 심박 로그 설정 0x16 [0x01] 조회 / [0x02, 켜짐(1)/꺼짐(2), 간격(분), extra 4바이트] 쓰기
 *    : ha-colmi-ble `colmi_codec/hr_settings.py` · robinojw/openring `hrSettings.ts` · tahnok hr_settings.py.
 *    링의 0x16 `켜짐` 바이트가 꺼짐이면 링이 주기 심박을 기록하지 않아 `0x15` 일일 심박 이력이 항상 0xFF
 *    ("no data")를 돌려준다 (ha-colmi-ble switch.py `ColmiRingHrMonitoringSwitch` 설명).
 *
 * v8.6: 0xA1 0x04 RAW 스트림은 사용자 토글로만 준비한다 (ColmiProtocol.kt 참고) — 0x69 type-13 시간제한
 * RAW 스트림은 R10/R11/R12 미지원(~15초에 1패킷, ha-colmi-ble 2026-12-10)이라 계속 제외.
 *
 * 안전/검증 문제로 의도적으로 제외한 것 (코드·상수에 넣지 않음):
 *  - 스트레스 (0x69 type 8 / 이력 0x37) — R09 실측 근거만 있음, R10 미검증. Health Connect에도 기록할 레코드가 없어 제외
 *  - 혈압·혈당·ECG·피로도·건강검진(0x69 type 2/4/5/7/9) — ring-stats 실측 결과 "계산값/HR 복사"로 판명되어 제외
 *
 * v4에서 추가한 저장 이력 (수면 0x27 · 체온 0x25 · SpO2 이력 0x2A · HRV 0x39 · 심박 0x15)은
 * ColmiHistoryProtocol.kt 에 따로 정의했다. 실시간 심박/SpO2 와 이력의 쓰임은 다르다.
 */
package com.colmir10.sleepbridge

import java.util.Locale

/** 배터리 응답 (`0x03`): [0]=0x03, [1]=% (0~100), [2]=충전 중(0/1) */
data class BatteryInfo(val level: Int, val charging: Boolean)

/**
 * v8.6: `0x16` 심박 로그(주기 측정) 설정. ha-colmi-ble `hr_settings.HeartRateLogSettings` 와 같은 레이아웃.
 *  - [0]=0x16, [1]=1, [2]=켜짐(1)/꺼짐(2), [3]=간격(분), [4..7]=추가 설정(링이 준 값을 그대로 되돌려 쓴다)
 *  - `extra` 는 R08 계열에서 startInterval/tooLow/tooHigh/mainSwitch 가 들어 있다. 0으로 덮어쓰지 말고 그대로 echo.
 */
data class HrLogSettings(
    val enabled: Boolean,
    val intervalMinutes: Int,
    val extra: List<Byte> = listOf(0, 0, 0, 0)
)

object ColmiHealth {

    const val CMD_BATTERY: Int = 0x03
    const val CMD_START_REAL_TIME: Int = 0x69
    const val CMD_STOP_REAL_TIME: Int = 0x6A
    const val CMD_REALTIME_HR_QUERY: Int = 0x1E
    /** v8.5: `0x1E` 조회에 대한 링의 실제 회신 명령 바이트 = 0x1E | 0x80 (lukr-99 ring-set `CMD_HR_POLL_RSP`) */
    const val CMD_REALTIME_HR_REPLY: Int = 0x9E
    /** v8.5: 0x9E 회신 byte[1] = 0xEE 는 "웜업 중(아직 BPM 없음)" (lukr-99 `handleLivePoll`) */
    const val RT_HR_WARMING: Int = 0xEE
    const val CMD_GET_STEP_SOMEDAY: Int = 0x43
    /** v8.6: 심박 로그(주기 측정) 설정 조회/쓰기 명령 (ha-colmi-ble hr_settings.py `CMD_HEART_RATE_LOG_SETTINGS`) */
    const val CMD_HR_LOG_SETTINGS: Int = 0x16

    /** 0x69 / 0x6A 의 데이터 종류 (Puxtril colmi-docs DataType) */
    const val RT_TYPE_HEART_RATE: Int = 0x01
    const val RT_TYPE_SPO2: Int = 0x03

    /** 0x69 시작 서브바이트: 1 = Action.Start (tahnok/openring/ring-stats), 0x25 = QRing 앱이 쓰는 값(ha-colmi-ble) */
    const val RT_ACTION_START: Int = 0x01
    const val RT_VENDOR_START: Int = 0x25

    /**
     * v8.5: QRing/Oudmon SDK의 심박 시작 패킷은 `69 01 00`(StartHeartRateReq.getSimpleReq(1))이다
     * (lukr-99 ring-set · tahnok START_HEART_RATE_PACKET). 우리는 0x01을 먼저 쓰고, 링이 아무
     * 프레임도 안 보내면 0x00으로 한 번 더 시도한다.
     */
    const val RT_HR_START_VENDOR: Int = 0x00

    /** 0x1E 실시간 심박 조회에서 앱이 보내는 type (Puxtril: "only set to 3 in app") */
    const val RT_HR_QUERY_TYPE: Int = 0x03

    /** 0x69 응답의 오류 코드 2 = "temporary error / no data yet" (ring-stats MEASURE_ERRORS) */
    const val RT_ERROR_NO_DATA_YET: Int = 2

    const val HR_MIN: Int = 25
    const val HR_MAX: Int = 250
    const val SPO2_MIN: Int = 70
    const val SPO2_MAX: Int = 100

    /** 03 00…00 03 */
    val BATTERY_REQUEST: ByteArray = ColmiProtocol.makePacket(CMD_BATTERY)

    /** 1E 03 00…00 21 */
    val REALTIME_HR_QUERY: ByteArray =
        ColmiProtocol.makePacket(CMD_REALTIME_HR_QUERY, byteArrayOf(RT_HR_QUERY_TYPE.toByte()))

    /** 0x69 시작 패킷: [0x69, type, startSubtype, 0…] */
    fun realTimeStartPacket(type: Int, startSubtype: Int): ByteArray =
        ColmiProtocol.makePacket(CMD_START_REAL_TIME, byteArrayOf(type.toByte(), startSubtype.toByte()))

    /** 0x6A 정지 패킷: [0x6A, type, 0, 0, 0…] */
    fun realTimeStopPacket(type: Int): ByteArray =
        ColmiProtocol.makePacket(CMD_STOP_REAL_TIME, byteArrayOf(type.toByte(), 0, 0))

    /** 심박 측정 시작: 69 01 01 (tahnok / ha-colmi-ble / ring-stats 모두 이 바이트를 씀) */
    fun heartRateStartPacket(): ByteArray = realTimeStartPacket(RT_TYPE_HEART_RATE, RT_ACTION_START)

    /** SpO2 측정 시작: 시작 서브바이트를 골라 보낸다 (0x25 = QRing 방식, 0x01 = tahnok 방식) */
    fun spo2StartPacket(startSubtype: Int): ByteArray = realTimeStartPacket(RT_TYPE_SPO2, startSubtype)

    /** 오늘 걸음 요청: 43 00 0F 00 5F 01 00… (dayOffset=0 → 링의 오늘) */
    fun stepsRequest(dayOffset: Int = 0): ByteArray = ColmiProtocol.makePacket(
        CMD_GET_STEP_SOMEDAY,
        byteArrayOf(dayOffset.toByte(), 0x0F, 0x00, 0x5F, 0x01)
    )

    // ---- v8.6: 0x16 심박 로그 설정 ----

    /** `16 01 00…00 17` — 심박 로그 설정 조회 (ha-colmi-ble READ_HEART_RATE_LOG_SETTINGS_PACKET) */
    val HR_LOG_SETTINGS_READ: ByteArray =
        ColmiProtocol.makePacket(CMD_HR_LOG_SETTINGS, byteArrayOf(0x01))

    /**
     * `16 02 <켜짐 1/꺼짐 2> <간격 분> <extra 4바이트 echo> …` — read-modify-write
     * (ha-colmi-ble `hr_settings_packet` · openring `hrLogSettingsPacket`).
     */
    fun hrLogSettingsWritePacket(settings: HrLogSettings, enabled: Boolean, intervalMinutes: Int): ByteArray {
        val sub = ByteArray(7)
        sub[0] = 0x02
        sub[1] = if (enabled) 1 else 2
        sub[2] = intervalMinutes.coerceIn(0, 255).toByte()
        for (i in 0 until 4) sub[3 + i] = settings.extra.getOrElse(i) { 0.toByte() }
        return ColmiProtocol.makePacket(CMD_HR_LOG_SETTINGS, sub)
    }

    /**
     * `0x16` 응답 파서: [0]=0x16, [2]=켜짐(1)/꺼짐(2), [3]=간격(분), [4..7]=extra.
     * ha-colmi-ble 은 1 외의 값을 꺼짐으로 본다. 아니면 null.
     */
    fun parseHrLogSettings(packet: ByteArray): HrLogSettings? {
        if (packet.size < 8) return null
        if ((packet[0].toInt() and 0xFF) != CMD_HR_LOG_SETTINGS) return null
        val rawEnabled = packet[2].toInt() and 0xFF
        val enabled = rawEnabled == 1
        val interval = packet[3].toInt() and 0xFF
        val extra = (4..7).map { packet[it] }
        return HrLogSettings(enabled = enabled, intervalMinutes = interval, extra = extra)
    }

    /**
     * 링 심박 로그를 켤 때 쓸 간격(분). 링이 보고한 간격이 5~255분이면 그대로 쓰고,
     * 0 처럼 쓸 수 없는 값이면 보수적으로 10분 (일일 로그는 5분 슬롯 그리드 — ha-colmi-ble number.py).
     */
    fun hrLogEnableInterval(settings: HrLogSettings): Int =
        if (settings.intervalMinutes in 5..255) settings.intervalMinutes else 10

    /** 배터리 응답 파싱. 아니면 null. level이 0~100 밖이면 쓰레기 패킷으로 본다. */
    fun parseBattery(packet: ByteArray): BatteryInfo? {
        if (packet.size < 3) return null
        if ((packet[0].toInt() and 0xFF) != CMD_BATTERY) return null
        val level = packet[1].toInt() and 0xFF
        if (level > 100) return null
        return BatteryInfo(level = level, charging = (packet[2].toInt() and 0xFF) != 0)
    }

    /** 0x69 / 0x6A 응답 프레임 */
    sealed class RealTimeFrame {
        abstract val type: Int
        data class Reading(override val type: Int, val value: Int) : RealTimeFrame()
        data class Failure(override val type: Int, val code: Int) : RealTimeFrame()
    }

    /**
     * 0x69 진행 프레임: [0x69, type, error, value].
     * error != 0 이면 Failure(code), 아니면 Reading(value) (value 0 = 아직 측정 전).
     */
    fun parseRealTimeFrame(packet: ByteArray): RealTimeFrame? {
        if (packet.size < 4) return null
        if ((packet[0].toInt() and 0xFF) != CMD_START_REAL_TIME) return null
        val type = packet[1].toInt() and 0xFF
        val error = packet[2].toInt() and 0xFF
        val value = packet[3].toInt() and 0xFF
        return if (error != 0) RealTimeFrame.Failure(type, error) else RealTimeFrame.Reading(type, value)
    }

    /**
     * 0x6A 정지 응답: [0x6A, type, value, error] — 진행 프레임과 value/error 위치가 반대다
     * (ha-colmi-ble real_time.parse_stop_reading, R08 실측). 값이 0이면 보통 단순 ack.
     */
    fun parseRealTimeStopFrame(packet: ByteArray): RealTimeFrame? {
        if (packet.size < 4) return null
        if ((packet[0].toInt() and 0xFF) != CMD_STOP_REAL_TIME) return null
        val type = packet[1].toInt() and 0xFF
        val value = packet[2].toInt() and 0xFF
        val error = packet[3].toInt() and 0xFF
        return if (error != 0) RealTimeFrame.Failure(type, error) else RealTimeFrame.Reading(type, value)
    }

    /**
     * `0x1E` 실시간 심박 조회 회신 파서.
     *
     * v8.5 수정: 링은 이 조회에 **`0x9E`**(=`0x1E | 0x80`, 최상위 비트 세트) 로 답한다
     * (lukr-99 ring-set `RingBle.kt`: `CMD_HR_POLL = 0x1E`, `CMD_HR_POLL_RSP = 0x9E // 30 | 0x80`, `bpm = r[1]`;
     * openring: `0x69` 스트림의 byte[3] BPM은 이 펌웨어에서 항상 0이고 실제 BPM은 이 조회의 byte[1]).
     * v8.4 까지는 `0x1E`만 받아 `0x9E` 회신(= 실기 로그의 `기타 4`)을 전부 버렸다.
     *
     * 회신: [0x1E 또는 0x9E, bpm, 0…]. byte[1] == 0 이면 "아직 계산 안 됨",
     * 0xEE 는 "웜업 중"(lukr-99)이므로 238 bpm 으로 오인하지 않게 0 으로 돌려준다.
     */
    fun parseRealtimeHr(packet: ByteArray): Int? {
        if (packet.size < 2) return null
        val cmd = packet[0].toInt() and 0xFF
        if (cmd != CMD_REALTIME_HR_QUERY && cmd != CMD_REALTIME_HR_REPLY) return null
        val bpm = packet[1].toInt() and 0xFF
        if (bpm == RT_HR_WARMING) return 0
        return bpm
    }

    fun isValidHeartRate(bpm: Int): Boolean = bpm in HR_MIN..HR_MAX

    fun isValidSpo2(percent: Int): Boolean = percent in SPO2_MIN..SPO2_MAX

    // ---------------------------------------------------------------------
    // 0x43 오늘 걸음 (15분 구간별 steps/calories/distance) — tahnok steps.py 포팅
    // ---------------------------------------------------------------------

    /**
     * 15분 구간 하나. timeIndex 0~95 → hour = index / 4, minute = (index % 4) * 15
     *
     * calories 단위 (v4 수정):
     *  - 새 칼로리 규격(헤더 packet[3]==1, R10 이 이걸 씀): 링 원값은 0.01 kcal(10 cal) 단위이고
     *    tahnok 처럼 ×10 하면 **소칼로리(cal, 0.001 kcal)** 가 된다.
     *    ha-colmi-ble 실측: 잠잘 때 ~940 raw/h → ~0.9 kcal/h, 움직일 때 ~81,000 raw/h → ~81 kcal/h.
     *    → 표시용 kcal = calories / 1000. (v3 는 이 41,110 cal 을 그대로 "41,110 kcal" 로 보여 1000배 버그)
     *  - 옛 규격(헤더에 1 없음): 원값을 그대로 kcal 로 본다 (×10 없음).
     *  따라서 화면·로그에는 [caloriesKcal] 를 쓴다.
     */
    data class StepsSlot(
        val year: Int,
        val month: Int,
        val day: Int,
        val timeIndex: Int,
        val steps: Int,
        val calories: Int,
        val distanceM: Int,
        /** true = calories 가 cal(0.001 kcal) 단위 (새 칼로리 규격) / false = kcal 단위 (옛 규격) */
        val caloriesInSmallCal: Boolean = true
    ) {
        val hour: Int get() = timeIndex / 4
        val minute: Int get() = (timeIndex % 4) * 15

        /** 표시용 kcal */
        val caloriesKcal: Double get() = if (caloriesInSmallCal) calories / 1000.0 else calories.toDouble()
    }

    sealed class StepsParseResult {
        /** 데이터 없음 (첫 패킷이 0x43 FF) */
        object NoData : StepsParseResult()

        /** 아직 버스트 수신 중 */
        object InProgress : StepsParseResult()

        /** 마지막 패킷까지 받음 */
        data class Done(val slots: List<StepsSlot>) : StepsParseResult()
    }

    /**
     * 0x43 응답 버스트 파서 (상태 있음 — 한 번의 요청 동안 패킷을 순서대로 먹인다).
     *
     *  - 첫 패킷 0x43 FF      → 데이터 없음(NoData)
     *  - 첫 패킷 0x43 F0 …    → 헤더(패킷[3]==1이면 칼로리 ×10 규격), 다음 패킷부터 데이터
     *  - 데이터 패킷: [1..3]=BCD 연월일, [4]=timeIndex, [5]=index, [6]=총 개수,
     *                 [7..8]=칼로리 LE, [9..10]=걸음 LE, [11..12]=거리(m) LE
     *  - packet[5] == packet[6] - 1 이면 마지막 → Done
     */
    class StepsLogParser {
        private var newCalorieProtocol = false
        private var index = 0
        private val details = ArrayList<StepsSlot>()

        fun reset() {
            newCalorieProtocol = false
            index = 0
            details.clear()
        }

        /** 지금까지 모인 구간 (중간에 끊겼을 때 부분 결과용) */
        fun currentSlots(): List<StepsSlot> = details.toList()

        fun parse(packet: ByteArray): StepsParseResult {
            if (packet.size < 13) return StepsParseResult.InProgress
            if ((packet[0].toInt() and 0xFF) != CMD_GET_STEP_SOMEDAY) return StepsParseResult.InProgress

            val b1 = packet[1].toInt() and 0xFF
            if (index == 0 && b1 == 0xFF) {
                reset()
                return StepsParseResult.NoData
            }
            if (index == 0 && b1 == 0xF0) {
                if ((packet[3].toInt() and 0xFF) == 1) newCalorieProtocol = true
                index += 1
                return StepsParseResult.InProgress
            }

            val year = bcdToDecimal(b1) + 2000
            val month = bcdToDecimal(packet[2].toInt() and 0xFF)
            val day = bcdToDecimal(packet[3].toInt() and 0xFF)
            val timeIndex = packet[4].toInt() and 0xFF
            val caloriesRaw = (packet[7].toInt() and 0xFF) or ((packet[8].toInt() and 0xFF) shl 8)
            val calories = if (newCalorieProtocol) caloriesRaw * 10 else caloriesRaw
            val steps = (packet[9].toInt() and 0xFF) or ((packet[10].toInt() and 0xFF) shl 8)
            val distance = (packet[11].toInt() and 0xFF) or ((packet[12].toInt() and 0xFF) shl 8)

            details.add(
                StepsSlot(
                    year = year,
                    month = month,
                    day = day,
                    timeIndex = timeIndex,
                    steps = steps,
                    calories = calories,
                    distanceM = distance,
                    caloriesInSmallCal = newCalorieProtocol
                )
            )
            val idx = packet[5].toInt() and 0xFF
            val total = packet[6].toInt() and 0xFF
            return if (total > 0 && idx == total - 1) {
                val out = ArrayList(details)
                reset()
                StepsParseResult.Done(out)
            } else {
                index += 1
                StepsParseResult.InProgress
            }
        }
    }

    fun bcdToDecimal(b: Int): Int = (((b shr 4) and 0x0F) * 10) + (b and 0x0F)

    fun toBcd(n: Int): Int = (((n / 10) and 0x0F) shl 4) or (n % 10)

    /** 테스트/시뮬레이션용: 0x43 데이터 패킷 조립 (tahnok 예시 레이아웃과 동일). */
    fun packStepSlot(
        year: Int,
        month: Int,
        day: Int,
        timeIndex: Int,
        index: Int,
        total: Int,
        steps: Int,
        calories: Int,
        distanceM: Int
    ): ByteArray {
        val packet = ByteArray(ColmiProtocol.PACKET_LEN)
        packet[0] = CMD_GET_STEP_SOMEDAY.toByte()
        packet[1] = toBcd(year % 100).toByte()
        packet[2] = toBcd(month).toByte()
        packet[3] = toBcd(day).toByte()
        packet[4] = timeIndex.toByte()
        packet[5] = index.toByte()
        packet[6] = total.toByte()
        packet[7] = (calories and 0xFF).toByte()
        packet[8] = ((calories shr 8) and 0xFF).toByte()
        packet[9] = (steps and 0xFF).toByte()
        packet[10] = ((steps shr 8) and 0xFF).toByte()
        packet[11] = (distanceM and 0xFF).toByte()
        packet[12] = ((distanceM shr 8) and 0xFF).toByte()
        packet[ColmiProtocol.PACKET_LEN - 1] = ColmiProtocol.computeChecksum(packet).toByte()
        return packet
    }

    /** 테스트용: 0x43 헤더 패킷 (newCalorieProtocol 이면 packet[3]=1) */
    fun packStepHeader(newCalorieProtocol: Boolean): ByteArray {
        val packet = ByteArray(ColmiProtocol.PACKET_LEN)
        packet[0] = CMD_GET_STEP_SOMEDAY.toByte()
        packet[1] = 0xF0.toByte()
        packet[3] = if (newCalorieProtocol) 1 else 0
        packet[ColmiProtocol.PACKET_LEN - 1] = ColmiProtocol.computeChecksum(packet).toByte()
        return packet
    }

    /** 테스트용: 0x43 "데이터 없음" 패킷 */
    fun packStepNoData(): ByteArray {
        val packet = ByteArray(ColmiProtocol.PACKET_LEN)
        packet[0] = CMD_GET_STEP_SOMEDAY.toByte()
        packet[1] = 0xFF.toByte()
        packet[ColmiProtocol.PACKET_LEN - 1] = ColmiProtocol.computeChecksum(packet).toByte()
        return packet
    }
}

/**
 * v8.2: 실시간(0x69/0x6A/0x1E) 측정 중 들어온 패킷 개수 요약 (순수 Kotlin — JVM 단위 테스트 대상).
 *
 * "값 없음"일 때 링이 시작 패킷에 아무 응답도 안 했는지(수신 패킷 없음), 0값 프레임만 보냈는지,
 * 오류 코드를 보냈는지, 0x1E 조회에 뭐라고 답했는지를 로그 한 줄로 확인하기 위한 진단용이다.
 */
class RealtimeFrameTrace(private val targetType: Int, private val maxHexBytes: Int = 10) {
    var frame69Count: Int = 0
        private set
    var zeroReadingCount: Int = 0
        private set
    var nonzeroReadingCount: Int = 0
        private set
    var errorFrameCount: Int = 0
        private set
    var lastErrorCode: Int? = null
        private set
    var stopFrameCount: Int = 0
        private set
    /** v8.5: 0x1E 조회 회신 수 — 0x1E 와 0x9E(최상위 비트=회신 플래그) 둘 다 센다 */
    var hrQueryReplyCount: Int = 0
        private set
    /** v8.5: 0x1E/0x9E 회신 중 유효한 BPM(25~250, 0xEE 제외) 수 */
    var hrQueryNonzeroCount: Int = 0
        private set
    /** v8.5: 0x1E/0x9E 회신 byte[1] == 0xEE (웜업 중 — 아직 BPM 아님) 수 */
    var hrQueryWarmupCount: Int = 0
        private set
    /** v8.5: 0x1E/0x9E 회신 중 0·0xEE·유효범위 밖 값 수 */
    var hrQueryInvalidCount: Int = 0
        private set
    var otherCount: Int = 0
        private set
    private val firstPackets = ArrayList<String>()
    private val hrReplyFirstHex = ArrayList<String>()
    private val otherFirstHex = ArrayList<String>()

    val totalPackets: Int get() = frame69Count + stopFrameCount + hrQueryReplyCount + otherCount

    private fun noteOther(packet: ByteArray) {
        otherCount++
        if (otherFirstHex.size < MAX_OTHER_HEX) otherFirstHex.add(hexPrefix(packet, maxHexBytes))
    }

    fun record(packet: ByteArray) {
        if (packet.isEmpty()) return
        if (firstPackets.size < MAX_FIRST_HEX) firstPackets.add(hexPrefix(packet, maxHexBytes))
        when (packet[0].toInt() and 0xFF) {
            ColmiHealth.CMD_START_REAL_TIME -> {
                if (packet.size >= 4 && (packet[1].toInt() and 0xFF) == targetType) {
                    frame69Count++
                    val error = packet[2].toInt() and 0xFF
                    val value = packet[3].toInt() and 0xFF
                    if (error != 0) {
                        errorFrameCount++
                        lastErrorCode = error
                    } else if (value == 0) {
                        zeroReadingCount++
                    } else {
                        nonzeroReadingCount++
                    }
                } else {
                    noteOther(packet)
                }
            }
            ColmiHealth.CMD_STOP_REAL_TIME -> stopFrameCount++
            ColmiHealth.CMD_REALTIME_HR_QUERY, ColmiHealth.CMD_REALTIME_HR_REPLY -> {
                hrQueryReplyCount++
                if (hrReplyFirstHex.size < MAX_FIRST_HEX) hrReplyFirstHex.add(hexPrefix(packet, maxHexBytes))
                val bpm = if (packet.size >= 2) packet[1].toInt() and 0xFF else 0
                when {
                    bpm == 0 -> hrQueryInvalidCount++
                    bpm == ColmiHealth.RT_HR_WARMING -> hrQueryWarmupCount++
                    ColmiHealth.isValidHeartRate(bpm) -> hrQueryNonzeroCount++
                    else -> hrQueryInvalidCount++
                }
            }
            else -> noteOther(packet)
        }
    }

    fun summary(): String {
        if (totalPackets == 0) return "수신 패킷 없음"
        val s = StringBuilder()
        s.append(
            String.format(
                Locale.US,
                "0x69 %d(값0 %d·유효값 %d·오류 %d",
                frame69Count, zeroReadingCount, nonzeroReadingCount, errorFrameCount
            )
        )
        lastErrorCode?.let { s.append("·마지막 오류 $it") }
        s.append(")")
        if (hrQueryReplyCount > 0) {
            s.append(
                String.format(
                    Locale.US,
                    " · 0x1E/0x9E %d(값0 %d·유효값 %d·웜업 %d",
                    hrQueryReplyCount, hrQueryInvalidCount, hrQueryNonzeroCount, hrQueryWarmupCount
                )
            )
            if (hrReplyFirstHex.isNotEmpty()) {
                s.append(" · 회신 ").append(hrReplyFirstHex.joinToString(" | "))
            }
            s.append(")")
        }
        s.append(String.format(Locale.US, " · 0x6A %d", stopFrameCount))
        if (otherCount > 0) {
            s.append(String.format(Locale.US, " · 기타 %d", otherCount))
            if (otherFirstHex.isNotEmpty()) {
                s.append(" [").append(otherFirstHex.joinToString(" | ")).append("]")
            }
        }
        if (firstPackets.isNotEmpty()) s.append(" · 첫 ").append(firstPackets.joinToString(" | "))
        return s.toString()
    }

    companion object {
        private const val MAX_FIRST_HEX = 2
        private const val MAX_OTHER_HEX = 4

        fun hexPrefix(packet: ByteArray, maxBytes: Int): String {
            val n = minOf(packet.size, maxBytes)
            val sb = StringBuilder(n * 3)
            for (i in 0 until n) {
                if (i > 0) sb.append(' ')
                sb.append(String.format(Locale.US, "%02x", packet[i].toInt() and 0xFF))
            }
            if (packet.size > n) sb.append(" …")
            return sb.toString()
        }
    }
}
