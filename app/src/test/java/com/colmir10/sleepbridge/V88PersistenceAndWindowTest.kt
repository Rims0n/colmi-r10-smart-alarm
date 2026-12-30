package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * v8.8: 슬라이딩 창 지속 판정 + 기상 창 길이 선택 (순수 Kotlin — JVM 단위 테스트).
 *
 *  1) 지속 판정 — 2026-12-29 06:23:30(0.55) → 06:24:00(0.05) → 06:24:30(0.55) 실기 로그 재현.
 *     예전에는 한 구간 잠잠하면 연속 카운트가 0으로 리셋되어 `(1/2)` 보류가 반복됐지만,
 *     v8.8 부터는 최근 4구간(30초 × 4 = 약 2분) 안의 초과 횟수로 판정해 06:24:30 에 발동한다.
 *     고립된 한 번의 초과는 여전히 발동하지 않는다.
 *  2) 기상 창 길이 — 5~60분(5분 간격) 드롭다운 목록 · 범위 보정 · 저장 코덱 호환 · 안내 문구.
 */
class V88PersistenceAndWindowTest {

    private val windowStart = 3_600_000_000L
    private val windowMs = 25 * 60_000L
    private val target = windowStart + windowMs
    private val epochMs = SmartAlarmEngine.EPOCH_MS

    /** 창 시작으로부터 [endOffsetMs] 에 끝나는 30초 구간 */
    private fun features(endOffsetMs: Long, std: Double, count: Int = 200): EpochFeatures =
        EpochFeatures(
            startMs = windowStart + endOffsetMs - epochMs,
            endMs = windowStart + endOffsetMs,
            sampleCount = count,
            magnitudeStdMs2 = std
        )

    private fun hrAt(endOffsetMs: Long, bpm: Int): HrReading =
        HrReading(bpm, windowStart + endOffsetMs)

    /** 창 초반 조용한 두 구간으로 움직임 기준선 0.10 · 심박 기준선 56 을 만든다 */
    private fun SmartAlarmEngine.seedBaseline() {
        evaluate(features(30_000, 0.10), hrAt(30_000, 56))
        evaluate(features(60_000, 0.10), hrAt(60_000, 56))
    }

    // ---------------------------------------------------------------------
    // 1) 실기 로그 재현: 06:23:30 → 06:24:00 → 06:24:30
    // ---------------------------------------------------------------------

    @Test
    fun realLog_062330_stir_062400_lull_062430_stir_nowFires() {
        // 목표 06:25 · 창 25분(06:00~06:25). 실기 값 그대로:
        //   06:23:30  σ3축 5.474 · ΔHR +2.0 → score 0.55 > 임계 약 0.42
        //   06:24:00  잠깐 조용함      → score 0.05
        //   06:24:30  σ3축 0.661 · ΔHR +2.0 → score 0.55 > 임계 약 0.42
        val engine = SmartAlarmEngine(AlarmSensitivity.NORMAL, windowStart, target)
        engine.seedBaseline()

        // --- 06:23:30 (창 끝 90초 전) ---
        val stir1 = engine.evaluate(features(windowMs - 90_000, 5.474), hrAt(windowMs - 90_000, 58))
        assertTrue(stir1.inWindow)
        assertEquals(1.0, stir1.movementScore!!, 1e-9)
        assertEquals(2.0, stir1.hrDelta!!, 1e-9)
        assertEquals(0.55, stir1.score!!, 1e-9)
        assertEquals(0.55 * (1 - 0.25 * 0.94), stir1.threshold, 1e-9) // ≈ 0.42
        assertTrue(stir1.score!! > stir1.threshold)
        assertFalse("첫 초과는 아직 발동하지 않는다", stir1.shouldTrigger)
        assertEquals(1, stir1.recentHits)
        assertEquals(2, stir1.persistenceRequired)
        assertEquals(
            "보류: 점수 초과·지속 부족 (최근 2분 1/2회) · score=0.55 (M=1.00, ΔHR=+2.0, 교호작용=+0.10)",
            stir1.reason
        )

        // --- 06:24:00 (창 끝 60초 전) — 잠깐 조용함. 예전에는 여기서 0/2 로 리셋됐다 ---
        val lull = engine.evaluate(features(windowMs - 60_000, 0.10), hrAt(windowMs - 60_000, 58))
        assertEquals(0.0, lull.movementScore!!, 1e-9)
        assertEquals(0.05, lull.score!!, 1e-9)
        assertEquals(0, lull.consecutiveElevated) // 연속은 0이지만
        assertEquals(1, lull.recentHits) // 슬라이딩 창에는 06:23:30 초과가 남아 있다
        assertFalse(lull.shouldTrigger)
        assertTrue(lull.reason.startsWith("보류: score=0.05 (M=0.00, ΔHR=+2.0, 교호작용=0.00) < 임계 0.42"))

        // --- 06:24:30 (창 끝 30초 전) — 다시 뒤척임 → 최근 2분 2/2회 → 발동! ---
        val stir2 = engine.evaluate(features(windowMs - 30_000, 0.661), hrAt(windowMs - 30_000, 58))
        assertEquals(1.0, stir2.movementScore!!, 1e-9)
        assertEquals(0.55, stir2.score!!, 1e-9)
        assertEquals(0.55 * (1 - 0.25 * 0.98), stir2.threshold, 1e-9) // ≈ 0.415
        assertTrue(stir2.score!! > stir2.threshold)
        assertEquals(1, stir2.consecutiveElevated)
        assertEquals(2, stir2.recentHits)
        assertEquals(4, stir2.recentEvaluations)
        assertTrue("최근 2분 안 두 번째 초과 → 기상 발동", stir2.shouldTrigger)
        assertEquals(TriggerReason.PERSISTENCE, stir2.triggerReason)
        assertEquals(
            "score=0.55 (M=1.00, ΔHR=+2.0, 교호작용=+0.10) → 기상 트리거 (최근 2분 2/2회 — 기상 발동)",
            stir2.reason
        )
    }

