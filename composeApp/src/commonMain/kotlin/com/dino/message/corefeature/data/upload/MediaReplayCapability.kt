package com.dino.message.corefeature.data.upload

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Null means the server could not be reached or returned a transient error. */
suspend fun HttpClient.mediaReplayCapability(): Boolean? = try {
    val response = get("api/messages/media-submission-capabilities")
    when (response.status.value) {
        200 -> Json.parseToJsonElement(response.bodyAsText()).jsonObject["replay_version"]
            ?.jsonPrimitive?.intOrNull == 1
        404, 405 -> false
        else -> null
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
