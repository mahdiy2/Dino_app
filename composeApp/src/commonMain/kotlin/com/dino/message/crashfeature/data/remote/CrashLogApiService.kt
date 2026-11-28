package com.dino.message.crashfeature.data.remote

import com.dino.message.corefeature.data.remote.util.appendTokenToHeader
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.crashfeature.data.remote.dto.CrashLogUploadRequest
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

class CrashLogApiService constructor(
    private val httpClient: HttpClient,
    private val sPrefManager: AuthSessionStore? = null,
) {
    suspend fun uploadCrashLog(payload: CrashLogUploadRequest): Boolean {
        return try {
            val response = httpClient.post(CrashLogRoute.UploadCrashLog.url) {
                contentType(ContentType.Application.Json)
                sPrefManager?.let { appendTokenToHeader(it.getToken()) }
                setBody(payload)
            }
            response.status.isSuccess()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
}
