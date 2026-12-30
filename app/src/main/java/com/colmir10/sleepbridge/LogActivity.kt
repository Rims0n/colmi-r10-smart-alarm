package com.colmir10.sleepbridge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/**
 * v7: 메인 화면 맨 아래에 길게 늘어지던 로그를 옮긴 전용 화면.
 *
 *  - [BridgeLog.lines] 버퍼(최대 300줄)를 그대로 공유하고 열려 있는 동안 실시간으로 갱신된다.
 *  - 새 로그가 들어올 때 맨 아래를 보고 있었으면 자동으로 맨 아래로 스크롤, 아니면 그대로 둔다.
 *  - `맨 아래로` · `로그 복사`(클립보드 + 토스트) · `로그 지우기` · `뒤로` 버튼.
 */
class LogActivity : AppCompatActivity() {

    private lateinit var scrollLog: ScrollView
    private lateinit var tvLogFull: TextView
    private lateinit var tvLogCount: TextView

    private var atBottom = true
    private var lastLineCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log)

        scrollLog = findViewById(R.id.scrollLog)
        tvLogFull = findViewById(R.id.tvLogFull)
        tvLogCount = findViewById(R.id.tvLogCount)

        findViewById<Button>(R.id.btnLogBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnLogBottom).setOnClickListener {
            atBottom = true
            scrollLog.post { scrollLog.fullScroll(View.FOCUS_DOWN) }
        }
        findViewById<Button>(R.id.btnLogCopy).setOnClickListener { copyLog() }
        findViewById<Button>(R.id.btnLogClear).setOnClickListener {
            BridgeLog.clear()
            Toast.makeText(this, "로그를 지웠습니다", Toast.LENGTH_SHORT).show()
        }

        scrollLog.setOnScrollChangeListener { _, scrollY, _, _, _ ->
            val child = scrollLog.getChildAt(0) ?: return@setOnScrollChangeListener
            atBottom = scrollY + scrollLog.height >= child.bottom - 8
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                BridgeLog.lines.collect { lines -> render(lines) }
            }
        }
    }

    private fun render(lines: List<String>) {
        tvLogFull.text = if (lines.isEmpty()) "(로그 없음)" else lines.joinToString("\n")
        tvLogCount.text = "${lines.size}줄"
        val grew = lines.size != lastLineCount
        lastLineCount = lines.size
        if (atBottom && grew) {
            scrollLog.post { scrollLog.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun copyLog() {
        val lines = BridgeLog.lines.value
        if (lines.isEmpty()) {
            Toast.makeText(this, "복사할 로그가 없습니다", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("콜미 R10 스마트 알람 로그", lines.joinToString("\n")))
        Toast.makeText(this, "로그 ${lines.size}줄 복사됨", Toast.LENGTH_SHORT).show()
    }
}
