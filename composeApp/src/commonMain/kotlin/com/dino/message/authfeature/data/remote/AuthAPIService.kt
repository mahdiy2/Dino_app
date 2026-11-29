package com.dino.message.authfeature.data.remote

import com.dino.message.authfeature.domain.model.LoginUser
import com.dino.message.authfeature.domain.model.KeyStatusUser
import com.dino.message.authfeature.domain.model.RegisterConfirmUser
import com.dino.message.authfeature.domain.model.RegisterStartUser
import com.dino.message.authfeature.domain.model.RegisterUser
import com.dino.message.authfeature.domain.model.RotatePublicKeyUser
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.profilefeature.domain.model.ProfileFollowResult

interface AuthAPIService {

    suspend fun register(
        userName: String,
        pass: String,
        publicKey: String,
        referralCode: String? = null,
        deviceId: String? = null,
    ): Resource<RegisterUser>

    suspend fun registerStart(
        userName: String,
        pass: String,
        publicKey: String,
        clientNonce: String,
        referralCode: String? = null,
        deviceId: String? = null,
    ): Resource<RegisterStartUser>

    suspend fun registerConfirm(
        registrationId: String
    ): Resource<RegisterConfirmUser>

    suspend fun login(
        userName: String,
        pass: String,
    ): Resource<LoginUser>

    suspend fun getKeyStatus(accessToken: String? = null): Resource<KeyStatusUser>

    suspend fun rotatePublicKey(
        publicKey: String,
        accessToken: String? = null,
    ): Resource<RotatePublicKeyUser>

    suspend fun updateDeviceId(
        deviceId: String,
    ): Resource<ProfileFollowResult>
}
