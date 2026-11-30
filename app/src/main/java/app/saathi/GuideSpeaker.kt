package app.saathi

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import java.net.HttpURLConnection
import java.util.concurrent.Executors

internal class GuideSpeaker(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(2)
    private val disconnects = Executors.newSingleThreadExecutor()
    private var request: HttpURLConnection? = null
    private var generation = 0L
    private var playback: AudioTrack? = null
    private data class Clip(val key: String, val pcm: ByteArray, val scriptVerified: Boolean)
    private var clip: Clip? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingDevice: (() -> Unit)? = null
    private var reveal: (() -> Unit)? = null
    private var valid: () -> Boolean = { true }
    private var current: String? = null
    private var started = false
    private var spokenLine = ""
    private var audibleUntil = 0L
    private val echoTailMs = 1100L
    fun audibleLine(): String? = spokenLine.takeIf { it.isNotEmpty() && SystemClock.elapsedRealtime() < audibleUntil }
    fun lastLine() = spokenLine

    var useDeviceVoice = false

    fun say(message: String, repeat: Boolean = false, deviceOnly: Boolean = false, verifyScript: Boolean = false,
            validNow: () -> Boolean = { true }, onPrepare: () -> Unit = {}, onStart: () -> Unit = {}) {
        val key = SaathiLanguage.code + ":" + message
        if (!repeat && current == key) {
            valid = validNow
            if (started && valid()) onStart() else reveal = onStart
            return
        }
        stop()
        onPrepare()
        current = key; valid = validNow; reveal = onStart
        val ticket = generation
        if (deviceOnly || useDeviceVoice) { device(message,ticket); return }
        // The live call streams its answer immediately. For scripted questions, wait for
        // /speech to match the transcript to the displayed line before playing any audio.
        if (verifyScript) { cloud(message, key, ticket, verifyScript = true); return }
        val remote = LiveMicService.active?.narrate(message, start = {
            if (ticket == generation && valid()) {
                spokenLine = message
                audibleUntil = Long.MAX_VALUE
                show(ticket)
            }
        }, end = {
            if (ticket == generation) audibleUntil = SystemClock.elapsedRealtime() + echoTailMs
        }, fallback = {
            if (ticket == generation && valid()) cloud(message, key, ticket)
        })
        if (remote != true) cloud(message, key, ticket)
    }

    private fun cloud(message: String, key: String, ticket: Long, verifyScript: Boolean = false) {
        clip?.takeIf { it.key == key && (!verifyScript || it.scriptVerified) }?.let {
            play(message, it.pcm, ticket)
            return
        }
        val connection = GuideApi.speechConnection()
        request = connection
        worker.execute {
            val audio = runCatching { GuideApi.speech(connection,message) }.getOrNull()
            main.post {
                if (ticket != generation || !valid()) return@post
                request = null
                if (audio == null) device(message,ticket)
                else { clip = Clip(key, audio, scriptVerified = true); play(message,audio,ticket) }
            }
        }
    }

    private fun show(ticket: Long) {
        if (generation != ticket || !valid()) return
        started = true
        val callback = reveal
        reveal = null
        callback?.invoke()
    }
    fun cacheAnswer(message: String, pcm: ByteArray?) {
        if (pcm != null) clip = Clip(SaathiLanguage.code + ":" + message, pcm, scriptVerified = false)
    }
    private fun audioAttributes() = AudioAttributes.Builder()
        .setUsage(if (LiveMicService.active?.duplex == true) AudioAttributes.USAGE_VOICE_COMMUNICATION
            else AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    private fun play(message: String, pcm: ByteArray, ticket: Long) {
        if (!valid()) return
        try {
            val track = AudioTrack.Builder().setAudioAttributes(audioAttributes())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size).build()
            playback = track
            check(track.write(pcm,0,pcm.size) == pcm.size)
            track.play()
            spokenLine = message
            audibleUntil = SystemClock.elapsedRealtime() + pcm.size.toLong() * 1000 / (24000 * 2) + echoTailMs
            show(ticket)
        } catch (_: RuntimeException) { playback?.release(); playback = null; device(message,ticket) }
    }
    private fun device(message: String,ticket: Long) {
        val speak = speak@{
            if (generation != ticket || !valid()) return@speak
            val engine = tts
            engine?.setAudioAttributes(audioAttributes())
            val voice = engine?.voices.orEmpty().filter { it.locale.language == SaathiLanguage.code &&
                !it.isNetworkConnectionRequired && "notInstalled" !in it.features.orEmpty() }.maxByOrNull { it.quality }
            if (engine == null || voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS ||
                engine.speak(message,TextToSpeech.QUEUE_FLUSH,null,ticket.toString()) == TextToSpeech.ERROR) {
                Toast.makeText(context,SaathiLanguage.text("Device voice unavailable. The instruction is on screen.","फ़ोन की आवाज़ उपलब्ध नहीं है। निर्देश स्क्रीन पर है।"),Toast.LENGTH_SHORT).show()
                show(ticket)
            }
        }
        if (ttsReady) speak() else {
            pendingDevice = speak
            if (tts == null) tts = TextToSpeech(context) { status -> main.post {
                ttsReady = status == TextToSpeech.SUCCESS
                tts?.setOnUtteranceProgressListener(object: UtteranceProgressListener() {
                    override fun onStart(id: String?) { main.post {
                        if (id == generation.toString()) {
                            spokenLine = current?.substringAfter(':').orEmpty()
                            audibleUntil = Long.MAX_VALUE
                            show(generation)
                        }
                    } }
                    override fun onDone(id: String?) { main.post {
                        if (id == generation.toString()) {
                            audibleUntil = SystemClock.elapsedRealtime() + echoTailMs
                            if (!started) show(generation)
                        }
                    } }
                    @Deprecated("Android TTS callback") override fun onError(id: String?) { onDone(id) }
                })
                pendingDevice?.invoke(); pendingDevice = null
                if (!ttsReady) { tts?.shutdown(); tts = null }
            } }
        }
        main.postDelayed({ if (ticket == generation && !started) { tts?.stop(); pendingDevice=null; show(ticket) } },4000)
    }
    fun stop() {
        LiveMicService.active?.stopNarration()
        audibleUntil = minOf(audibleUntil, SystemClock.elapsedRealtime() + echoTailMs)
        generation++; current = null; started = false; reveal = null; pendingDevice = null
        request?.let { connection -> disconnects.execute { connection.disconnect() } }; request = null
        playback?.release(); playback = null; if (ttsReady) tts?.stop()
    }
    fun endGuide() { stop(); clip = null; spokenLine = ""; audibleUntil = 0 }
    fun close() { endGuide(); worker.shutdown(); disconnects.shutdown(); tts?.shutdown(); tts=null }
}
