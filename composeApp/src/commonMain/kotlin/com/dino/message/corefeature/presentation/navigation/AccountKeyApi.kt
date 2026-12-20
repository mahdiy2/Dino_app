package com.dino.message.corefeature.presentation.navigation

import com.dino.message.authfeature.data.remote.dto.RegisterConfirmRequest
import com.dino.message.authfeature.data.remote.dto.RegisterStartRequest
import com.dino.message.authfeature.data.remote.dto.RegisterStartResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.bearerAuth
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal interface AccountKeyApi {
    fun keyOwner(username: String): String = username
    fun keyLogin(): Any = this
    suspend fun currentKey(): AccountPublicKey
    suspend fun rotate(password: String, publicKey: String)
    suspend fun replace(expected: String?, password: String, publicKey: String) {
        error("Phone key replacement is unavailable")
    }
}

internal class ActiveMessagingKeyChanged : IllegalStateException()

internal suspend fun HttpClient.replacePhoneKey(
    accessToken: String, expected: String?, password: String, publicKey: String,
) {
    val response = post("api/auth/keys/replace") {
        contentType(ContentType.Application.Json)
        bearerAuth(accessToken)
        setBody(buildJsonObject {
            put("expected_public_key", expected?.let(::JsonPrimitive) ?: JsonNull)
            put("password", JsonPrimitive(password))
            put("public_key", JsonPrimitive(publicKey))
        })
    }
    if (response.status.value == 409) throw ActiveMessagingKeyChanged()
    check(response.status.isSuccess()) { "Could not replace the messaging key" }
}

@Serializable
internal data class AccountPublicKey(
    val username: String,
    @SerialName("public_key") val publicKey: String? = null,
)

@Serializable
internal data class RotateShellKey(
    val password: String? = null,
    @SerialName("public_key") val publicKey: String,
)

internal class RegistrationStartRejected(val reason: String?) : IllegalStateException(reason)

@Serializable
private data class RegistrationErrorResponse(val error: String)

internal class ShellRegistrationApi(private val http: HttpClient) {
    suspend fun start(request: RegisterStartRequest): String {
        val response = http.post("api/auth/register/start") {
            expectSuccess = false
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        if (!response.status.isSuccess()) {
            val reason = if (response.status.value in 400..499) {
                try {
                    response.body<RegistrationErrorResponse>().error.trim().takeIf { it.isNotEmpty() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            throw RegistrationStartRejected(reason)
        }
        return response.body<RegisterStartResponse>().registration_id.also { check(it.isNotBlank()) }
    }

    suspend fun confirm(id: String): Int = http.post("api/auth/register/confirm") {
        contentType(ContentType.Application.Json)
        setBody(RegisterConfirmRequest(id))
    }.status.value
}
