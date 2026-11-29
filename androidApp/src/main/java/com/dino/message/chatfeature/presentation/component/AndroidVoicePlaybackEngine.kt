package com.dino.message.chatfeature.presentation.component

import android.media.MediaPlayer
import com.dino.message.threadfeature.presentation.music.MediaPlaybackEngine
import com.dino.message.threadfeature.presentation.music.PlaybackEngineEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class AndroidVoicePlaybackEngine(private val scope: CoroutineScope) : MediaPlaybackEngine {
    private var player: MediaPlayer? = null
    private var updates: Job? = null
    private var report: ((PlaybackEngineEvent) -> Unit)? = null
    private var ready = false

    override fun load(url: String, onEvent: (PlaybackEngineEvent) -> Unit) {
        close()
        report = onEvent
        val media = MediaPlayer()
        player = media
        try {
            media.setDataSource(url)
            media.setOnPreparedListener {
                ready = true
                updateProgress()
            }
            media.setOnCompletionListener {
                updates?.cancel()
                report?.invoke(PlaybackEngineEvent.Ended)
            }
            media.setOnErrorListener { _, _, _ ->
                fail()
                true
            }
            media.prepareAsync()
        } catch (_: Exception) {
            fail()
        }
    }

    override fun play() {
        if (!ready) return
        try {
            player?.start()
            report?.invoke(PlaybackEngineEvent.Status(playing = true, buffering = false))
            updates?.cancel()
            updates = scope.launch {
                while (ready) {
                    updateProgress()
                    delay(100)
                }
            }
        } catch (_: IllegalStateException) {
            fail()
        }
    }

    override fun pause() {
        if (!ready) return
        try {
            player?.pause()
            updates?.cancel()
            updateProgress()
            report?.invoke(PlaybackEngineEvent.Status(playing = false, buffering = false))
        } catch (_: IllegalStateException) {
            fail()
        }
    }

    override fun seekTo(positionMs: Long) {
        if (ready) player?.seekTo(positionMs.toInt())
    }

    override fun close() {
        ready = false
        updates?.cancel()
        updates = null
        player?.release()
        player = null
        report = null
    }

    private fun updateProgress() {
        val media = player ?: return
        try {
            report?.invoke(PlaybackEngineEvent.Progress(media.currentPosition.toLong(), media.duration.toLong()))
        } catch (_: IllegalStateException) {
            fail()
        }
    }

    private fun fail() {
        val callback = report
        close()
        callback?.invoke(PlaybackEngineEvent.Failure("Unable to play this media"))
    }
}
