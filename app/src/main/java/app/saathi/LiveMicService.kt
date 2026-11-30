package app.saathi

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.Handler
import android.os.Looper

/** The visible activity starts the microphone foreground session. Realtime detects speech on the live WebRTC audio track. */
class LiveMicService : Service() {
    companion object { internal var active: LiveMicService? = null; private set }
    private var call: LiveVoiceCall? = null
    private val main = Handler(Looper.getMainLooper())
    private var retries = 0
    var duplex = false
        private set
    private var selectedSpeaker = false
    private var capturing = false
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = "saathi_microphone"
        manager.createNotificationChannel(NotificationChannel(channel, "Saathi", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this,channel).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(SaathiLanguage.text("Saathi hands-free guide","साथी हैंड्स-फ़्री गाइड"))
            .setContentText(SaathiLanguage.text("Open Saathi to stop the guide.","गाइड बंद करने के लिए साथी खोलें।"))
            .setContentIntent(open).setOngoing(true).build()
        try { startForeground(42,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
        catch (_: SecurityException) {
            GuideService.connected?.micFailed()
            stopSelf()
            return START_NOT_STICKY
        }
        active = this
        if (GuideService.connected?.running != true) stopSelf()
        return START_NOT_STICKY
    }

    fun capture(allowed: Boolean) {
        if (allowed == capturing) return
        capturing = allowed
        retries = 0
        if (allowed) {
            val audio = getSystemService(AudioManager::class.java)
            if (audio.mode == AudioManager.MODE_NORMAL) {
                audio.mode = AudioManager.MODE_IN_COMMUNICATION
                duplex = true
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    val devices = audio.availableCommunicationDevices
                    if (devices.all { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE || it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER })
                        devices.find { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { selectedSpeaker = audio.setCommunicationDevice(it) }
                } else if (!audio.isSpeakerphoneOn && !audio.isWiredHeadsetOn && !audio.isBluetoothScoOn) {
                    audio.isSpeakerphoneOn = true
                    selectedSpeaker = true
                }
            }
            connect()
        } else {
            main.removeCallbacksAndMessages(null)
            call?.close()
            call = null
            val audio = getSystemService(AudioManager::class.java)
            if (selectedSpeaker) {
                if (android.os.Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
                else audio.isSpeakerphoneOn = false
                selectedSpeaker = false
            }
            if (duplex) { audio.mode = AudioManager.MODE_NORMAL; duplex = false }
        }
    }

    private fun connect() {
        val guide = GuideService.connected ?: return
        val session = LiveVoiceCall(this, guide) { failed ->
            if (call === failed && capturing) {
                failed.close(playFallback = true)
                call = null
                GuideService.connected?.liveDisconnected()
                if (++retries <= 2) main.postDelayed({ if (capturing && call == null) connect() }, 700)
                else { GuideService.connected?.micFailed(); stopSelf() }
            }
        }
        call = session
        session.start()
    }

    fun narrate(text: String, start: () -> Unit, end: () -> Unit, fallback: () -> Unit) =
        call?.narrate(text, start, end, fallback) == true
    fun stopNarration() { call?.stopNarration() }
    override fun onDestroy() {
        capture(false)
        if (active === this) active = null
        super.onDestroy()
    }
}
