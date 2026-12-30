package com.colmir10.sleepbridge

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.UUID

/** 실시간(0x69) 측정 한 번의 결과. values 와 sampleWallTimesMs 는 같은 순서·길이다. */
data class RealTimeMeasureResult(
    val type: Int,
    val values: List<Int>,
    val sampleWallTimesMs: List<Long>,
    val startSubtypeUsed: Int?,
    val errorCode: Int?,
    /** v8.2: 측정 중 받은 패킷 요약(값 없음일 때 로그용) */
    val trace: RealtimeFrameTrace = RealtimeFrameTrace(type)
)

/**
 * 콜미 R10 GATT 연결 클라이언트.
 *
 * - Colmi UART 서비스(6E40FFF0…)의 TX(notify) 특성을 구독하고 RX(write)로 0xA1 0x03 요청을 1회씩 보낸다.
 * - 연결 타임아웃 45초 (유휴 R10은 20~40초 걸릴 수 있음), 연결이 끊기면 connectionLost가 완료된다.
 * - 호출자가 Bluetooth 권한을 확인한 뒤 사용한다 (BLUETOOTH_SCAN / BLUETOOTH_CONNECT).
 */
@SuppressLint("MissingPermission")
class ColmiBleClient(
    context: Context,
    val address: String,
    private val log: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private val cccdUuid: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // connect() 코루틴(메인 스레드)과 GATT 콜백(바인더 스레드)이 함께 읽고 쓴다 → @Volatile
    @Volatile
    private var gatt: BluetoothGatt? = null
    @Volatile
    private var rxCharacteristic: BluetoothGattCharacteristic? = null
    @Volatile
    private var txCharacteristic: BluetoothGattCharacteristic? = null

    // v4: Big Data 채널 (서비스 de5bf728… — 수면 0x27 · 체온 0x25 · SpO2 이력 0x2A)
    @Volatile
    private var bdWriteCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var bdNotifyCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var samples: Channel<AccelSample>? = null

    /** 가속도(0xA1)가 아닌 모든 알림(배터리 0x03, 0x69/0x6A, 0x1E, 0x43, 0x39, 0x15 …) — 헬스 조회용. 오래된 것은 버려진다. */
    @Volatile
    private var sidePackets: Channel<ByteArray>? = null

    /** Big Data 알림 조각(0xBC 프레임의 일부) — 이력 동기화용. 오래된 것은 버려진다. */
    @Volatile
    private var bigDataChunks: Channel<ByteArray>? = null

    /** Big Data 서비스·특성이 있고 알림 구독까지 성공했는지 (이력 동기화 가능 여부) */
    @Volatile
    var hasBigData: Boolean = false
        private set

    /**
     * v8.5: 이번 연결에서 받은 `0xA1` 패킷 추적기 — 첫 2개 `A1 0x03` 원본 hex · 고유 축값 수 ·
     * 다른 subtype(0x01/0x02/0x05 …) 수를 기록한다. connect() 마다 초기화된다.
     */
    val accelTrace = AccelResponseTrace()

    /**
     * v8.6: `A1 04 04` RAW 스트림이 켜져 있는지. 켜져 있는 동안에는 `0x69` 실시간 측정을 절대 시작하지 않는다
     * (measureRealTime 진입 가드). RAW 스트림은 연결이 끊기면 상태를 알 수 없으므로 close() 에서도 내려간다.
     */
    @Volatile
    var rawStreamActive: Boolean = false
        private set

    @Volatile
    private var connectedDeferred: CompletableDeferred<Boolean>? = null
    @Volatile
    private var servicesDeferred: CompletableDeferred<Boolean>? = null
    @Volatile
    private var descriptorWriteDeferred: CompletableDeferred<Boolean>? = null

    /** connectGatt()가 반환되어 gatt 필드에 들어가기 전에 콜백이 먼저 도착하는 경합을 막는 잠금. */
    private val gattLock = Any()

    @Volatile
    var isConnected: Boolean = false
        private set

    @Volatile
    var lastError: String? = null
        private set

    /** 연결이 끊기면 완료된다. connect()마다 새로 만든다. */
    var connectionLost: CompletableDeferred<Unit>? = null
        private set

    /** 지나간 연결(닫힌 gatt)의 늦은 콜백이 새 연결 상태를 건드리지 않도록 현재 gatt인지 확인한다. */
    private fun isCurrent(gatt: BluetoothGatt?): Boolean =
        synchronized(gattLock) { gatt != null && gatt === this.gatt }

    /** GATT 상태 코드에 대한 짧은 안내 문구. */
    private fun statusHint(status: Int): String = when (status) {
        GATT_ERROR_133 -> " (133=GATT 오류 — QRing 종료·링 가까이/재시도)"
        GATT_CONNECTION_TIMEOUT_147 -> " (147=연결 타임아웃 — QRing 종료·링 가까이/재시도)"
        else -> ""
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (!isCurrent(gatt)) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                // 여기서 connectedDeferred를 반드시 완료해야 connect()의 45초 대기가 바로 풀린다.
                // (예전에는 아래 discoverServices() 후 return만 해서 항상 타임아웃으로 닫혔다)
                log("GATT 연결됨 — 서비스 발견 시작")
                connectedDeferred?.complete(true)
                val started = gatt.discoverServices()
                if (!started) {
                    lastError = "discoverServices 시작 실패"
                    log("서비스 발견 시작 실패 (discoverServices=false)")
                    servicesDeferred?.complete(false)
                }
                return
            }
            if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    val hint = statusHint(status)
                    lastError = "GATT 상태 $status (newState=$newState)$hint"
                    log("GATT 끊김: 상태 $status (newState=$newState)$hint")
                } else {
                    log("GATT 연결 해제됨 (newState=$newState)")
                }
                isConnected = false
                connectedDeferred?.complete(false)
                servicesDeferred?.complete(false)
                descriptorWriteDeferred?.complete(false)
                connectionLost?.complete(Unit)
                // 대기 중인 receive를 즉시 깨운다
                try {
                    samples?.close()
                } catch (_: Exception) {
                }
                try {
                    sidePackets?.close()
                } catch (_: Exception) {
                }
                try {
                    bigDataChunks?.close()
                } catch (_: Exception) {
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (!isCurrent(gatt)) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                lastError = "서비스 발견 실패 (status=$status)"
                log("서비스 발견 실패: status=$status")
                servicesDeferred?.complete(false)
                return
            }
            val service = gatt.getService(ColmiProtocol.SERVICE_UUID)
            if (service == null) {
                lastError = "Colmi UART 서비스(6E40FFF0…) 없음 — R10이 맞는지 확인"
                log("서비스 발견 완료했지만 Colmi UART 서비스(6E40FFF0…) 없음 — R10이 맞는지 확인")
                servicesDeferred?.complete(false)
                return
            }
            val rx = service.getCharacteristic(ColmiProtocol.RX_CHARACTERISTIC_UUID)
            val tx = service.getCharacteristic(ColmiProtocol.TX_CHARACTERISTIC_UUID)
            if (rx == null || tx == null) {
                lastError = "Colmi RX/TX 특성 없음"
                log("서비스 발견 완료했지만 Colmi RX/TX 특성 없음")
                servicesDeferred?.complete(false)
                return
            }
            rxCharacteristic = rx
            txCharacteristic = tx

            // v4: Big Data 서비스(수면·체온·SpO2 이력). 없으면 그 이력만 건너뛴다.
            val bdService = gatt.getService(ColmiProtocol.BIG_DATA_SERVICE_UUID)
            val bdWrite = bdService?.getCharacteristic(ColmiProtocol.BIG_DATA_WRITE_CHARACTERISTIC_UUID)
            val bdNotify = bdService?.getCharacteristic(ColmiProtocol.BIG_DATA_NOTIFY_CHARACTERISTIC_UUID)
            bdWriteCharacteristic = bdWrite
            bdNotifyCharacteristic = bdNotify
            if (bdWrite != null && bdNotify != null) {
                log("Big Data 서비스(de5bf728…) 확인 — 수면·체온·SpO2 이력 채널 사용 가능")
            } else {
                log("Big Data 서비스(de5bf728…) 없음 — 수면·체온·SpO2 이력은 건너뜁니다 (HRV·심박 이력은 계속 가능)")
            }
            log("서비스 발견 완료 (RX/TX 확인)")
            servicesDeferred?.complete(true)
        }

        // Android 12 (API 31) 이하에서 호출되는 구버전 콜백
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (!isCurrent(gatt)) return
            handleNotification(characteristic.uuid, characteristic.value)
        }

        // Android 13 (API 33) 이상에서 호출되는 콜백
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (!isCurrent(gatt)) return
            handleNotification(characteristic.uuid, value)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (!isCurrent(gatt)) return
            if (descriptor.uuid == cccdUuid) {
                val ok = status == BluetoothGatt.GATT_SUCCESS
                if (ok) {
                    log("알림(CCCD) 구독 완료")
                } else {
                    lastError = "CCCD 쓰기 실패 (status=$status)"
                    log("TX 알림(CCCD) 구독 실패: status=$status")
                }
                descriptorWriteDeferred?.complete(ok)
            }
        }
    }

    private fun handleNotification(characteristicUuid: UUID, value: ByteArray) {
        if (value.isEmpty()) return
        // v4: Big Data 알림 특성(de5bf729…)으로 오는 조각은 전부 빅데이터 버퍼로
        if (characteristicUuid == ColmiProtocol.BIG_DATA_NOTIFY_CHARACTERISTIC_UUID) {
            bigDataChunks?.trySend(value)
            return
        }
        if (characteristicUuid != ColmiProtocol.TX_CHARACTERISTIC_UUID) return
        if ((value[0].toInt() and 0xFF) == ColmiProtocol.CMD_RAW_SENSOR) {
            // v8.5: 원본 hex·고유 수·다른 subtype 진단을 위해 모든 0xA1 패킷을 기록한 뒤
            //       가속도(0xA1 0x03)만 기존 채널로 보낸다 (폴링 경로 100% 유지)
            accelTrace.record(value)
            val sample = ColmiProtocol.parseAccelerometer(value) ?: return
            samples?.trySend(sample)
            return
        }
        // 일부 펌웨어는 0xBC 빅데이터 프레임을 TX 알림으로도 보낸다 (ha-colmi-ble)
        if ((value[0].toInt() and 0xFF) == ColmiHistory.BIG_DATA_LEAD) {
            bigDataChunks?.trySend(value)
            return
        }
        // 그 외 명령 응답(배터리·0x69/0x6A·0x1E·0x43·0x39·0x15)은 헬스 조회 채널로
        sidePackets?.trySend(value)
    }

    /**
     * 연결 → 서비스 발견 → TX 알림 구독까지 수행한다.
     * @return true면 pollOnce() 사용 가능
     */
    suspend fun connect(timeoutMs: Long = ColmiProtocol.CONNECT_TIMEOUT_MS): Boolean {
        val adapter = bluetoothManager.adapter
        if (adapter == null || !adapter.isEnabled) {
            lastError = "블루투스가 꺼져 있거나 사용할 수 없습니다"
            return false
        }
        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            lastError = "주소 형식 오류: $address"
            return false
        }

        // 같은 인스턴스로 다시 connect() 하는 경우 이전 GATT를 먼저 정리한다
        if (gatt != null) close()

        samples = Channel(Channel.UNLIMITED)
        sidePackets = Channel(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        bigDataChunks = Channel(capacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        connectedDeferred = CompletableDeferred()
        servicesDeferred = CompletableDeferred()
        descriptorWriteDeferred = null
        connectionLost = CompletableDeferred()
        isConnected = false
        lastError = null
        rxCharacteristic = null
        txCharacteristic = null
        bdWriteCharacteristic = null
        bdNotifyCharacteristic = null
        hasBigData = false
        accelTrace.reset()
        rawStreamActive = false

        // connectGatt() 반환 전에 콜백이 먼저 올 수 있으므로, gatt 필드 대입까지 gattLock 안에서 한다.
        // (콜백의 isCurrent()도 같은 잠금을 잡으므로 대입이 끝난 뒤에 판정된다)
        val g: BluetoothGatt? = synchronized(gattLock) {
            val created = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (created != null) gatt = created
            created
        }
        if (g == null) {
            lastError = "connectGatt 호출 실패"
            cleanupLocal()
            return false
        }

        val connDeferred = connectedDeferred!!
        val connected = withTimeoutOrNull(timeoutMs) { connDeferred.await() } ?: false
        if (!connected) {
            if (lastError == null) {
                lastError = "연결 타임아웃(${timeoutMs / 1000}초) — QRing 종료·링 가까이/재시도"
            }
            close()
            return false
        }

        val svcDeferred = servicesDeferred!!
        val servicesOk = withTimeoutOrNull(SERVICES_TIMEOUT_MS) { svcDeferred.await() } ?: false
        if (!servicesOk) {
            if (lastError == null) lastError = "서비스 발견 타임아웃"
            close()
            return false
        }

        val tx = txCharacteristic
        if (tx == null) {
            lastError = "TX 특성 없음"
            close()
            return false
        }
        if (!enableNotifications(g, tx)) {
            if (lastError == null) lastError = "알림(notify) 구독 실패"
            close()
            return false
        }

        // v4: Big Data 알림(de5bf729…)도 구독한다. 실패해도 UART 경로는 정상이므로 연결은 성공으로 본다.
        val bdNotify = bdNotifyCharacteristic
        if (bdNotify != null && bdWriteCharacteristic != null) {
            if (enableNotifications(g, bdNotify)) {
                hasBigData = true
                log("Big Data 알림(CCCD) 구독 완료 — 이력 동기화 사용 가능")
            } else {
                log("Big Data 알림(CCCD) 구독 실패 — 수면·체온·SpO2 이력은 건너뜁니다")
            }
            lastError = null // Big Data 구독 실패가 연결 자체의 오류로 남지 않게
        }

        isConnected = true
        return true
    }

    @Suppress("DEPRECATION")
    private suspend fun enableNotifications(g: BluetoothGatt, tx: BluetoothGattCharacteristic): Boolean {
        val notificationSet = g.setCharacteristicNotification(tx, true)
        if (!notificationSet) {
            lastError = "setCharacteristicNotification 실패"
            return false
        }
        val cccd = tx.getDescriptor(cccdUuid)
        if (cccd == null) {
            lastError = "CCCD(0x2902) 디스크립터 없음"
            return false
        }
        val deferred = CompletableDeferred<Boolean>()
        descriptorWriteDeferred = deferred

        val started: Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(cccd)
        }
        if (!started) {
            lastError = "CCCD 쓰기 시작 실패"
            log("TX 알림(CCCD) 구독 실패: 쓰기 시작 실패")
            return false
        }
        val result = withTimeoutOrNull(DESCRIPTOR_TIMEOUT_MS) { deferred.await() } ?: false
        if (!result && lastError == null) {
            lastError = "CCCD 쓰기 실패/타임아웃"
            log("TX 알림(CCCD) 구독 실패: 타임아웃")
        }
        return result
    }

    /**
     * 0xA1 0x03 요청을 한 번 보내고 가속도 1샘플을 기다린다.
     * 응답 타임아웃·쓰기 거부·링크 끊김이면 null.
     */
    suspend fun pollOnce(responseTimeoutMs: Long = ColmiProtocol.RESPONSE_TIMEOUT_MS): AccelSample? {
        val g = gatt ?: return null
        val rx = rxCharacteristic ?: return null
        val ch = samples ?: return null
        if (!isConnected) return null

        // 지난 요청의 늦은 응답 버리기 (python RingPoller와 동일)
        while (ch.tryReceive().isSuccess) {
            // drain
        }

        val accepted = writePacket(g, rx, ColmiProtocol.RAW_SENSOR_REQUEST)
        if (!accepted) {
            lastError = "GATT 쓰기 거부(링크가 바쁘거나 끊김)"
            return null
        }

        val result = withTimeoutOrNull(responseTimeoutMs) { ch.receiveCatching().getOrNull() }
        if (result == null && connectionLost?.isCompleted == true) {
            if (lastError == null) lastError = "연결이 끊어짐"
        }
        return result
    }

    @Suppress("DEPRECATION")
    private fun writePacket(g: BluetoothGatt, rx: BluetoothGattCharacteristic, packet: ByteArray): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(rx, packet, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            rx.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            rx.value = packet
            g.writeCharacteristic(rx)
        }
    }

    // ---------------------------------------------------------------------
    // v8.6: RAW 가속도 스트림 (A1 04 04) — 링이 A1 01/02/03/05 를 1 Hz로 푸시
    // ---------------------------------------------------------------------

    /**
     * `A1 04 04` RAW 스트림 시작 프레임을 쓰고, 푸시 `A1 0x03` 샘플을 받을 `samples` 채널을 비운다.
     *
     * 시작 프레임은 ack 가 없다(링은 곧바로 1 Hz 푸시를 시작한다). 첫 샘플이 오는지는
     * 호출자가 [awaitAccelSample] 로 [RawStreamPolicy.RAW_START_CONFIRM_MS] 안에 확인한다.
     *
     * 주의: R10/R11/R12 는 정지(`A1 02` · `69 06 04`) 시 링이 웨지된다 — 정지는 [stopRawStreamBestEffort] 로.
     */
    suspend fun startRawStream(): Boolean {
        val g = gatt ?: return false
        val rx = rxCharacteristic ?: return false
        if (!isConnected) return false
        // 이전 요청의 늦은 샘플 버리기 + 진단 카운터 초기화
        val ch = samples
        while (ch?.tryReceive()?.isSuccess == true) {
            // drain
        }
        accelTrace.reset()
        val ok = writePacket(g, rx, ColmiProtocol.RAW_STREAM_START)
        if (!ok) {
            lastError = "RAW 스트림 시작(A1 04 04) 쓰기 실패"
            return false
        }
        rawStreamActive = true
        return true
    }

    /** RAW 스트림이 푸시하는 다음 `A1 0x03` 샘플을 최대 [timeoutMs] 기다린다. 없으면 null */
    suspend fun awaitAccelSample(timeoutMs: Long): AccelSample? {
        val ch = samples ?: return null
        if (timeoutMs <= 0L) return ch.tryReceive().getOrNull()
        return withTimeoutOrNull(timeoutMs) { ch.receiveCatching().getOrNull() }
    }

    /**
     * v8.6: RAW 스트림 정지 best-effort — R10/R11/R12 에서 실증된 유일한 소프트웨어 정지 경로인
     * 재부팅 `08 01` 을 연결이 살아 있을 때 보낸다 (ha-colmi-ble `_confirm_motion_stopped` 의
     * `needs_reboot_on_motion_stop` 경로: 정지 프레임 `A1 02`/`69 06 04` 는 링을 웨지시키므로 보내지 않는다).
     *
     * 응답은 기대하지 않는다(ack 없음). 쓰기가 전달됐으면 true. 한도 [timeoutMs] 안에 쓰지 못하면 false.
     */
    suspend fun stopRawStreamBestEffort(
        settleMs: Long = RawStreamPolicy.RAW_STOP_SETTLE_MS,
        timeoutMs: Long = RawStreamPolicy.RAW_STOP_TIMEOUT_MS
    ): Boolean {
        val g = gatt ?: return false
        val rx = rxCharacteristic ?: return false
        if (!isConnected) return false
        val sent = withTimeoutOrNull(timeoutMs) {
            if (settleMs > 0L) delay(settleMs)
            writePacket(g, rx, ColmiProtocol.REBOOT_PACKET)
        } ?: false
        if (sent) rawStreamActive = false
        return sent
    }

    /**
     * v8.6: `0x16` 심박 로그 설정 조회 → 응답을 파싱해 돌려준다. 응답 없음/형식 오류면 null.
     */
    suspend fun readHrLogSettings(
        timeoutMs: Long = HR_LOG_SETTINGS_TIMEOUT_MS,
        onFirstPacket: (ByteArray) -> Unit = {}
    ): HrLogSettings? {
        val g = gatt ?: return null
        val rx = rxCharacteristic ?: return null
        if (!isConnected) return null
        drainSidePackets()
        if (!writePacket(g, rx, ColmiHealth.HR_LOG_SETTINGS_READ)) {
            lastError = "심박 로그 설정(0x16) 요청 쓰기 실패"
            return null
        }
        val packet = awaitSidePacketUntil(SystemClock.elapsedRealtime() + timeoutMs) {
            ColmiHealth.parseHrLogSettings(it) != null
        } ?: return null
        onFirstPacket(packet)
        return ColmiHealth.parseHrLogSettings(packet)
    }

    /** v8.6: `0x16` 심박 로그 설정 쓰기 (read-modify-write — 읽은 값의 간격·extra 를 그대로 되돌려 쓴다) */
    suspend fun writeHrLogSettings(settings: HrLogSettings, enabled: Boolean, intervalMinutes: Int): Boolean {
        val g = gatt ?: return false
        val rx = rxCharacteristic ?: return false
        if (!isConnected) return false
        return writePacket(g, rx, ColmiHealth.hrLogSettingsWritePacket(settings, enabled, intervalMinutes))
    }

    // ---------------------------------------------------------------------
    // v3: 헬스 데이터 조회 (0x03 배터리 · 0x69/0x6A 실시간 · 0x1E 조회 · 0x43 걸음)
    // 반드시 가속도 폴링이 멈춘 상태에서 호출한다 (RingPoller 가 순서대로 호출).
    // ---------------------------------------------------------------------

    private fun drainSidePackets() {
        val ch = sidePackets ?: return
        while (ch.tryReceive().isSuccess) {
            // drain
        }
    }

    private suspend fun awaitSidePacket(timeoutMs: Long): ByteArray? {
        val ch = sidePackets ?: return null
        if (timeoutMs <= 0L) return null
        return withTimeoutOrNull(timeoutMs) { ch.receiveCatching().getOrNull() }
    }

    /** 제한 시간 안에 filter를 만족하는 패킷이 올 때까지 기다린다. 링크가 끊기면 null. */
    private suspend fun awaitSidePacketUntil(deadlineElapsed: Long, filter: (ByteArray) -> Boolean): ByteArray? {
        while (isConnected) {
            val remaining = deadlineElapsed - SystemClock.elapsedRealtime()
            if (remaining <= 0L) return null
            val p = awaitSidePacket(remaining) ?: return null
            if (filter(p)) return p
        }
        return null
    }

    /** 0x03 배터리 요청 → 응답. 응답 없음/시간 초과면 null. */
    suspend fun readBattery(timeoutMs: Long = BATTERY_TIMEOUT_MS): BatteryInfo? {
        val g = gatt ?: return null
        val rx = rxCharacteristic ?: return null
        if (!isConnected) return null
        drainSidePackets()
        if (!writePacket(g, rx, ColmiHealth.BATTERY_REQUEST)) {
            lastError = "배터리 요청 쓰기 실패"
            return null
        }
        val packet = awaitSidePacketUntil(SystemClock.elapsedRealtime() + timeoutMs) {
            ColmiHealth.parseBattery(it) != null
        } ?: return null
        return ColmiHealth.parseBattery(packet)
    }

    /** 0x43 오늘 걸음 요청 → 15분 구간 목록. 응답 없음이면 null, 데이터 없음이면 빈 목록. */
    suspend fun readTodaySteps(
        firstTimeoutMs: Long = STEPS_FIRST_TIMEOUT_MS,
        idleTimeoutMs: Long = STEPS_IDLE_TIMEOUT_MS
    ): List<ColmiHealth.StepsSlot>? {
        val g = gatt ?: return null
        val rx = rxCharacteristic ?: return null
        if (!isConnected) return null
        drainSidePackets()
        if (!writePacket(g, rx, ColmiHealth.stepsRequest(0))) {
            lastError = "걸음 요청 쓰기 실패"
            return null
        }
        val parser = ColmiHealth.StepsLogParser()
        var deadline = SystemClock.elapsedRealtime() + firstTimeoutMs
        var gotAny = false
        while (isConnected) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) break
            val p = awaitSidePacket(remaining) ?: break
            if ((p[0].toInt() and 0xFF) != ColmiHealth.CMD_GET_STEP_SOMEDAY) continue
            gotAny = true
            when (val result = parser.parse(p)) {
                is ColmiHealth.StepsParseResult.NoData -> return emptyList()
                is ColmiHealth.StepsParseResult.Done -> return result.slots
                is ColmiHealth.StepsParseResult.InProgress -> {
                    deadline = SystemClock.elapsedRealtime() + idleTimeoutMs
                }
            }
        }
        return if (gotAny) parser.currentSlots() else null
    }

    /**
     * 0x69 실시간 측정 한 번: 시작 패킷 → 값 수집 → (항상) 0x6A 정지 패킷.
     *
     *  - startSubtypes 를 순서대로 시도한다. 앞 시도에서 값을 하나도 못 얻고
     *    silenceRetryMs 동안 아무 프레임도 없으면 STOP 후 다음 시작 바이트로 다시 시도한다
     *    (SpO2: QRing 방식 0x25 → tahnok 방식 0x01).
     *  - hrQueryEnabled 면 심박(0x69 type 1) 세션 중에 0x1E 0x03(링이 계산한 BPM 조회)도 함께 폴링한다.
     *    openring 은 0x69 심박 프레임의 값 바이트가 0인 펌웨어가 있어 0x1E 조회가 필요하다고 기록한다.
     *  - 링크가 끊기거나 코루틴이 취소돼도 STOP 패킷을 보내 센서 LED가 계속 켜지지 않게 한다.
     */
    suspend fun measureRealTime(
        type: Int,
        startSubtypes: List<Int>,
        neededSamples: Int,
        maxDurationMs: Long,
        silenceRetryMs: Long = 0L,
        hrQueryEnabled: Boolean = false,
        onLog: (String) -> Unit = {}
    ): RealTimeMeasureResult {
        val values = ArrayList<Int>()
        val times = ArrayList<Long>()
        var usedSubtype: Int? = null
        var lastErrorCode: Int? = null
        var sessionOpen = false
        // v8.2: 받은 패킷을 명령별로 세어 값 없음일 때 로그로 남긴다
        val trace = RealtimeFrameTrace(type)

        // v8.6: 하드 가드 — RAW 스트림이 돌고 있으면 0x69 실시간 세션을 시작하지 않는다 (링 웨지 방지)
        if (rawStreamActive) {
            onLog("RAW 스트림이 실행 중이라 0x69 실시간 측정을 시작하지 않습니다 (RAW 스트림을 먼저 정지해야 함)")
            lastError = "RAW 스트림 실행 중 — 0x69 시작 금지"
            return RealTimeMeasureResult(type, values, times, null, RT_BLOCKED_BY_RAW_STREAM, trace)
        }

        fun plausible(v: Int): Boolean = when (type) {
            ColmiHealth.RT_TYPE_HEART_RATE -> ColmiHealth.isValidHeartRate(v)
            ColmiHealth.RT_TYPE_SPO2 -> ColmiHealth.isValidSpo2(v)
            else -> false
        }

        // 이 프레임이 현재 시도를 중단해야 하는 오류인지 돌려준다.
        fun collectFrame(packet: ByteArray, allowHrQuery: Boolean): Boolean {
            trace.record(packet)
            val cmd = packet[0].toInt() and 0xFF
            if (cmd == ColmiHealth.CMD_START_REAL_TIME) {
                val frame = ColmiHealth.parseRealTimeFrame(packet) ?: return false
                if (frame.type != type) return false
                return when (frame) {
                    is ColmiHealth.RealTimeFrame.Failure -> {
                        lastErrorCode = frame.code
                        frame.code != ColmiHealth.RT_ERROR_NO_DATA_YET
                    }

                    is ColmiHealth.RealTimeFrame.Reading -> {
                        lastErrorCode = null
                        if (frame.value != 0 && plausible(frame.value)) {
                            values.add(frame.value)
                            times.add(System.currentTimeMillis())
                        }
                        false
                    }
                }
            }
            if (cmd == ColmiHealth.CMD_STOP_REAL_TIME) {
                val frame = ColmiHealth.parseRealTimeStopFrame(packet) ?: return false
                if (frame.type == type && frame is ColmiHealth.RealTimeFrame.Reading &&
                    frame.value != 0 && plausible(frame.value)
                ) {
                    values.add(frame.value)
                    times.add(System.currentTimeMillis())
                }
                return false
            }
            if (allowHrQuery && type == ColmiHealth.RT_TYPE_HEART_RATE &&
                (cmd == ColmiHealth.CMD_REALTIME_HR_QUERY || cmd == ColmiHealth.CMD_REALTIME_HR_REPLY)
            ) {
                // v8.5: 링은 0x1E 조회에 0x9E(최상위 비트=회신)로 답한다 — parseRealtimeHr 가 둘 다 받고
                //       0xEE(웜업 중)는 0으로 돌려준다
                val bpm = ColmiHealth.parseRealtimeHr(packet)
                if (bpm != null && bpm != 0 && plausible(bpm)) {
                    values.add(bpm)
                    times.add(System.currentTimeMillis())
                }
            }
            return false
        }

        suspend fun stopAndCollect(gatt: BluetoothGatt, rx: BluetoothGattCharacteristic, waitMs: Long) {
            sessionOpen = false
            if (!writePacket(gatt, rx, ColmiHealth.realTimeStopPacket(type))) {
                onLog("정지 패킷(0x6A) 쓰기 실패")
            }
            val stopDeadline = SystemClock.elapsedRealtime() + waitMs
            while (isConnected) {
                val remaining = stopDeadline - SystemClock.elapsedRealtime()
                if (remaining <= 0L) break
                val p = awaitSidePacket(remaining) ?: break
                collectFrame(p, allowHrQuery = false)
                if ((p[0].toInt() and 0xFF) == ColmiHealth.CMD_STOP_REAL_TIME) break
            }
        }

        try {
            for ((attemptIndex, subtype) in startSubtypes.withIndex()) {
                if (!isConnected || values.isNotEmpty()) break
                val g = gatt ?: break
                val rx = rxCharacteristic ?: break
                usedSubtype = subtype
                drainSidePackets()
                if (!writePacket(g, rx, ColmiHealth.realTimeStartPacket(type, subtype))) {
                    lastError = "실시간 측정 시작 패킷 쓰기 실패"
                    break
                }
                sessionOpen = true
                val attemptStart = SystemClock.elapsedRealtime()
                val deadline = attemptStart + maxDurationMs
                var gotFrame = false
                var lastHrQueryAt = 0L
                var hardError = false

                while (values.size < neededSamples && isConnected) {
                    val now = SystemClock.elapsedRealtime()
                    if (now >= deadline) break
                    if (!gotFrame && values.isEmpty() && silenceRetryMs > 0L &&
                        attemptIndex < startSubtypes.lastIndex && now - attemptStart >= silenceRetryMs
                    ) {
                        onLog(String.format("시작 바이트 0x%02X 무응답 → 다음 방식으로 재시도", subtype))
                        break
                    }
                    if (HrQueryPolicy.shouldQuery(
                            hrQueryEnabled = hrQueryEnabled,
                            valuesCollected = values.size,
                            neededSamples = neededSamples,
                            elapsedSinceStartMs = now - attemptStart,
                            sinceLastQueryMs = now - lastHrQueryAt
                        )
                    ) {
                        lastHrQueryAt = now
                        writePacket(g, rx, ColmiHealth.REALTIME_HR_QUERY)
                    }
                    val waitMs = minOf(1_000L, deadline - now).coerceAtLeast(1L)
                    val p = awaitSidePacket(waitMs) ?: continue
                    val cmd = p[0].toInt() and 0xFF
                    if (cmd == ColmiHealth.CMD_START_REAL_TIME && p.size >= 2 &&
                        (p[1].toInt() and 0xFF) == type
                    ) {
                        gotFrame = true
                    }
                    if (collectFrame(p, allowHrQuery = hrQueryEnabled)) {
                        hardError = true
                        break
                    }
                }

                // 항상 STOP (취소로 빠져나가는 경우는 아래 finally 에서)
                if (isConnected) stopAndCollect(g, rx, REAL_TIME_STOP_REPLY_MS)

                // gotFrame 이면 링이 시작 바이트를 받아들인 것 → 다른 시작 바이트로 재시도하지 않는다
                if (hardError || values.isNotEmpty() || !isConnected || gotFrame) break
                if (attemptIndex < startSubtypes.lastIndex) delay(RETRY_GAP_MS)
            }
        } finally {
            if (sessionOpen && isConnected) {
                val g = gatt
                val rx = rxCharacteristic
                if (g != null && rx != null) {
                    withContext(NonCancellable) {
                        try {
                            writePacket(g, rx, ColmiHealth.realTimeStopPacket(type))
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
        return RealTimeMeasureResult(type, values, times, usedSubtype, lastErrorCode, trace)
    }

    // ---------------------------------------------------------------------
    // v4: 저장 이력 조회 — Big Data(0xBC: 수면·체온·SpO2) · HRV(0x39) · 심박(0x15)
    // 모두 요청 1회 → 응답 수집 뿐이다 (스트리밍/RAW 명령 없음).
    // ---------------------------------------------------------------------

    /**
     * Big Data 요청 한 번: 요청 쓰기 → 조각 수집 → CRC 통과 프레임 반환.
     * 첫 조각을 firstTimeoutMs 동안 기다리고, 조각이 올 때마다 drainMs 를 연장한다.
     */
    suspend fun readBigData(
        request: ByteArray,
        firstTimeoutMs: Long = BIGDATA_FIRST_TIMEOUT_MS,
        drainMs: Long = BIGDATA_DRAIN_MS,
        onFirstChunk: (ByteArray) -> Unit = {}
    ): BigDataReadOutcome {
        val g = gatt ?: return BigDataReadOutcome.Disconnected
        val w = bdWriteCharacteristic ?: return BigDataReadOutcome.NoService
        val ch = bigDataChunks ?: return BigDataReadOutcome.NoService
        if (!isConnected) return BigDataReadOutcome.Disconnected

        while (ch.tryReceive().isSuccess) {
            // 지난 요청의 늦은 조각 버리기
        }
        val reassembler = BigDataReassembler()
        if (!writePacket(g, w, request)) {
            lastError = "Big Data 요청 쓰기 실패"
            return BigDataReadOutcome.WriteFailed
        }

        val frames = ArrayList<BigDataFrame>()
        var chunkCount = 0
        var deadline = SystemClock.elapsedRealtime() + firstTimeoutMs
        while (isConnected) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) break
            val chunk = withTimeoutOrNull(remaining) { ch.receiveCatching().getOrNull() } ?: break
            chunkCount += 1
            if (chunkCount == 1) onFirstChunk(chunk)
            frames.addAll(reassembler.feed(chunk))
            deadline = SystemClock.elapsedRealtime() + drainMs
        }
        return when {
            frames.isNotEmpty() -> BigDataReadOutcome.Frames(frames, chunkCount, reassembler.badCrcFrames)
            chunkCount > 0 -> BigDataReadOutcome.Unparsed(chunkCount, reassembler.badCrcFrames)
            !isConnected -> BigDataReadOutcome.Disconnected
            else -> BigDataReadOutcome.Timeout
        }
    }

    /** HRV 이력(0x39) 요청 → 하루치 30분 슬롯 48개. */
    suspend fun readHrvHistory(
        daysAgo: Int = 0,
        firstTimeoutMs: Long = HISTORY_FIRST_TIMEOUT_MS,
        idleTimeoutMs: Long = HISTORY_IDLE_TIMEOUT_MS,
        onFirstPacket: (ByteArray) -> Unit = {}
    ): HistoryBurst<HrvHistoryDone> {
        val g = gatt ?: return HistoryBurst.Disconnected
        val rx = rxCharacteristic ?: return HistoryBurst.Disconnected
        if (!isConnected) return HistoryBurst.Disconnected
        drainSidePackets()
        if (!writePacket(g, rx, ColmiHistory.hrvHistoryRequest(daysAgo))) {
            lastError = "HRV 이력 요청 쓰기 실패"
            return HistoryBurst.WriteFailed
        }
        val parser = HrvHistoryParser()
        var deadline = SystemClock.elapsedRealtime() + firstTimeoutMs
        var gotAny = false
        while (isConnected) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) break
            val p = awaitSidePacket(remaining) ?: break
            if (p.isEmpty() || (p[0].toInt() and 0xFF) != ColmiHistory.CMD_HRV_HISTORY) continue
            if (!gotAny) onFirstPacket(p)
            gotAny = true
            when (val r = parser.parse(p)) {
                is HrvHistoryParseResult.NoData -> return HistoryBurst.NoData
                is HrvHistoryParseResult.Done -> return HistoryBurst.Done(HrvHistoryDone(r.values))
                is HrvHistoryParseResult.InProgress -> deadline = SystemClock.elapsedRealtime() + idleTimeoutMs
            }
        }
        return if (isConnected) HistoryBurst.Timeout else HistoryBurst.Disconnected
    }

    /** 심박 이력(0x15) 요청 → date(폰 로컬 날짜) 하루치 슬롯 값들. */
    suspend fun readHrHistory(
        date: LocalDate,
        firstTimeoutMs: Long = HISTORY_FIRST_TIMEOUT_MS,
        idleTimeoutMs: Long = HISTORY_IDLE_TIMEOUT_MS,
        onFirstPacket: (ByteArray) -> Unit = {}
    ): HistoryBurst<HrHistoryDone> {
        val g = gatt ?: return HistoryBurst.Disconnected
        val rx = rxCharacteristic ?: return HistoryBurst.Disconnected
        if (!isConnected) return HistoryBurst.Disconnected
        drainSidePackets()
        if (!writePacket(g, rx, ColmiHistory.hrHistoryRequest(date))) {
            lastError = "심박 이력 요청 쓰기 실패"
            return HistoryBurst.WriteFailed
        }
        val parser = HrHistoryParser()
        var deadline = SystemClock.elapsedRealtime() + firstTimeoutMs
        var gotAny = false
        while (isConnected) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) break
            val p = awaitSidePacket(remaining) ?: break
            if (p.isEmpty() || (p[0].toInt() and 0xFF) != ColmiHistory.CMD_HR_HISTORY) continue
            if (!gotAny) onFirstPacket(p)
            gotAny = true
            when (val r = parser.parse(p)) {
                is HrHistoryParseResult.NoData -> return HistoryBurst.NoData
                is HrHistoryParseResult.Done -> return HistoryBurst.Done(HrHistoryDone(r.rangeMinutes, r.values))
                is HrHistoryParseResult.InProgress -> deadline = SystemClock.elapsedRealtime() + idleTimeoutMs
            }
        }
        return if (isConnected) HistoryBurst.Timeout else HistoryBurst.Disconnected
    }

    /** GATT 연결 해제 + close. 언제 호출해도 안전하다. */
    fun close() {
        isConnected = false
        rawStreamActive = false
        val g = gatt
        gatt = null
        rxCharacteristic = null
        txCharacteristic = null
        bdWriteCharacteristic = null
        bdNotifyCharacteristic = null
        hasBigData = false
        try {
            g?.disconnect()
        } catch (_: Exception) {
        }
        try {
            g?.close()
        } catch (_: Exception) {
        }
        try {
            samples?.close()
        } catch (_: Exception) {
        }
        samples = null
        try {
            sidePackets?.close()
        } catch (_: Exception) {
        }
        sidePackets = null
        try {
            bigDataChunks?.close()
        } catch (_: Exception) {
        }
        bigDataChunks = null
        connectedDeferred?.complete(false)
        servicesDeferred?.complete(false)
        descriptorWriteDeferred?.complete(false)
        connectionLost?.complete(Unit)
    }

    private fun cleanupLocal() {
        samples?.close()
        samples = null
    }

    companion object {
        private const val SERVICES_TIMEOUT_MS = 10_000L
        private const val DESCRIPTOR_TIMEOUT_MS = 3_000L

        /** 0x03 배터리 응답 대기 */
        private const val BATTERY_TIMEOUT_MS = 2_500L

        /** 0x43 걸음 버스트: 첫 패킷 대기, 패킷 사이 유휴 한도 */
        private const val STEPS_FIRST_TIMEOUT_MS = 5_000L
        private const val STEPS_IDLE_TIMEOUT_MS = 2_000L

        /** v4 Big Data: 첫 조각 대기, 조각이 올 때마다 연장하는 유휴 한도 */
        private const val BIGDATA_FIRST_TIMEOUT_MS = 6_000L
        private const val BIGDATA_DRAIN_MS = 1_200L

        /** v4 HRV·심박 이력 버스트: 첫 패킷 대기, 패킷 사이 유휴 한도 */
        private const val HISTORY_FIRST_TIMEOUT_MS = 5_000L
        private const val HISTORY_IDLE_TIMEOUT_MS = 2_000L

        /** 0x6A 정지 응답 대기 (마지막 측정값이 여기 실려 오는 펌웨어가 있다) */
        private const val REAL_TIME_STOP_REPLY_MS = 2_000L

        /** v8.6: 0x16 심박 로그 설정 응답 대기 */
        private const val HR_LOG_SETTINGS_TIMEOUT_MS = 1_500L

        /** v8.6: RAW 스트림이 도는 동안 0x69 를 막았을 때 결과 errorCode */
        const val RT_BLOCKED_BY_RAW_STREAM = -1

        /** 시작 바이트를 바꿔 재시도하기 전 짧은 간격 */
        private const val RETRY_GAP_MS = 500L

        /** Android GattStatus.GATT_ERROR — 연결 실패(흔함) */
        private const val GATT_ERROR_133 = 133

        /** Android GattStatus.GATT_CONNECTION_TIMEOUT — 연결 완료 전 링크 타임아웃 */
        private const val GATT_CONNECTION_TIMEOUT_147 = 147
    }
}
