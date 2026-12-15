package com.ridetalk.debug

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telecom.DisconnectCause
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.ridetalk.audio.AutoGain
import com.ridetalk.telecom.TelecomGateway
import com.ridetalk.telecom.TelecomListener
import com.ridetalk.ui.AUTO_ANSWER_SECONDS
import com.ridetalk.ui.AppPrefs
import com.ridetalk.ui.CallPhase
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Helmet test (proof of concept). Rings this phone's helmet after 5 s; once answered,
 * plays your own voice back 1 s late so you can hear whether the helmet mic and speaker are used.
 */
class PocService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var telecom: TelecomGateway
    @Volatile private var looping = false
    private var loopThread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        telecom = TelecomGateway(this)
        telecom.registerAccount()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground() // every startForegroundService call must be followed by this
        when (intent?.action) {
            ACTION_RING -> {
                log("Ringing in 5 s - lock the screen now")
                phase.value = CallPhase.RingingSoon
                main.postDelayed(::ring, 5_000)
            }
            ACTION_HANG_UP -> {
                log("Hang up pressed in app")
                finish()
            }
        }
        return START_NOT_STICKY
    }

    private fun ring() {
        log("Can ring now: ${telecom.canRing()}")
        phase.value = CallPhase.Ringing
        if (AppPrefs(this).autoAnswer) {
            autoAnswerAt.value = System.currentTimeMillis() + AUTO_ANSWER_SECONDS * 1000L
            main.postDelayed(::autoAnswer, AUTO_ANSWER_SECONDS * 1000L)
        }
        telecom.showIncomingRide("Helmet test", object : TelecomListener {
            override fun onAnswer() {
                log("ANSWERED (onAnswer)")
                autoAnswerAt.value = null
                phase.value = CallPhase.Talking
                telecom.setActive()
                startLoopback()
            }
            override fun onReject() { log("REJECTED (onReject)"); finish() }
            override fun onHangUp() { log("HUNG UP (onDisconnect)"); finish() }
            override fun onHold() { log("HOLD"); phase.value = CallPhase.OnHold }
            override fun onUnhold() { log("UNHOLD"); phase.value = CallPhase.Talking }
            override fun onAudioRoute(route: String) { log("Audio route: $route"); audioRoute.value = route }
        })
    }

    /** Nobody pressed the helmet button in time: answer for them. */
    private fun autoAnswer() {
        if (phase.value != CallPhase.Ringing) return
        log("AUTO-ANSWERED after $AUTO_ANSWER_SECONDS s")
        telecom.answer()
    }

    private fun startLoopback() {
        if (looping) return
        looping = true
        loopThread = Thread {
            val rate = 16_000
            val frameBytes = 640
            val minIn = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            @Suppress("MissingPermission")
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minIn, frameBytes * 4),
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            val delay = ArrayDeque<ByteArray>()
            val agc = AutoGain() // volume balancing: a quiet voice is brought up to a clear level
            var frames = 0
            try {
                rec.startRecording()
                track.play()
                log("Loopback on - speak, you should hear yourself 1 s later")
                while (looping) {
                    val f = ByteArray(frameBytes)
                    if (rec.read(f, 0, frameBytes) <= 0) continue
                    delay.addLast(f)
                    if (delay.size > 50) track.write(agc.process(delay.removeFirst()), 0, frameBytes)
                    if (++frames % 150 == 0) log("Voice boost: %+.1f dB".format(agc.currentGainDb))
                }
            } catch (e: Exception) {
                log("Loopback error: $e")
            } finally {
                rec.release()
                track.release()
            }
        }.also { it.start() }
    }

    private fun finish() {
        looping = false
        loopThread = null
        main.removeCallbacksAndMessages(null)
        telecom.disconnect(DisconnectCause.LOCAL)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        phase.value = CallPhase.Idle
        audioRoute.value = null
        autoAnswerAt.value = null
        log("Test finished")
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Helmet test", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("RideTalk helmet test")
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else 0
        ServiceCompat.startForeground(this, 7, n, type)
    }

    companion object {
        const val ACTION_RING = "com.ridetalk.poc.RING"
        const val ACTION_HANG_UP = "com.ridetalk.poc.HANG_UP"
        private const val CHANNEL = "poc"

        val lines = MutableStateFlow<List<String>>(emptyList())
        /** Where the helmet call is, for the home screen. */
        val phase = MutableStateFlow(CallPhase.Idle)
        /** Telecom's latest audio route name while a call is up (e.g. "BLUETOOTH"). */
        val audioRoute = MutableStateFlow<String?>(null)
        /** When the ringing call will answer by itself (epoch ms), or null. */
        val autoAnswerAt = MutableStateFlow<Long?>(null)
        private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

        fun log(line: String) {
            lines.value = lines.value + "${time.format(Date())}  $line"
        }

        fun send(context: Context, action: String) {
            context.startForegroundService(Intent(context, PocService::class.java).setAction(action))
        }
    }
}
