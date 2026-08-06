package com.yayacash.engine.server.routes

import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.yayacash.YayaCashClient
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable

@Serializable
data class HeartbeatConfigRequest(
    val url: String,
    val token: String = "",
)

@Serializable
data class YayaCashConfigRequest(
    val url: String,
    val userId: String,
    /**
     * The yaya.cash API key. Optional, because the setup screen stores it itself
     * after logging in — but without it here a phone can only be provisioned by
     * hand, which does not scale to a fleet.
     */
    val apiKey: String = "",
)

@Serializable
data class YayaCashEnrollRequest(
    val deviceId: String,
    val deviceName: String = "YayaCash Android",
)

@Serializable
data class SettingsResponse(
    val heartbeat: HeartbeatView,
    val yayaCash: YayaCashView,
) {
    @Serializable
    data class HeartbeatView(val url: String, val configured: Boolean)
    @Serializable
    data class YayaCashView(
        val url: String,
        val userId: String,
        val enrolled: Boolean,
        val tenantId: String,
    )
}

fun Route.settingsRoutes(
    settings: SettingsRepository,
    yayaCashClient: YayaCashClient? = null,
) {
    get("/settings") {
        val h = settings.currentHeartbeatConfig()
        val y = settings.currentYayaCashConfig()
        call.respond(
            SettingsResponse(
                heartbeat = SettingsResponse.HeartbeatView(h.url, h.isValid),
                yayaCash = SettingsResponse.YayaCashView(
                    url = y.url,
                    userId = y.userId,
                    enrolled = y.isEnrolled,
                    tenantId = y.tenantId,
                ),
            )
        )
    }

    post("/settings/heartbeat") {
        val req = call.receive<HeartbeatConfigRequest>()
        settings.setHeartbeat(req.url, req.token)
        call.respond(HttpStatusCode.OK, mapOf("ok" to true))
    }

    post("/settings/yayacash") {
        val req = call.receive<YayaCashConfigRequest>()
        settings.setYayaCashConfig(req.url, req.userId, req.apiKey)
        call.respond(HttpStatusCode.OK, mapOf("ok" to true))
    }

    if (yayaCashClient != null) {
        post("/settings/yayacash/enroll") {
            val cfg = settings.currentYayaCashConfig()
            if (cfg.url.isBlank() || cfg.apiKey.isBlank()) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    mapOf("error" to "Log in to yaya.cash in the app first — enrollment needs a stored API key")
                )
                return@post
            }

            val req = call.receive<YayaCashEnrollRequest>()

            val result = runBlocking {
                yayaCashClient.enroll(
                    baseUrl = cfg.url,
                    apiKey = cfg.apiKey,
                    deviceId = req.deviceId,
                    deviceName = req.deviceName,
                )
            }

            result.fold(
                onSuccess = { resp ->
                    runBlocking {
                        settings.setYayaCashEnrollment(cfg.apiKey, resp.tenantId)
                    }
                    call.respond(
                        HttpStatusCode.Created,
                        mapOf(
                            "tenantId" to resp.tenantId,
                            "userId" to resp.userId,
                            "message" to resp.message,
                        )
                    )
                },
                onFailure = { e ->
                    call.respond(
                        HttpStatusCode.BadGateway,
                        mapOf("error" to (e.message ?: "Enrollment failed"))
                    )
                }
            )
        }
    }
}
