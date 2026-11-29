package com.dino.message.authfeature.domain.model

data class KeyStatusUser(
    val hasServerPublicKey: Boolean,
    val publicKey: String? = null,
    val username: String? = null,
)
