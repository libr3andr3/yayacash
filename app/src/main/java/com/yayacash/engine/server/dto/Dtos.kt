package com.yayacash.engine.server.dto

import com.yayacash.engine.data.model.PaymentIntentEntity
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.data.model.WebhookEndpointEntity
import kotlinx.serialization.Serializable


@Serializable
data class CreatePaymentIntentRequest(
    val amount: Long,
    val walletType: String,
    val description: String? = null,
    val metadata: String? = null,
    val recipientId: String? = null,
    val expirationMinutes: Int? = null,
    val idempotencyKey: String? = null,
    val clientReferenceId: String? = null
)

@Serializable
data class PaymentIntentResponse(
    val id: String,
    val `object`: String = "payment_intent",
    val amount: Long,
    val currency: String,
    val wallet: String,
    val status: String,
    val description: String? = null,
    val metadata: String? = null,
    val paymentLink: String? = null,
    val qrData: String? = null,
    val senderName: String? = null,
    val clientReferenceId: String? = null,
    val createdAt: Long,
    val expiresAt: Long,
    val succeededAt: Long? = null,
    val canceledAt: Long? = null,
    val livemode: Boolean = true
)

fun PaymentIntentEntity.toResponse() = PaymentIntentResponse(
    id = id,
    amount = amount,
    currency = currency.code,
    wallet = walletType.name,
    status = status.name.lowercase(),
    description = description,
    metadata = metadata,
    paymentLink = paymentLink,
    qrData = qrData,
    senderName = senderName,
    clientReferenceId = clientReferenceId,
    createdAt = createdAt,
    expiresAt = expiresAt,
    succeededAt = succeededAt,
    canceledAt = canceledAt
)


@Serializable
data class CreateWebhookRequest(
    val url: String,
    val enabledEvents: List<String>,
    val description: String? = null
)

@Serializable
data class WebhookEndpointResponse(
    val id: String,
    val `object`: String = "webhook_endpoint",
    val url: String,
    val secret: String? = null,
    val enabledEvents: List<String>,
    val description: String? = null,
    val active: Boolean,
    val createdAt: Long
)

fun WebhookEndpointEntity.toResponse(includeSecret: Boolean = false) = WebhookEndpointResponse(
    id = id,
    url = url,
    secret = if (includeSecret) secret else null,
    enabledEvents = enabledEvents.split(",").filter { it.isNotBlank() },
    description = description,
    active = active,
    createdAt = createdAt
)


@Serializable
data class WalletResponse(
    val type: String,
    val displayName: String,
    val country: String,
    val currency: String,
    val installed: Boolean
)


@Serializable
data class HealthResponse(
    val status: String = "ok",
    val version: String,
    val uptime: Long,
    val serverPort: Int,
    val activeWallets: Int,
    val localIp: String?
)


@Serializable
data class ErrorResponse(
    val error: ErrorDetail
)

@Serializable
data class ErrorDetail(
    val type: String = "invalid_request_error",
    val message: String
)

fun errorResponse(message: String, type: String = "invalid_request_error") =
    ErrorResponse(ErrorDetail(type = type, message = message))

@Serializable
data class PaginatedResponse<T>(
    val `object`: String = "list",
    val data: List<T>,
    val hasMore: Boolean = false
)


@Serializable
data class WebhookEvent(
    val id: String,
    val `object`: String = "event",
    val type: String,
    val createdAt: Long,
    val data: PaymentIntentResponse
)

/** A wallet payment that matched no intent. */
@Serializable
data class WalletPaymentResponse(
    val `object`: String = "wallet_payment",
    val notificationId: Long,
    val amount: Long,
    val currency: String,
    val wallet: String,
    val senderName: String? = null,
    val matched: Boolean = false,
    val reason: String,
    val receivedAt: Long,
)

@Serializable
data class WalletPaymentEvent(
    val id: String,
    val `object`: String = "event",
    val type: String,
    val createdAt: Long,
    val data: WalletPaymentResponse
)


@Serializable
data class CreateHookRequest(
    val hook_type: String,
    val package_name: String? = null,
    val text_pattern: String? = null,
    val action: String,
    val expires_in_minutes: Int? = null,
    val report_url: String? = null,
    val error_report_url: String? = null,
    val metadata: String? = null,
)

@Serializable
data class HookResponse(
    val id: String,
    val hook_type: String,
    val package_name: String?,
    val text_pattern: String?,
    val action: String,
    val status: String,
    val expires_at: Long,
    val executed_at: Long?,
    val error_message: String?,
    val retry_count: Int,
    val max_retries: Int,
    val created_at: Long,
    val metadata: String?,
) {
    companion object {
        fun from(hook: com.yayacash.engine.hooks.AutoHookEntity) = HookResponse(
            id = hook.id, hook_type = hook.hookType, package_name = hook.packageName,
            text_pattern = hook.textPattern, action = hook.action, status = hook.status,
            expires_at = hook.expiresAt, executed_at = hook.executedAt,
            error_message = hook.errorMessage, retry_count = hook.retryCount,
            max_retries = hook.maxRetries, created_at = hook.createdAt,
            metadata = hook.metadata,
        )
    }
}
