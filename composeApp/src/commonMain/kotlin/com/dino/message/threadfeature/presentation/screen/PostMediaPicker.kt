package com.dino.message.threadfeature.presentation.screen

import com.dino.message.corefeature.domain.upload.ReadableMediaFile

fun interface PostMediaPicker {
    fun pick(onResult: (Result<List<ReadableMediaFile>>) -> Unit)
}
