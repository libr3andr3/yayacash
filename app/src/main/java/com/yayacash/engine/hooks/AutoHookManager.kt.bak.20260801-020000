package com.yayacash.engine.hooks

import android.app.Notification
import android.service.notification.StatusBarNotification
import android.util.Log
import com.yayacash.engine.data.local.db.AutoHookDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AutoHookManager — the AI's async hook engine on the phone.
 *
 * Flow:
 *   1. AI agent POSTs a hook via the local HTTP API (set-and-forget).
 *   2. UniversalNotificationListener captures all notifications.
 *   3. NotificationRouter calls processNotification() — if a hook matches, fire it.
 *   4. Result is reported back (success → reportUrl or agente.ceo; error → errorReportUrl).
 *   5. Hooks auto-expire after their time window.
 */
@Singleton
class AutoHookManager @Inject constructor(
    private val hookDao: AutoHookDao,
) {
    companion object {
        private const val TAG = "AutoHookManager"
        const val DEFAULT_REPORT_URL = "https://agente.ceo/api/v1/hooks/report"

        fun extractText(sbn: StatusBarNotification): String? {
            val extras = sbn.notification.extras ?: return null
            return extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    private val jsonMediaType = "application/json".toMediaType()

    suspend fun create(
        hookType: HookType,
        packageName: String?,
        textPattern: String?,
        action: HookAction,
        expiresInMinutes: Int = 10,
        reportUrl: String? = null,
        errorReportUrl: String? = null,
        metadata: String? = null,
    ): AutoHookEntity {
        val hook = AutoHookEntity(
            id = UUID.randomUUID().toString().take(8),
            hookType = hookType.value,
            packageName = packageName,
            textPattern = textPattern,
            action = action.value,
            actionPayload = null,
            status = HookStatus.ACTIVE.value,
            expiresAt = System.currentTimeMillis() + expiresInMinutes * 60_000L,
            executedAt = null,
            errorMessage = null,
            maxRetries = 1,
            reportUrl = reportUrl,
            errorReportUrl = errorReportUrl,
            metadata = metadata,
        )
        hookDao.upsert(hook)
        Log.i(TAG, "Hook created: id=${hook.id} type=${hook.hookType} pkg=$packageName")
        return hook
    }

    suspend fun processNotification(sbn: StatusBarNotification) {
        hookDao.expireStale(System.currentTimeMillis())

        val pkg = sbn.packageName
        val activeHooks = hookDao.getActiveForPackage(pkg)
        if (activeHooks.isEmpty()) return

        val notifText = extractText(sbn)
        Log.d(TAG, "Checking ${activeHooks.size} hooks for $pkg: '$notifText'")

        for (hook in activeHooks) {
            if (System.currentTimeMillis() > hook.expiresAt) {
                hookDao.updateStatus(hook.id, HookStatus.EXPIRED.value, null, null)
                continue
            }

            if (hook.textPattern != null && notifText != null) {
                val matches = try {
                    Regex(hook.textPattern, RegexOption.IGNORE_CASE).containsMatchIn(notifText)
                } catch (e: Exception) {
                    Log.w(TAG, "Invalid regex in hook ${hook.id}: ${hook.textPattern}", e)
                    false
                }
                if (!matches) continue
            }

            Log.i(TAG, "Hook ${hook.id} (${hook.hookType}) matched: $notifText")
            executeHook(hook, sbn)
        }
    }

    private suspend fun executeHook(hook: AutoHookEntity, sbn: StatusBarNotification) {
        val hType = HookType.from(hook.hookType) ?: run {
            markError(hook, "Unknown hook type: ${hook.hookType}")
            return
        }
        when (hType) {
            HookType.DUO_PUSH -> executeDuoPush(hook, sbn)
            HookType.NOTIFICATION -> executeNotify(hook, sbn)
            HookType.ACCESSIBILITY -> markError(hook, "Accessibility hooks not yet implemented")
        }
    }

    private suspend fun executeDuoPush(hook: AutoHookEntity, sbn: StatusBarNotification) {
        val result = DuoPushHandler.tryAutoAccept(sbn)
        if (result.state == "approved") {
            markExecuted(hook, result.message)
            reportSuccess(hook, result.message)
        } else if (result.state == "pending") {
            Log.i(TAG, "Duo hook ${hook.id} pending — waiting for expanded notification")
            // Don't mark anything — stay active for next callback
        } else {
            if (hook.retryCount < hook.maxRetries) {
                Log.w(TAG, "Duo hook ${hook.id} failed, retry ${hook.retryCount + 1}/${hook.maxRetries}: ${result.message}")
                hookDao.updateStatus(hook.id, HookStatus.ACTIVE.value, null, result.message)
            } else {
                markError(hook, result.message)
                reportError(hook, result.message)
            }
        }
    }

    private suspend fun executeNotify(hook: AutoHookEntity, sbn: StatusBarNotification) {
        val text = extractText(sbn) ?: "no text"
        val pkg = sbn.packageName
        markExecuted(hook, "Notification from $pkg: $text")
        reportSuccess(hook, "Notification from $pkg: $text")
    }

    private suspend fun markExecuted(hook: AutoHookEntity, message: String) {
        hookDao.updateStatus(hook.id, HookStatus.EXECUTED.value, System.currentTimeMillis(), null)
        Log.i(TAG, "Hook ${hook.id} executed: $message")
    }

    private suspend fun markError(hook: AutoHookEntity, error: String) {
        hookDao.updateStatus(hook.id, HookStatus.ERROR.value, System.currentTimeMillis(), error)
        Log.e(TAG, "Hook ${hook.id} error: $error")
    }

    private fun reportSuccess(hook: AutoHookEntity, message: String) {
        scope.launch {
            try {
                val url = hook.reportUrl ?: DEFAULT_REPORT_URL
                val body = JSONObject().apply {
                    put("hook_id", hook.id)
                    put("hook_type", hook.hookType)
                    put("status", "executed")
                    put("result", message)
                    put("ts", System.currentTimeMillis())
                    hook.metadata?.let { put("metadata", JSONObject(it)) }
                }
                post(url, body)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to report success for hook ${hook.id}", e)
            }
        }
    }

    private fun reportError(hook: AutoHookEntity, error: String) {
        scope.launch {
            try {
                val url = hook.errorReportUrl ?: DEFAULT_REPORT_URL
                val body = JSONObject().apply {
                    put("hook_id", hook.id)
                    put("hook_type", hook.hookType)
                    put("status", "error")
                    put("error", error)
                    put("retry_count", hook.retryCount)
                    put("ts", System.currentTimeMillis())
                    put("needs_admin", true)
                    hook.metadata?.let { put("metadata", JSONObject(it)) }
                }
                post(url, body)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to report error for hook ${hook.id}", e)
            }
        }
    }

    private fun post(url: String, body: JSONObject) {
        try {
            val req = Request.Builder()
                .url(url)
                .post(body.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) Log.w(TAG, "Report POST $url -> ${resp.code}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Report POST failed: $url", e)
        }
    }

    suspend fun getActive(): List<AutoHookEntity> = hookDao.getActive()
    suspend fun getById(id: String): AutoHookEntity? = hookDao.getById(id)
    suspend fun listRecent(limit: Int = 50): List<AutoHookEntity> = hookDao.listRecent(limit)
    suspend fun cancel(id: String): Boolean = hookDao.delete(id) > 0
}
