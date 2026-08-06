package com.yayacash.engine.server.routes

import com.yayacash.engine.messaging.ChatMessage
import com.yayacash.engine.messaging.ConversationStore
import com.yayacash.engine.messaging.NotificationReplyManager
import com.yayacash.engine.server.dto.errorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

@Serializable
data class ReplyRequest(val text: String)

@Serializable
data class ActionRequest(val action: String)

@Serializable
data class LoggedMessageResponse(
    val conversationId: String,
    val app: String,
    val title: String?,
    val message: ChatMessage,
)

fun Route.messageRoutes(
    store: ConversationStore,
    replyManager: NotificationReplyManager,
) {

    /** Live conversations. `?messaging=true` narrows to known chat apps. */
    get("/messages") {
        val messagingOnly = call.request.queryParameters["messaging"]?.toBoolean() ?: false
        val includeSummaries = call.request.queryParameters["summaries"]?.toBoolean() ?: false
        call.respond(store.list(messagingOnly, includeSummaries))
    }

    /**
     * What has come in lately, including chats already dismissed. Poll with
     * `?since=<timestamp of the newest message you handled>` to get only what is
     * new; filter `fromMe` if you do not want to see your own replies echoed
     * back, which WhatsApp does on every send.
     */
    get("/messages/recent") {
        val params = call.request.queryParameters
        val limit = params["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
        val since = params["since"]?.toLongOrNull() ?: 0L
        call.respond(
            store.recentMessages(limit, since).map {
                LoggedMessageResponse(it.conversationId, it.app, it.title, it.message)
            }
        )
    }

    get("/messages/{id}") {
        val id = call.parameters["id"] ?: return@get call.respond(
            HttpStatusCode.BadRequest, errorResponse("Missing id")
        )
        val detail = store.detail(id) ?: return@get call.respond(
            HttpStatusCode.NotFound, errorResponse("No live conversation $id")
        )
        call.respond(detail)
    }

    post("/messages/{id}/reply") {
        val id = call.parameters["id"] ?: return@post call.respond(
            HttpStatusCode.BadRequest, errorResponse("Missing id")
        )
        val result = replyManager.reply(id, call.receive<ReplyRequest>().text)
        call.respond(if (result.ok) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity, result)
    }

    post("/messages/{id}/action") {
        val id = call.parameters["id"] ?: return@post call.respond(
            HttpStatusCode.BadRequest, errorResponse("Missing id")
        )
        val result = replyManager.act(id, call.receive<ActionRequest>().action)
        call.respond(if (result.ok) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity, result)
    }

    delete("/messages/{id}") {
        val id = call.parameters["id"] ?: return@delete call.respond(
            HttpStatusCode.BadRequest, errorResponse("Missing id")
        )
        if (replyManager.dismiss(id)) {
            call.respond(mapOf("ok" to true, "id" to id))
        } else {
            call.respond(HttpStatusCode.NotFound, errorResponse("No live conversation $id"))
        }
    }
}
