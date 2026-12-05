package com.dino.message.reportfeature.data.remote

import com.dino.message.corefeature.data.remote.HaveRefreshTokenAPI
import com.dino.message.corefeature.data.remote.HaveRefreshTokenAPIImpl
import com.dino.message.corefeature.data.remote.ResponseToResultMapper
import com.dino.message.corefeature.data.remote.util.HttpAPIUtil
import com.dino.message.corefeature.data.remote.util.appendTokenToHeader
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.reportfeature.data.remote.dto.CreatePostReportResponse
import com.dino.message.reportfeature.domain.model.CreatedReport
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class SafetyApi(
    private val client: HttpClient,
    private val session: AuthSessionStore,
    private val api: HttpAPIUtil,
    private val accountProvider: () -> String? = { session.getUsername()?.takeIf { session.getUserLogIn() } },
) : HaveRefreshTokenAPI by HaveRefreshTokenAPIImpl(client, session) {
    val username: String? get() = accountProvider()

    suspend fun terms(account: String, acceptVersion: String? = null) =
        api.callAPIWithErrorHandling<TermsStatus, TermsStatus>(
            callAPI = {
                if (acceptVersion == null) {
                    client.get("api/policy/terms") { authorize(account) }
                } else {
                    client.post("api/policy/terms") {
                        authorize(account)
                        contentType(ContentType.Application.Json)
                        setBody(TermsAcceptance(acceptVersion))
                    }
                }
            },
            callRefreshTokenAPI = this::getToken,
        )

    suspend fun report(account: String, type: String, id: String, reason: String, note: String?, excerpt: String?) =
        api.callAPIWithErrorHandling<CreatedReport, CreatePostReportResponse>(
            callAPI = {
                client.post("api/reports") {
                    authorize(account)
                    contentType(ContentType.Application.Json)
                    setBody(SafetyReportRequest(type, id, reason, note, excerpt != null, excerpt))
                }
            },
            callRefreshTokenAPI = this::getToken,
            maxAttempts = 1,
        )

    suspend fun block(account: String, target: String) =
        api.callAPIWithErrorHandling<Unit, BlockResult>(
            callAPI = { client.post("api/blocks/${target.encodeURLPathPart()}") { authorize(account) } },
            callRefreshTokenAPI = this::getToken,
        )

    private fun HttpRequestBuilder.authorize(account: String) {
        appendTokenToHeader(session.getToken())
        header("X-Dino-Expected-Account", account)
    }
}

@Serializable
data class TermsStatus(val version: String, val accepted: Boolean) : ResponseToResultMapper<TermsStatus> {
    override fun mapResponseToResult() = this
}

@Serializable
private data class TermsAcceptance(val version: String)

@Serializable
private data class SafetyReportRequest(
    @SerialName("target_type") val type: String,
    @SerialName("target_id") val id: String,
    @SerialName("report_type") val reason: String,
    val description: String?,
    @SerialName("include_excerpt") val includeExcerpt: Boolean,
    val excerpt: String? = null,
)

@Serializable
private data class BlockResult(val message: String? = null) : ResponseToResultMapper<Unit> {
    override fun mapResponseToResult() = Unit
}
