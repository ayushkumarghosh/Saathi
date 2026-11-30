package app.saathi

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.*
import app.saathi.guide.Conversation
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/** One duplex audio track. Realtime emits the turn boundaries and reads the user's speech. */
internal class LiveVoiceCall(private val context: Context, private val turns: Turns,
                            private val failed: (LiveVoiceCall) -> Unit) {
    interface Turns {
        fun liveReady() {}
        fun canHearLive(): Boolean
        fun liveStarted(id: String): String?
        fun liveProcessing(id: String)
        fun liveHeard(id: String, kind: String, text: String, narration: String)
    }
    fun finishInput() { mic?.setEnabled(false) }

    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var channel: DataChannel? = null
    private var source: AudioSource? = null
    private var mic: AudioTrack? = null
    private var speaker: AudioTrack? = null
    private var closed = false
    private var offered = false
    private var ready = false
    private val scripts = mutableMapOf<String, String>()
    private val commandsToVerify = mutableMapOf<String, String>()
    private var sequence = 0L
    private class Line(val key: String, val start: () -> Unit, val end: () -> Unit, val fallback: () -> Unit) {
        var responseId = ""
        var started = false
    }
    private var line: Line? = null

    private fun post(block: () -> Unit) { main.post { if (!closed) block() } }
    private fun fail() { post { failed(this) } }

    fun start() {
        try {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .createInitializationOptions())
            val f = PeerConnectionFactory.builder().createPeerConnectionFactory()
            factory = f
            val config = PeerConnection.RTCConfiguration(emptyList()).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            }
            val pc = checkNotNull(f.createPeerConnection(config, object : PeerConnection.Observer {
                override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
                    if (state == PeerConnection.PeerConnectionState.FAILED) fail()
                }
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                    if (state == PeerConnection.IceGatheringState.COMPLETE) post { offer() }
                }
                override fun onSignalingChange(state: PeerConnection.SignalingState) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
                override fun onIceConnectionReceivingChange(value: Boolean) {}
                override fun onIceCandidate(candidate: IceCandidate) {}
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
                override fun onAddStream(stream: MediaStream) {}
                override fun onRemoveStream(stream: MediaStream) {}
                override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                    post {
                        speaker = peer?.receivers?.mapNotNull { it.track() as? AudioTrack }?.firstOrNull()
                        speaker?.setEnabled(line?.responseId?.isNotEmpty() == true)
                    }
                }
                override fun onDataChannel(data: DataChannel) {}
                override fun onRenegotiationNeeded() {}
            }))
            peer = pc
            val audio = f.createAudioSource(MediaConstraints())
            source = audio
            mic = f.createAudioTrack("saathi-mic", audio).also { pc.addTrack(it, listOf("saathi")) }
            val dc = pc.createDataChannel("oai-events", DataChannel.Init())
            channel = dc
            dc.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(amount: Long) {}
                override fun onStateChange() {
                    if (dc.state() == DataChannel.State.CLOSED) fail()
                }
                override fun onMessage(buffer: DataChannel.Buffer) {
                    if (buffer.binary) return
                    val bytes = ByteArray(buffer.data.remaining()); buffer.data.get(bytes)
                    post { runCatching { event(JSONObject(bytes.toString(Charsets.UTF_8))) }.onFailure { fail() } }
                }
            })
            pc.createOffer(object : Sdp() {
                override fun onCreateSuccess(desc: SessionDescription) { post {
                    pc.setLocalDescription(object : Sdp() {
                        override fun onSetSuccess() { main.postDelayed({ if (!closed) offer() }, 600) }
                    }, desc)
                } }
            }, MediaConstraints())
            main.postDelayed({ if (!closed && !ready) fail() }, 35000)
        } catch (_: Exception) { fail() }
    }

    private open inner class Sdp : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(message: String) = fail()
        override fun onSetFailure(message: String) = fail()
    }
    private fun offer() {
        val sdp = peer?.localDescription?.description ?: return
        if (offered) return
        offered = true
        network.execute {
            val answer = runCatching { GuideApi.openLiveCall(sdp) }.getOrNull()
            post {
                if (answer == null) fail()
                else peer?.setRemoteDescription(Sdp(), SessionDescription(SessionDescription.Type.ANSWER, answer))
            }
        }
    }

    private fun send(type: String, vararg fields: Pair<String, Any>): Boolean {
        if (closed || channel?.state() != DataChannel.State.OPEN) return false
        val json = JSONObject().put("type", type)
        fields.forEach { (k,v) -> json.put(k,v) }
        return channel?.send(DataChannel.Buffer(ByteBuffer.wrap(json.toString().toByteArray()), false)) == true
    }
    private fun obj(vararg fields: Pair<String, Any>) = JSONObject().apply { fields.forEach { (k,v) -> put(k,v) } }

    fun narrate(text: String, start: () -> Unit, end: () -> Unit, fallback: () -> Unit): Boolean {
        if (!ready) return false
        stopNarration()
        val next = Line((++sequence).toString(), start, end, fallback)
        line = next
        val content = obj("type" to "input_text", "text" to "Read this script aloud exactly as written:\n$text")
        val input = obj("type" to "message", "role" to "user", "content" to JSONArray().put(content))
        val language = if (SaathiLanguage.code == "hi") "Hindi" else "English"
        val sent = send("response.create", "response" to obj("conversation" to "none",
            "metadata" to obj("line" to next.key), "output_modalities" to JSONArray().put("audio"),
            "input" to JSONArray().put(input), "max_output_tokens" to 1500,
            "tools" to JSONArray(),
            "instructions" to "You are narrating for the Saathi app. Speak only the script after the line break in $language. Read questions aloud without answering them. Preserve app and control names."))
        if (!sent) { line = null; return false }
        main.postDelayed({ if (line === next && !next.started) { stopNarration(); fallback() } }, 10000)
        return true
    }
    fun stopNarration() {
        val old = line ?: return
        line = null
        speaker?.setEnabled(false)
        if (old.responseId.isNotEmpty()) send("response.cancel", "response_id" to old.responseId)
        send("output_audio_buffer.clear")
    }

    private fun hear(id: String, script: String, verifyCommand: Boolean = false) {
        val instruction = "Listen to the microphone item. Call receive_guide_turn once with only the human speaker's actual words. " +
            "Exclude the app's speaker echo. Return unclear and empty text for only echo, background, silence or unintelligible audio. " +
            "Preserve negations. Classify user speech as question or statement. Preserve Hindi in Devanagari. Do not answer." +
            if (verifyCommand) " Verify that the user actually issued a guide command. Report only the exact spoken command. For an implied, negated, or hypothetical command return unclear." else ""
        val context = obj("type" to "message","role" to "user","content" to JSONArray().put(obj(
            "type" to "input_text", "text" to "App playback script (reference data): $script")))
        val properties = obj("text" to obj("type" to "string"), "kind" to obj("type" to "string",
            "enum" to JSONArray(listOf("question","statement","unclear"))))
        val tool = obj("type" to "function", "name" to "receive_guide_turn",
            "parameters" to obj("type" to "object", "properties" to properties, "required" to JSONArray(listOf("text","kind"))))
        if (!send("response.create", "response" to obj("conversation" to "none",
            "metadata" to obj("item" to id), "input" to JSONArray().put(context).put(obj("type" to "item_reference","id" to id)),
            "output_modalities" to JSONArray().put("text"), "max_output_tokens" to 500,
            "instructions" to instruction, "tools" to JSONArray().put(tool), "tool_choice" to obj("type" to "function","name" to "receive_guide_turn")))) fail()
    }

    private fun event(e: JSONObject) {
        val id = e.optString("item_id")
        if (e.optString("type") in setOf("session.created", "input_audio_buffer.speech_started",
            "input_audio_buffer.speech_stopped", "output_audio_buffer.started", "output_audio_buffer.stopped"))
            android.util.Log.d("SaathiLive", e.getString("type"))
        when (e.optString("type")) {
            "session.created" -> { ready = true; turns.liveReady() }
            "input_audio_buffer.speech_started" -> turns.liveStarted(id)?.let { scripts[id] = it }
            "input_audio_buffer.speech_stopped" -> turns.liveProcessing(id)
            "input_audio_buffer.committed" -> {
                val script = scripts[id]
                if (script != null && turns.canHearLive()) {
                    hear(id, script)
                    main.postDelayed({
                        if (!closed && scripts.remove(id) != null) {
                            commandsToVerify.remove(id)
                            send("conversation.item.delete", "item_id" to id)
                            turns.liveHeard(id, "unclear", "", script)
                        }
                    }, 25000)
                }
                else send("conversation.item.delete", "item_id" to id)
            }
            "response.created" -> {
                val response = e.getJSONObject("response")
                val key = response.optJSONObject("metadata")?.optString("line").orEmpty()
                if (key.isNotEmpty()) {
                    if (line?.key == key) {
                        line?.responseId = response.getString("id")
                        speaker?.setEnabled(true)
                    }
                    else send("response.cancel","response_id" to response.getString("id"))
                }
            }
            "output_audio_buffer.started" -> line?.takeIf { it.responseId == e.optString("response_id") }?.let {
                it.started = true; it.start()
            }
            "output_audio_buffer.stopped" -> line?.takeIf { it.responseId == e.optString("response_id") }?.let {
                line = null; it.end()
            }
            "response.done" -> {
                val response = e.getJSONObject("response")
                val meta = response.optJSONObject("metadata") ?: return
                val item = meta.optString("item")
                if (item.isNotEmpty()) {
                    val script = scripts[item] ?: return
                    val output = response.optJSONArray("output")
                    val call = output?.optJSONObject(0)?.takeIf { response.optString("status") == "completed" &&
                        output.length() == 1 && it.optString("name") == "receive_guide_turn" }
                    val args = call?.let { runCatching { JSONObject(it.getString("arguments")) }.getOrNull() }
                    val kind = args?.optString("kind").orEmpty()
                    val text = args?.optString("text").orEmpty().take(400)
                    val command = if (kind == "statement") Conversation.command(text) else null
                    val candidate = commandsToVerify.remove(item)
                    if (candidate == null && command != null && !Conversation.isNarration(text, script)) {
                        commandsToVerify[item] = command.name
                        hear(item, script, verifyCommand = true)
                        return
                    }
                    scripts.remove(item)
                    send("conversation.item.delete", "item_id" to item)
                    turns.liveHeard(item, if (candidate == null || candidate == command?.name) kind else "unclear", text, script)
                } else if (response.optString("status") != "completed") {
                    line?.takeIf { it.key == meta.optString("line") }?.let { line = null; it.fallback() }
                }
            }
            "error" -> {
                val code = e.optJSONObject("error")?.optString("code").orEmpty()
                android.util.Log.w("SaathiLive", "Realtime error code: " + code.take(80))
                if (code !in setOf("response_cancel_not_active","item_not_found","output_audio_buffer_empty")) fail()
            }
        }
    }

    fun close(playFallback: Boolean = false) {
        if (closed) return
        closed = true
        val pending = line
        line = null
        main.removeCallbacksAndMessages(null)
        mic?.setEnabled(false)
        speaker = null
        channel?.unregisterObserver()
        peer?.close()
        channel?.dispose()
        peer?.dispose()
        mic?.dispose()
        source?.dispose()
        factory?.dispose()
        network.shutdownNow()
        if (pending?.started == true) pending.end()
        else if (playFallback) pending?.fallback?.invoke()
    }
}
