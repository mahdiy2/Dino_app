package com.dino.message.corefeature.domain.socket

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonElement

fun interface RealtimeSocketPayloadReader {
    fun decode(arguments: Array<out Any>): JsonElement?

    fun read(arguments: Array<out Any>): JsonObject? = decode(arguments) as? JsonObject
}