    // ---------------------------------------------------------------------
    // 고립된 한 번은 발동하지 않는다 · 창(4구간) 밖으로 밀려나면 사라진다
    // ---------------------------------------------------------------------

    @Test
    fun loneIsolatedHits_neverFire_untilTwoHitsLandWithinFourEvaluations() {
        val engine = SmartAlarmEngine(AlarmSensitivity.NORMAL, windowStart, target)
        engine.seedBaseline()

        // 1) 고립된 첫 흔들림 (M=0.90, ΔHR 0 → 움직임만↑)
        val lone1 = engine.evaluate(features(90_000, 0.55), hrAt(90_000, 56))
        assertTrue(lone1.score!! < lone1.threshold) // score 0.36 < 임계 0.54
        assertEquals(1, lone1.recentHits)
        assertFalse(lone1.shouldTrigger)

        // 2) 이후 네 구간 잠잠 → 첫 초과가 4구간 창 밖으로 밀려나 사라진다
        val q1 = engine.evaluate(features(120_000, 0.10), hrAt(120_000, 56))
        val q2 = engine.evaluate(features(150_000, 0.10), hrAt(150_000, 56))
        val q3 = engine.evaluate(features(180_000, 0.10), hrAt(180_000, 56))
        assertFalse(q1.shouldTrigger)
        assertFalse(q2.shouldTrigger)
        assertFalse(q3.shouldTrigger)
        assertEquals(1, q3.recentHits) // 창 [hit, miss, miss, miss] — 아직 안으로 남아 있음
        val q4 = engine.evaluate(features(210_000, 0.10), hrAt(210_000, 56))
        assertFalse(q4.shouldTrigger)
        assertEquals(0, q4.recentHits) // [miss, miss, miss, miss] — 이제 밀려났다

        // 3) 다시 고립된 한 번 — 창 안에 방금 초과 하나뿐 → 여전히 보류
        val lone2 = engine.evaluate(features(240_000, 0.55), hrAt(240_000, 56))
        assertEquals(1, lone2.recentHits)
        assertEquals(4, lone2.recentEvaluations)
        assertFalse(lone2.shouldTrigger)
        assertTrue(lone2.reason.contains("최근 2분 1/2회"))

        // 4) 바로 다음 구간에 또 초과 → 최근 4구간 [miss, miss, hit, hit] 2회 → 발동
        val second = engine.evaluate(features(270_000, 0.55), hrAt(270_000, 56))
        assertEquals(2, second.recentHits)
        assertTrue(second.shouldTrigger)
        assertEquals(TriggerReason.PERSISTENCE, second.triggerReason)
    }

