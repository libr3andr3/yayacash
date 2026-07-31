package com.yayacash.engine.server.routes

import com.yayacash.engine.data.local.db.WalletNotificationDao
import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.WalletNotificationEntity
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.engine.PaymentMatchingEngine
import com.yayacash.engine.server.dto.errorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
data class SimulateNotificationRequest(
    val walletType: String,
    val senderName: String,
    val amount: Long,
    val currency: String = "PEN"
)

@Serializable
data class SimulateNotificationResponse(
    val notificationId: Long,
    val matched: Boolean,
    val matchedIntentId: String?
)

fun Route.testRoutes(
    notificationDao: WalletNotificationDao,
    matchingEngine: PaymentMatchingEngine
) {
    post("/test/simulate_notification") {
        val req = call.receive<SimulateNotificationRequest>()

        val walletType = try {
            WalletType.valueOf(req.walletType)
        } catch (_: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, errorResponse("Invalid walletType: ${req.walletType}"))
            return@post
        }

        val currency = try {
            Currency.valueOf(req.currency)
        } catch (_: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, errorResponse("Invalid currency: ${req.currency}"))
            return@post
        }

        val rawText = "${req.senderName} te envio S/ ${req.amount / 100}.${"%02d".format(req.amount % 100)} por ${req.walletType}"
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(rawText.toByteArray())
            .joinToString("") { "%02x".format(it) }

        val entity = WalletNotificationEntity(
            walletType = walletType,
            packageName = "com.bcp.innovacxion.yapeapp",
            senderName = req.senderName,
            amount = req.amount,
            currency = currency,
            rawNotification = rawText,
            notificationHash = hash
        )

        val notifId = notificationDao.insert(entity)

        matchingEngine.attemptMatch(notifId, walletType, req.amount, currency)

        val updated = notificationDao.getById(notifId)

        call.respond(HttpStatusCode.OK, SimulateNotificationResponse(
            notificationId = notifId,
            matched = updated?.matched ?: false,
            matchedIntentId = updated?.matchedIntentId
        ))
    }
}
