package com.yayacash.engine.server.routes

import com.yayacash.engine.messaging.SmsGateway
import com.yayacash.engine.server.dto.errorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

@Serializable
data class SendSmsRequest(val to: String, val text: String)

fun Route.smsRoutes(sms: SmsGateway) {

    /**
     * Send an SMS. Also how you reply to one — answer the sender's number.
     * Unlike a notification reply this keeps working after the shade is cleared,
     * because it does not depend on a notification still being posted.
     */
    post("/sms") {
        val req = call.receive<SendSmsRequest>()
        val result = sms.send(req.to, req.text)
        call.respond(if (result.ok) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity, result)
    }

    /** Thread history, newest first. `?address=` narrows, `?since=` polls. */
    get("/sms") {
        val params = call.request.queryParameters
        val limit = params["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
        val since = params["since"]?.toLongOrNull() ?: 0L
        val address = params["address"]

        if (!sms.canRead()) {
            return@get call.respond(
                HttpStatusCode.Forbidden,
                errorResponse("READ_SMS permission not granted — grant it in the app", "permission_error")
            )
        }
        call.respond(sms.history(limit, since, address))
    }

    /** What the SIM will currently let us do. */
    get("/sms/status") {
        call.respond(mapOf("canSend" to sms.canSend(), "canRead" to sms.canRead()))
    }
}
