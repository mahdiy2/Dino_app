@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.dino.message.threadfeature.presentation.util

import com.dino.message.corefeature.presentation.util.parseSharedServerInstant
import com.dino.message.threadfeature.domain.model.Comment

fun orderCommentsByScoreAndRecency(comments: List<Comment>): List<Comment> {
    return comments
        .map { comment ->
            comment.copy(replies = orderCommentsByScoreAndRecency(comment.replies))
        }
        .sortedWith(
            compareByDescending<Comment> { it.score }
                .thenByDescending { parseSharedServerInstant(it.created_at)?.toEpochMilliseconds() ?: Long.MIN_VALUE }
        )
}
