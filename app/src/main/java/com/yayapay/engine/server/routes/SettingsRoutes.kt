package com.yayapay.engine.server.routes

import com.yayapay.engine.data.datastore.SettingsRepository
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

@Serializable
data class RelayConfigRequest(
    val url: String,
    val deviceId: String,
    val apiKey: String = "",
)

@Serializable
data class HeartbeatConfigRequest(
    val url: String,
    val token: String = "",
)

@Serializable
data class SettingsResponse(
    val relay: RelayView,
    val heartbeat: HeartbeatView,
) {
    @Serializable
    data class RelayView(val url: String, val deviceId: String, val configured: Boolean)
    @Serializable
    data class HeartbeatView(val url: String, val configured: Boolean)
}

fun Route.settingsRoutes(settings: SettingsRepository) {
    get("/settings") {
        val r = settings.currentRelayConfig()
        val h = settings.currentHeartbeatConfig()
        call.respond(
            SettingsResponse(
                relay = SettingsResponse.RelayView(r.url, r.deviceId, r.isValid),
                heartbeat = SettingsResponse.HeartbeatView(h.url, h.isValid),
            )
        )
    }

    post("/settings/relay") {
        val req = call.receive<RelayConfigRequest>()
        settings.setRelay(req.url, req.deviceId, req.apiKey)
        call.respond(HttpStatusCode.OK, mapOf("ok" to true))
    }

    post("/settings/heartbeat") {
        val req = call.receive<HeartbeatConfigRequest>()
        settings.setHeartbeat(req.url, req.token)
        call.respond(HttpStatusCode.OK, mapOf("ok" to true))
    }
}
