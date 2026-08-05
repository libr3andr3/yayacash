package com.yayacash.engine.server.routes

import com.yayacash.engine.hooks.AutoHookManager
import com.yayacash.engine.hooks.HookAction
import com.yayacash.engine.hooks.HookType
import com.yayacash.engine.server.dto.CreateHookRequest
import com.yayacash.engine.server.dto.HookResponse
import com.yayacash.engine.server.dto.errorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.hookRoutes(hookManager: AutoHookManager) {

    /**
     * POST /v1/hooks — Set an async hook (set-and-forget).
     *
     * The AI agent POSTs here and walks away. The phone watches for the trigger
     * and pushes results back on match/expiry/error.
     *
     * Body:
     * {
     *   "hook_type": "DUO_PUSH" | "NOTIFICATION" | "ACCESSIBILITY",
     *   "package_name": "com.duosecurity.duomobile",    // optional, null = any
     *   "text_pattern": "login.*request",                // optional regex
     *   "action": "AUTO_ACCEPT" | "NOTIFY" | "CUSTOM",
     *   "expires_in_minutes": 10,                        // default 10m
     *   "report_url": "https://...",                     // optional success webhook
     *   "error_report_url": "https://...",               // optional error webhook
     *   "metadata": "{}"                                 // optional passthrough
     * }
     */
    post("/hooks") {
        val req = call.receive<CreateHookRequest>()

        val hookType = HookType.from(req.hook_type)
            ?: run {
                call.respond(HttpStatusCode.BadRequest, errorResponse(
                    "Invalid hook_type: ${req.hook_type}. Use: DUO_PUSH, NOTIFICATION, ACCESSIBILITY"
                ))
                return@post
            }

        val action = HookAction.from(req.action)
            ?: run {
                call.respond(HttpStatusCode.BadRequest, errorResponse(
                    "Invalid action: ${req.action}. Use: AUTO_ACCEPT, NOTIFY, CUSTOM"
                ))
                return@post
            }

        val expiresIn = req.expires_in_minutes?.coerceIn(1, 60) ?: 10

        val hook = hookManager.create(
            hookType = hookType,
            packageName = req.package_name,
            textPattern = req.text_pattern,
            action = action,
            expiresInMinutes = expiresIn,
            reportUrl = req.report_url,
            errorReportUrl = req.error_report_url,
            metadata = req.metadata,
        )

        call.respond(HttpStatusCode.Created, HookResponse.from(hook))
    }

    /**
     * GET /v1/hooks — List active hooks.
     */
    get("/hooks") {
        val hooks = hookManager.getActive()
        call.respond(hooks.map { HookResponse.from(it) })
    }

    /**
     * GET /v1/hooks/{id} — Get a hook by ID.
     */
    get("/hooks/{id}") {
        val id = call.parameters["id"] ?: run {
            call.respond(HttpStatusCode.BadRequest, errorResponse("Missing id"))
            return@get
        }
        val hook = hookManager.getById(id)
        if (hook == null) {
            call.respond(HttpStatusCode.NotFound, errorResponse("Hook not found"))
            return@get
        }
        call.respond(HookResponse.from(hook))
    }

    /**
     * DELETE /v1/hooks/{id} — Cancel a hook.
     */
    delete("/hooks/{id}") {
        val id = call.parameters["id"] ?: run {
            call.respond(HttpStatusCode.BadRequest, errorResponse("Missing id"))
            return@delete
        }
        if (hookManager.cancel(id)) {
            call.respond(mapOf("ok" to true, "id" to id))
        } else {
            call.respond(HttpStatusCode.NotFound, errorResponse("Hook not found"))
        }
    }

    /**
     * GET /v1/hooks/recent — Last N hooks (for agent context injection).
     */
    get("/hooks/recent") {
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
        val hooks = hookManager.listRecent(limit)
        call.respond(hooks.map { HookResponse.from(it) })
    }
}
