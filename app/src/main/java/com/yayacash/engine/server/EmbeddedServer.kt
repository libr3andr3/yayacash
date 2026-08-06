package com.yayacash.engine.server

import android.content.pm.PackageManager
import com.yayacash.engine.data.local.db.WebhookEndpointDao
import com.yayacash.engine.engine.PaymentIntentRepository
import com.yayacash.engine.server.auth.ApiKeyAuth
import com.yayacash.engine.server.auth.RateLimiter
import com.yayacash.engine.server.dto.errorResponse
import com.yayacash.engine.data.local.db.WalletNotificationDao
import com.yayacash.engine.engine.PaymentMatchingEngine
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.hooks.AutoHookManager
import com.yayacash.engine.Features
import com.yayacash.engine.messaging.ConversationStore
import com.yayacash.engine.messaging.NotificationReplyManager
import com.yayacash.engine.messaging.SmsGateway
import com.yayacash.engine.server.routes.healthRoutes
import com.yayacash.engine.server.routes.hookRoutes
import com.yayacash.engine.server.routes.messageRoutes
import com.yayacash.engine.server.routes.paymentIntentRoutes
import com.yayacash.engine.server.routes.settingsRoutes
import com.yayacash.engine.server.routes.smsRoutes
import com.yayacash.engine.server.routes.testRoutes
import com.yayacash.engine.server.routes.walletRoutes
import com.yayacash.engine.server.routes.webhookRoutes
import com.yayacash.engine.util.IdGenerator
import com.yayacash.engine.wallet.WalletRegistry
import com.yayacash.engine.webhook.WebhookDispatcher
import com.yayacash.engine.yayacash.YayaCashClient
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer as KtorEmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.response.respond
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EmbeddedServer @Inject constructor(
    private val apiKeyAuth: ApiKeyAuth,
    private val rateLimiter: RateLimiter,
    private val intentRepo: PaymentIntentRepository,
    private val walletRegistry: WalletRegistry,
    private val webhookDispatcher: WebhookDispatcher,
    private val webhookEndpointDao: WebhookEndpointDao,
    private val apiKeyDao: com.yayacash.engine.data.local.db.ApiKeyDao,
    private val notificationDao: WalletNotificationDao,
    private val matchingEngine: PaymentMatchingEngine,
    private val idGenerator: IdGenerator,
    private val settings: SettingsRepository,
    private val yayaCashClient: YayaCashClient,
    private val hookManager: AutoHookManager,
    private val conversationStore: ConversationStore,
    private val replyManager: NotificationReplyManager,
    private val smsGateway: SmsGateway,
) {
    private var server: KtorEmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var startTime: Long = 0
    private var port: Int = 8080
    var packageManager: PackageManager? = null

    fun start(port: Int = 8080) {
        if (server != null) return
        this.port = port
        this.startTime = System.currentTimeMillis()

        val ApiKeyAuthPlugin = createRouteScopedPlugin("ApiKeyAuth") {
            onCall { call ->
                val bearer = call.request.header("Authorization")?.removePrefix("Bearer ")
                if (bearer == null || !apiKeyAuth.validate(bearer)) {
                    call.respond(HttpStatusCode.Unauthorized, errorResponse("Invalid API key", "authentication_error"))
                }
                if (bearer != null && !rateLimiter.allowRequest(bearer)) {
                    call.respond(HttpStatusCode.TooManyRequests, errorResponse("Rate limit exceeded", "rate_limit_error"))
                }
            }
        }

        server = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
            }
            install(StatusPages) {
                exception<Throwable> { call, cause ->
                    call.respond(HttpStatusCode.InternalServerError, errorResponse(cause.message ?: "Internal server error", "api_error"))
                }
            }
            install(CORS) {
                anyHost()
                allowMethod(HttpMethod.Get); allowMethod(HttpMethod.Post); allowMethod(HttpMethod.Delete)
                allowHeader(HttpHeaders.Authorization); allowHeader(HttpHeaders.ContentType)
            }
            routing {
                healthRoutes(walletRegistry, this@EmbeddedServer.port, startTime, apiKeyDao, idGenerator)
                route("/v1") {
                    install(ApiKeyAuthPlugin)
                    paymentIntentRoutes(intentRepo, walletRegistry, webhookDispatcher, idGenerator)
                    webhookRoutes(webhookEndpointDao, idGenerator)
                    walletRoutes(walletRegistry, packageManager)
                    testRoutes(notificationDao, matchingEngine)
                    settingsRoutes(settings, yayaCashClient)
                    hookRoutes(hookManager)
                    if (Features.MESSAGING) messageRoutes(conversationStore, replyManager)
                    if (Features.SMS) smsRoutes(smsGateway)
                }
            }
        }.start(wait = false)
    }

    fun stop() { server?.stop(1000, 5000); server = null }
    fun isRunning(): Boolean = server != null
    fun getPort(): Int = port
}
