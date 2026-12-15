package com.ridetalk.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ridetalk.MainActivity
import com.ridetalk.audio.AudioEngine
import com.ridetalk.debug.PocService
import com.ridetalk.link.Msg
import com.ridetalk.link.NearbyLink
import com.ridetalk.pairing.Partner
import com.ridetalk.pairing.PartnerStore
import com.ridetalk.pairing.ProfilePic
import com.ridetalk.session.Event
import com.ridetalk.session.State
import com.ridetalk.session.Tone
import com.ridetalk.ui.AppPrefs
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Keeps this phone linked to its partner's and runs rides, with the screen off and the app closed.
 *
 * - **Armed** (after the app opens with a partner): a foreground service holds the Nearby link,
 *   so a Start ride on either phone rings both helmets.
 * - **Pairing:** the same service runs the pairing search, so the radio is never used twice.
 */
class RideService : Service() {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default.limitedParallelism(1) +
            // A failing step must not take the whole service (and the partner link) down with it.
            CoroutineExceptionHandler { _, e -> PocService.log("Ride error: $e") },
    )

    private lateinit var store: PartnerStore
    private lateinit var prefs: AppPrefs
    private lateinit var link: NearbyLink
    private lateinit var calls: RealCallWatcher
    private lateinit var controller: RideController
    private lateinit var route: HelmetRoute
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var audio: AudioEngine? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = PartnerStore(this)
        prefs = AppPrefs(this)
        link = NearbyLink(this, store.myDeviceId())
        route = HelmetRoute(this, PocService::log)
        controller = RideController(scope, Ports(), ::config, log = PocService::log)
        link.onMsg = { m -> if (m is Msg.Audio) controller.remoteAudio(m, ::play) else controller.remote(m) }
        link.onLinkUp = controller::linkUp
        link.onLinkDown = controller::linkDown
        link.onLog = PocService::log
        link.onError = { linkError.value = it }
        link.onPartnerInfo = { p ->
            // Same partner, new name or picture: keep it so the screens and the next ride show it.
            if (store.get()?.deviceId == p.deviceId) {
                store.set(p)
                controller.partnerChanged()
            }
        }
        calls = RealCallWatcher(this, controller::realCallRinging, controller::realCallAnswered, controller::realCallEnded)
        scope.launch {
            controller.ui.collect {
                ui.value = it
                updateNotification(it)
            }
        }
    }

    private fun config(): RideController.Config? {
        val p = store.get() ?: return null
        return RideController.Config(p.name, prefs.myName)
    }

    /** Every few seconds of a ride: how much delay this phone adds, for the Test log. */
    private val audioStats = object : Runnable {
        override fun run() {
            val a = audio ?: return
            PocService.log(
                "Audio: ~${a.estimatedDelayMs} ms buffered here, late frames ${a.underruns}, " +
                    "skipped ${a.dropped}, speaker underruns ${a.speakerUnderruns}",
            )
            main.postDelayed(this, STATS_MS)
        }
    }

    private fun play(seq: Int, pcm: ByteArray) {
        audio?.playIncoming(seq, pcm)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground(ui.value)
        when (intent?.action) {
            ACTION_ARM, null -> {
                main.removeCallbacksAndMessages(null) // a Connect right after Disconnect wins
                arm()
            }
            ACTION_START_RIDE -> {
                PocService.log("Start ride tapped (link up: ${link.isUp})")
                controller.startRide()
            }
            ACTION_HANG_UP -> controller.hangUp()
            ACTION_PAIR -> {
                linkError.value = null
                pairing.value = true
                found.value = emptyList()
                link.startPairing(prefs.myName, prefs.myPic) { found.value = it }
            }
            ACTION_PAIR_STOP -> {
                pairing.value = false
                found.value = emptyList()
                link.stop()
                arm()
            }
            ACTION_CONFIRM_PAIR -> {
                val id = intent.getStringExtra(EXTRA_ID)
                val name = intent.getStringExtra(EXTRA_NAME)
                if (id != null && name != null) {
                    store.set(Partner(id, name, ProfilePic.decode(intent.getStringExtra(EXTRA_PIC)) ?: ProfilePic()))
                    prefs.linkOn = true
                    controller.partnerChanged()
                    PocService.log("Paired with $name")
                }
                pairing.value = false
                found.value = emptyList()
                link.stop()
                arm()
            }
            ACTION_DISCONNECT -> {
                // The rider turned the link off: end any ride (telling the partner), then let go of the link.
                PocService.log("Disconnect tapped")
                controller.hangUp()
                main.postDelayed({
                    link.stop()
                    shutDown()
                }, 500)
            }
            ACTION_FORGET -> {
                // The app only offers this between rides.
                store.clear()
                controller.partnerChanged()
                link.stop()
                shutDown()
            }
        }
        return START_STICKY
    }

    private fun arm() {
        val p = store.get()
        if (p == null || !prefs.linkOn) {
            if (!pairing.value && ui.value.state == State.Idle) shutDown()
            return
        }
        calls.start()
        link.arm(p, prefs.myName, prefs.myPic)
    }

    private fun shutDown() {
        calls.stop()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        link.stop()
        calls.stop()
        audio?.stop()
        audio = null
        route.stop()
        scope.cancel()
        ui.value = ui.value.copy(state = State.Idle, linkUp = false)
        super.onDestroy()
    }

    /**
     * Carries out what the ride decides, on the controller's thread.
     * No phone call and no ringing (the user's choice): a ride goes straight to the helmet's call audio.
     */
    private inner class Ports : RidePorts {
        override fun showIncoming(partnerName: String) = PocService.log("Joining ride with $partnerName")
        override fun setActive() = route.start()
        /** A real phone call took over: give it the helmet. */
        override fun setHold() = route.stop()
        override fun disconnect() = route.stop()

        override fun send(m: Msg) = link.send(m)

        override fun startAudio() {
            audio?.stop()
            // A fresh engine (and jitter buffer) each time: sequence numbers restart with each ride.
            audio = AudioEngine(controller::capturedFrame).also { it.start() }
            main.removeCallbacks(audioStats)
            main.postDelayed(audioStats, STATS_MS)
        }

        override fun stopAudio() {
            main.removeCallbacks(audioStats)
            audio?.stop()
            audio = null
        }

        override fun playTone(t: Tone) {
            val a = audio
            if (a != null) a.playTone(t) else TonePlayer.play(t)
        }
    }

    // ---- foreground notification ----

    private fun notification(s: RideUiState) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setContentTitle(
            when {
                pairing.value -> "Pairing"
                s.state == State.Live -> "Talking with ${s.partnerName}"
                s.state == State.Ringing || s.state == State.WaitingForPartner -> "Ride with ${s.partnerName}"
                s.state == State.Reconnecting -> "Reconnecting to ${s.partnerName}"
                s.state == State.OnHold -> "Ride on hold"
                s.linkUp -> "Ready to ride with ${s.partnerName}"
                else -> "Looking for ${s.partnerName ?: "your partner"}"
            },
        )
        .setContentText("RideTalk keeps the link to your partner's phone open.")
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )
        .build()

    private fun updateNotification(s: RideUiState) {
        if (store.get() == null && !pairing.value) return
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(s)) }
    }

    private fun goForeground(s: RideUiState) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ride link", NotificationManager.IMPORTANCE_LOW))
        val n = notification(s)
        // Started from the open app, the service keeps the right to use the mic later in a pocket.
        val types = foregroundTypes()
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, n, types)
        } catch (e: Exception) {
            // Started in the background (e.g. after Android restarted it): mic type isn't allowed then.
            PocService.log("Foreground with all types failed ($e); retrying with the link only")
            runCatching {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, n, connectedDeviceType())
            }
        }
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun connectedDeviceType() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0

    private fun foregroundTypes(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return connectedDeviceType()
        var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        if (granted(Manifest.permission.RECORD_AUDIO)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        return t
    }

    companion object {
        private const val STATS_MS = 10_000L
        const val ACTION_ARM = "com.ridetalk.ride.ARM"
        const val ACTION_START_RIDE = "com.ridetalk.ride.START"
        const val ACTION_HANG_UP = "com.ridetalk.ride.HANG_UP"
        const val ACTION_PAIR = "com.ridetalk.ride.PAIR"
        const val ACTION_PAIR_STOP = "com.ridetalk.ride.PAIR_STOP"
        const val ACTION_CONFIRM_PAIR = "com.ridetalk.ride.CONFIRM_PAIR"
        const val ACTION_FORGET = "com.ridetalk.ride.FORGET"
        const val ACTION_DISCONNECT = "com.ridetalk.ride.DISCONNECT"
        private const val EXTRA_ID = "id"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_PIC = "pic"
        private const val CHANNEL = "ride_link"
        private const val NOTIFICATION_ID = 8

        private val ui = MutableStateFlow(RideUiState())
        /** Ride state for the screen. */
        val state: StateFlow<RideUiState> = ui
        private val pairing = MutableStateFlow(false)
        private val found = MutableStateFlow<List<Partner>>(emptyList())
        private val linkError = MutableStateFlow<String?>(null)
        /** Why Nearby can't search right now, for the screen; null when it's fine. */
        val error: StateFlow<String?> = linkError
        /** Phones seen on their pairing screen, while this one is pairing. */
        val pairCandidates: StateFlow<List<Partner>> = found

        fun send(context: Context, action: String) {
            context.startForegroundService(Intent(context, RideService::class.java).setAction(action))
        }

        fun confirmPair(context: Context, p: Partner) {
            context.startForegroundService(
                Intent(context, RideService::class.java).setAction(ACTION_CONFIRM_PAIR)
                    .putExtra(EXTRA_ID, p.deviceId).putExtra(EXTRA_NAME, p.name).putExtra(EXTRA_PIC, p.pic.encode()),
            )
        }
    }
}
