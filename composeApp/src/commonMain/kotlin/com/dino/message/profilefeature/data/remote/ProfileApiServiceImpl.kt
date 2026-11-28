package com.dino.message.profilefeature.data.remote

import com.dino.message.corefeature.data.upload.currentMediaReplayRequest
import com.dino.message.corefeature.data.upload.currentMediaUploadProgress
import com.dino.message.corefeature.data.upload.trackMediaUpload
import com.dino.message.corefeature.data.remote.HaveRefreshTokenAPI
import com.dino.message.corefeature.data.remote.HaveRefreshTokenAPIImpl
import com.dino.message.corefeature.data.remote.util.HttpAPIUtil
import com.dino.message.corefeature.data.remote.util.appendTokenToHeader
import com.dino.message.corefeature.data.remote.util.ensureFreshAccessTokenIfNearExpiry
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.data.upload.appendUploadFile
import com.dino.message.corefeature.data.upload.toUploadFilePart
import com.dino.message.corefeature.domain.crypto.Base64Codec
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.profilefeature.data.remote.dto.AboutUsResponse
import com.dino.message.profilefeature.data.remote.dto.FollowStatusResponse
import com.dino.message.profilefeature.data.remote.dto.GetProfilePostsResponse
import com.dino.message.profilefeature.data.remote.dto.ProfileFollowResponse
import com.dino.message.profilefeature.data.remote.dto.ProfileResponse
import com.dino.message.profilefeature.data.remote.dto.ProfileUsersPageResponse
import com.dino.message.profilefeature.data.remote.dto.ReferralSummaryResponse
import com.dino.message.profilefeature.data.remote.dto.UpdateMyProfileRequest
import com.dino.message.profilefeature.domain.model.Profile
import com.dino.message.profilefeature.domain.model.AboutUs
import com.dino.message.profilefeature.domain.model.ProfileFollowResult
import com.dino.message.profilefeature.domain.model.ProfileMediaUploadPolicy
import com.dino.message.profilefeature.domain.model.ProfileUpdateImage
import com.dino.message.profilefeature.domain.model.ProfileUsersPage
import com.dino.message.profilefeature.domain.model.ReferralSummary
import com.dino.message.threadfeature.domain.model.PostsPage
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

