package com.colmir10.sleepbridge

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * v6: 스마트 알람 소리 + 진동. v8.3: [AlarmOutputMode] (소리 / 진동 / 둘 다) 지원.
 *
 *  - 선택한 알람 소리(시스템 알람음 URI 또는 내 음악 파일 content:// URI)를
 *    [AudioAttributes.USAGE_ALARM] 으로 재생한다 — 무음/진동 모드에서도 알람 스트림으로 울린다.
 *  - 선택한 소리를 못 열면(권한 취소·파일 삭제 등) 기본 알람음(TYPE_ALARM) → 기본 알림음(TYPE_NOTIFICATION)
 *    순서로 조용히 넘어간다.
 *  - 45초 동안 최소 음량(0.05)에서 최대(1.0)까지 천천히 올린다 (페이드인).
 *  - 진동은 약 → 강으로 한 주기 안에서 커지는 패턴을 반복한다.
 *  - v8.3: [start] 의 [mode] 에 따라
 *      · `SOUND_ONLY` = 소리만 재생(진동 없음)
 *      · `VIBRATE_ONLY` = 진동만(소리 재생·페이드인·음량 조절 없음)
 *      · `SOUND_AND_VIBRATE` (기본) = 기존 소리 + 진동
 *    진동은 API 33+ 에서 `VibrationAttributes.USAGE_ALARM`, API 28~32 에서
 *    `AudioAttributes.USAGE_ALARM` 으로 요청해 알람 진동으로 취급받게 한다.
 */
class AlarmRinger(private val context: Context) {

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())

    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var startedAtElapsed = 0L
    private var stopped = true
    private var volume = MIN_VOLUME
    private var startedUri: Uri? = null
    private var currentMode: AlarmOutputMode = AlarmOutputMode.DEFAULT

    /** 실제로 재생하게 된 URI (실패 시 대체된 소리, 소리 없이 진동만이면 null) */
    val playingUri: Uri? get() = startedUri

    /** 지금 울리는 중인 출력 방식 */
    val mode: AlarmOutputMode get() = currentMode

    private val fadeRunnable = object : Runnable {
        override fun run() {
            if (stopped) return
            val elapsed = SystemClock.elapsedRealtime() - startedAtElapsed
            volume = MIN_VOLUME + (1f - MIN_VOLUME) * (elapsed.toFloat() / FADE_IN_MS).coerceIn(0f, 1f)
            try {
                player?.setVolume(volume, volume)
            } catch (_: Exception) {
            }
            if (elapsed < FADE_IN_MS) handler.postDelayed(this, FADE_STEP_MS)
        }
    }

    /**
     * 알람을 울리기 시작한다. [selectedUriString] 은 사용자가 고른 소리 URI(없으면 null → 기본 알람음).
     * [mode] 에 따라 소리·진동을 따로 켜고 끈다 (기본 `SOUND_AND_VIBRATE` = 기존 동작).
     */
    fun start(selectedUriString: String?, mode: AlarmOutputMode = AlarmOutputMode.DEFAULT) {
        stop()
        stopped = false
        currentMode = mode
        startedAtElapsed = SystemClock.elapsedRealtime()
        startedUri = null
        volume = MIN_VOLUME

        if (mode.shouldPlaySound) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val candidates = ArrayList<Uri>()
            parseUri(selectedUriString)?.let { candidates.add(it) }
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.let { candidates.add(it) }
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.let { candidates.add(it) }
            // 중복 URI 제거
            val unique = LinkedHashSet(candidates).toList()

            for (uri in unique) {
                if (playWithMediaPlayer(uri, attrs)) {
                    startedUri = uri
                    break
                }
            }
            if (player == null) {
                for (uri in unique) {
                    if (playWithRingtone(uri, attrs)) {
                        startedUri = uri
                        break
                    }
                }
            }
            handler.postDelayed(fadeRunnable, FADE_STEP_MS)
        }
        // v8.3: 진동만 모드에서는 소리 재생·페이드인·음량 조절을 아예 시작하지 않는다
        if (mode.shouldVibrate) startVibration()
    }

    private fun parseUri(text: String?): Uri? {
        if (text.isNullOrBlank()) return null
        return try {
            Uri.parse(text)
        } catch (_: Exception) {
            null
        }
    }

    private fun playWithMediaPlayer(uri: Uri, attrs: AudioAttributes): Boolean {
        var mp: MediaPlayer? = null
        return try {
            mp = MediaPlayer()
            mp.setAudioAttributes(attrs)
            mp.setDataSource(appContext, uri)
            mp.isLooping = true
            mp.prepare()
            mp.setVolume(volume, volume)
            mp.start()
            player = mp
            true
        } catch (_: Exception) {
            try {
                mp?.release()
            } catch (_: Exception) {
            }
            false
        }
    }

    private fun playWithRingtone(uri: Uri, attrs: AudioAttributes): Boolean {
        return try {
            val r = RingtoneManager.getRingtone(appContext, uri) ?: return false
            r.audioAttributes = attrs
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) r.isLooping = true
            r.play()
            ringtone = r
            true
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        try {
            val vib = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            vibrator = vib
            // 한 주기 안에서 진동 세기가 90 → 140 → 190 → 255 로 커지고, 주기를 반복한다
            val timings = longArrayOf(0L, 300L, 500L, 400L, 500L, 500L, 500L, 700L, 400L)
            val amplitudes = intArrayOf(0, 90, 0, 140, 0, 190, 0, 255, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(timings, amplitudes, 0)
                when {
                    // v8.3: 알람 용도(USAGE_ALARM) 진동 — API 30+ VibrationAttributes (전달은 API 33+)
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                        val vibrationAttrs = VibrationAttributes.Builder()
                            .setUsage(VibrationAttributes.USAGE_ALARM)
                            .build()
                        vib.vibrate(effect, vibrationAttrs)
                    }
                    // API 28~32: AudioAttributes.USAGE_ALARM 으로 진동 속성 지정
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                        val audioAttrs = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        vib.vibrate(effect, audioAttrs)
                    }
                    else -> vib.vibrate(effect)
                }
            } else {
                vib.vibrate(timings, 0)
            }
        } catch (_: Exception) {
        }
    }

    fun stop() {
        stopped = true
        handler.removeCallbacks(fadeRunnable)
        try {
            player?.stop()
        } catch (_: Exception) {
        }
        try {
            player?.release()
        } catch (_: Exception) {
        }
        player = null
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        vibrator = null
        startedUri = null
        currentMode = AlarmOutputMode.DEFAULT
    }

    companion object {
        /** 페이드인 전체 시간 (45초) */
        const val FADE_IN_MS: Long = 45_000L
        const val FADE_STEP_MS: Long = 500L
        const val MIN_VOLUME: Float = 0.05f
    }
}
