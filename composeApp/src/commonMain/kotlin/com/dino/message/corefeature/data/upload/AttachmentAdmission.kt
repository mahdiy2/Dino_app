package com.dino.message.corefeature.data.upload

import kotlinx.coroutines.*
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Android's worker owns delivery once the row and protected files are committed. */
object ReturnAfterStaging : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<ReturnAfterStaging>
}

/** Start on the caller's UI thread to capture the send before navigation can dispose the screen.
 * The application owns the job. The outbox still validates the login and owns durable recovery. */
internal object AttachmentAdmission {
    private val scope = MainScope()

    fun start(action: suspend () -> Unit) =
        scope.launch(ReturnAfterStaging, start = CoroutineStart.UNDISPATCHED) { action() }
}
