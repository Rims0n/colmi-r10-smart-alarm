package com.colmir10.sleepbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * v6: 기상 알람 사후 검증 (순수 Kotlin — JVM 단위 테스트).
 *
 * 수면 이력 세션(2026-12-26): 얕은 잠 06:00~06:20 · 깊은 잠 06:20~06:40 · 렘 06:40~06:55 · 깨어 있음 06:55~07:05
 */
class SmartAlarmVerifierTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")
    private val target = ms(2026, 12, 26, 6, 25)
    private val windowStart = target - 30 * 60_000L

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toInstant().toEpochMilli()

    private fun session(): SleepSessionData {
        val start = ms(2026, 12, 26, 6, 0)
        val end = ms(2026, 12, 26, 7, 5)
        val stages = listOf(
            SleepStageData(ColmiHistory.HC_STAGE_LIGHT, ms(2026, 12, 26, 6, 0), ms(2026, 12, 26, 6, 20)),
            SleepStageData(ColmiHistory.HC_STAGE_DEEP, ms(2026, 12, 26, 6, 20), ms(2026, 12, 26, 6, 40)),
            SleepStageData(ColmiHistory.HC_STAGE_REM, ms(2026, 12, 26, 6, 40), ms(2026, 12, 26, 6, 55)),
            SleepStageData(ColmiHistory.HC_STAGE_AWAKE, ms(2026, 12, 26, 6, 55), ms(2026, 12, 26, 7, 5))
        )
        return SleepSessionData(daysAgo = 0, startMs = start, endMs = end, stages = stages)
    }

    private fun smartTrigger(
        atMs: Long,
        score: Double? = 0.71,
        m: Double? = 0.80,
        hrDelta: Double? = 6.0,
        sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL
    ) = AlarmTriggerInfo(
        kind = TriggerKind.SMART_LIGHT_SLEEP,
        triggerAtMs = atMs,
        targetMs = target,
        windowStartMs = windowStart,
        score = score,
        movementScore = m,
        hrDelta = hrDelta,
        sensitivity = sensitivity
    )

    private fun backupTrigger(atMs: Long, sensitivity: AlarmSensitivity = AlarmSensitivity.NORMAL) =
        AlarmTriggerInfo(
            kind = TriggerKind.BACKUP_DEADLINE,
            triggerAtMs = atMs,
            targetMs = target,
            windowStartMs = windowStart,
            sensitivity = sensitivity
        )

    // ---------------------------------------------------------------------
    // 단계 매칭
    // ---------------------------------------------------------------------

    @Test
    fun stageName_mapsHealthConnectStageCodes() {
        assertEquals("깨어 있음", SmartAlarmVerifier.stageName(ColmiHistory.HC_STAGE_AWAKE))
        assertEquals("얕은 잠", SmartAlarmVerifier.stageName(ColmiHistory.HC_STAGE_LIGHT))
        assertEquals("깊은 잠", SmartAlarmVerifier.stageName(ColmiHistory.HC_STAGE_DEEP))
        assertEquals("렘 수면", SmartAlarmVerifier.stageName(ColmiHistory.HC_STAGE_REM))
        assertEquals("알 수 없음", SmartAlarmVerifier.stageName(null))
        assertEquals("알 수 없음", SmartAlarmVerifier.stageName(99))
    }

    @Test
    fun stageAt_matchesExactTriggerTime_withStartInclusiveEndExclusive() {
        val sessions = listOf(session())
        assertEquals(ColmiHistory.HC_STAGE_LIGHT, SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 6, 0), sessions)?.hcStageType)
        assertEquals(ColmiHistory.HC_STAGE_LIGHT, SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 6, 19, 59), sessions)?.hcStageType)
        assertEquals(ColmiHistory.HC_STAGE_DEEP, SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 6, 20), sessions)?.hcStageType)
        assertEquals(ColmiHistory.HC_STAGE_DEEP, SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 6, 39, 59), sessions)?.hcStageType)
        assertEquals(ColmiHistory.HC_STAGE_REM, SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 6, 40), sessions)?.hcStageType)
        assertEquals(ColmiHistory.HC_STAGE_AWAKE, SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 6, 55), sessions)?.hcStageType)
        assertNull(SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 7, 5), sessions)) // 끝 제외
        assertNull(SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 5, 59), sessions))
        assertNull(SmartAlarmVerifier.stageAt(ms(2026, 12, 26, 6, 15), emptyList()))
    }

    // ---------------------------------------------------------------------
    // verify · 요약 · 민감도 조언
    // ---------------------------------------------------------------------

    @Test
    fun smartTriggerInLightSleep_summaryAndKeepHint() {
        val record = SmartAlarmVerifier.verify(smartTrigger(ms(2026, 12, 26, 6, 12)), listOf(session()), zone = zone)
        assertEquals(TriggerKind.SMART_LIGHT_SLEEP, record.triggerKind)
        assertEquals(ColmiHistory.HC_STAGE_LIGHT, record.stageHcType)
        assertEquals("얕은 잠", record.stageName)
        assertEquals(SmartAlarmVerifier.HINT_KEEP, record.hint)
        assertEquals(
            "최근 기상 검증: 06:12 (목표 06:25, 13분 전) · R10 단계: 얕은 잠 · 점수 0.71 (움직임↑ · 심박 +6bpm) · 민감도 보통 · 유지 추천",
            record.summary
        )
    }

    @Test
    fun smartTriggerInDeepSleep_recommendsLowerSensitivity() {
        val record = SmartAlarmVerifier.verify(smartTrigger(ms(2026, 12, 26, 6, 25)), listOf(session()), zone = zone)
        assertEquals(ColmiHistory.HC_STAGE_DEEP, record.stageHcType)
        assertEquals("깊은 잠", record.stageName)
        assertEquals(SmartAlarmVerifier.HINT_LOWER, record.hint)
        assertTrue(record.summary.endsWith("민감도 보통 · 민감도 낮추기 고려"))
        assertTrue(record.summary.contains("R10 단계: 깊은 잠"))
    }

    @Test
    fun backupDeadlineAtTarget_recommendsHigherSensitivity() {
        val record = SmartAlarmVerifier.verify(backupTrigger(ms(2026, 12, 26, 6, 25)), listOf(session()), zone = zone)
        assertEquals(TriggerKind.BACKUP_DEADLINE, record.triggerKind)
        assertEquals(SmartAlarmVerifier.HINT_HIGHER, record.hint)
        assertEquals(
            "최근 기상 검증: 06:25 (목표 06:25) · R10 단계: 깊은 잠 · 백업(목표 시각) 기상 · 민감도 보통 · 민감도 높이기 고려",
            record.summary
        )
    }

    @Test
    fun backupDeadlineWithoutSleepHistory_stillHintsHigher() {
        val record = SmartAlarmVerifier.verify(backupTrigger(ms(2026, 12, 26, 6, 25)), emptyList(), zone = zone)
        assertNull(record.stageHcType)
        assertEquals("알 수 없음", record.stageName)
        assertEquals(SmartAlarmVerifier.HINT_HIGHER, record.hint)
        assertTrue(record.summary.contains("R10 단계: 알 수 없음"))
    }

    @Test
    fun smartTriggerWithNoSleepHistory_keepsNeutralHint() {
        val record = SmartAlarmVerifier.verify(smartTrigger(ms(2026, 12, 26, 6, 12)), emptyList(), zone = zone)
        assertNull(record.stageHcType)
        assertEquals("알 수 없음", record.stageName)
        assertEquals(SmartAlarmVerifier.HINT_KEEP, record.hint)
        assertTrue(record.summary.contains("R10 단계: 알 수 없음"))
        assertTrue(record.summary.endsWith("유지 추천"))
    }

    @Test
    fun smartTriggerOutsideSession_isUnknown() {
        val record = SmartAlarmVerifier.verify(smartTrigger(ms(2026, 12, 26, 5, 50)), listOf(session()), zone = zone)
        assertEquals("알 수 없음", record.stageName)
        assertNull(record.hcOrNull())
        assertEquals(SmartAlarmVerifier.HINT_KEEP, record.hint)
    }

    @Test
    fun smartTriggerInRemOrAwake_isKeep() {
        val rem = SmartAlarmVerifier.verify(smartTrigger(ms(2026, 12, 26, 6, 45)), listOf(session()), zone = zone)
        assertEquals("렘 수면", rem.stageName)
        assertEquals(SmartAlarmVerifier.HINT_KEEP, rem.hint)
        val awake = SmartAlarmVerifier.verify(smartTrigger(ms(2026, 12, 26, 6, 57)), listOf(session()), zone = zone)
        assertEquals("깨어 있음", awake.stageName)
        assertEquals(SmartAlarmVerifier.HINT_KEEP, awake.hint)
    }

    @Test
    fun hrvAndTemperature_areAppendedWhenAvailable() {
        val record = SmartAlarmVerifier.verify(
            smartTrigger(ms(2026, 12, 26, 6, 12)),
            listOf(session()),
            hrvMs = 42.0,
            temperatureC = 36.4,
            zone = zone
        )
        assertTrue(record.summary.contains(" · HRV 42ms · 체온 36.4°C · 민감도"))
        assertEquals(42.0, record.hrvMs!!, 1e-9)
        assertEquals(36.4, record.temperatureC!!, 1e-9)
    }

    @Test
    fun scoreNullOrLowMovement_formatsGracefully() {
        val noScore = SmartAlarmVerifier.verify(
            smartTrigger(ms(2026, 12, 26, 6, 12), score = null, m = null, hrDelta = null),
            listOf(session()),
            zone = zone
        )
        assertTrue(!noScore.summary.contains("점수"))
        assertTrue(noScore.summary.contains("R10 단계: 얕은 잠 · 민감도"))

        val lowM = SmartAlarmVerifier.verify(
            smartTrigger(ms(2026, 12, 26, 6, 12), score = 0.30, m = 0.10, hrDelta = null),
            listOf(session()),
            zone = zone
        )
        assertTrue(lowM.summary.contains("점수 0.30 (움직임 0.10)"))
    }

    @Test
    fun sensitivityHint_dependsOnSensitivityLabelInSummary() {
        val low = SmartAlarmVerifier.verify(
            smartTrigger(ms(2026, 12, 26, 6, 25), sensitivity = AlarmSensitivity.LOW),
            listOf(session()),
            zone = zone
        )
        assertTrue(low.summary.contains("민감도 낮음 · 민감도 낮추기 고려"))
        val high = SmartAlarmVerifier.verify(
            smartTrigger(ms(2026, 12, 26, 6, 12), sensitivity = AlarmSensitivity.HIGH),
            listOf(session()),
            zone = zone
        )
        assertTrue(high.summary.contains("민감도 높음 · 유지 추천"))
    }

    @Test
    fun summary_usesTriggerTimeZone() {
        val utc = ZoneId.of("UTC")
        val record = SmartAlarmVerifier.verify(smartTrigger(ms(2026, 12, 26, 6, 12)), listOf(session()), verifiedAtMs = 123L, zone = utc)
        // 06:12 KST = 21:12 UTC 전날, 목표 06:25 KST = 21:25 UTC 전날
        assertTrue(record.summary.startsWith("최근 기상 검증: 21:12 (목표 21:25, 13분 전)"))
        assertEquals(123L, record.verifiedAtMs)
    }

    // ---------------------------------------------------------------------
    // 저장용 인코딩 왕복
    // ---------------------------------------------------------------------

    @Test
    fun triggerEncoding_roundTrip() {
        val t = smartTrigger(ms(2026, 12, 26, 6, 12), score = 0.712, m = 0.8, hrDelta = 6.5, sensitivity = AlarmSensitivity.HIGH)
        val encoded = SmartAlarmVerifier.encodeTrigger(t)
        val decoded = SmartAlarmVerifier.decodeTrigger(encoded)
        assertEquals(t, decoded)
    }

    @Test
    fun triggerEncoding_roundTripWithNullNumbers() {
        val t = AlarmTriggerInfo(TriggerKind.BACKUP_DEADLINE, 1000L, 2000L, 500L)
        val decoded = SmartAlarmVerifier.decodeTrigger(SmartAlarmVerifier.encodeTrigger(t))
        assertEquals(t, decoded)
        assertNull(decoded!!.score)
        assertNull(decoded.hrDelta)
        assertEquals(AlarmSensitivity.NORMAL, decoded.sensitivity)
    }

    @Test
    fun decodeTrigger_rejectsGarbage() {
        assertNull(SmartAlarmVerifier.decodeTrigger(null))
        assertNull(SmartAlarmVerifier.decodeTrigger(""))
        assertNull(SmartAlarmVerifier.decodeTrigger("not|enough"))
        assertNull(SmartAlarmVerifier.decodeTrigger("UNKNOWN_KIND|1|2|3|||"))
        assertNull(SmartAlarmVerifier.decodeTrigger("SMART_LIGHT_SLEEP|abc|2|3|||"))
    }

    @Test
    fun verificationEncoding_roundTrip() {
        val record = SmartAlarmVerifier.verify(
            smartTrigger(ms(2026, 12, 26, 6, 12)),
            listOf(session()),
            hrvMs = 42.0,
            temperatureC = 36.4,
            verifiedAtMs = 1234L,
            zone = zone
        )
        val encoded = SmartAlarmVerifier.encodeVerification(record)
        val decoded = SmartAlarmVerifier.decodeVerification(encoded)
        assertNotNull(decoded)
        assertEquals(record, decoded)
    }

    @Test
    fun verificationEncoding_roundTripWithoutStageOrExtras() {
        val record = SmartAlarmVerifier.verify(backupTrigger(ms(2026, 12, 26, 6, 25)), emptyList(), zone = zone)
        val decoded = SmartAlarmVerifier.decodeVerification(SmartAlarmVerifier.encodeVerification(record))
        assertEquals(record, decoded)
        assertNull(decoded!!.stageHcType)
        assertNull(decoded.score)
    }

    @Test
    fun decodeVerification_rejectsGarbage() {
        assertNull(SmartAlarmVerifier.decodeVerification(null))
        assertNull(SmartAlarmVerifier.decodeVerification(""))
        assertNull(SmartAlarmVerifier.decodeVerification("SMART_LIGHT_SLEEP|1|2|3|4|name"))
    }

    private fun VerificationRecord.hcOrNull(): Int? = stageHcType
}
