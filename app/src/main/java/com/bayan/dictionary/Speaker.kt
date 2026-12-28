package com.bayan.dictionary

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.widget.Toast
import com.bayan.dictionary.core.Text
import com.bayan.dictionary.data.localized
import java.io.File
import java.util.Locale

/** Pronounces words with the phone's speech engine, or plays a dictionary's own recording. */
class Speaker(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private var player: MediaPlayer? = null

    fun say(text: String) {
        if (text.isBlank()) return
        val t = tts
        if (t == null) {
            pending = text
            tts = TextToSpeech(context) { s -> ready = s == TextToSpeech.SUCCESS; if (ready) pending?.let(::speak) else { fail(); tts = null }; pending = null }
        } else if (ready) speak(text) else pending = text
    }

    private fun speak(text: String) {
        val t = tts ?: return
        val l = if (Text.hasArabic(text)) Locale("ar") else Locale.US
        if (t.setLanguage(l) < TextToSpeech.LANG_AVAILABLE) { fail(); return }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "word")
    }

    private fun fail() = Toast.makeText(context, localized(context).getString(R.string.no_voice), Toast.LENGTH_LONG).show()

    fun play(file: File) {
        player?.release()
        player = try { MediaPlayer().apply { setDataSource(file.path); setOnCompletionListener { it.release(); if (player === it) player = null }; prepare(); start() } }
        catch (_: Exception) { fail(); null }
    }
}
