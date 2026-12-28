package com.benchmate.app.domain

import com.benchmate.app.model.BenchResponse
import com.benchmate.app.model.ExecutionMode

enum class PrimaryTarget {
    EDGE,
    CLOUD_RUN
}

object RoutingPolicy {

    fun primaryTargetFor(mode: ExecutionMode): PrimaryTarget = when (mode) {
        ExecutionMode.AUTO_3TIER, ExecutionMode.FORCE_EDGE -> PrimaryTarget.EDGE
        ExecutionMode.FORCE_CLOUD_RUN -> PrimaryTarget.CLOUD_RUN
    }

    fun shouldEscalateToFirebaseAi(
        mode: ExecutionMode,
        response: BenchResponse
    ): Boolean = mode == ExecutionMode.AUTO_3TIER && response.requiresCloudEscalation

    fun shouldFallbackOnEdgeFailure(mode: ExecutionMode): Boolean =
        mode == ExecutionMode.AUTO_3TIER

    fun normalizeBaseUrl(rawUrl: String, defaultScheme: String = "http"): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "$defaultScheme://$trimmed"
        }
    }
}