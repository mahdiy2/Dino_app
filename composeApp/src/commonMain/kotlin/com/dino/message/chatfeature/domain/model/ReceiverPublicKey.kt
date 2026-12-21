package com.dino.message.chatfeature.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ReceiverPublicKey(
    val public_key: String,
    val recipient_binding: String? = null,
    val history_floor: String? = null,
)
