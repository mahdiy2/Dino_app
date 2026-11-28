package com.dino.message.corefeature.presentation.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.js.JsAny

@Composable
internal fun BrowserVideoSurface(
    source: String,
    modifier: Modifier,
    zoom: Boolean,
    onBufferingChanged: (Boolean) -> Unit,
    onCompleted: () -> Unit,
    onPlaybackError: () -> Unit,
) {
    val buffering by rememberUpdatedState(onBufferingChanged)
    val completed by rememberUpdatedState(onCompleted)
    val failed by rememberUpdatedState(onPlaybackError)
    val player = remember(source) { createVideoDialog(source, { buffering(it) }, { completed() }, { failed() }) }
    DisposableEffect(player) {
        onDispose { disposeVideoDialog(player) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        TextButton(onClick = { openVideoDialog(player) }) { Text("Play video") }
    }
}

@JsFun("""
(source, buffering, completed, failed) => {
    const dialog = document.createElement("dialog");
    const video = document.createElement("video");
    video.controls = true;
    video.playsInline = true;
    video.style.maxWidth = "85vw";
    video.style.maxHeight = "75vh";
    const listeners = new AbortController();
    const listen = (name, callback) => video.addEventListener(name, callback, {signal: listeners.signal});
    listen("waiting", () => buffering(true));
    listen("playing", () => buffering(false));
    listen("ended", completed);
    listen("error", failed);
    const close = document.createElement("button");
    close.textContent = "Close video";
    close.addEventListener("click", () => dialog.close());
    dialog.addEventListener("close", () => video.pause());
    dialog.append(video, document.createElement("br"), close);
    dialog.dataset.source = source;
    return {dialog, video, listeners};
}
""")
private external fun createVideoDialog(
    source: String,
    buffering: (Boolean) -> Unit,
    completed: () -> Unit,
    failed: () -> Unit,
): JsAny

@JsFun("""
player => {
    const {dialog, video} = player;
    if (dialog.open) return;
    if (!dialog.isConnected) document.body.append(dialog);
    if (!video.hasAttribute("src")) video.src = dialog.dataset.source;
    dialog.showModal();
    video.play().catch(() => {});
}
""")
private external fun openVideoDialog(dialog: JsAny)

@JsFun("""
player => {
    const {dialog, video, listeners} = player;
    listeners.abort();
    if (dialog.open) dialog.close();
    video.pause();
    video.removeAttribute("src");
    video.load();
    dialog.remove();
}
""")
private external fun disposeVideoDialog(dialog: JsAny)
