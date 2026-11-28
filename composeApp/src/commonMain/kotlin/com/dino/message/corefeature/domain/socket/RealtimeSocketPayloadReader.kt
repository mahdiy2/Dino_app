package com.dino.message.corefeature.domain.socket

import kotlinx.serialization.json.JsonObject

fun interface RealtimeSocketPayloadReader {
    fun read(arguments: Array<out Any>): JsonObject?
}