class ProfileApiServiceImpl constructor(
    private val httpClient: HttpClient,
    private val sPrefManager: AuthSessionStore,
    private val httpAPIUtil: HttpAPIUtil,
    private val appClock: AppClock,
    private val appLogger: AppLogger,
    private val base64Codec: Base64Codec,
) : ProfileApiService, HaveRefreshTokenAPI by HaveRefreshTokenAPIImpl(httpClient, sPrefManager) {

    companion object {
        private const val DELETE_ACCOUNT_REQUEST_TIMEOUT_MS = 120_000L
        private const val PROFILE_MEDIA_UPLOAD_TIMEOUT_MS = 120_000L
    }

    override suspend fun getAboutUs(): Resource<AboutUs> =
        httpAPIUtil.callAPIWithErrorHandling<AboutUs, AboutUsResponse>(
            callAPI = {
                httpClient.get(ProfileRoute.GetAboutUs.url) {
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken,
            needToUpdateToken = false
        )

    override suspend fun getMyProfile(): Resource<Profile> =
        httpAPIUtil.callAPIWithErrorHandling<Profile, ProfileResponse>(
            callAPI = {
                httpClient.get(ProfileRoute.GetMyProfile.url) {
                    appendTokenToHeader(sPrefManager.getToken())
                }
            },
            callRefreshTokenAPI = this::getToken
        )

    override suspend fun getMyReferralSummary(): Resource<ReferralSummary> =
        httpAPIUtil.callAPIWithErrorHandling<ReferralSummary, ReferralSummaryResponse>(
            callAPI = {
                httpClient.get(ProfileRoute.GetMyReferralSummary.url) {
                    appendTokenToHeader(sPrefManager.getToken())
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken
        )

    override suspend fun updateMyProfile(
        name: String?,
        bio: String?,
        profileImageShape: String?,
        profileImage: ProfileUpdateImage?,
        profileVideo: ProfileUpdateImage?,
        removeProfileImage: Boolean,
        removeProfileVideo: Boolean,
    ): Resource<Profile> {
        val mediaReplay = currentMediaReplayRequest()
        val uploadProgress = currentMediaUploadProgress()
        val sanitizedName = name?.trim()
        if (sanitizedName != null && sanitizedName.isEmpty()) {
            return Resource.Error(message = "Name must be a non-empty string".asStringResourceContent())
        }
        if (removeProfileImage && profileImage != null) {
            return Resource.Error(message = "Cannot upload and remove profile image in the same request".asStringResourceContent())
        }
        if (removeProfileVideo && profileVideo != null) {
            return Resource.Error(message = "Cannot upload and remove profile video in the same request".asStringResourceContent())
        }
        profileImage?.file?.handle?.mimeType?.let(ProfileMediaUploadPolicy::validateImage)?.let {
            return Resource.Error(message = it)
        }
        profileVideo?.file?.let { file ->
            ProfileMediaUploadPolicy.validateVideo(
                mimeType = file.handle.mimeType,
                sizeBytes = file.handle.sizeBytes,
                durationMs = file.metadata?.durationMs,
            )?.let { return Resource.Error(message = it) }
        }
        val sanitizedBio = bio?.trim()
        val sanitizedProfileImageShape = profileImageShape?.trim()?.lowercase()

        if (sanitizedName == null &&
            sanitizedBio == null &&
            sanitizedProfileImageShape == null &&
            profileImage == null &&
            profileVideo == null &&
            !removeProfileImage &&
            !removeProfileVideo
        ) {
            return Resource.Error(message = "At least one field is required".asStringResourceContent())
        }

        return httpAPIUtil.callAPIWithErrorHandling<Profile, ProfileResponse>(
            callAPI = {
                val hasMedia = profileImage != null || profileVideo != null
                val hasRemoveDirectives = removeProfileImage || removeProfileVideo
                if (hasMedia) {
                    ensureFreshAccessTokenIfNearExpiry(
                        sPrefManager = sPrefManager,
                        refreshAccessToken = this@ProfileApiServiceImpl::getToken,
                        logTag = "ProfileApiServiceImpl",
                        appClock = appClock,
                        appLogger = appLogger,
                        base64Codec = base64Codec,
                    )
                }
                httpClient.put(ProfileRoute.UpdateMyProfile.url) {
                    if (mediaReplay == null) appendTokenToHeader(sPrefManager.getToken())
                    else mediaReplay.authorize(this)
                    if (!hasMedia) {
                        contentType(ContentType.Application.Json)
                        setBody(
                            UpdateMyProfileRequest(
                                name = sanitizedName,
                                bio = sanitizedBio,
                                profile_image_shape = sanitizedProfileImageShape,
                                remove_profile_image = removeProfileImage.takeIf { it },
                                remove_profile_video = removeProfileVideo.takeIf { it },
                            )
                        )
                    } else {
                        timeout {
                            requestTimeoutMillis = PROFILE_MEDIA_UPLOAD_TIMEOUT_MS
                            socketTimeoutMillis = PROFILE_MEDIA_UPLOAD_TIMEOUT_MS
                        }
                        trackMediaUpload(uploadProgress)
                        setBody(
                            MultiPartFormDataContent(
                                formData {
                                    sanitizedName?.let { append("name", it) }
                                    sanitizedBio?.let { append("bio", it) }
                                    sanitizedProfileImageShape?.let { append("profile_image_shape", it) }
                                    if (hasRemoveDirectives) {
                                        if (removeProfileImage) append("remove_profile_image", "true")
                                        if (removeProfileVideo) append("remove_profile_video", "true")
                                    }
                                    profileImage?.let {
                                        appendUploadFile(
                                            it.file.toUploadFilePart(formName = "profile_image")
                                        )
                                    }
                                    profileVideo?.let {
                                        appendUploadFile(
                                            it.file.toUploadFilePart(formName = "profile_video")
                                        )
                                    }
                                }
                            )
                        )
                    }
                }
            },
            callRefreshTokenAPI = this::getToken
        )
    }

    override suspend fun deleteMyAccount(): Resource<ProfileFollowResult> =
        httpAPIUtil.callAPIWithErrorHandling<ProfileFollowResult, ProfileFollowResponse>(
            callAPI = {
                httpClient.delete(ProfileRoute.DeleteMyProfile.url) {
                    appendTokenToHeader(sPrefManager.getToken())
                    contentType(ContentType.Application.Json)
                    timeout {
                        requestTimeoutMillis = DELETE_ACCOUNT_REQUEST_TIMEOUT_MS
                        socketTimeoutMillis = DELETE_ACCOUNT_REQUEST_TIMEOUT_MS
                    }
                }
            },
            callRefreshTokenAPI = this::getToken,
            maxAttempts = 1,
        )

    override suspend fun getProfile(username: String): Resource<Profile> =
        httpAPIUtil.callAPIWithErrorHandling<Profile, ProfileResponse>(
            callAPI = {
                httpClient.get(ProfileRoute.GetProfile(username).url)
            },
            callRefreshTokenAPI = this::getToken,
            needToUpdateToken = false
        )

    override suspend fun getUserPosts(
        username: String,
        page: Int,
        limit: Int
    ): Resource<PostsPage> =
        httpAPIUtil.callAPIWithErrorHandling<PostsPage, GetProfilePostsResponse>(
            callAPI = {
                httpClient.get(
                    ProfileRoute.GetUserPosts(
                        username = username,
                        page = page,
                        limit = limit
                    ).url
                ) {
                    contentType(ContentType.Application.Json)
                    appendTokenToHeader(sPrefManager.getToken())
                }
            },
            callRefreshTokenAPI = this::getToken
        )

    override suspend fun followUser(username: String): Resource<ProfileFollowResult> =
        httpAPIUtil.callAPIWithErrorHandling<ProfileFollowResult, ProfileFollowResponse>(
            callAPI = {
                httpClient.post(ProfileRoute.Follow(username).url) {
                    appendTokenToHeader(sPrefManager.getToken())
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken
        )

    override suspend fun unfollowUser(username: String): Resource<ProfileFollowResult> =
        httpAPIUtil.callAPIWithErrorHandling<ProfileFollowResult, ProfileFollowResponse>(
            callAPI = {
                httpClient.delete(ProfileRoute.Unfollow(username).url) {
                    appendTokenToHeader(sPrefManager.getToken())
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken
        )

    override suspend fun removeFollower(username: String): Resource<ProfileFollowResult> =
        httpAPIUtil.callAPIWithErrorHandling<ProfileFollowResult, ProfileFollowResponse>(
            callAPI = {
                httpClient.delete(ProfileRoute.RemoveFollower(username).url) {
                    appendTokenToHeader(sPrefManager.getToken())
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken
        )

    override suspend fun getFollowStatus(username: String): Resource<Boolean> =
        httpAPIUtil.callAPIWithErrorHandling<Boolean, FollowStatusResponse>(
            callAPI = {
                httpClient.get(ProfileRoute.FollowStatus(username).url) {
                    appendTokenToHeader(sPrefManager.getToken())
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken
        )

    override suspend fun getFollowers(
        username: String,
        page: Int,
        limit: Int
    ): Resource<ProfileUsersPage> =
        httpAPIUtil.callAPIWithErrorHandling<ProfileUsersPage, ProfileUsersPageResponse>(
            callAPI = {
                httpClient.get(
                    ProfileRoute.GetFollowers(
                        username = username,
                        page = page,
                        limit = limit
                    ).url
                ) {
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken,
            needToUpdateToken = false
        )

    override suspend fun getFollowing(
        username: String,
        page: Int,
        limit: Int
    ): Resource<ProfileUsersPage> =
        httpAPIUtil.callAPIWithErrorHandling<ProfileUsersPage, ProfileUsersPageResponse>(
            callAPI = {
                httpClient.get(
                    ProfileRoute.GetFollowing(
                        username = username,
                        page = page,
                        limit = limit
                    ).url
                ) {
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken,
            needToUpdateToken = false
        )

    override suspend fun getBlockedUsers(
        page: Int,
        limit: Int
    ): Resource<ProfileUsersPage> =
        httpAPIUtil.callAPIWithErrorHandling<ProfileUsersPage, ProfileUsersPageResponse>(
            callAPI = {
                httpClient.get(
                    ProfileRoute.GetBlockedUsers(
                        page = page,
                        limit = limit
                    ).url
                ) {
                    contentType(ContentType.Application.Json)
                    appendTokenToHeader(sPrefManager.getToken())
                }
            },
            callRefreshTokenAPI = this::getToken
        )

    override suspend fun unblockUser(username: String): Resource<ProfileFollowResult> =
        httpAPIUtil.callAPIWithErrorHandling<ProfileFollowResult, ProfileFollowResponse>(
            callAPI = {
                httpClient.delete(ProfileRoute.UnblockUser(username).url) {
                    appendTokenToHeader(sPrefManager.getToken())
                    contentType(ContentType.Application.Json)
                }
            },
            callRefreshTokenAPI = this::getToken
        )
}
