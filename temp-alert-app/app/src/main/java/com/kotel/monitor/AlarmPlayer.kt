package com.kotel.monitor

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Loud looping alarm sound on the alarm stream (passes "Do not disturb"), plus vibration. */
object AlarmPlayer {
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var savedVolume = -1
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { appContext?.let { stop(it) } }
    private var appContext: Context? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speech: String? = null
    private val speakAgain = Runnable { speakNow() }

    /** Pause between spoken announcements while the alarm rings. */
    private const val SPEAK_EVERY_MS = 30_000L

    /** Maximum time one alarm rings; reminders ring again later if the problem persists. */
    private const val MAX_RING_MS = 15 * 60_000L

    val isPlaying get() = player != null

    @Synchronized
    fun start(context: Context, s: Settings, spoken: String? = null) {
        val ctx = context.applicationContext
        appContext = ctx
        speech = if (s.voiceEnabled) spoken?.let { toSpeech(it) } else null
        if (player != null) {
            // Already ringing: just announce the new reason.
            handler.post { speakNow() }
            return
        }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (s.alarmMaxVolume) {
            savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            try {
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            } catch (_: Exception) {
            }
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val candidates = listOfNotNull(
            s.alarmUri.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) },
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
        )
        for (uri in candidates) {
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(ctx, uri)
                    isLooping = true
                    prepare()
                    start()
                }
                break
            } catch (_: Exception) {
                player?.release()
                player = null
            }
        }
        if (s.alarmVibrate) {
            vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            try {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 600), 0), attrs)
            } catch (_: Exception) {
            }
        }
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, MAX_RING_MS)
        if (speech != null) handler.post { initTts(ctx, attrs) }
    }

    private fun initTts(ctx: Context, attrs: AudioAttributes) {
        if (tts != null) {
            speakNow()
            return
        }
        tts = TextToSpeech(ctx) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.setAudioAttributes(attrs)
                val r = tts?.setLanguage(Locale("ru", "RU")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) = resumeAfterSpeech()
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) = resumeAfterSpeech()
                })
                handler.post { speakNow() }
            }
        }
    }

    private fun resumeAfterSpeech() {
        handler.post {
            if (player != null) {
                try {
                    player?.start()
                } catch (_: Exception) {
                }
                handler.removeCallbacks(speakAgain)
                handler.postDelayed(speakAgain, SPEAK_EVERY_MS)
            }
        }
    }

    /** Pauses the ringtone and says the reason out loud. */
    private fun speakNow() {
        val text = speech ?: return
        val t = tts ?: return
        if (!ttsReady || player == null) return
        handler.removeCallbacks(speakAgain)
        try {
            player?.pause()
        } catch (_: Exception) {
        }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "alarm")
    }

    /** Makes the alert readable by text-to-speech: no emoji, whole degrees. */
    fun toSpeech(text: String): String {
        var t = text.replace(Regex("(\\d+)\\.(\\d)")) { m ->
            Math.round(m.value.toDouble()).toString()
        }
        t = t.replace("°C", " градусов").replace("°", " градусов")
        t = t.replace(Regex("[^\\p{L}\\p{N}\\s.,:!?+-]"), "").replace(Regex("\\s+"), " ").trim()
        return "Внимание! $t"
    }

    @Synchronized
    fun stop(context: Context) {
        handler.removeCallbacks(autoStop)
        handler.removeCallbacks(speakAgain)
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ttsReady = false
        speech = null
        player?.let {
            try {
                it.stop()
            } catch (_: Exception) {
            }
            it.release()
        }
        player = null
        vibrator?.cancel()
        vibrator = null
        if (savedVolume >= 0) {
            try {
                val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
            } catch (_: Exception) {
            }
            savedVolume = -1
        }
        Notifications.cancelAlarm(context)
    }
}