    @Test
    fun twoHitsWithTwoLullsBetween_stillFire() {
        // 슬라이딩 창: [hit, miss, miss, hit] 도 2회 → 발동 (간격 3구간까지 허용)
        val engine = SmartAlarmEngine(AlarmSensitivity.NORMAL, windowStart, target)
        engine.seedBaseline()
        assertFalse(engine.evaluate(features(90_000, 0.55), hrAt(90_000, 56)).shouldTrigger)
        assertFalse(engine.evaluate(features(120_000, 0.10), hrAt(120_000, 56)).shouldTrigger)
        assertFalse(engine.evaluate(features(150_000, 0.10), hrAt(150_000, 56)).shouldTrigger)
        val d = engine.evaluate(features(180_000, 0.55), hrAt(180_000, 56))
        assertEquals(2, d.recentHits)
        assertEquals(4, d.recentEvaluations)
        assertTrue(d.shouldTrigger)
    }

    @Test
    fun resetConsecutive_clearsSlidingWindowToo() {
        val engine = SmartAlarmEngine(AlarmSensitivity.NORMAL, windowStart, target)
        engine.seedBaseline()
        assertEquals(1, engine.evaluate(features(90_000, 0.55), hrAt(90_000, 56)).recentHits)
        assertEquals(1, engine.recentHitCount)
        engine.resetConsecutive() // BLE 끊김 등으로 건너뛴 구간
        assertEquals(0, engine.recentHitCount)
        val next = engine.evaluate(features(120_000, 0.55), hrAt(120_000, 56))
        assertEquals(1, next.recentHits) // 앞선 초과는 지워졌으므로 1회
        assertFalse(next.shouldTrigger)
    }

    @Test
    fun outOfWindowEpoch_clearsSlidingWindow() {
        val engine = SmartAlarmEngine(AlarmSensitivity.NORMAL, windowStart, target)
        engine.seedBaseline()
        assertEquals(1, engine.evaluate(features(90_000, 0.55), hrAt(90_000, 56)).recentHits)
        // 창 밖(목표 시각 이후) 구간 → 창 기록 초기화
        val after = EpochFeatures(target, target + epochMs, 200, 0.55)
        val d = engine.evaluate(after, HrReading(56, target + 1_000))
        assertFalse(d.inWindow)
        assertEquals(0, d.recentHits)
        assertEquals(0, engine.recentHitCount)
    }

    // ---------------------------------------------------------------------
    // 2) 기상 창 길이 선택 — 5~60분
    // ---------------------------------------------------------------------

    @Test
    fun windowOptions_coverFiveToSixtyInFiveMinuteSteps_andKeepLegacyChoices() {
        assertEquals((5..60 step 5).toList(), AlarmItem.WINDOW_OPTIONS)
        assertEquals(12, AlarmItem.WINDOW_OPTIONS.size)
        assertEquals(5, AlarmItem.WINDOW_OPTIONS.first())
        assertEquals(60, AlarmItem.WINDOW_OPTIONS.last())
        // v8.7 까지의 선택지(15/25/30/45)는 그대로 들어 있다 → 예전 저장값 그대로 유효
        for (old in listOf(15, 25, 30, 45)) assertTrue("$old", old in AlarmItem.WINDOW_OPTIONS)
        assertEquals(5, AlarmItem.WINDOW_MIN_MINUTES)
        assertEquals(60, AlarmItem.WINDOW_MAX_MINUTES)
    }

    @Test
    fun sanitizeWindowMinutes_acceptsRangeAndFallsBackToDefaultOutside() {
        assertEquals(5, AlarmItem.sanitizeWindowMinutes(5))
        assertEquals(20, AlarmItem.sanitizeWindowMinutes(20))
        assertEquals(60, AlarmItem.sanitizeWindowMinutes(60))
        assertEquals(25, AlarmItem.DEFAULT_WINDOW_MINUTES)
        assertEquals(25, AlarmItem.sanitizeWindowMinutes(4))
        assertEquals(25, AlarmItem.sanitizeWindowMinutes(61))
        assertEquals(25, AlarmItem.sanitizeWindowMinutes(0))
        assertEquals(25, AlarmItem.sanitizeWindowMinutes(-15))
    }

