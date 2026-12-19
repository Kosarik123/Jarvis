package ru.example.jarvis

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.net.URLEncoder
import java.util.Locale

/**
 * Озвучка ответов на самой приставке.
 * 1) Если в системе есть движок озвучки с русским языком (например RHVoice), говорит им.
 * 2) Если движка нет (на SberBox его нет), берёт голос из интернета и играет через MediaPlayer.
 */
class Speaker(private val ctx: Context) {

    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false

    private var player: MediaPlayer? = null
    private val queue = ArrayList<String>()
    private var busy = false

    init {
        ui.post {
            try {
                tts = TextToSpeech(ctx) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        val r = tts?.setLanguage(Locale("ru", "RU"))
                        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED || r == null) {
                            JarvisService.addLog("Озвучка: системного русского голоса нет, буду брать из интернета")
                        } else {
                            tts?.setPitch(0.8f)
                            tts?.setSpeechRate(0.95f)
                            ttsReady = true
                            JarvisService.addLog("Озвучка: системный голос готов")
                        }
                    } else {
                        JarvisService.addLog("Озвучка: системного движка нет, буду брать голос из интернета")
                    }
                }
            } catch (e: Exception) {
                JarvisService.addLog("Озвучка: ${e.message}")
            }
        }
    }

    fun say(text: String) {
        val t = clean(text)
        if (t.isEmpty()) return
        ui.post {
            stopNow()
            if (ttsReady) {
                try {
                    tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
                } catch (e: Exception) {
                    JarvisService.addLog("Озвучка: ${e.message}")
                }
            } else {
                queue.addAll(chunks(t))
                playNext()
            }
        }
    }

    fun shutdown() {
        ui.post {
            stopNow()
            try { tts?.shutdown() } catch (e: Exception) { }
            tts = null
            ttsReady = false
        }
    }

    private fun stopNow() {
        try { tts?.stop() } catch (e: Exception) { }
        queue.clear()
        releasePlayer()
        busy = false
    }

    private fun releasePlayer() {
        try { player?.release() } catch (e: Exception) { }
        player = null
    }

    private fun playNext() {
        if (busy) return
        if (queue.isEmpty()) return
        val part = queue.removeAt(0)
        busy = true
        try {
            val url = "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=ru&q=" +
                    URLEncoder.encode(part, "UTF-8")
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(
                ctx,
                Uri.parse(url),
                mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android 13; TV) AppleWebKit/537.36 Chrome/120 Safari/537.36")
            )
            mp.setOnPreparedListener { p ->
                try {
                    p.playbackParams = PlaybackParams().setPitch(0.85f).setSpeed(1.0f)
                } catch (e: Exception) { }
                p.start()
            }
            mp.setOnCompletionListener {
                releasePlayer()
                busy = false
                playNext()
            }
            mp.setOnErrorListener { _, what, extra ->
                JarvisService.addLog("Озвучка из интернета не вышла (код $what/$extra). Проверьте интернет на приставке")
                queue.clear()
                releasePlayer()
                busy = false
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            JarvisService.addLog("Озвучка: ${e.message}")
            queue.clear()
            releasePlayer()
            busy = false
        }
    }

    /** Убирает значки и эмодзи, которые голос читает как мусор. */
    private fun clean(s: String): String =
        s.replace(Regex("[^\\p{L}\\p{N}\\s.,!?:;()%\\-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Режет текст на куски до 170 символов: онлайн-голос не принимает длиннее. */
    private fun chunks(s: String): List<String> {
        val out = ArrayList<String>()
        var rest = s
        while (rest.length > 170) {
            var cut = rest.lastIndexOfAny(charArrayOf('.', '!', '?', ';', ':', ','), 169)
            if (cut < 40) cut = rest.lastIndexOf(' ', 169)
            if (cut < 1) cut = 169
            out.add(rest.substring(0, cut + 1).trim())
            rest = rest.substring(cut + 1).trim()
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }
}
