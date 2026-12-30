package com.colmir10.sleepbridge

import android.Manifest
import android.annotation.SuppressLint
import android.app.TimePickerDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: BridgePrefs

    // v9.0: 메인 2탭 (알람 = 홈·기본 / 설정 · 권한) — 탭 전환은 두 컨테이너의 visibility 만 바꿔
    // 진행 중인 감시·테스트와 입력·결과 표시를 그대로 유지한다.
    private lateinit var tabLayoutMain: TabLayout
    private lateinit var rootScroll: ScrollView
    private lateinit var containerAlarmTab: LinearLayout
    private lateinit var containerSettingsTab: LinearLayout
    private lateinit var tvRawStreamStateNote: TextView
    private var currentTab: MainTab = MainTabPolicy.DEFAULT

    // v9.0: `알람` 탭의 1줄 경고 배너 · 다음 알람 한 줄 · `설정 · 권한` 맨 아래 접힌 `진단 · 테스트` 섹션
    private lateinit var tvAlarmTabWarning: TextView
    private lateinit var tvNextAlarm: TextView
    private lateinit var tvDiagnosticsHeader: TextView
    private lateinit var tvDiagnosticsSummary: TextView
    private lateinit var containerDiagnostics: LinearLayout
    private var diagnosticsExpanded: Boolean = DiagnosticsSectionPolicy.DEFAULT_EXPANDED

    private lateinit var tvPermissionStatus: TextView
    private lateinit var btnGrantPermissions: Button
    private lateinit var btnBattery: Button
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnScan: Button
    private lateinit var tvSelectedRing: TextView
    private lateinit var layoutScanResults: LinearLayout
    private lateinit var etManualAddress: EditText
    private lateinit var btnSaveAddress: Button
    private lateinit var switchWindowOnly: Switch
    // v8.6: 실험적 RAW 스트림 (A1 04 04) 토글 + 심박 체크박스 · RAW 10초 테스트 · 링 멈춤 경고
    private lateinit var switchRawStream: Switch
    private lateinit var cbHrWithRaw: CheckBox
    private lateinit var tvRawStreamNote: TextView
    private lateinit var btnRawStreamTest: Button
    private lateinit var tvRawStreamTestResult: TextView
    private lateinit var tvRawWedgeNotice: TextView
    private lateinit var btnPollTest: Button
    private lateinit var tvTestResult: TextView
    // v8.5: 빠른 원시 진단 (0xA1 0x03 원본 hex + 0x1E→0x9E 심박)
    private lateinit var btnQuickSensorDiag: Button
    private lateinit var tvQuickDiagResult: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnOpenLog: Button

    // v3: 배터리 · 헬스 데이터 · Health Connect
    private lateinit var tvRingBattery: TextView
    private lateinit var tvHealthValues: TextView
    private lateinit var btnReadHealthNow: Button
    private lateinit var tvHealthReadResult: TextView
    private lateinit var switchHealthBattery: Switch
    private lateinit var switchHealthHr: Switch
    private lateinit var switchHealthSpo2: Switch
    private lateinit var switchHealthSteps: Switch
    private lateinit var switchHealthConnect: Switch
    private lateinit var tvHcStatus: TextView
    private lateinit var btnHcPermissions: Button
    private lateinit var btnHcRefresh: Button
    private lateinit var tvHcResult: TextView

    // v4: 링 저장 이력 동기화 (수면·HRV·체온·SpO2·심박)
    private lateinit var btnSyncHistory: Button
    private lateinit var tvHistoryResult: TextView
    private lateinit var switchHistorySleep: Switch
    private lateinit var switchHistoryHrv: Switch
    private lateinit var switchHistoryTemp: Switch
    private lateinit var switchHistorySpo2: Switch
    private lateinit var switchHistoryHr: Switch

    // v5: 추적 종료 시 자동 이력 동기화
    private lateinit var switchAutoHistorySync: Switch

    // v8.9: 밤사이 0x16 심박 로그 기록 간격 선택기 (5분 / 10분 / 30분 / 링 값 유지 — 기본 5분)
    private lateinit var tvHrLogIntervalLabel: TextView
    private lateinit var spHrLogInterval: Spinner
    private lateinit var tvHrLogIntervalNote: TextView

    // v8: 다중 알람 (알람마다 요일·시간·창·민감도·스누즈·소리)
    private lateinit var tvSmartAlarmStatus: TextView
    private lateinit var btnAddAlarm: Button
    private lateinit var layoutAlarmList: LinearLayout
    // v8.3 → v8.4: 기본 알람 출력 방식 (소리 / 진동 / 둘 다 — 새 알람 기본값, 알람마다 편집 화면에서 따로 고름)
    private lateinit var rgAlarmOutputMode: RadioGroup
    private lateinit var tvAlarmOutputModeNote: TextView
    private lateinit var btnSmartAlarmPermission: Button
    // v8.1: Android 14+ 전체 화면 알림 권한 미허용 시 강조 경고 + 허용 버튼
    private lateinit var tvFullScreenIntentWarning: TextView
    private lateinit var btnAllowFullScreenIntent: Button
    private lateinit var tvAlarmSound: TextView
    private lateinit var btnAlarmPreview: Button
    private lateinit var btnAlarmSoundTest: Button
    private lateinit var tvAlarmTestResult: TextView
    private lateinit var tvWakeVerification: TextView

    // v8: 알람 편집 다이얼로그 상태 (알람 소리 선택 결과를 열린 다이얼로그에 반영하기 위해 보관)
    private var alarmDraft: AlarmItem? = null
    private var alarmDraftIsNew: Boolean = false
    private var alarmDraftDialog: AlertDialog? = null
    private var alarmDraftViews: AlarmEditViews? = null

    private class AlarmEditViews(
        val btnTime: Button,
        val etLabel: EditText,
        val dayBoxes: List<CheckBox>,
        val tvRepeat: TextView,
        // v8.8: 기상 창 길이 — 라디오 4개 대신 5~60분 드롭다운(Spinner)
        val spWindow: Spinner,
        val tvWindowNote: TextView,
        val windowOptions: List<Int>,
        val rgSensitivity: RadioGroup,
        val rgSnooze: RadioGroup,
        val rgOutputMode: RadioGroup,
        val tvOutputNote: TextView,
        val tvSound: TextView
    )

    private var isScanning = false
    private val scanResults = LinkedHashMap<String, ScanResult>()
    private var pollTestJob: Job? = null
    private var healthReadJob: Job? = null
    private var historySyncJob: Job? = null
    private var quickDiagJob: Job? = null
    private var rawTestJob: Job? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            updatePermissionStatus()
            val denied = results.filterValues { granted -> !granted }.keys
            if (denied.isNotEmpty()) {
                Toast.makeText(
                    this,
                    "거부된 권한: " + denied.joinToString(", ") { it.substringAfterLast('.') },
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    /** Health Connect 권한 요청 결과 (Android 14+ 플랫폼 / Android 13 이하 앱 모두 이 계약을 쓴다) */
    private val hcPermissionLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        val missing = HealthConnectWriter.requiredPermissions - granted
        val message = if (missing.isEmpty()) {
            "Health Connect 권한 허용됨 (심박 · SpO2 · 걸음 · 수면 · HRV · 체온)"
        } else {
            "Health Connect 권한 일부 거부됨: " + missing.joinToString(", ") { it.substringAfterLast('.') }
        }
        tvHcResult.text = message
        BridgeLog.log(message)
        refreshHealthConnectStatus()
    }

    /** v8: 시스템 알람음 선택 결과 → 열린 알람 편집 다이얼로그의 소리로 반영 */
    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        @Suppress("DEPRECATION")
        val uri: Uri? = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (uri == null) {
            applyDraftSound(null, null)
        } else {
            val title = try {
                RingtoneManager.getRingtone(this, uri)?.getTitle(this)
            } catch (_: Exception) {
                null
            }
            applyDraftSound(uri.toString(), title?.takeIf { it.isNotBlank() } ?: "시스템 알람음")
        }
    }

    /** v8: 내 음악 파일 선택 결과 (ACTION_OPEN_DOCUMENT audio 파일, 지속적 읽기 권한 유지) → 편집 다이얼로그의 소리 */
    private val musicPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        applyDraftSound(uri.toString(), displayNameForUri(uri))
    }

    private fun applyDraftSound(uri: String?, title: String?) {
        val draft = alarmDraft ?: return
        val updated = draft.copy(soundUri = uri, soundTitle = if (uri == null) null else title).sanitized()
        alarmDraft = updated
        alarmDraftViews?.tvSound?.text = draftSoundLabel(updated)
        BridgeLog.log("설정: 알람 소리(편집 중) = ${updated.soundDisplayName()}")
    }

    /** v8.4: 알람 편집 다이얼로그의 소리 줄 — 이 알람이 진동만이면 소리가 안 울린다고 알려 준다 */
    private fun draftSoundLabel(draft: AlarmItem): String =
        if (draft.effectiveOutputMode(prefs.alarmOutputMode) == AlarmOutputMode.VIBRATE_ONLY) {
            "알람 소리: ${draft.soundDisplayName()} (이 알람은 진동만 — 소리는 울리지 않음; 소리/둘 다로 바꾸면 쓰입니다)"
        } else {
            "알람 소리: ${draft.soundDisplayName()}"
        }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            addScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { addScanResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            btnScan.text = "R10 스캔 (10초)"
            BridgeLog.log("BLE 스캔 실패: errorCode=$errorCode")
            Toast.makeText(this@MainActivity, "스캔 실패 (오류 코드 $errorCode)", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = BridgePrefs(this)

        // v9.0: 2탭 컨테이너 + 탭바 (알람 / 설정 · 권한) + 접힌 진단 · 테스트 섹션
        tabLayoutMain = findViewById(R.id.tabLayoutMain)
        rootScroll = findViewById(R.id.rootScroll)
        containerAlarmTab = findViewById(R.id.containerAlarmTab)
        containerSettingsTab = findViewById(R.id.containerSettingsTab)
        tvAlarmTabWarning = findViewById(R.id.tvAlarmTabWarning)
        tvNextAlarm = findViewById(R.id.tvNextAlarm)
        tvDiagnosticsHeader = findViewById(R.id.tvDiagnosticsHeader)
        tvDiagnosticsSummary = findViewById(R.id.tvDiagnosticsSummary)
        containerDiagnostics = findViewById(R.id.containerDiagnostics)
        tvRawStreamStateNote = findViewById(R.id.tvRawStreamStateNote)

        tvPermissionStatus = findViewById(R.id.tvPermissionStatus)
        btnGrantPermissions = findViewById(R.id.btnGrantPermissions)
        btnBattery = findViewById(R.id.btnBattery)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnScan = findViewById(R.id.btnScan)
        tvSelectedRing = findViewById(R.id.tvSelectedRing)
        layoutScanResults = findViewById(R.id.layoutScanResults)
        etManualAddress = findViewById(R.id.etManualAddress)
        btnSaveAddress = findViewById(R.id.btnSaveAddress)
        switchWindowOnly = findViewById(R.id.switchWindowOnly)
        switchRawStream = findViewById(R.id.switchRawStream)
        cbHrWithRaw = findViewById(R.id.cbHrWithRaw)
        tvRawStreamNote = findViewById(R.id.tvRawStreamNote)
        btnRawStreamTest = findViewById(R.id.btnRawStreamTest)
        tvRawStreamTestResult = findViewById(R.id.tvRawStreamTestResult)
        tvRawWedgeNotice = findViewById(R.id.tvRawWedgeNotice)
        btnPollTest = findViewById(R.id.btnPollTest)
        tvTestResult = findViewById(R.id.tvTestResult)
        btnQuickSensorDiag = findViewById(R.id.btnQuickSensorDiag)
        tvQuickDiagResult = findViewById(R.id.tvQuickDiagResult)
        tvStatus = findViewById(R.id.tvStatus)
        btnOpenLog = findViewById(R.id.btnOpenLog)

        tvRingBattery = findViewById(R.id.tvRingBattery)
        tvHealthValues = findViewById(R.id.tvHealthValues)
        btnReadHealthNow = findViewById(R.id.btnReadHealthNow)
        tvHealthReadResult = findViewById(R.id.tvHealthReadResult)
        switchHealthBattery = findViewById(R.id.switchHealthBattery)
        switchHealthHr = findViewById(R.id.switchHealthHr)
        switchHealthSpo2 = findViewById(R.id.switchHealthSpo2)
        switchHealthSteps = findViewById(R.id.switchHealthSteps)
        switchHealthConnect = findViewById(R.id.switchHealthConnect)
        tvHcStatus = findViewById(R.id.tvHcStatus)
        btnHcPermissions = findViewById(R.id.btnHcPermissions)
        btnHcRefresh = findViewById(R.id.btnHcRefresh)
        tvHcResult = findViewById(R.id.tvHcResult)

        btnSyncHistory = findViewById(R.id.btnSyncHistory)
        tvHistoryResult = findViewById(R.id.tvHistoryResult)
        switchHistorySleep = findViewById(R.id.switchHistorySleep)
        switchHistoryHrv = findViewById(R.id.switchHistoryHrv)
        switchHistoryTemp = findViewById(R.id.switchHistoryTemp)
        switchHistorySpo2 = findViewById(R.id.switchHistorySpo2)
        switchHistoryHr = findViewById(R.id.switchHistoryHr)
        switchAutoHistorySync = findViewById(R.id.switchAutoHistorySync)

        // v8.9: 밤사이 0x16 심박 로그 기록 간격 선택기
        tvHrLogIntervalLabel = findViewById(R.id.tvHrLogIntervalLabel)
        spHrLogInterval = findViewById(R.id.spHrLogInterval)
        tvHrLogIntervalNote = findViewById(R.id.tvHrLogIntervalNote)

        // v8: 다중 알람
        tvSmartAlarmStatus = findViewById(R.id.tvSmartAlarmStatus)
        btnAddAlarm = findViewById(R.id.btnAddAlarm)
        layoutAlarmList = findViewById(R.id.layoutAlarmList)
        btnSmartAlarmPermission = findViewById(R.id.btnSmartAlarmPermission)
        rgAlarmOutputMode = findViewById(R.id.rgAlarmOutputMode)
        tvAlarmOutputModeNote = findViewById(R.id.tvAlarmOutputModeNote)
        tvFullScreenIntentWarning = findViewById(R.id.tvFullScreenIntentWarning)
        btnAllowFullScreenIntent = findViewById(R.id.btnAllowFullScreenIntent)
        tvAlarmSound = findViewById(R.id.tvAlarmSound)
        btnAlarmPreview = findViewById(R.id.btnAlarmPreview)
        btnAlarmSoundTest = findViewById(R.id.btnAlarmSoundTest)
        tvAlarmTestResult = findViewById(R.id.tvAlarmTestResult)
        tvWakeVerification = findViewById(R.id.tvWakeVerification)

        loadPrefsIntoUi()
        attachListeners()
        setupMainTabs(savedInstanceState?.getString(MainTabPolicy.STATE_KEY_SELECTED_TAB))
        // v9.0: `진단 · 테스트` 섹션은 기본 접힘 — 화면 회전 때만 보던 상태를 복원한다
        applyDiagnosticsExpanded(
            DiagnosticsSectionPolicy.restoredExpanded(
                if (savedInstanceState?.containsKey(DiagnosticsSectionPolicy.STATE_KEY_EXPANDED) == true) {
                    savedInstanceState.getBoolean(DiagnosticsSectionPolicy.STATE_KEY_EXPANDED)
                } else {
                    null
                }
            )
        )
        updatePermissionStatus()
        renderScanResults()
        renderBattery(BridgeLog.ringBattery.value)
        updateHealthValuesText()
        refreshHealthConnectStatus()
        refreshVerificationUi(null)
        refreshAlarmUi()
        updateRawWedgeNotice()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    BridgeLog.status.collect { text -> tvStatus.text = text }
                }
                launch {
                    BridgeLog.ringBattery.collect { state -> renderBattery(state) }
                }
                launch {
                    BridgeLog.latestHr.collect { updateHealthValuesText() }
                }
                launch {
                    BridgeLog.latestSpo2.collect { updateHealthValuesText() }
                }
                launch {
                    BridgeLog.stepsToday.collect { updateHealthValuesText() }
                }
                launch {
                    BridgeLog.hcCounts.collect { refreshHealthConnectStatus() }
                }
                launch {
                    BridgeLog.lastVerification.collect { record -> refreshVerificationUi(record) }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::prefs.isInitialized) {
            updatePermissionStatus()
            refreshHealthConnectStatus()
            refreshAlarmUi()
            refreshVerificationUi(null)
            updateRawWedgeNotice()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // v9.0: 화면 회전·프로세스 복원 뒤에도 보고 있던 탭과 `진단 · 테스트` 펼침 상태를 유지
        outState.putString(MainTabPolicy.STATE_KEY_SELECTED_TAB, MainTabPolicy.stateName(currentTab))
        outState.putBoolean(DiagnosticsSectionPolicy.STATE_KEY_EXPANDED, diagnosticsExpanded)
    }

    override fun onDestroy() {
        super.onDestroy()
        // 폴링 테스트는 화면이 닫히면 함께 끝난다 (lifecycleScope가 취소됨). 스캔만 명시적으로 멈춘다.
        if (isScanning) {
            isScanning = false
            try {
                val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                manager.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
            } catch (_: Exception) {
            }
        }
    }

    // ---------------------------------------------------------------------
    // UI 초기화 · 설정
    // ---------------------------------------------------------------------

    private fun loadPrefsIntoUi() {
        tvSelectedRing.text = prefs.ringAddress?.let { "선택된 R10: $it" } ?: "선택된 R10: 없음"
        etManualAddress.setText(prefs.ringAddress ?: "")
        switchWindowOnly.isChecked = prefs.onlyInWindow
        switchRawStream.isChecked = prefs.rawStreamEnabled
        cbHrWithRaw.isChecked = prefs.hrWithRaw
        updateRawStreamNote()
        switchHealthBattery.isChecked = prefs.healthBattery
        switchHealthHr.isChecked = prefs.healthHeartRate
        switchHealthSpo2.isChecked = prefs.healthSpo2
        switchHealthSteps.isChecked = prefs.healthSteps
        switchHealthConnect.isChecked = prefs.healthConnect
        switchHistorySleep.isChecked = prefs.historySleep
        switchHistoryHrv.isChecked = prefs.historyHrv
        switchHistoryTemp.isChecked = prefs.historyTemperature
        switchHistorySpo2.isChecked = prefs.historySpo2
        switchHistoryHr.isChecked = prefs.historyHeartRate
        switchAutoHistorySync.isChecked = prefs.autoHistorySync
        // v8.9: 밤사이 0x16 심박 로그 기록 간격 선택기 — 저장값(없으면 기본 5분)을 선택해 둔다
        tvHrLogIntervalLabel.text = HrLogIntervalPolicy.SETTING_LABEL
        tvHrLogIntervalNote.text = HrLogIntervalPolicy.NOTE_TEXT
        spHrLogInterval.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            HrLogIntervalChoice.labels()
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spHrLogInterval.setSelection(HrLogIntervalChoice.indexOf(prefs.hrLogIntervalChoice), false)

        // v8: 다중 알람 목록은 refreshAlarmUi() 에서 채운다
        // v8.3: 알람 출력 방식 라디오 (저장된 값 — 없으면 기본 '둘 다')
        rgAlarmOutputMode.check(radioIdForMode(prefs.alarmOutputMode))
        refreshAlarmSoundUi()
    }

    private fun attachListeners() {
        btnGrantPermissions.setOnClickListener {
            val missing = requiredPermissions().filter { !hasPermission(it) }
            if (missing.isEmpty()) {
                Toast.makeText(this, "필요한 권한이 모두 허용되어 있습니다", Toast.LENGTH_SHORT).show()
            } else {
                permissionLauncher.launch(missing.toTypedArray())
            }
        }
        btnBattery.setOnClickListener { openBatteryOptimizationSettings() }
        btnScan.setOnClickListener { if (isScanning) stopScan() else startScan() }
        btnSaveAddress.setOnClickListener {
            val text = etManualAddress.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                Toast.makeText(this, "MAC 주소를 입력하세요 (예: AA:BB:CC:DD:EE:FF)", Toast.LENGTH_LONG).show()
            } else {
                saveRingAddress(text)
            }
        }
        switchWindowOnly.setOnCheckedChangeListener { _, checked ->
            prefs.onlyInWindow = checked
            BridgeLog.log("설정: 기상 창에서만 R10 연결 = ${if (checked) "ON" else "OFF"}")
            if (prefs.hasEnabledAlarm()) {
                // 스마트 알람도 같은 토글을 쓴다 — ON = 기상 창에서만 연결 / OFF = 밤새 연결(기준선 수집)
                AlarmScheduler.scheduleNext(this)
                refreshSmartAlarmStatus()
            }
        }
        btnPollTest.setOnClickListener { togglePollTest() }
        btnQuickSensorDiag.setOnClickListener { toggleQuickSensorDiag() }
        btnRawStreamTest.setOnClickListener { toggleRawStreamTest() }
        // v8.6 → v8.7: RAW 스트림 토글 (기본 OFF — 진단·테스트 탭) + 심박수도 같이 보기 체크박스 (홈)
        switchRawStream.setOnCheckedChangeListener { _, checked ->
            prefs.rawStreamEnabled = checked
            BridgeLog.log("설정: RAW 스트림(실시간 움직임 A1 04 04) = ${if (checked) "ON" else "OFF"}")
            updateRawStreamNote()
        }
        cbHrWithRaw.setOnCheckedChangeListener { _, checked ->
            prefs.hrWithRaw = checked
            BridgeLog.log("설정: 심박수도 같이 보기(창 시작 1회) = ${if (checked) "ON" else "OFF"}")
            updateRawStreamNote()
        }

        switchHealthBattery.setOnCheckedChangeListener { _, checked ->
            prefs.healthBattery = checked
            BridgeLog.log("설정: 추적 중 배터리 읽기 = ${if (checked) "ON" else "OFF"}")
        }
        switchHealthHr.setOnCheckedChangeListener { _, checked ->
            prefs.healthHeartRate = checked
            BridgeLog.log("설정: 추적 중 심박 측정 = ${if (checked) "ON" else "OFF"}")
        }
        switchHealthSpo2.setOnCheckedChangeListener { _, checked ->
            prefs.healthSpo2 = checked
            BridgeLog.log("설정: 추적 중 SpO2 측정 = ${if (checked) "ON" else "OFF"}")
        }
        switchHealthSteps.setOnCheckedChangeListener { _, checked ->
            prefs.healthSteps = checked
            BridgeLog.log("설정: 추적 중 걸음 읽기 = ${if (checked) "ON" else "OFF"}")
        }
        switchHealthConnect.setOnCheckedChangeListener { _, checked ->
            prefs.healthConnect = checked
            BridgeLog.log("설정: Health Connect 기록 = ${if (checked) "ON" else "OFF"}")
        }
        btnReadHealthNow.setOnClickListener { toggleHealthRead() }
        btnHcPermissions.setOnClickListener { requestHcPermissions() }
        btnHcRefresh.setOnClickListener {
            refreshHealthConnectStatus()
            Toast.makeText(this, "Health Connect 상태를 다시 확인했습니다", Toast.LENGTH_SHORT).show()
        }

        // v4: 링 저장 이력 동기화 토글 · 버튼
        switchHistorySleep.setOnCheckedChangeListener { _, checked ->
            prefs.historySleep = checked
            BridgeLog.log("설정: 이력 동기화 — 수면 = ${if (checked) "ON" else "OFF"}")
        }
        switchHistoryHrv.setOnCheckedChangeListener { _, checked ->
            prefs.historyHrv = checked
            BridgeLog.log("설정: 이력 동기화 — HRV = ${if (checked) "ON" else "OFF"}")
        }
        switchHistoryTemp.setOnCheckedChangeListener { _, checked ->
            prefs.historyTemperature = checked
            BridgeLog.log("설정: 이력 동기화 — 체온 = ${if (checked) "ON" else "OFF"}")
        }
        switchHistorySpo2.setOnCheckedChangeListener { _, checked ->
            prefs.historySpo2 = checked
            BridgeLog.log("설정: 이력 동기화 — SpO2 = ${if (checked) "ON" else "OFF"}")
        }
        switchHistoryHr.setOnCheckedChangeListener { _, checked ->
            prefs.historyHeartRate = checked
            BridgeLog.log("설정: 이력 동기화 — 심박 = ${if (checked) "ON" else "OFF"}")
        }
        // v5: 기상 완료 직후 자동 이력 동기화
        switchAutoHistorySync.setOnCheckedChangeListener { _, checked ->
            prefs.autoHistorySync = checked
            BridgeLog.log("설정: 기상 완료 시 자동 이력 동기화 = ${if (checked) "ON" else "OFF"}")
        }
        // v8.9: 밤사이 심박 기록 간격(0x16) — 선택은 저장만 하고 다음 링 연결·동기화 때 링에 반영된다
        spHrLogInterval.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, selectedView: View?, position: Int, id: Long) {
                val choice = HrLogIntervalChoice.choiceAt(position)
                if (choice == prefs.hrLogIntervalChoice) return
                prefs.hrLogIntervalChoice = choice
                BridgeLog.log(
                    "설정: 밤사이 심박 기록 간격(0x16) = ${choice.label} — ${HrLogIntervalPolicy.APPLIED_LATER_TEXT}"
                )
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        btnSyncHistory.setOnClickListener { toggleHistorySync() }

        // ---- v8: 다중 알람 ----
        btnAddAlarm.setOnClickListener { showAlarmEditDialog(null) }
        btnSmartAlarmPermission.setOnClickListener { showSmartAlarmPermissionStatus() }
        btnAllowFullScreenIntent.setOnClickListener {
            BridgeLog.log("설정: 전체 화면 알림 허용 설정 화면 열기")
            AlarmScheduler.openFullScreenIntentSettings(this)
        }
        btnAlarmPreview.setOnClickListener { openAlarmPreview() }
        btnAlarmSoundTest.setOnClickListener { scheduleAlarmSoundTest() }
        // v8.3 → v8.4: 기본 알람 출력 방식 (소리 / 진동 / 둘 다) — 새 알람 기본값 · 이전 알람 폴백
        rgAlarmOutputMode.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == -1) return@setOnCheckedChangeListener
            val mode = modeForRadioId(checkedId)
            if (prefs.alarmOutputMode != mode) {
                prefs.alarmOutputMode = mode
                BridgeLog.log("설정: 기본 알람 출력 방식(새 알람 기본값) = ${mode.label} (${mode.statusText})")
            }
            // 이전 알람(자기 출력 방식 없음)의 카드 배지·테스트 출력도 이 값을 따르므로 목록까지 다시 그린다
            refreshAlarmUi()
            refreshAlarmDraftUi()
        }
        btnOpenLog.setOnClickListener { startActivity(Intent(this, LogActivity::class.java)) }

        // v9.0: `알람` 탭의 1줄 경고 배너 → 누르면 `설정 · 권한` 탭으로 바로 이동
        tvAlarmTabWarning.setOnClickListener {
            selectMainTab(MainTab.SETTINGS)
            if (currentTab == MainTab.SETTINGS) rootScroll.scrollTo(0, 0)
        }
        // v9.0: 접힌 `진단 · 테스트` 섹션 헤더 — 누르면 펼치고 접는다
        tvDiagnosticsHeader.setOnClickListener {
            applyDiagnosticsExpanded(DiagnosticsSectionPolicy.toggled(diagnosticsExpanded))
        }
    }

    // ---------------------------------------------------------------------
    // v9.0: 메인 2탭 — `알람`(홈, 기본) / `설정 · 권한`
    //   탭 전환은 컨테이너 visibility 만 바꾼다 → 진행 중인 스마트 알람 감시·테스트
    //   코루틴, 각 결과 TextView, 입력값이 그대로 유지된다(화면 재생성 없음).
    //   `설정 · 권한` 맨 아래의 `진단 · 테스트` 섹션은 기본 접힘(헤더를 누르면 펼침).
    // ---------------------------------------------------------------------

    private fun setupMainTabs(savedTabName: String?) {
        tabLayoutMain.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                applyMainTab(MainTabPolicy.fromPosition(tab.position), scrollToTop = true)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}

            override fun onTabReselected(tab: TabLayout.Tab) {
                rootScroll.scrollTo(0, 0)
            }
        })
        selectMainTab(MainTabPolicy.fromStoredName(savedTabName))
    }

    private fun selectMainTab(tab: MainTab) {
        val target = tabLayoutMain.getTabAt(tab.position)
        if (target != null && tabLayoutMain.selectedTabPosition != tab.position) {
            target.select() // 리스너가 applyMainTab 을 부른다
        } else {
            applyMainTab(tab, scrollToTop = false)
        }
    }

    private fun applyMainTab(tab: MainTab, scrollToTop: Boolean) {
        currentTab = tab
        val settings = MainTabPolicy.showsSettings(tab)
        containerAlarmTab.visibility = if (settings) View.GONE else View.VISIBLE
        containerSettingsTab.visibility = if (settings) View.VISIBLE else View.GONE
        if (scrollToTop) rootScroll.scrollTo(0, 0)
    }

    /** v9.0: `설정 · 권한` 맨 아래 `진단 · 테스트` 섹션 펼침/접힘 (기본 접힘) */
    private fun applyDiagnosticsExpanded(expanded: Boolean) {
        diagnosticsExpanded = expanded
        containerDiagnostics.visibility = if (expanded) View.VISIBLE else View.GONE
        tvDiagnosticsHeader.text = DiagnosticsSectionPolicy.headerText(expanded)
        tvDiagnosticsSummary.text = DiagnosticsSectionPolicy.summaryText(expanded)
    }

    /**
     * v9.0: `알람` 탭 맨 위의 1줄 경고 배너 — 아래 중 하나라도 해당할 때만 보인다.
     *  - 블루투스 · 알림 · 정확한 알람 · 전체 화면 알림 권한 중 하나라도 없음
     *  - R10 MAC 주소가 아직 저장되지 않음
     *  - RAW 스트림 멈춤 경고(ring wedge 또는 RAW 가 켜진 채 남았을 수 있음)
     * 문구·판정은 순수 Kotlin [AlarmTabWarningPolicy] 에 두어 단위 테스트한다.
     */
    private fun updateAlarmTabWarningBanner() {
        if (!::tvAlarmTabWarning.isInitialized || !::prefs.isInitialized) return
        val bluetoothGranted = requiredPermissions()
            .filter { it != Manifest.permission.POST_NOTIFICATIONS }
            .all { hasPermission(it) }
        val notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        val reasons = AlarmTabWarningPolicy.reasons(
            bluetoothGranted = bluetoothGranted,
            notificationsGranted = notificationsGranted,
            exactAlarmAllowed = AlarmScheduler.canScheduleExactAlarms(this),
            fullScreenIntentAllowed = AlarmScheduler.canUseFullScreenIntent(this),
            hasRingAddress = !prefs.ringAddress.isNullOrBlank(),
            rawWedgeWarning = prefs.rawWedgeNotice || prefs.rawStreamMayBeRunning
        )
        if (reasons.isEmpty()) {
            tvAlarmTabWarning.visibility = View.GONE
            tvAlarmTabWarning.text = ""
        } else {
            tvAlarmTabWarning.visibility = View.VISIBLE
            tvAlarmTabWarning.text = AlarmTabWarningPolicy.bannerText(reasons)
        }
    }

    // ---------------------------------------------------------------------
    // v8.3: 알람 출력 방식 (소리 / 진동 / 둘 다)
    // ---------------------------------------------------------------------

    private fun modeForRadioId(checkedId: Int): AlarmOutputMode = when (checkedId) {
        R.id.rbAlarmModeSound -> AlarmOutputMode.SOUND_ONLY
        R.id.rbAlarmModeVibrate -> AlarmOutputMode.VIBRATE_ONLY
        else -> AlarmOutputMode.SOUND_AND_VIBRATE
    }

    private fun radioIdForMode(mode: AlarmOutputMode): Int = when (mode) {
        AlarmOutputMode.SOUND_ONLY -> R.id.rbAlarmModeSound
        AlarmOutputMode.VIBRATE_ONLY -> R.id.rbAlarmModeVibrate
        AlarmOutputMode.SOUND_AND_VIBRATE -> R.id.rbAlarmModeBoth
    }

    /** v8.4: 알람 편집 다이얼로그의 알람별 출력 방식 라디오 ID ↔ 모드 */
    private fun editModeForRadioId(checkedId: Int): AlarmOutputMode = when (checkedId) {
        R.id.rbEditModeSound -> AlarmOutputMode.SOUND_ONLY
        R.id.rbEditModeVibrate -> AlarmOutputMode.VIBRATE_ONLY
        else -> AlarmOutputMode.SOUND_AND_VIBRATE
    }

    private fun editRadioIdForMode(mode: AlarmOutputMode): Int = when (mode) {
        AlarmOutputMode.SOUND_ONLY -> R.id.rbEditModeSound
        AlarmOutputMode.VIBRATE_ONLY -> R.id.rbEditModeVibrate
        AlarmOutputMode.SOUND_AND_VIBRATE -> R.id.rbEditModeBoth
    }

    private fun refreshAlarmOutputModeUi() {
        if (!::tvAlarmOutputModeNote.isInitialized) return
        val mode = prefs.alarmOutputMode
        tvAlarmOutputModeNote.text = "새 알람 기본값: ${mode.label} · ${mode.note}"
    }

    // ---------------------------------------------------------------------
    // v8: 다중 알람 목록 · 편집 다이얼로그 · 다음 알람 상태 · 테스트 소리
    // ---------------------------------------------------------------------

    private fun refreshAlarmUi() {
        renderAlarmList()
        refreshSmartAlarmStatus()
        refreshAlarmSoundUi()
        refreshAlarmOutputModeUi()
        refreshFullScreenIntentUi()
    }

    /**
     * v8.1: Android 14+(API 34+) 에서 `NotificationManager.canUseFullScreenIntent()` 를 실제로 확인해,
     * 미허용이면 강조 경고와 `전체 화면 알림 허용하기` 버튼(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)을
     * 보여 준다. (소리·진동은 이 권한과 무관하게 정각에 울리지만, 잠금화면 위 알람 화면이 바로 뜨지 않을 수 있다)
     */
    private fun refreshFullScreenIntentUi() {
        if (!::tvFullScreenIntentWarning.isInitialized || !::btnAllowFullScreenIntent.isInitialized) return
        val needsCheck = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        val allowed = AlarmScheduler.canUseFullScreenIntent(this)
        val showWarning = needsCheck && !allowed
        tvFullScreenIntentWarning.visibility = if (showWarning) View.VISIBLE else View.GONE
        btnAllowFullScreenIntent.visibility = if (showWarning) View.VISIBLE else View.GONE
        updateAlarmTabWarningBanner()
    }

    /** 알람 목록을 바꾼 뒤: 다음 알람 재예약 + 상태·테스트 소리 갱신 */
    private fun rescheduleSmartAlarm() {
        val plan = AlarmScheduler.scheduleNext(this)
        if (plan == null) AlarmScheduler.cancelAll(this)
        refreshSmartAlarmStatus()
        refreshAlarmSoundUi()
    }

    /** 알람 카드 목록 — 큰 시각 · 요일 요약 · 라벨 · 창/민감도/스누즈 · 개별 ON/OFF */
    private fun renderAlarmList() {
        if (!::layoutAlarmList.isInitialized) return
        layoutAlarmList.removeAllViews()
        val items = prefs.loadAlarms()
        for (item in items) {
            val card = layoutInflater.inflate(R.layout.item_alarm_card, layoutAlarmList, false)
            val tvClock = card.findViewById<TextView>(R.id.tvAlarmCardClock)
            val tvMode = card.findViewById<TextView>(R.id.tvAlarmCardMode)
            val tvTitle = card.findViewById<TextView>(R.id.tvAlarmCardTitle)
            val tvDetail = card.findViewById<TextView>(R.id.tvAlarmCardDetail)
            val sw = card.findViewById<Switch>(R.id.switchAlarmCardEnabled)
            val clock = String.format(Locale.US, "%02d:%02d", item.hour, item.minute)
            tvClock.text = clock
            // v8.4: 이 알람의 출력 방식 배지 (소리 / 진동 / 둘 다 — 자기 값이 없으면 전역 기본값)
            tvMode.text = item.outputBadge(prefs.alarmOutputMode)
            tvTitle.text = listOf(item.repeatSummary(), item.label)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            tvDetail.text = buildString {
                append(item.cardDetail())
                if (item.soundUri != null) append(" · 소리 ").append(item.soundDisplayName())
            }
            card.alpha = if (item.enabled) 1f else 0.45f
            sw.isChecked = item.enabled
            sw.setOnCheckedChangeListener { _, checked ->
                prefs.setAlarmEnabled(item.id, checked)
                card.alpha = if (checked) 1f else 0.45f
                val name = if (item.label.isNotBlank()) " (${item.label})" else ""
                BridgeLog.log("설정: 알람 ${if (checked) "ON" else "OFF"} — ${item.repeatSummary()} $clock$name")
                rescheduleSmartAlarm()
                if (checked) checkSmartAlarmPermissionsAfterEnable()
            }
            card.setOnClickListener { showAlarmEditDialog(item) }
            layoutAlarmList.addView(card)
        }
    }

    /** 편집 다이얼로그 안의 현재 상태(시각·요일·출력 방식·소리)를 다시 그린다 */
    private fun refreshAlarmDraftUi() {
        val draft = alarmDraft ?: return
        val views = alarmDraftViews ?: return
        views.btnTime.text = String.format(Locale.US, "%02d:%02d", draft.hour, draft.minute)
        val mask = collectMask(views.dayBoxes)
        views.tvRepeat.text = "반복: ${AlarmItem.describeDaysMask(mask)}" +
            if (mask == 0) " (한 번 울린 뒤 자동 OFF)" else ""
        val mode = draft.effectiveOutputMode(prefs.alarmOutputMode)
        views.tvOutputNote.text = "${mode.label}: ${mode.note}"
        views.tvSound.text = draftSoundLabel(draft)
        views.tvWindowNote.text = windowNoteText(draft.hour, draft.minute, draft.windowMinutes)
    }

    /**
     * v8.8: 편집 다이얼로그의 기상 창 안내 — 목표 시각과 창 시작 시각, 그 안의 30초 평가 구간 수를 보여 준다.
     * 문구 계산은 순수 Kotlin [AlarmItem.windowNoteText] 에 두어 단위 테스트한다.
     */
    private fun windowNoteText(hour: Int, minute: Int, windowMinutes: Int): String =
        AlarmItem.windowNoteText(hour, minute, windowMinutes)

    private fun collectMask(boxes: List<CheckBox>): Int {
        var mask = 0
        boxes.forEachIndexed { index, box -> if (box.isChecked) mask = mask or (1 shl index) }
        return mask
    }

    private fun setDays(boxes: List<CheckBox>, mask: Int) {
        boxes.forEachIndexed { index, box -> box.isChecked = ((mask shr index) and 1) == 1 }
        refreshAlarmDraftUi()
    }

    /**
     * v8: 알람 추가/편집 다이얼로그.
     *  - 시각(TimePicker) · 라벨 · 반복 요일(매일/평일/주말/1회성 프리셋 + 요일 7개) · 기상 창 · 민감도 ·
     *    스누즈 · 이 알람의 소리(시스템 알람음 / 내 음악 파일 / 기본값) · 저장 · 삭제(편집 시).
     */
    private fun showAlarmEditDialog(existing: AlarmItem?) {
        val isNew = existing == null
        val draft = existing ?: AlarmItem(
            id = AlarmItem.newId(),
            label = "",
            enabled = true,
            hour = AlarmItem.DEFAULT_HOUR,
            minute = AlarmItem.DEFAULT_MINUTE,
            repeatDaysMask = AlarmItem.ALL_DAYS_MASK,
            windowMinutes = AlarmItem.DEFAULT_WINDOW_MINUTES,
            sensitivity = AlarmSensitivity.NORMAL,
            snoozeMinutes = AlarmItem.DEFAULT_SNOOZE_MINUTES,
            soundUri = null,
            soundTitle = null,
            // v8.4: 새 알람은 전역 기본 출력 방식으로 시작한다 (편집 화면에서 바꿀 수 있음)
            outputMode = prefs.alarmOutputMode
        )
        alarmDraft = draft
        alarmDraftIsNew = isNew

        val view = layoutInflater.inflate(R.layout.dialog_alarm_edit, null)
        val btnTime = view.findViewById<Button>(R.id.btnAlarmEditTime)
        val etLabel = view.findViewById<EditText>(R.id.etAlarmLabel)
        val dayBoxes = listOf(
            view.findViewById<CheckBox>(R.id.cbEditMon),
            view.findViewById<CheckBox>(R.id.cbEditTue),
            view.findViewById<CheckBox>(R.id.cbEditWed),
            view.findViewById<CheckBox>(R.id.cbEditThu),
            view.findViewById<CheckBox>(R.id.cbEditFri),
            view.findViewById<CheckBox>(R.id.cbEditSat),
            view.findViewById<CheckBox>(R.id.cbEditSun)
        )
        val tvRepeat = view.findViewById<TextView>(R.id.tvAlarmEditRepeat)
        val spWindow = view.findViewById<Spinner>(R.id.spEditWindow)
        val tvWindowNote = view.findViewById<TextView>(R.id.tvAlarmEditWindowNote)
        val rgSensitivity = view.findViewById<RadioGroup>(R.id.rgEditSensitivity)
        val rgSnooze = view.findViewById<RadioGroup>(R.id.rgEditSnooze)
        val rgOutputMode = view.findViewById<RadioGroup>(R.id.rgEditOutputMode)
        val tvOutputNote = view.findViewById<TextView>(R.id.tvAlarmEditOutputNote)
        val tvSound = view.findViewById<TextView>(R.id.tvAlarmEditSound)
        val btnSound = view.findViewById<Button>(R.id.btnAlarmEditSound)
        val btnPresetDaily = view.findViewById<Button>(R.id.btnPresetDaily)
        val btnPresetWeekdays = view.findViewById<Button>(R.id.btnPresetWeekdays)
        val btnPresetWeekends = view.findViewById<Button>(R.id.btnPresetWeekends)
        val btnPresetOnce = view.findViewById<Button>(R.id.btnPresetOnce)

        etLabel.setText(draft.label)
        dayBoxes.forEachIndexed { index, box -> box.isChecked = ((draft.repeatDaysMask shr index) and 1) == 1 }
        // v8.8: 기상 창 길이 드롭다운 — 5~60분 5분 간격(현재 값이 목록에 없으면 끼워 넣음)
        val windowOptions = AlarmItem.windowChoicesFor(draft.windowMinutes)
        spWindow.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            windowOptions.map { "${it}분" }
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spWindow.setSelection(windowOptions.indexOf(draft.windowMinutes).coerceAtLeast(0), false)
        spWindow.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, selectedView: View?, position: Int, id: Long) {
                val current = alarmDraft ?: return
                val chosen = windowOptions.getOrElse(position) { current.windowMinutes }
                if (chosen == current.windowMinutes) return
                alarmDraft = current.copy(windowMinutes = chosen)
                refreshAlarmDraftUi()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        when (draft.sensitivity) {
            AlarmSensitivity.LOW -> rgSensitivity.check(R.id.rbEditSensLow)
            AlarmSensitivity.HIGH -> rgSensitivity.check(R.id.rbEditSensHigh)
            else -> rgSensitivity.check(R.id.rbEditSensNormal)
        }
        if (draft.snoozeMinutes == 10) rgSnooze.check(R.id.rbEditSnooze10) else rgSnooze.check(R.id.rbEditSnooze5)
        // v8.4: 이 알람의 출력 방식 — 이전 알람(값 없음)이면 전역 기본값을 보여 주고, 저장하면 이 알람 값으로 확정
        rgOutputMode.check(editRadioIdForMode(draft.effectiveOutputMode(prefs.alarmOutputMode)))

        alarmDraftViews = AlarmEditViews(
            btnTime, etLabel, dayBoxes, tvRepeat, spWindow, tvWindowNote, windowOptions, rgSensitivity, rgSnooze,
            rgOutputMode, tvOutputNote, tvSound
        )

        btnTime.setOnClickListener {
            val d = alarmDraft ?: return@setOnClickListener
            TimePickerDialog(this, { _, hour, minute ->
                alarmDraft = alarmDraft?.copy(hour = hour, minute = minute)
                refreshAlarmDraftUi()
            }, d.hour, d.minute, false).show()
        }
        dayBoxes.forEach { box -> box.setOnCheckedChangeListener { _, _ -> refreshAlarmDraftUi() } }
        btnPresetDaily.setOnClickListener { setDays(dayBoxes, AlarmItem.ALL_DAYS_MASK) }
        btnPresetWeekdays.setOnClickListener { setDays(dayBoxes, AlarmItem.WEEKDAY_MASK) }
        btnPresetWeekends.setOnClickListener { setDays(dayBoxes, AlarmItem.WEEKEND_MASK) }
        btnPresetOnce.setOnClickListener { setDays(dayBoxes, 0) }
        rgOutputMode.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == -1) return@setOnCheckedChangeListener
            val current = alarmDraft ?: return@setOnCheckedChangeListener
            alarmDraft = current.copy(outputMode = editModeForRadioId(checkedId))
            refreshAlarmDraftUi()
        }
        btnSound.setOnClickListener { showAlarmSoundChooser() }

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (isNew) "알람 추가" else "알람 편집")
            .setView(view)
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
            .apply { if (!isNew) setNeutralButton("삭제", null) }
            .create()
        alarmDraftDialog = dialog
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { saveAlarmDraft() }
            if (!isNew) dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { confirmDeleteAlarm() }
        }
        dialog.setOnDismissListener {
            if (alarmDraftDialog === dialog) {
                alarmDraftDialog = null
                alarmDraftViews = null
                alarmDraft = null
            }
        }
        dialog.show()
        refreshAlarmDraftUi()
    }

    private fun saveAlarmDraft() {
        val draft = alarmDraft ?: return
        val views = alarmDraftViews ?: return
        val mask = collectMask(views.dayBoxes)
        val window = views.windowOptions.getOrElse(views.spWindow.selectedItemPosition) { draft.windowMinutes }
        val sensitivity = when (views.rgSensitivity.checkedRadioButtonId) {
            R.id.rbEditSensLow -> AlarmSensitivity.LOW
            R.id.rbEditSensHigh -> AlarmSensitivity.HIGH
            else -> AlarmSensitivity.NORMAL
        }
        val snooze = if (views.rgSnooze.checkedRadioButtonId == R.id.rbEditSnooze10) 10 else 5
        val outputMode = when (views.rgOutputMode.checkedRadioButtonId) {
            R.id.rbEditModeSound -> AlarmOutputMode.SOUND_ONLY
            R.id.rbEditModeVibrate -> AlarmOutputMode.VIBRATE_ONLY
            R.id.rbEditModeBoth -> AlarmOutputMode.SOUND_AND_VIBRATE
            else -> draft.effectiveOutputMode(prefs.alarmOutputMode)
        }
        val saved = draft.copy(
            label = views.etLabel.text?.toString()?.trim().orEmpty(),
            repeatDaysMask = mask,
            windowMinutes = window,
            sensitivity = sensitivity,
            snoozeMinutes = snooze,
            outputMode = outputMode
        ).sanitized()
        prefs.upsertAlarm(saved)
        val clock = String.format(Locale.US, "%02d:%02d", saved.hour, saved.minute)
        val name = if (saved.label.isNotBlank()) " (${saved.label})" else ""
        BridgeLog.log(
            "설정: 알람 ${if (alarmDraftIsNew) "추가" else "수정"} — ${saved.repeatSummary()} $clock$name · " +
                "${saved.cardDetail()} · 출력 ${outputMode.label} · 소리 ${saved.soundDisplayName()} · ${if (saved.enabled) "ON" else "OFF"}"
        )
        alarmDraftDialog?.dismiss()
        rescheduleSmartAlarm()
        renderAlarmList()
        if (saved.enabled) checkSmartAlarmPermissionsAfterEnable()
    }

    private fun confirmDeleteAlarm() {
        val draft = alarmDraft ?: return
        val clock = String.format(Locale.US, "%02d:%02d", draft.hour, draft.minute)
        val name = if (draft.label.isNotBlank()) " (${draft.label})" else ""
        AlertDialog.Builder(this)
            .setTitle("알람 삭제")
            .setMessage("${draft.repeatSummary()} $clock$name 알람을 삭제할까요?")
            .setPositiveButton("삭제") { _, _ ->
                prefs.deleteAlarm(draft.id)
                BridgeLog.log("설정: 알람 삭제 — ${draft.repeatSummary()} $clock$name")
                alarmDraftDialog?.dismiss()
                rescheduleSmartAlarm()
                renderAlarmList()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun checkSmartAlarmPermissionsAfterEnable() {
        val exactOk = AlarmScheduler.canScheduleExactAlarms(this)
        val fsiOk = AlarmScheduler.canUseFullScreenIntent(this)
        if (exactOk && fsiOk) return
        val missing = ArrayList<String>()
        if (!exactOk) missing.add("정확한 알람")
        if (!fsiOk) missing.add("전체 화면 알림")
        Toast.makeText(this, "${missing.joinToString(" · ")} 권한이 필요합니다", Toast.LENGTH_LONG).show()
        showSmartAlarmPermissionStatus()
    }

    private fun showSmartAlarmPermissionStatus() {
        val exactOk = AlarmScheduler.canScheduleExactAlarms(this)
        val fsiOk = AlarmScheduler.canUseFullScreenIntent(this)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)
        val message = buildString {
            append("정확한 알람: ${if (exactOk) "허용됨" else "필요 — 목표 시각에 정확히 울리려면 허용해야 합니다"}\n")
            append("전체 화면 알림: ${if (fsiOk) "허용됨" else "필요 — 잠금화면 위에 알람 화면이 바로 뜨지 않을 수 있습니다"}\n")
            append("배터리 최적화 예외: ${if (batteryOk) "적용됨" else "권장 — 밤새 감시가 끊기지 않도록"}")
        }
        AlertDialog.Builder(this)
            .setTitle("스마트 알람 권한 상태")
            .setMessage(message)
            .setPositiveButton("설정 열기") { _, _ ->
                if (!exactOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AlarmScheduler.openExactAlarmSettings(this)
                } else if (!fsiOk) {
                    AlarmScheduler.openFullScreenIntentSettings(this)
                } else {
                    openBatteryOptimizationSettings()
                }
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun refreshAlarmSoundUi() {
        if (!::tvAlarmSound.isInitialized) return
        val preview = prefs.previewAlarm()
        val title = preview?.soundDisplayName() ?: BridgePrefs.DEFAULT_ALARM_SOUND_TITLE
        // v8.4: 테스트는 가장 가까운 활성 알람의 소리와 그 알람의 출력 방식을 그대로 미리본다
        val mode = prefs.resolveAlarmOutputMode(preview)
        tvAlarmSound.text = if (mode == AlarmOutputMode.VIBRATE_ONLY) {
            "테스트 소리: $title (가장 가까운 활성 알람) · 그 알람 출력은 진동만이라 소리는 울리지 않습니다"
        } else {
            "테스트 소리: $title (가장 가까운 활성 알람) · 그 알람 출력: ${mode.statusText}"
        }
    }

    /**
     * 활성 알람 중 가장 가까운 다음 1건을 계산해 상태 줄에 표시한다.
     * 예: `다음 알람: 12/28 (월) 06:25 · 평일 · 평일 출근 · 창 06:00~06:25 · BLE 기상 창에서만 · 민감도 보통`
     */
    private fun refreshSmartAlarmStatus() {
        if (!::tvSmartAlarmStatus.isInitialized) return
        val items = prefs.loadAlarms()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val plan = AlarmPlanMath.planNext(items, now, prefs.onlyInWindow, zone)
        if (plan == null) {
            val none = if (items.isEmpty()) {
                "다음 알람: 없음 — '+ 알람 추가'로 알람을 만드세요"
            } else {
                "다음 알람: 없음 — 켜진 알람이 없습니다 (알람 카드의 스위치를 켜세요)"
            }
            tvSmartAlarmStatus.text = none
            if (::tvNextAlarm.isInitialized) tvNextAlarm.text = none
            return
        }
        // v9.0: `알람` 탭 맨 위의 다음 알람 한 줄 요약 (시각 · 반복/라벨 · 창)
        if (::tvNextAlarm.isInitialized) {
            tvNextAlarm.text = buildString {
                append("다음 알람: ").append(formatDayClock(plan.targetMs, zone))
                prefs.findAlarm(plan.alarmId)?.let { append(" · ").append(it.repeatSummary()) }
                if (plan.label.isNotBlank()) append(" · ").append(plan.label)
                append(" · 창 ").append(formatClock(plan.windowStartMs, zone)).append("~").append(formatClock(plan.targetMs, zone))
                if (plan.monitoringStartMs <= now + 1_000L) append(" · 감시 중")
            }
        }
        tvSmartAlarmStatus.text = buildString {
            append("다음 알람: ").append(formatDayClock(plan.targetMs, zone))
            prefs.findAlarm(plan.alarmId)?.let { append(" · ").append(it.repeatSummary()) }
            if (plan.label.isNotBlank()) append(" · ").append(plan.label)
            append(" · 창 ").append(formatClock(plan.windowStartMs, zone)).append("~").append(formatClock(plan.targetMs, zone))
            append(" · BLE ").append(if (prefs.onlyInWindow) "기상 창에서만" else "밤새 연결(기준선 수집)")
            append(" · 민감도 ").append(plan.sensitivity.label)
            prefs.findAlarm(plan.alarmId)?.let { append(" · 출력 ").append(it.effectiveOutputMode(prefs.alarmOutputMode).label) }
            if (plan.monitoringStartMs <= now + 1_000L) append(" · 감시 시작됨")
            if (!AlarmScheduler.canScheduleExactAlarms(this@MainActivity)) {
                append("\n⚠ 정확한 알람 권한이 필요합니다 — '정확한 알람 · 전체 화면 권한 확인'을 눌러 허용하세요")
            }
            if (!AlarmScheduler.canUseFullScreenIntent(this@MainActivity)) {
                append("\n⚠ 전체 화면 알림 권한이 꺼져 있습니다 — 잠금화면 알람 화면이 바로 뜨지 않을 수 있습니다")
            }
        }
    }

    private fun refreshVerificationUi(record: VerificationRecord?) {
        if (!::tvWakeVerification.isInitialized) return
        val r = record ?: prefs.loadVerification()
        tvWakeVerification.text = r?.summary ?: "최근 기상 검증: 없음"
    }

    /** v8: 알람 편집 다이얼로그의 '이 알람' 소리 선택 */
    private fun showAlarmSoundChooser() {
        val draft = alarmDraft ?: return
        val options = arrayOf("시스템 알람음 선택", "내 음악 파일 선택", "기본값으로")
        AlertDialog.Builder(this)
            .setTitle("알람 소리 선택 — 현재: ${draft.soundDisplayName()}")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> pickSystemAlarmTone()
                    1 -> {
                        try {
                            musicPickerLauncher.launch(arrayOf("audio/*"))
                        } catch (e: Exception) {
                            Toast.makeText(this, "음악 파일 선택 화면을 열 수 없습니다: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                    2 -> applyDraftSound(null, null)
                }
            }
            .show()
    }

    private fun pickSystemAlarmTone() {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "알람음 선택")
            alarmDraft?.soundUri?.let { uri ->
                try {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(uri))
                } catch (_: Exception) {
                }
            }
        }
        try {
            ringtonePickerLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "시스템 알람음 선택 화면을 열 수 없습니다: ${e.message}", Toast.LENGTH_LONG).show()
            BridgeLog.log("시스템 알람음 선택 화면 실패: ${e.javaClass.simpleName} ${e.message ?: ""}")
        }
    }

    private fun displayNameForUri(uri: Uri): String {
        var name: String? = null
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) name = cursor.getString(0)
            }
        } catch (_: Exception) {
        }
        return name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "내 음악 파일"
    }

    /** v7: 지금 즉시 실제 AlarmActivity 전체 화면을 테스트 모드로 연다 (스누즈 → 10초 후 재알람, 기상 완료 → 닫기) */
    private fun openAlarmPreview() {
        // 예약된 10초 테스트 알람이 남아 있으면 취소하고 바로 연다
        AlarmScheduler.cancelTest(this)
        val preview = prefs.previewAlarm()
        val soundName = preview?.soundDisplayName() ?: BridgePrefs.DEFAULT_ALARM_SOUND_TITLE
        // v8.4: 미리보기는 가장 가까운 활성 알람의 출력 방식을 따른다 (알람이 없으면 전역 기본값)
        val mode = prefs.resolveAlarmOutputMode(preview)
        val outputDesc = when (mode) {
            AlarmOutputMode.SOUND_AND_VIBRATE -> "가장 가까운 활성 알람의 소리 \"$soundName\" + 진동"
            AlarmOutputMode.SOUND_ONLY -> "가장 가까운 활성 알람의 소리 \"$soundName\"만 (진동 없음)"
            AlarmOutputMode.VIBRATE_ONLY -> "진동만 (소리 없음)"
        }
        val message = "알람 화면 미리보기 — $outputDesc. 스누즈를 누르면 10초 뒤 다시 울리고, 기상 완료를 누르면 알람 출력만 끄고 닫습니다."
        tvAlarmTestResult.text = message
        BridgeLog.log("[스마트 알람] 알람 화면 미리보기 열기 — 출력 ${mode.statusText} · 소리 $soundName")
        try {
            startActivity(
                AlarmActivity.createIntent(
                    context = this,
                    kind = AlarmScheduler.KIND_TEST,
                    targetMs = 0L,
                    triggerAtMs = System.currentTimeMillis(),
                    score = null,
                    movementScore = null,
                    hrDelta = null,
                    hrBpm = null,
                    sensitivity = null
                )
            )
        } catch (e: Exception) {
            val error = "알람 화면을 열 수 없습니다: ${e.javaClass.simpleName} ${e.message ?: ""}"
            tvAlarmTestResult.text = error
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            BridgeLog.log("[스마트 알람] 알람 화면 미리보기 실패: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun scheduleAlarmSoundTest() {
        AlarmScheduler.cancelTest(this)
        val ok = AlarmScheduler.scheduleTestAlarm(this)
        val preview = prefs.previewAlarm()
        val soundName = preview?.soundDisplayName() ?: BridgePrefs.DEFAULT_ALARM_SOUND_TITLE
        // v8.4: 10초 테스트도 가장 가까운 활성 알람의 출력 방식을 따른다 (알람이 없으면 전역 기본값)
        val mode = prefs.resolveAlarmOutputMode(preview)
        if (ok) {
            val outputDesc = when (mode) {
                AlarmOutputMode.SOUND_AND_VIBRATE -> "\"$soundName\" 소리와 진동으로"
                AlarmOutputMode.SOUND_ONLY -> "\"$soundName\" 소리만으로 (진동 없이)"
                AlarmOutputMode.VIBRATE_ONLY -> "진동만으로 (소리 없이)"
            }
            val message = "10초 뒤 $outputDesc 테스트합니다(가장 가까운 활성 알람의 출력 방식 · ${mode.summary}). 화면을 잠그거나 꺼 두어도 정각에 이 출력대로 울리고, 잠금화면 위 알람 화면 표시도 확인할 수 있어요."
            tvAlarmTestResult.text = message
            Toast.makeText(this, if (mode.shouldPlaySound) "10초 뒤 알람 소리 테스트" else "10초 뒤 알람 진동 테스트", Toast.LENGTH_LONG).show()
            BridgeLog.log("[스마트 알람] 알람 테스트 예약 — 출력 ${mode.statusText} · 소리 $soundName (10초 후)")
        } else {
            val message = "알람 테스트를 예약하지 못했습니다 — 정확한 알람 권한을 확인하세요"
            tvAlarmTestResult.text = message
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun formatClock(ms: Long, zone: ZoneId): String =
        DateTimeFormatter.ofPattern("HH:mm").withZone(zone).format(Instant.ofEpochMilli(ms))

    private fun formatDayClock(ms: Long, zone: ZoneId): String =
        DateTimeFormatter.ofPattern("M/d (E) HH:mm", Locale.KOREAN).withZone(zone).format(Instant.ofEpochMilli(ms))

    // ---------------------------------------------------------------------
    // v3: 배터리 · 헬스 데이터 · Health Connect
    // ---------------------------------------------------------------------

    private fun renderBattery(state: RingBatteryState?) {
        tvRingBattery.text = if (state == null) {
            "배터리: 아직 읽지 않음"
        } else {
            "${HealthMapping.batteryText(state.level, state.charging)} · ${HealthMapping.formatClock(state.atMs)} 기준"
        }
    }

    private fun updateHealthValuesText() {
        val hr = BridgeLog.latestHr.value
        val spo2 = BridgeLog.latestSpo2.value
        val steps = BridgeLog.stepsToday.value
        tvHealthValues.text = buildString {
            append("심박: ")
            append(hr?.let { "${it.value} bpm (${HealthMapping.formatClock(it.atMs)})" } ?: "-")
            append(" · SpO2: ")
            append(spo2?.let { "${it.value}% (${HealthMapping.formatClock(it.atMs)})" } ?: "-")
            append(" · 오늘 걸음: ")
            append(steps?.let { String.format(Locale.US, "%,d걸음 (%.1f kcal)", it.steps, it.caloriesKcal) } ?: "-")
        }
    }

    private fun refreshHealthConnectStatus() {
        lifecycleScope.launch {
            val available = HealthConnectWriter.isAvailable(this@MainActivity)
            val statusText = HealthConnectWriter.statusText(this@MainActivity)
            val granted = HealthConnectWriter.grantedPermissions(this@MainActivity)
            val required = HealthConnectWriter.requiredPermissions
            val counts = HealthConnectWriter.counts(prefs)
            val grantedCount = required.count { it in granted }
            val missingNames = required
                .filter { it !in granted }
                .map { it.substringAfterLast('.').removePrefix("WRITE_") }
            tvHcStatus.text = buildString {
                append("Health Connect: $statusText")
                if (available) {
                    append(" · 권한 $grantedCount/${required.size}")
                    if (missingNames.isNotEmpty()) append(" (부족: ${missingNames.joinToString(", ")})")
                }
                append(" · 기록 누적: 심박 ${counts.heartRate}회 · SpO2 ${counts.spo2}회(+이력 ${counts.spo2History}) · 걸음 ${counts.steps}구간 · 수면 ${counts.sleep}개 · HRV ${counts.hrv}개 · 체온 ${counts.temperature}개")
            }
        }
    }

    private fun requestHcPermissions() {
        if (!HealthConnectWriter.isAvailable(this)) {
            val message = "Health Connect를 쓸 수 없습니다: ${HealthConnectWriter.statusText(this)}"
            tvHcResult.text = message
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            BridgeLog.log(message)
            return
        }
        try {
            hcPermissionLauncher.launch(HealthConnectWriter.requiredPermissions)
        } catch (e: Exception) {
            val message = "Health Connect 권한 화면을 열 수 없습니다: ${e.javaClass.simpleName} ${e.message ?: ""}"
            tvHcResult.text = message
            BridgeLog.log(message)
        }
    }

    private fun toggleHealthRead() {
        val runningJob = healthReadJob
        if (runningJob?.isActive == true) {
            runningJob.cancel()
            return
        }
        if (BridgeLog.tracking.value) {
            Toast.makeText(this, "스마트 알람 감시 중에는 감시가 자동으로 읽습니다", Toast.LENGTH_LONG).show()
            return
        }
        if (pollTestJob?.isActive == true) {
            Toast.makeText(this, "폴링 테스트를 먼저 중지하세요", Toast.LENGTH_LONG).show()
            return
        }
        if (historySyncJob?.isActive == true) {
            Toast.makeText(this, "이력 동기화를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (quickDiagJob?.isActive == true) {
            Toast.makeText(this, "빠른 원시 진단을 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (rawTestJob?.isActive == true) {
            Toast.makeText(this, "RAW 스트림 10초 테스트를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        val missing = requiredPermissions()
            .filter { it != Manifest.permission.POST_NOTIFICATIONS && !hasPermission(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            Toast.makeText(this, "블루투스 권한을 허용한 뒤 다시 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val address = prefs.ringAddress
        if (address.isNullOrBlank()) {
            Toast.makeText(this, "먼저 R10을 스캔하거나 MAC 주소를 저장하세요", Toast.LENGTH_LONG).show()
            return
        }
        val toggles = HealthToggles.from(prefs)
        if (!toggles.anyEnabled) {
            Toast.makeText(this, "아래의 배터리/심박/SpO2/걸음 중 하나 이상을 켜 주세요", Toast.LENGTH_LONG).show()
            return
        }

        btnReadHealthNow.text = "읽는 중… (누르면 취소)"
        val lines = ArrayList<String>()
        tvHealthReadResult.text = "R10 연결 시도 중… (유휴 링은 20~40초 걸릴 수 있음)"
        healthReadJob = lifecycleScope.launch {
            val app = applicationContext
            val client = ColmiBleClient(app, address, log = { message -> BridgeLog.log("[헬스 읽기] $message") })
            try {
                if (!client.connect()) {
                    tvHealthReadResult.text = "연결 실패: ${client.lastError ?: "알 수 없음"}"
                    return@launch
                }
                BridgeLog.log("[헬스 읽기] 연결됨 ($address)")

                if (toggles.battery) {
                    tvHealthReadResult.text = "연결됨 — 배터리 읽는 중…"
                    val battery = HealthPipeline.readBattery(app, client)
                    lines.add(
                        if (battery == null) "배터리: 응답 없음"
                        else HealthMapping.batteryText(battery.level, battery.charging)
                    )
                    tvHealthReadResult.text = lines.joinToString(" · ")
                }

                if (toggles.steps) {
                    tvHealthReadResult.text = lines.joinToString(" · ") + "\n걸음 읽는 중…"
                    val slots = HealthPipeline.readSteps(app, client)
                    if (slots == null) {
                        lines.add("걸음: 응답 없음")
                    } else {
                        val totals = HealthMapping.sumStepsForDate(slots, LocalDate.now(ZoneId.systemDefault()))
                        lines.add(
                            if (totals.slots > 0) String.format(Locale.US, "오늘 %,d걸음 (%.1f kcal)", totals.steps, totals.caloriesKcal)
                            else "오늘 걸음: 기록 없음"
                        )
                    }
                    tvHealthReadResult.text = lines.joinToString(" · ")
                }

                if (toggles.heartRate) {
                    tvHealthReadResult.text = lines.joinToString(" · ") + "\n심박 측정 중… (최대 35초 · 링 LED 켜짐)"
                    val hr = HealthPipeline.measureHeartRate(app, client)
                    lines.add(if (hr.isEmpty()) "심박: 값 없음" else "심박 ${hr.last()} bpm")
                    tvHealthReadResult.text = lines.joinToString(" · ")
                }

                if (toggles.spo2) {
                    tvHealthReadResult.text = lines.joinToString(" · ") + "\nSpO2 측정 중… (최대 35초씩 · 링 LED 켜짐)"
                    val spo2 = HealthPipeline.measureSpo2(app, client)
                    lines.add(if (spo2 == null) "SpO2: 값 없음" else "SpO2 $spo2%")
                    tvHealthReadResult.text = lines.joinToString(" · ")
                }

                tvHealthReadResult.text = lines.joinToString("\n").ifEmpty { "읽은 값 없음" }
            } catch (e: CancellationException) {
                tvHealthReadResult.text = "읽기 취소됨 — " + lines.joinToString(" · ")
                BridgeLog.log("[헬스 읽기] 취소됨")
                throw e
            } catch (e: Exception) {
                tvHealthReadResult.text = "오류: ${e.javaClass.simpleName} ${e.message ?: ""}"
                BridgeLog.log("[헬스 읽기] 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            } finally {
                client.close()
                btnReadHealthNow.text = "지금 R10에서 배터리 · 헬스 읽기 (1회)"
            }
        }
    }

    // ---------------------------------------------------------------------
    // v4: 링 저장 이력 동기화 (수면 · 체온 · SpO2 이력 · HRV · 심박 이력)
    // ---------------------------------------------------------------------

    private fun toggleHistorySync() {
        val runningJob = historySyncJob
        if (runningJob?.isActive == true) {
            runningJob.cancel()
            return
        }
        if (BridgeLog.tracking.value) {
            Toast.makeText(this, "스마트 알람 감시 중에는 이력 동기화를 할 수 없습니다 (알람 감시가 끝난 뒤 눌러 주세요)", Toast.LENGTH_LONG).show()
            return
        }
        if (pollTestJob?.isActive == true) {
            Toast.makeText(this, "폴링 테스트를 먼저 중지하세요", Toast.LENGTH_LONG).show()
            return
        }
        if (healthReadJob?.isActive == true) {
            Toast.makeText(this, "헬스 읽기를 먼저 중지하세요", Toast.LENGTH_LONG).show()
            return
        }
        if (quickDiagJob?.isActive == true) {
            Toast.makeText(this, "빠른 원시 진단을 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (rawTestJob?.isActive == true) {
            Toast.makeText(this, "RAW 스트림 10초 테스트를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        val missing = requiredPermissions()
            .filter { it != Manifest.permission.POST_NOTIFICATIONS && !hasPermission(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            Toast.makeText(this, "블루투스 권한을 허용한 뒤 다시 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val address = prefs.ringAddress
        if (address.isNullOrBlank()) {
            Toast.makeText(this, "먼저 R10을 스캔하거나 MAC 주소를 저장하세요", Toast.LENGTH_LONG).show()
            return
        }
        val toggles = HistoryToggles.from(prefs)
        if (!toggles.anyEnabled) {
            Toast.makeText(this, "아래 이력 항목(수면/HRV/체온/SpO2/심박) 중 하나 이상을 켜 주세요", Toast.LENGTH_LONG).show()
            return
        }

        btnSyncHistory.text = "동기화 중… (누르면 취소)"
        tvHistoryResult.text = "R10 연결 시도 중… (유휴 링은 20~40초 걸릴 수 있음)"
        historySyncJob = lifecycleScope.launch {
            val app = applicationContext
            val client = ColmiBleClient(app, address, log = { message -> BridgeLog.log("[이력 동기화] $message") })
            try {
                if (!client.connect()) {
                    tvHistoryResult.text = "연결 실패: ${client.lastError ?: "알 수 없음"}"
                    return@launch
                }
                BridgeLog.log("[이력 동기화] 연결됨 ($address) — Big Data=${if (client.hasBigData) "있음" else "없음"}")
                prefs.rawWedgeNotice = false
                delay(400L)
                val lines = HistorySync.run(app, client, toggles) { text ->
                    tvHistoryResult.text = text
                }
                // v8.6: 지난밤 RAW 스트림이 켜진 채 남아 있을 수 있으면 이력 동기화 뒤에 best-effort 정지(재부팅 08 01)
                if (prefs.rawStreamMayBeRunning && client.isConnected) {
                    BridgeLog.log("[이력 동기화] RAW 스트림 정지 시도 — 실패하면 링이 충전 전까지 BLE 불통일 수 있음")
                    val stopped = client.stopRawStreamBestEffort()
                    if (stopped) {
                        prefs.rawStreamMayBeRunning = false
                        prefs.rawWedgeNotice = false
                        BridgeLog.log("[이력 동기화] RAW 스트림 정지(재부팅 08 01) 전송 완료")
                    } else {
                        prefs.rawWedgeNotice = true
                        BridgeLog.log("[이력 동기화] RAW 스트림 정지 전송 실패 — 링이 충전 전까지 BLE 불통일 수 있음")
                    }
                }
                tvHistoryResult.text = lines.joinToString("\n").ifEmpty { "읽은 이력 없음" }
            } catch (e: CancellationException) {
                tvHistoryResult.text = "이력 동기화 취소됨"
                BridgeLog.log("[이력 동기화] 취소됨")
                throw e
            } catch (e: Exception) {
                tvHistoryResult.text = "오류: ${e.javaClass.simpleName} ${e.message ?: ""}"
                BridgeLog.log("[이력 동기화] 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            } finally {
                client.close()
                btnSyncHistory.text = "링 이력 동기화 (수면 · HRV · 체온 · SpO2 · 심박)"
                updateRawWedgeNotice()
            }
        }
    }

    private fun updatePermissionStatus() {
        val missing = requiredPermissions().filter { !hasPermission(it) }
        tvPermissionStatus.text = if (missing.isEmpty()) {
            "권한: 모두 허용됨"
        } else {
            "권한 부족: " + missing.joinToString(", ") { it.substringAfterLast('.') }
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ignoring = pm.isIgnoringBatteryOptimizations(packageName)
        tvBatteryStatus.text = if (ignoring) {
            "배터리 최적화 예외: 적용됨"
        } else {
            "배터리 최적화 예외: 아직 안 됨 (권장 — 백그라운드에서 서비스 시작·폴링 유지에 필요)"
        }
        updateAlarmTabWarningBanner()
    }

    private fun requiredPermissions(): List<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            list += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun openBatteryOptimizationSettings() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "이미 배터리 최적화 예외가 적용되어 있습니다", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e2: Exception) {
                Toast.makeText(this, "배터리 최적화 설정 화면을 열 수 없습니다: ${e2.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ---------------------------------------------------------------------
    // BLE 스캔 · R10 선택
    // ---------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun startScan() {
        val missing = requiredPermissions()
            .filter { it != Manifest.permission.POST_NOTIFICATIONS && !hasPermission(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            Toast.makeText(this, "블루투스 권한을 허용한 뒤 다시 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter: BluetoothAdapter? = manager.adapter
        if (adapter == null || !adapter.isEnabled) {
            Toast.makeText(this, "블루투스를 켜 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            Toast.makeText(this, "BLE 스캐너를 사용할 수 없습니다", Toast.LENGTH_LONG).show()
            return
        }
        scanResults.clear()
        renderScanResults()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(emptyList<ScanFilter>(), settings, scanCallback)
        } catch (e: SecurityException) {
            Toast.makeText(this, "블루투스 권한이 필요합니다", Toast.LENGTH_LONG).show()
            return
        } catch (e: Exception) {
            Toast.makeText(this, "스캔 시작 실패: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        isScanning = true
        btnScan.text = "스캔 중… (10초 · 누르면 중지)"
        BridgeLog.log("BLE 스캔 시작 (10초) — QRing 앱은 종료해 주세요")
        lifecycleScope.launch {
            delay(10_000L)
            stopScan()
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!isScanning) return
        isScanning = false
        btnScan.text = "R10 스캔 (10초)"
        try {
            val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            manager.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        BridgeLog.log("BLE 스캔 종료 — ${scanResults.size}대 발견")
    }

    private fun addScanResult(result: ScanResult) {
        val address: String? = try {
            result.device.address
        } catch (e: SecurityException) {
            null
        }
        if (address.isNullOrEmpty()) return
        val known = scanResults[address]
        if (known == null || result.rssi > known.rssi) {
            scanResults[address] = result
            renderScanResults()
        }
    }

    private fun renderScanResults() {
        layoutScanResults.removeAllViews()
        if (scanResults.isEmpty()) {
            val tv = TextView(this)
            tv.text = "(검색된 기기 없음 — 스캔 중에는 목록이 여기에 표시됩니다)"
            tv.textSize = 12f
            layoutScanResults.addView(tv)
            return
        }
        val sorted = scanResults.values.sortedWith(
            compareBy<ScanResult> { if (isLikelyRing(it)) 0 else 1 }.thenByDescending { it.rssi }
        )
        for (r in sorted) {
            val button = Button(this)
            button.isAllCaps = false
            val address = try {
                r.device.address
            } catch (e: SecurityException) {
                ""
            }
            button.text = "${safeDeviceName(r)}  $address  RSSI ${r.rssi}"
            button.setOnClickListener { saveRingAddress(address) }
            layoutScanResults.addView(
                button,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
        }
    }

    private fun isLikelyRing(result: ScanResult): Boolean {
        val name = safeDeviceName(result).uppercase(Locale.US)
        return listOf("R10", "COLMI", "QRING", "RING").any { name.contains(it) }
    }

    private fun safeDeviceName(result: ScanResult): String {
        val deviceName = try {
            result.device.name
        } catch (e: SecurityException) {
            null
        }
        val recordName = try {
            result.scanRecord?.deviceName
        } catch (e: Exception) {
            null
        }
        return when {
            !deviceName.isNullOrBlank() -> deviceName
            !recordName.isNullOrBlank() -> recordName
            else -> "(이름 없음)"
        }
    }

    private fun saveRingAddress(address: String) {
        val normalized = address.trim().uppercase(Locale.US)
        if (!ADDRESS_REGEX.matches(normalized)) {
            Toast.makeText(this, "MAC 주소 형식이 아닙니다 (예: AA:BB:CC:DD:EE:FF)", Toast.LENGTH_LONG).show()
            return
        }
        prefs.ringAddress = normalized
        tvSelectedRing.text = "선택된 R10: $normalized"
        etManualAddress.setText(normalized)
        BridgeLog.log("R10 주소 저장: $normalized")
        Toast.makeText(this, "저장됨: $normalized", Toast.LENGTH_SHORT).show()
        updateAlarmTabWarningBanner()
    }

    // ---------------------------------------------------------------------
    // 테스트 버튼
    // ---------------------------------------------------------------------

    private fun togglePollTest() {
        val runningJob = pollTestJob
        if (runningJob?.isActive == true) {
            runningJob.cancel()
            return
        }
        if (BridgeLog.tracking.value) {
            Toast.makeText(this, "스마트 알람 감시 중에는 폴링 테스트를 할 수 없습니다 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (healthReadJob?.isActive == true) {
            Toast.makeText(this, "헬스 읽기를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (historySyncJob?.isActive == true) {
            Toast.makeText(this, "이력 동기화를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (quickDiagJob?.isActive == true) {
            Toast.makeText(this, "빠른 원시 진단을 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (rawTestJob?.isActive == true) {
            Toast.makeText(this, "RAW 스트림 10초 테스트를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        val missing = requiredPermissions()
            .filter { it != Manifest.permission.POST_NOTIFICATIONS && !hasPermission(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            Toast.makeText(this, "블루투스 권한을 허용한 뒤 다시 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val address = prefs.ringAddress
        if (address.isNullOrBlank()) {
            Toast.makeText(this, "먼저 R10을 스캔하거나 MAC 주소를 저장하세요", Toast.LENGTH_LONG).show()
            return
        }

        btnPollTest.text = "테스트 중지"
        tvTestResult.text = "연결 시도 중… (유휴 R10은 연결에 20~40초 걸릴 수 있음)"
        pollTestJob = lifecycleScope.launch {
            var sampleCount = 0
            var maxValue = 0f
            var lastValue = 0f
            var lastTextUpdate = 0L
            var pollerRef: RingPoller? = null

            val poller = RingPoller(
                context = applicationContext,
                address = address,
                log = { message -> BridgeLog.log("[테스트] $message") },
                onSample = { sample ->
                    sampleCount++
                    lastValue = sample.magnitudeMs2
                    if (lastValue > maxValue) maxValue = lastValue
                    val nowElapsed = SystemClock.elapsedRealtime()
                    if (nowElapsed - lastTextUpdate >= 500L) {
                        lastTextUpdate = nowElapsed
                        tvTestResult.text = String.format(
                            Locale.US,
                            "폴링 중 · 샘플 %d개 · 실측 %.2f Hz · 최근 %.2f m/s² (x=%+.2f y=%+.2f z=%+.2f g) · 최대 %.2f",
                            sampleCount, pollerRef?.effectiveHz() ?: 0.0, lastValue,
                            sample.xG, sample.yG, sample.zG, maxValue
                        )
                    }
                }
            )
            pollerRef = poller
            BridgeLog.log("[테스트] 60초 폴링 테스트 시작 ($address)")
            try {
                withTimeoutOrNull(TEST_DURATION_MS) { poller.run() }
            } finally {
                val summary = String.format(
                    Locale.US,
                    "테스트 종료 · 샘플 %d개 · 실측 %.2f Hz · 최대 %.2f m/s²",
                    sampleCount, poller.effectiveHz(), maxValue
                )
                tvTestResult.text = summary
                BridgeLog.log("[테스트] $summary")
                btnPollTest.text = "60초 폴링 테스트"
            }
        }
    }

    /**
     * v8.5: 설치 직후 밤까지 기다리지 않고 바로 확인하는 빠른 원시 진단.
     * 한 번 연결해 8초 동안 `0xA1 0x03` 을 폴링(원본 hex 첫 2개 · 고유 수 · σ3축)한 뒤
     * 35초 동안 실시간 심박(`0x69` + 1초마다 `0x1E` → `0x9E` 회신)을 측정해 결과를 보여준다.
     */
    private fun toggleQuickSensorDiag() {
        val runningJob = quickDiagJob
        if (runningJob?.isActive == true) {
            runningJob.cancel()
            return
        }
        if (BridgeLog.tracking.value) {
            Toast.makeText(this, "스마트 알람 감시 중에는 빠른 진단을 할 수 없습니다 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (pollTestJob?.isActive == true) {
            Toast.makeText(this, "60초 폴링 테스트를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (healthReadJob?.isActive == true) {
            Toast.makeText(this, "헬스 읽기를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (historySyncJob?.isActive == true) {
            Toast.makeText(this, "이력 동기화를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (rawTestJob?.isActive == true) {
            Toast.makeText(this, "RAW 스트림 10초 테스트를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        val missing = requiredPermissions()
            .filter { it != Manifest.permission.POST_NOTIFICATIONS && !hasPermission(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            Toast.makeText(this, "블루투스 권한을 허용한 뒤 다시 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val address = prefs.ringAddress
        if (address.isNullOrBlank()) {
            Toast.makeText(this, "먼저 R10을 스캔하거나 MAC 주소를 저장하세요", Toast.LENGTH_LONG).show()
            return
        }

        btnQuickSensorDiag.text = "진단 중지"
        tvQuickDiagResult.text = "R10 연결 시도 중… (유휴 링은 20~40초 걸릴 수 있음)"
        quickDiagJob = lifecycleScope.launch {
            val app = applicationContext
            val client = ColmiBleClient(app, address, log = { message -> BridgeLog.log("[빠른 진단] $message") })
            try {
                if (!client.connect()) {
                    tvQuickDiagResult.text = "연결 실패: ${client.lastError ?: "알 수 없음"}"
                    return@launch
                }
                BridgeLog.log(
                    "[빠른 진단] 연결됨 ($address) — 0xA1 0x03 8초 폴링 + 심박 최대 ${HrMeasurePolicy.SMART_MAX_DURATION_MS / 1000}초"
                )
                val trace = client.accelTrace
                val acc = EpochAccumulator()
                val pollUntil = SystemClock.elapsedRealtime() + QUICK_ACCEL_POLL_MS
                var lastTextUpdate = 0L
                while (SystemClock.elapsedRealtime() < pollUntil && client.isConnected) {
                    val sample = client.pollOnce()
                    if (sample != null) acc.addSample(sample, System.currentTimeMillis())
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastTextUpdate >= 500L) {
                        lastTextUpdate = now
                        tvQuickDiagResult.text = "가속도 폴링 중… ${trace.summary()}"
                    }
                    delay(120L)
                }
                val features = acc.takeEpoch(0, Long.MAX_VALUE)
                val accelLine = if (features.sampleCount == 0) {
                    "가속도: 0xA1 응답 없음 (${trace.summary()})"
                } else {
                    "${features.accelDiagnosticLine()}\n0xA1 원본: ${trace.firstHexSummary()}"
                }
                BridgeLog.log("[빠른 진단] $accelLine")
                tvQuickDiagResult.text = "$accelLine\n심박 측정 중… (최대 ${HrMeasurePolicy.SMART_MAX_DURATION_MS / 1000}초 · 링 LED 켜짐)"
                val hr = if (client.isConnected) {
                    HealthPipeline.measureHeartRate(
                        app,
                        client,
                        maxDurationMs = HrMeasurePolicy.SMART_MAX_DURATION_MS,
                        maxAttempts = 1,
                        retryGapMs = 0L
                    )
                } else {
                    emptyList()
                }
                val hrLine = if (hr.isEmpty()) "심박: 값 없음" else "심박: ${hr.joinToString("/")} bpm"
                BridgeLog.log("[빠른 진단] $hrLine")
                tvQuickDiagResult.text = "$accelLine\n$hrLine"
            } catch (e: CancellationException) {
                tvQuickDiagResult.text = "빠른 진단 취소됨"
                BridgeLog.log("[빠른 진단] 취소됨")
                throw e
            } catch (e: Exception) {
                tvQuickDiagResult.text = "오류: ${e.javaClass.simpleName} ${e.message ?: ""}"
                BridgeLog.log("[빠른 진단] 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            } finally {
                client.close()
                btnQuickSensorDiag.text = "빠른 원시 진단 (가속도 8초 + 심박 35초)"
            }
        }
    }

    // ---------------------------------------------------------------------
    // v8.6: RAW 스트림 (A1 04 04) — 토글 안내 · 링 멈춤 경고 · 10초 테스트
    // ---------------------------------------------------------------------

    private fun updateRawStreamNote() {
        val rawOn = prefs.rawStreamEnabled
        val hrOn = prefs.hrWithRaw
        tvRawStreamNote.text = when {
            rawOn && hrOn ->
                "지금: 심박 켜짐 — RAW 스트림이 켜져 있어('설정 · 권한' 탭 > 진단 · 테스트) 기상 창 시작에 0x69 심박을 1회(최대 35초) 측정·정지한 뒤 RAW 스트림을 켜고 창이 끝날 때까지 유지합니다. RAW 중에는 0x69를 시작하지 않습니다."
            rawOn && !hrOn ->
                "지금: 심박 꺼짐 — RAW 스트림이 켜져 있어 창이 시작되면 바로 RAW 스트림(A1 04 04)만 켜고 창 끝까지 유지합니다 (0x69 심박 세션 없음)."
            !rawOn && hrOn ->
                "지금: 심박 켜짐 — RAW 스트림 OFF(기본)라 기존 0xA1 0x03 단발 폴링으로 움직임을 읽고, 기상 창 안에서 2분마다 0x69 심박을 측정합니다 (v8.5 동작). RAW 스트림은 '설정 · 권한' 탭 맨 아래 '진단 · 테스트'에서 켤 수 있습니다."
            else ->
                "지금: 심박 꺼짐 — RAW 스트림 OFF(기본)·기존 0xA1 0x03 단발 폴링만 쓰고 창 안 심박 측정은 하지 않습니다."
        }
        if (::tvRawStreamStateNote.isInitialized) {
            tvRawStreamStateNote.text = if (rawOn) {
                "지금: RAW 스트림 ON — 기상 창 안에서만 A1 04 04를 켜고 창이 끝나면 재부팅(08 01)으로 best-effort 정지합니다. 링이 멈추면(GATT 147) 충전기에 잠깐 올렸다 떼야 풀립니다."
            } else {
                "지금: RAW 스트림 OFF (기본) — 0xA1 0x03 단발 폴링 + 0x69 심박(창 안 2분 주기)을 씁니다. 둘 다 정상 동작이 확인된 경로입니다."
            }
        }
    }

    /** v8.6: RAW 스트림 정지 실패·링 멈춤 경고를 화면에 보여 준다 */
    private fun updateRawWedgeNotice() {
        val wedged = prefs.rawWedgeNotice
        val mayRun = prefs.rawStreamMayBeRunning
        when {
            wedged -> {
                tvRawWedgeNotice.visibility = View.VISIBLE
                tvRawWedgeNotice.text =
                    "⚠ 링이 RAW 스트림으로 멈췄을 수 있습니다 — 충전기에 잠깐 올렸다 떼면 리셋됩니다. " +
                        "그 뒤 '링 이력 동기화'를 눌러 다시 동기화하세요 (기상 완료 자동 동기화 대신)."
            }
            mayRun -> {
                tvRawWedgeNotice.visibility = View.VISIBLE
                tvRawWedgeNotice.text =
                    "ℹ RAW 스트림(A1 04 04)이 켜진 채 남아 있을 수 있습니다 — 다음 이력 동기화 뒤에 정지(재부팅 08 01)를 시도합니다. " +
                        "링이 반응하지 않으면 충전기에 잠깐 올렸다 떼 주세요."
            }
            else -> {
                tvRawWedgeNotice.visibility = View.GONE
                tvRawWedgeNotice.text = ""
            }
        }
        updateAlarmTabWarningBanner()
    }

    /**
     * v8.6: RAW 스트림 10초 테스트 — 책상에서 `A1 04 04` 뒤 값이 실제로 변하는지 확인한다.
     * 10초 동안 푸시된 `A1 0x03` 샘플 수 · σ3축 · 고유 수와 A1 01/02/03/05 각각의 첫 원본 hex 를 보여 주고,
     * 끝나면 재부팅(08 01)으로 best-effort 정지한다(실패하면 화면에 충전 경고).
     */
    private fun toggleRawStreamTest() {
        val runningJob = rawTestJob
        if (runningJob?.isActive == true) {
            runningJob.cancel()
            return
        }
        if (BridgeLog.tracking.value) {
            Toast.makeText(this, "스마트 알람 감시 중에는 RAW 스트림 테스트를 할 수 없습니다 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (pollTestJob?.isActive == true) {
            Toast.makeText(this, "60초 폴링 테스트를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (healthReadJob?.isActive == true) {
            Toast.makeText(this, "헬스 읽기를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (historySyncJob?.isActive == true) {
            Toast.makeText(this, "이력 동기화를 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        if (quickDiagJob?.isActive == true) {
            Toast.makeText(this, "빠른 원시 진단을 먼저 중지하세요 (R10은 연결 1개만 허용)", Toast.LENGTH_LONG).show()
            return
        }
        val missing = requiredPermissions()
            .filter { it != Manifest.permission.POST_NOTIFICATIONS && !hasPermission(it) }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            Toast.makeText(this, "블루투스 권한을 허용한 뒤 다시 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val address = prefs.ringAddress
        if (address.isNullOrBlank()) {
            Toast.makeText(this, "먼저 R10을 스캔하거나 MAC 주소를 저장하세요", Toast.LENGTH_LONG).show()
            return
        }

        btnRawStreamTest.text = "RAW 테스트 중지"
        tvRawStreamTestResult.text = "R10 연결 시도 중… (유휴 링은 20~40초 걸릴 수 있음)"
        rawTestJob = lifecycleScope.launch {
            val app = applicationContext
            val client = ColmiBleClient(app, address, log = { message -> BridgeLog.log("[RAW 테스트] $message") })
            var started = false
            try {
                if (!client.connect()) {
                    tvRawStreamTestResult.text = "연결 실패: ${client.lastError ?: "알 수 없음"}"
                    return@launch
                }
                BridgeLog.log(
                    "[RAW 테스트] 연결됨 ($address) — A1 04 04 RAW 스트림 ${RawStreamPolicy.RAW_TEST_DURATION_MS / 1000}초 테스트"
                )
                if (!client.startRawStream()) {
                    tvRawStreamTestResult.text = "RAW 스트림 시작 실패: ${client.lastError ?: "쓰기 실패"}"
                    BridgeLog.log("[RAW 테스트] 시작 실패: ${client.lastError ?: "쓰기 실패"}")
                    return@launch
                }
                started = true
                prefs.rawStreamMayBeRunning = true
                prefs.rawWedgeNotice = false
                updateRawWedgeNotice()
                val acc = EpochAccumulator()
                val startAt = SystemClock.elapsedRealtime()
                var lastTextUpdate = 0L
                while (client.isConnected && !RawStreamPolicy.rawTestFinished(SystemClock.elapsedRealtime() - startAt)) {
                    val elapsed = SystemClock.elapsedRealtime() - startAt
                    val remaining = (RawStreamPolicy.RAW_TEST_DURATION_MS - elapsed).coerceAtLeast(1L)
                    val sample = client.awaitAccelSample(minOf(1_000L, remaining))
                    if (sample != null) acc.addSample(sample, System.currentTimeMillis())
                    if (sample == null && !client.isConnected) break
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastTextUpdate >= 500L) {
                        lastTextUpdate = now
                        tvRawStreamTestResult.text = "RAW 스트림 수신 중… ${client.accelTrace.summary()}"
                    }
                }
                val features = acc.takeEpoch(0, Long.MAX_VALUE)
                val lines = RawStreamPolicy.rawTestSummaryLines(features, client.accelTrace)
                val header = if (client.isConnected) "" else "⚠ 연결이 끊겼습니다\n"
                tvRawStreamTestResult.text = header + lines.joinToString("\n")
                for (line in lines) BridgeLog.log("[RAW 테스트] $line")
            } catch (e: CancellationException) {
                tvRawStreamTestResult.text = "RAW 스트림 테스트 취소됨"
                BridgeLog.log("[RAW 테스트] 취소됨")
                throw e
            } catch (e: Exception) {
                tvRawStreamTestResult.text = "오류: ${e.javaClass.simpleName} ${e.message ?: ""}"
                BridgeLog.log("[RAW 테스트] 오류: ${e.javaClass.simpleName} ${e.message ?: ""}")
            } finally {
                if (started && client.isConnected) {
                    withContext(NonCancellable) {
                        BridgeLog.log("[RAW 테스트] RAW 스트림 정지 시도 — 실패하면 링이 충전 전까지 BLE 불통일 수 있음")
                        val stopped = client.stopRawStreamBestEffort()
                        if (stopped) {
                            prefs.rawStreamMayBeRunning = false
                            prefs.rawWedgeNotice = false
                            BridgeLog.log("[RAW 테스트] RAW 스트림 정지(재부팅 08 01) 전송 완료")
                        } else {
                            prefs.rawWedgeNotice = true
                            BridgeLog.log("[RAW 테스트] RAW 스트림 정지 전송 실패 — 링이 충전 전까지 BLE 불통일 수 있음")
                        }
                    }
                }
                client.close()
                btnRawStreamTest.text = "RAW 스트림 10초 테스트"
                updateRawWedgeNotice()
            }
        }
    }

    companion object {
        private const val TEST_DURATION_MS = 60_000L
        private const val QUICK_ACCEL_POLL_MS = 8_000L
        private val ADDRESS_REGEX = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")
    }
}