    @Test
    fun windowChoicesFor_keepsStoredValueThatIsNotOnTheFiveMinuteGrid() {
        assertEquals(AlarmItem.WINDOW_OPTIONS, AlarmItem.windowChoicesFor(25))
        val odd = AlarmItem.windowChoicesFor(22)
        assertTrue(22 in odd)
        assertEquals(odd.sorted(), odd)
        assertEquals(odd.distinct(), odd)
        assertEquals(AlarmItem.WINDOW_OPTIONS.size + 1, odd.size)
        // 범위 밖 값은 기본값 자리로 정리
        assertEquals(AlarmItem.WINDOW_OPTIONS, AlarmItem.windowChoicesFor(99))
    }

    @Test
    fun codec_roundTripsEveryWindowChoice_andPreservesLegacyLines() {
        val items = AlarmItem.WINDOW_OPTIONS.mapIndexed { i, w ->
            AlarmItem(
                id = "w$i", hour = 6, minute = 25, windowMinutes = w,
                sensitivity = AlarmSensitivity.NORMAL, snoozeMinutes = 5
            )
        } + AlarmItem(id = "odd", hour = 7, minute = 0, windowMinutes = 22, outputMode = AlarmOutputMode.SOUND_ONLY)
        val decoded = AlarmItemCodec.decode(AlarmItemCodec.encode(items))
        assertEquals(items, decoded)
        assertEquals(AlarmItem.WINDOW_OPTIONS + 22, decoded.map { it.windowMinutes })

        // v8.7 까지의 저장 줄(v1 12필드 · v2 13필드, 창 25/45)이 그대로 읽힌다
        val legacy = listOf(
            "v1|a||1|6|25|127|25|NORMAL|5||",
            "v2|b|주말|1|8|25|96|45|HIGH|10|||BOTH",
            "v2|c||0|7|0|127|30|NORMAL|5|||VIBRATE_ONLY"
        ).joinToString("\n")
        val back = AlarmItemCodec.decode(legacy)
        assertEquals(listOf(25, 45, 30), back.map { it.windowMinutes })
        // 범위 밖 창이 저장돼 있어도 읽을 때 기본값 25 로 정리된다
        val outOfRange = "v2|d||1|6|25|127|99|NORMAL|5|||BOTH"
        assertEquals(AlarmItem.DEFAULT_WINDOW_MINUTES, AlarmItemCodec.decode(outOfRange).single().windowMinutes)
    }

    @Test
    fun windowStartMs_followsSelectedWindowLength() {
        assertEquals(target - 5 * 60_000L, AlarmPlanMath.windowStartMs(target, 5))
        assertEquals(target - 25 * 60_000L, AlarmPlanMath.windowStartMs(target, 25))
        assertEquals(target - 60 * 60_000L, AlarmPlanMath.windowStartMs(target, 60))

        val zone = ZoneId.of("Asia/Seoul")
        // 평일 06:25 알람 · 창 60분 → 창 시작 05:25, 30초 평가 120구간
        val alarm = AlarmItem(id = "a", hour = 6, minute = 25, repeatDaysMask = AlarmItem.WEEKDAY_MASK, windowMinutes = 60)
        val now = java.time.ZonedDateTime.of(2026, 12, 29, 1, 0, 0, 0, zone).toInstant().toEpochMilli() // 화 01:00
        val plan = AlarmPlanMath.plan(alarm, now, onlyInWindow = true, zone = zone)
        assertEquals(60, plan.windowMinutes)
        assertEquals(plan.targetMs - 60 * 60_000L, plan.windowStartMs)
    }

    @Test
    fun windowNoteText_showsRangeAndEpochCount_includingMidnightCrossing() {
        assertEquals(
            "창 25분 — 06:00~06:25 사이에 깊지 않은 잠이 보이면 먼저 깨웁니다 · 30초 평가 50구간",
            AlarmItem.windowNoteText(6, 25, 25)
        )
        assertEquals(
            "창 60분 — 05:25~06:25 사이에 깊지 않은 잠이 보이면 먼저 깨웁니다 · 30초 평가 120구간",
            AlarmItem.windowNoteText(6, 25, 60)
        )
        // 자정 넘김: 00:20 목표 · 창 45분 → 23:35~00:20
        assertEquals(
            "창 45분 — 23:35~00:20 사이에 깊지 않은 잠이 보이면 먼저 깨웁니다 · 30초 평가 90구간",
            AlarmItem.windowNoteText(0, 20, 45)
        )
        // 범위 밖 값은 기본값 25분 문구로 정리
        assertEquals(
            AlarmItem.windowNoteText(6, 25, 25),
            AlarmItem.windowNoteText(6, 25, 99)
        )
    }
}
