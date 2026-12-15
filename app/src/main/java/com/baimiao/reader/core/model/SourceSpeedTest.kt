package com.baimiao.reader.core.model

enum class SourceEndpointKind(val label: String) {
    API("核心 API"), BACKUP("备用 / 候选 API"), DOMAIN("域名分发"), IMAGE("图片 / CDN")
}

data class SourceEndpointProbe(
    val id: String,
    val name: String,
    val url: String,
    val kind: SourceEndpointKind,
    val headers: Map<String, String> = emptyMap(),
    val note: String? = null,
)

sealed interface EndpointProbeState {
    data object Idle : EndpointProbeState
    data object Testing : EndpointProbeState
    data class Reachable(val latencyMs: Long, val statusCode: Int) : EndpointProbeState
    data class Failed(val reason: String) : EndpointProbeState
}

interface SourceSpeedProber {
    suspend fun probe(endpoint: SourceEndpointProbe): EndpointProbeState
}
