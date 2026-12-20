package com.robining.games.frame.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/** One speaker per lifecycle. Initialization is lazy unless prepare() is called. */
class CoreTtsSpeaker(
    context: Context,
    private val locale: Locale = Locale.getDefault(),
    private val fallback: Locale? = null,
    private val attributes: AudioAttributes? = null,
    private val latestWhileStarting: Boolean = false,
    private val onReady: (Boolean) -> Unit = {},
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var released = false
    private val pending = ArrayDeque<Utterance>()
    private data class Utterance(val text: String, val id: String, val mode: Int)

    @Synchronized
    fun prepare() {
        if (released || engine != null) return
        engine = runCatching {
            TextToSpeech(app) { status -> main.post { initialized(status) } }
        }.getOrNull()
        if (engine == null) pending.clear()
    }

    @Synchronized
    private fun initialized(status: Int) {
        val current = engine ?: return
        ready = status == TextToSpeech.SUCCESS && runCatching {
            attributes?.let(current::setAudioAttributes)
            current.setLanguage(locale) >= 0 || (fallback != null && current.setLanguage(fallback) >= 0)
        }.getOrDefault(false)
        if (ready) {
            while (pending.isNotEmpty()) play(pending.removeFirst())
        } else {
            pending.clear()
            engine = null
            runCatching { current.shutdown() }
        }
        onReady(ready)
    }

    /** True when queued or accepted by the engine. A flush also clears unplayed startup text. */
    @Synchronized
    fun speak(text: String, id: String, flush: Boolean = false): Boolean {
        if (released || text.isBlank()) return false
        val request = Utterance(text, id, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD)
        if (ready) return play(request)
        prepare()
        if (engine == null) return false
        if (flush || latestWhileStarting) pending.clear()
        pending.addLast(request)
        return true
    }

    private fun play(request: Utterance): Boolean = runCatching {
        engine?.speak(request.text, request.mode, null, request.id) == TextToSpeech.SUCCESS
    }.getOrDefault(false)

    @Synchronized
    fun release() {
        if (released) return
        released = true
        pending.clear()
        ready = false
        val current = engine
        engine = null
        runCatching { current?.stop() }
        runCatching { current?.shutdown() }
    }
}
