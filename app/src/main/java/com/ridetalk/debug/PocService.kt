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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.ridetalk.audio.AutoGain
import com.ridetalk.service.HelmetRoute
import com.ridetalk.service.RealCallWatcher
import com.ridetalk.ui.CallPhase
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Helmet test. Joins the helmet's call audio straight away, the same way a ride does (no ringing,
 * nothing to answer), and plays your own voice back 1 s late so you can hear whether the helmet mic
 * and speaker are used. A real phone call ends the test.
 */
class PocService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var route: HelmetRoute
    private lateinit var calls: RealCallWatcher
    @Volatile private var looping = false
    private var loopThread: Thread? = null
    @Volatile private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        route = HelmetRoute(this, ::log) { audioRoute.value = it }
        calls = RealCallWatcher(
            this,
            onRinging = { log("A phone call came in: test ended"); finish() },
            onOffHook = { log("A phone call is using the helmet: test ended"); finish() },
            onIdle = {},
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        goForeground() // every startForegroundService call must be followed by this
        when (intent?.action) {
            ACTION_START -> start()
            ACTION_HANG_UP -> {
                log("Hang up pressed in app")
                finish()
            }
        }
        return START_NOT_STICKY
    }

    private fun start() {
        if (phase.value != CallPhase.Idle) return
        log("Test call: joining the helmet's call audio")
        running = this
        route.start()
        phase.value = CallPhase.Talking
        calls.start()
        startLoopback()
    }

    private fun startLoopback() {
        if (looping) return
        looping = true
        loopThread = Thread {
            val rate = 16_000
            val frameBytes = 640
            val minIn = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            var rec: AudioRecord? = null
            var track: AudioTrack? = null
            try {
                @Suppress("MissingPermission")
                rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minIn, frameBytes * 4),
                )
                track = AudioTrack.Builder()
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
                rec.startRecording()
                track.play()
                log("Loopback on - speak, you should hear yourself 1 s later")
                while (looping) {
                    val f = ByteArray(frameBytes)
                    val n = rec.read(f, 0, frameBytes)
                    check(n >= 0) { "mic read failed ($n)" } // the error repeats: going on would spin
                    if (n == 0) continue
                    delay.addLast(f)
                    if (delay.size > 50) track.write(agc.process(delay.removeFirst()), 0, frameBytes)
                    if (++frames % 150 == 0) log("Voice boost: %+.1f dB".format(agc.currentGainDb))
                }
            } catch (e: Exception) {
                log("Loopback error: $e")
                // Not a test any more: silence would look like a broken helmet.
                main.post { if (looping) finish() }
            } finally {
                rec?.release()
                track?.release()
            }
        }.also { it.start() }
    }

    private fun finish() {
        running = null
        looping = false
        loopThread = null
        main.removeCallbacksAndMessages(null)
        calls.stop()
        route.stop()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStartId) // not when another start is already on its way: Android would crash the app
        phase.value = CallPhase.Idle
        audioRoute.value = null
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
        const val ACTION_START = "com.ridetalk.poc.START"
        const val ACTION_HANG_UP = "com.ridetalk.poc.HANG_UP"
        private const val CHANNEL = "poc"
        private const val MAX_LINES = 2_000

        val lines = MutableStateFlow<List<String>>(emptyList())
        /** Where the helmet call is, for the home screen. */
        val phase = MutableStateFlow(CallPhase.Idle)
        /** Where the test call's sound goes while it is up (e.g. "BLUETOOTH"), or null. */
        val audioRoute = MutableStateFlow<String?>(null)
        private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

        /** Called from any thread; [time] isn't thread-safe. Keeps the last [MAX_LINES]: the service runs for days. */
        @Synchronized
        fun log(line: String) {
            lines.value = lines.value.takeLast(MAX_LINES - 1) + "${time.format(Date())}  $line"
        }

        /** The service while a test is on. */
        @Volatile private var running: PocService? = null

        /** A ride needs the helmet: end a test that is on, before the ride sets its own audio route. */
        fun endForRide() {
            val test = running ?: return
            log("A ride started: test ended")
            test.finish()
        }

        fun send(context: Context, action: String) {
            context.startForegroundService(Intent(context, PocService::class.java).setAction(action))
        }
    }
}
