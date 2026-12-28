package com.benchmate.app.domain

import com.benchmate.app.model.BenchResponse
import com.benchmate.app.model.ExecutionMode
import com.benchmate.app.model.RouteTaken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingPolicyTest {

    @Test
    fun `selects correct primary target for each execution mode`() {
        assertEquals(PrimaryTarget.EDGE, RoutingPolicy.primaryTargetFor(ExecutionMode.AUTO_3TIER))
        assertEquals(PrimaryTarget.EDGE, RoutingPolicy.primaryTargetFor(ExecutionMode.FORCE_EDGE))
        assertEquals(
            PrimaryTarget.CLOUD_RUN,
            RoutingPolicy.primaryTargetFor(ExecutionMode.FORCE_CLOUD_RUN)
        )
    }

    @Test
    fun `escalates to Firebase AI only in AUTO_3TIER when backend returns CLOUD_ESCALATION`() {
        val escalationResp = BenchResponse(
            answer = "Confidence below threshold",
            routeTaken = RouteTaken.CLOUD_ESCALATION,
            confidence = 0.42f
        )
        val localResp = BenchResponse(
            answer = "Pin 20 SDA, Pin 21 SCL",
            routeTaken = RouteTaken.EDGE_RAG,
            confidence = 0.78f
        )

        assertTrue(RoutingPolicy.shouldEscalateToFirebaseAi(ExecutionMode.AUTO_3TIER, escalationResp))
        assertFalse(RoutingPolicy.shouldEscalateToFirebaseAi(ExecutionMode.AUTO_3TIER, localResp))
        assertFalse(RoutingPolicy.shouldEscalateToFirebaseAi(ExecutionMode.FORCE_EDGE, escalationResp))
        assertFalse(
            RoutingPolicy.shouldEscalateToFirebaseAi(ExecutionMode.FORCE_CLOUD_RUN, escalationResp)
        )
    }

    @Test
    fun `allows fallback on Edge network failure only in AUTO_3TIER`() {
        assertTrue(RoutingPolicy.shouldFallbackOnEdgeFailure(ExecutionMode.AUTO_3TIER))
        assertFalse(RoutingPolicy.shouldFallbackOnEdgeFailure(ExecutionMode.FORCE_EDGE))
        assertFalse(RoutingPolicy.shouldFallbackOnEdgeFailure(ExecutionMode.FORCE_CLOUD_RUN))
    }

    @Test
    fun `normalizeBaseUrl adds default scheme and strips trailing slash`() {
        assertEquals(
            "http://192.168.1.237:8080",
            RoutingPolicy.normalizeBaseUrl("192.168.1.237:8080/")
        )
        assertEquals(
            "https://benchmate-edge-493373757923.europe-west1.run.app",
            RoutingPolicy.normalizeBaseUrl(
                "https://benchmate-edge-493373757923.europe-west1.run.app/",
                defaultScheme = "https"
            )
        )
    }
}