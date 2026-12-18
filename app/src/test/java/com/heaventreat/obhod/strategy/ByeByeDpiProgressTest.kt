package com.heaventreat.obhod.strategy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ByeByeDpiProgressTest {
    @Test
    fun quorumRequiresTwoThirdsOfAvailableSites() {
        assertEquals(0, ByeByeDpiManager.requiredSites(0))
        assertEquals(1, ByeByeDpiManager.requiredSites(1))
        assertEquals(2, ByeByeDpiManager.requiredSites(2))
        assertEquals(2, ByeByeDpiManager.requiredSites(3))
        assertEquals(3, ByeByeDpiManager.requiredSites(4))
        assertEquals(4, ByeByeDpiManager.requiredSites(5))
        assertEquals(4, ByeByeDpiManager.requiredSites(6))
    }

    @Test
    fun classifyOutcomeRequiresRescuedSitesWhenBaselineHasBlockedSites() {
        assertEquals(
            ByeByeDpiManager.OutcomeKind.FAILED,
            ByeByeDpiManager.classifyOutcome(
                passed = 0,
                required = 4,
                degraded = 0
            )
        )
        assertEquals(
            ByeByeDpiManager.OutcomeKind.GOOD,
            ByeByeDpiManager.classifyOutcome(
                passed = 4,
                required = 4,
                degraded = 0
            )
        )
        assertEquals(
            ByeByeDpiManager.OutcomeKind.GOOD,
            ByeByeDpiManager.classifyOutcome(
                passed = 5,
                required = 4,
                degraded = 0
            )
        )
        assertEquals(
            ByeByeDpiManager.OutcomeKind.PARTIAL,
            ByeByeDpiManager.classifyOutcome(
                passed = 5,
                required = 4,
                degraded = 1
            )
        )
    }

    @Test
    fun rankingPrefersGoodOverPartialAndRescuedOverNoOp() {
        val noOp = ByeByeDpiManager.CandidateEvaluation(
            id = "byedpi-01",
            cost = 1,
            passed = 4,
            total = 6,
            rescued = 0,
            preserved = 4,
            degraded = 0,
            latencyMs = 200,
            kind = ByeByeDpiManager.OutcomeKind.PARTIAL,
            arguments = listOf("-o1")
        )
        val partialRescue = ByeByeDpiManager.CandidateEvaluation(
            id = "byedpi-02",
            cost = 2,
            passed = 4,
            total = 6,
            rescued = 1,
            preserved = 3,
            degraded = 1,
            latencyMs = 300,
            kind = ByeByeDpiManager.OutcomeKind.PARTIAL,
            arguments = listOf("-o2")
        )
        val good = ByeByeDpiManager.CandidateEvaluation(
            id = "byedpi-03",
            cost = 3,
            passed = 5,
            total = 6,
            rescued = 1,
            preserved = 4,
            degraded = 0,
            latencyMs = 250,
            kind = ByeByeDpiManager.OutcomeKind.GOOD,
            arguments = listOf("-o3")
        )

        assertTrue(partialRescue.isBetterThan(noOp))
        assertTrue(good.isBetterThan(partialRescue))
        assertTrue(good.isBetterThan(noOp))
    }

    @Test
    fun fullAnalysisDoesNotStopAtTheFirstGoodCandidate() {
        assertEquals(false, ByeByeDpiManager.shouldStopEarly(true, ByeByeDpiManager.OutcomeKind.GOOD))
        assertEquals(true, ByeByeDpiManager.shouldStopEarly(false, ByeByeDpiManager.OutcomeKind.GOOD))
        assertEquals(false, ByeByeDpiManager.shouldStopEarly(false, ByeByeDpiManager.OutcomeKind.PARTIAL))
    }

    @Test
    fun redirectsRejectHttpDowngradeAndAllowHttps() {
        assertNull(
            AutoStrategyProbe.resolveHttpsRedirect(
                "https://www.youtube.com/",
                "http://warning.rt.ru/block"
            )
        )
        assertEquals(
            "https://www.youtube.com/consent",
            AutoStrategyProbe.resolveHttpsRedirect(
                "https://www.youtube.com/",
                "/consent"
            )
        )
    }

    @Test
    fun candidateDesyncIsScopedToTestHostsAndUdpFakesAreRemoved() {
        assertEquals(
            listOf(
                "-s1+s",
                "-H", ":youtube.com discord.com",
                "-At,r,s,c",
                "-d1",
                "-H", ":youtube.com discord.com"
            ),
            AutoStrategyProbe.scopeCandidateArguments(
                listOf("-s1+s", "-a1", "-At,r,s,c", "-d1"),
                listOf("youtube.com", "discord.com")
            )
        )
        assertEquals(
            listOf("-H", ":youtube.com", "-A", "t", "-d1", "-H", ":youtube.com"),
            AutoStrategyProbe.scopeCandidateArguments(
                listOf("-A", "t", "-d1", "-a", "1"),
                listOf("youtube.com")
            )
        )
    }

    @Test
    fun bodyAcceptabilityHandlesSmallEofCloudflareAndTruncatedBodies() {
        assertEquals(
            true,
            AutoStrategyProbe.isBodyAcceptable(204, null, 0, true, 1, 262144)
        )
        assertEquals(
            false,
            AutoStrategyProbe.isBodyAcceptable(403, null, 0, true, 1, 262144)
        )
        assertEquals(
            false,
            AutoStrategyProbe.isBodyAcceptable(401, null, 0, true, 1, 262144)
        )
        assertEquals(
            false,
            AutoStrategyProbe.isBodyAcceptable(429, null, 0, true, 1, 262144)
        )
        assertEquals(
            true,
            AutoStrategyProbe.isBodyAcceptable(200, 262144, 1, false, 1, 262144)
        )
        assertEquals(
            false,
            AutoStrategyProbe.isBodyAcceptable(200, 262144, 0, false, 1, 262144)
        )
        assertEquals(
            true,
            AutoStrategyProbe.isBodyAcceptable(200, null, 2048, true, 8192, 262144)
        )
        assertEquals(
            false,
            AutoStrategyProbe.isBodyAcceptable(200, null, 2048, false, 8192, 262144)
        )
        assertEquals(
            false,
            AutoStrategyProbe.isBodyAcceptable(502, null, 16384, true, 8192, 262144)
        )
    }

    @Test
    fun persistedRunningProbeIsRecoveredOnlyWhenNoProbeIsActiveInThisProcess() {
        assertEquals(true, ByeByeDpiManager.shouldRecoverInterruptedProbe(true, false))
        assertEquals(false, ByeByeDpiManager.shouldRecoverInterruptedProbe(true, true))
        assertEquals(false, ByeByeDpiManager.shouldRecoverInterruptedProbe(false, false))
    }

    @Test
    fun progressSplitsTestedCandidatesIntoSuccessfulFailedAndPending() {
        val progress = ByeByeDpiManager.Progress(
            totalCandidates = 10,
            successfulCandidates = 1,
            failedCandidates = 3,
            currentCandidate = null,
            isRunning = false
        )

        assertEquals(4, progress.checked)
        assertEquals(1, progress.successful)
        assertEquals(3, progress.failed)
        assertEquals(0, progress.active)
        assertEquals(6, progress.pending)
        assertEquals(25, progress.successPercent)
        assertEquals(75, progress.failurePercent)
    }

    @Test
    fun runningCandidateUsesOnePendingSegment() {
        val progress = ByeByeDpiManager.Progress(
            totalCandidates = 10,
            successfulCandidates = 1,
            failedCandidates = 3,
            currentCandidate = "byedpi-05",
            currentProgress = 0.5f,
            isRunning = true
        )

        assertEquals(1, progress.active)
        assertEquals(5, progress.checked + progress.active)
        assertEquals(5, progress.pending)
        assertEquals(0.45f, progress.fraction, 0.001f)
    }
}
