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
import com.ridetalk.audio.RideVolumes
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
 * Keeps this phone linked to the group's phones and runs rides, with the screen off and the app closed.
 *
 * - **Armed** (Connect tapped for one of the saved partners, maybe more added): a foreground service holds
 *   the Nearby links, so a Start ride on any phone starts the ride on all of them.
 * - **Free** (saved partners, but disconnected): the phone waits for any saved partner to connect to it.
 *   Disconnecting tells the others ([Msg.Bye]): in a pair, or when the host leaves, everyone ends up free;
 *   when a guest leaves a bigger group, the rest stay linked.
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
    private lateinit var volumes: RideVolumes
    /** The ride's audio route is on, so the volumes in use are the ride's ones. */
    private var rideVolumesLive = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var audio: AudioEngine? = null
    /** Saying goodbye to the partner: the link is let go of a moment later, then [arm] runs again. */
    private var leaving = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = PartnerStore(this)
        prefs = AppPrefs(this)
        link = NearbyLink(this, store.myDeviceId())
        route = HelmetRoute(this, PocService::log)
        volumes = RideVolumes(this, PocService::log)
        controller = RideController(scope, Ports(), ::config, store.myDeviceId(), isSaved = { store.find(it) != null }, log = PocService::log)
        // During a ride only its own riders may link: another partner would take over while it reconnects.
        link.savedPartner = { id -> if (rideActive()) null else store.find(id) }
        link.onMsg = { from, m ->
            when (m) {
                is Msg.Audio -> controller.remoteAudio(from, m, ::play)
                is Msg.Bye -> main.post { partnerLeft(from) }
                else -> controller.remote(from, m)
            }
        }
        link.onJoined = { p ->
            PocService.log("${p.name} connected")
            store.set(p)
            prefs.linkOn = true
            controller.partnerChanged()
        }
        link.onLinkUp = controller::linkUp
        link.onLinkDown = controller::linkDown
        link.onLog = PocService::log
        link.onError = { linkError.value = it }
        link.onPartnerInfo = { p ->
            // Same partner, new name or picture: keep it so the screens and the next ride show it.
            store.update(p)
            controller.partnerChanged()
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
        val group = store.group().ifEmpty { return null }
        return RideController.Config(prefs.myName, group)
    }

    /** Every few seconds of a ride: how much delay this phone adds, for the Test log. */
    private val audioStats = object : Runnable {
        override fun run() {
            val a = audio ?: return
            PocService.log(
                "Audio: ~${a.estimatedDelayMs} ms buffered here, late frames ${a.underruns}, " +
                    "skipped ${a.dropped}, speaker underruns ${a.speakerUnderruns}, " +
                    "not sent because the link was behind ${link.voiceSkipped}, " +
                    "round trip ${link.roundTripMs} ms${if (link.slow) " (slow link)" else ""}",
            )
            PocService.log(volumes.musicReport())
            main.postDelayed(this, STATS_MS)
        }
    }

    private fun play(a: Msg.Audio) {
        audio?.playIncoming(a.speaker, a.seq, a.pcm)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground(ui.value)
        when (intent?.action) {
            ACTION_ARM, null -> arm()
            ACTION_CONNECT -> {
                // Between rides only: connect to this saved partner, saying goodbye to the current one first.
                val p = intent.getStringExtra(EXTRA_ID)?.let(store::find)
                if (p != null && !rideActive()) {
                    PocService.log("Connect to ${p.name} tapped")
                    store.set(p)
                    prefs.linkOn = true
                    controller.partnerChanged()
                    arm()
                }
            }
            ACTION_ADD_RIDER -> {
                val p = intent.getStringExtra(EXTRA_ID)?.let(store::find)
                if (p != null && ui.value.canAddRider && store.addToGroup(p.deviceId)) {
                    PocService.log("Add ${p.name} tapped")
                    prefs.linkOn = true
                    controller.partnerChanged()
                    // A guest in a pair becomes the host this way: it links again, now inviting two riders.
                    arm()
                }
            }
            ACTION_SAVE_RIDER -> ui.value.riders.firstOrNull { it.id == intent.getStringExtra(EXTRA_ID) }?.let { r ->
                PocService.log("Saved ${r.name} as a partner")
                store.save(Partner(r.id, r.name, r.pic))
                controller.partnerSaved(r.id)
            }
            ACTION_REMOVE_RIDER -> intent.getStringExtra(EXTRA_ID)?.let { id ->
                PocService.log("Remove ${store.find(id)?.name} tapped")
                store.removeFromGroup(id)
                controller.riderGone(id)
                arm()
            }
            ACTION_MUTE -> intent.getStringExtra(EXTRA_ID)?.let { controller.setMuted(it, intent.getBooleanExtra(EXTRA_ON, true)) }
            ACTION_MUTE_ALL -> controller.setAllMuted(intent.getBooleanExtra(EXTRA_ON, true))
            ACTION_MUTE_MIC -> controller.setMicMuted(intent.getBooleanExtra(EXTRA_ON, true))
            ACTION_START_RIDE -> {
                PocService.log("Start ride tapped (link up: ${link.isUp})")
                controller.startRide()
            }
            ACTION_HANG_UP -> controller.hangUp()
            ACTION_PAIR -> {
                linkError.value = null
                pairing.value = true
                found.value = emptyList()
                // During a ride the call goes on. Otherwise pairing takes the radio: tell a linked partner we're going,
                // so their phone disconnects too.
                pairingInRide = link.isUp && rideActive()
                val wait = if (link.isUp && !pairingInRide) BYE_MS else 0L
                if (wait > 0) link.send(link.linkedIds, Msg.Bye())
                main.postDelayed({
                    if (pairing.value) link.startPairing(prefs.myName, prefs.myPic, keepLinks = pairingInRide) {
                        found.value = it
                        if (it.isNotEmpty()) linkError.value = null
                    }
                }, wait)
            }
            ACTION_PAIR_STOP -> endPairing()
            ACTION_CONFIRM_PAIR -> {
                val id = intent.getStringExtra(EXTRA_ID)
                val name = intent.getStringExtra(EXTRA_NAME)
                if (id != null && name != null) {
                    val p = Partner(id, name, ProfilePic.decode(intent.getStringExtra(EXTRA_PIC)) ?: ProfilePic())
                    if (pairingInRide) {
                        store.save(p)
                        if (ui.value.canAddRider) store.addToGroup(id)
                    } else store.set(p)
                    prefs.linkOn = true
                    controller.partnerChanged()
                    PocService.log("Paired with $name")
                }
                endPairing()
            }
            ACTION_DISCONNECT -> {
                // The rider turned the link off: end any ride (telling the partner), then say goodbye
                // so the partner's phone disconnects too, and wait free for any saved partner.
                PocService.log("Disconnect tapped")
                prefs.linkOn = false
                controller.hangUp()
                leaving = true
                main.postDelayed({
                    leaving = false
                    arm()
                }, HANG_UP_MS)
            }
            ACTION_FORGET -> {
                // The app only offers this between rides.
                intent.getStringExtra(EXTRA_ID)?.let { id ->
                    store.find(id)?.let { PocService.log("Forgot ${it.name}") }
                    val wasOnlyOne = store.group().map { it.deviceId } == listOf(id)
                    store.removeFromGroup(id)
                    store.remove(id)
                    // Forgetting the only one in the group disconnects; it never switches to another one by itself.
                    if (wasOnlyOne && store.all().isNotEmpty()) prefs.linkOn = false
                }
                controller.partnerChanged()
                arm()
            }
        }
        // The action may have changed what the notification says (pairing, disconnected) without a ride event.
        updateNotification(ui.value)
        return START_STICKY
    }

    /** The pairing screen was opened during a ride: the call goes on, and whoever is paired joins it. */
    private var pairingInRide = false

    private fun endPairing() {
        pairing.value = false
        found.value = emptyList()
        if (pairingInRide) link.endPairing() else link.stop()
        pairingInRide = false
        arm()
    }

    private fun rideActive() = ui.value.state != State.Idle

    /**
     * Puts the link in the mode the settings ask for: armed for the current group, free (no partner
     * chosen, or disconnected), or off (no saved partner). Riders let go of are told goodbye first.
     */
    private fun arm() {
        if (leaving || pairing.value) return
        val want = if (prefs.linkOn) store.group() else emptyList()
        val gone = link.linkedIds - want.map { it.deviceId }.toSet()
        if (gone.isNotEmpty()) {
            PocService.log("Telling ${gone.joinToString { store.find(it)?.name ?: "the partner" }} we're disconnecting")
            leaving = true
            link.send(gone, Msg.Bye())
            main.postDelayed({
                leaving = false
                link.drop(gone)
                arm()
            }, BYE_MS)
            return
        }
        when {
            // Two phones talk over a link that can't take a third: tell the other one, then start over as a group.
            want.size > 1 && link.isUp && link.isPair -> {
                PocService.log("Switching to a group link")
                leaving = true
                link.send(link.linkedIds, Msg.Riders(want.map { Rider(it.deviceId, it.name, it.pic) }))
                main.postDelayed({
                    leaving = false
                    link.stop()
                    arm()
                }, BYE_MS)
            }
            want.isNotEmpty() -> {
                calls.start()
                // A new name or picture alone means linking again: not in the middle of a ride.
                val sameGroup = link.wantedIds == want.map { it.deviceId }.toSet()
                if (!(link.isUp && rideActive() && sameGroup)) link.arm(want, prefs.myName, prefs.myPic)
            }
            store.all().isNotEmpty() -> {
                calls.start()
                link.listen(prefs.myName, prefs.myPic)
            }
            else -> {
                link.stop()
                if (ui.value.state == State.Idle) shutDown()
            }
        }
    }

    /**
     * Rider [id] tapped Disconnect (or connected to someone else). A host with others in the group goes on
     * without them; otherwise this phone disconnects too, then waits free.
     */
    private fun partnerLeft(id: String) {
        val name = store.find(id)?.name ?: "Partner"
        val inGroup = store.group().any { it.deviceId == id }
        if (leaving) {
            // Busy letting go of someone. If that's everyone there's nothing to add; else handle this one after.
            if (inGroup && store.group().size > 1) main.postDelayed({ partnerLeft(id) }, BYE_MS)
            return
        }
        if (!prefs.linkOn || !inGroup) return
        if (link.isHost && store.group().size > 1) {
            PocService.log("$name left the group")
            store.removeFromGroup(id)
            controller.riderGone(id)
            link.drop(setOf(id))
            arm()
            return
        }
        PocService.log("$name disconnected, so this phone disconnects too")
        prefs.linkOn = false
        controller.hangUp()
        // Let go of the link without saying goodbye back.
        link.stop()
        arm()
    }

    private fun shutDown() {
        calls.stop()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        scope.cancel() // first: a ride event still queued could start the audio again
        link.stop()
        calls.stop()
        audio?.stop()
        audio = null
        stopRoute()
        ui.value = ui.value.copy(state = State.Idle, linkUp = false)
        super.onDestroy()
    }

    /**
     * Carries out what the ride decides, on the controller's thread.
     * No phone call and no ringing (the user's choice): a ride goes straight to the helmet's call audio.
     */
    private inner class Ports : RidePorts {
        override fun showIncoming(partnerName: String) = PocService.log("Joining ride with $partnerName")
        override fun setActive() {
            // A helmet test would keep playing the rider's own voice back over the ride.
            PocService.endForRide()
            route.start()
            startRideVolumes()
        }
        /** A real phone call took over: give it the helmet. */
        override fun setHold() = stopRoute()
        override fun disconnect() = stopRoute()

        override fun send(to: Collection<String>, m: Msg) = link.send(to, m)
        override val framesPerMessage get() = link.framesPerMessage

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

    /**
     * Puts back the rider's voice and music levels from the last ride. Again a moment later: the helmet
     * often sends its own volume once its call link is up, and that would undo ours.
     */
    private fun startRideVolumes() {
        rideVolumesLive = true
        main.removeCallbacks(reapplyVolumes)
        volumes.restore()
        main.postDelayed(reapplyVolumes, 1_500)
        main.postDelayed(reapplyVolumes, 4_000)
    }

    private val reapplyVolumes = Runnable { if (rideVolumesLive) volumes.restore() }

    private fun stopRoute() {
        main.removeCallbacks(reapplyVolumes)
        // Keep what the rider ended on (slider or volume keys) for the next ride.
        if (rideVolumesLive) volumes.remember()
        rideVolumesLive = false
        route.stop()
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
                !prefs.linkOn -> "Disconnected"
                else -> "Looking for ${s.partnerName ?: "your partner"}"
            },
        )
        .setContentText(
            if (!prefs.linkOn && !pairing.value) "Your partners can connect to this phone from their RideTalk."
            else "RideTalk keeps the link to the other phones open.",
        )
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )
        .build()

    private fun updateNotification(s: RideUiState) {
        if (store.all().isEmpty() && !pairing.value) return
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
        const val ACTION_CONNECT = "com.ridetalk.ride.CONNECT"
        const val ACTION_ADD_RIDER = "com.ridetalk.ride.ADD_RIDER"
        const val ACTION_SAVE_RIDER = "com.ridetalk.ride.SAVE_RIDER"
        const val ACTION_REMOVE_RIDER = "com.ridetalk.ride.REMOVE_RIDER"
        const val ACTION_MUTE = "com.ridetalk.ride.MUTE"
        const val ACTION_MUTE_ALL = "com.ridetalk.ride.MUTE_ALL"
        const val ACTION_MUTE_MIC = "com.ridetalk.ride.MUTE_MIC"
        /** Time for a ride's hang-up to reach the partner before the link changes. */
        private const val HANG_UP_MS = 500L
        /** Time for the goodbye to reach the partner before the link is let go of. */
        private const val BYE_MS = 400L
        private const val EXTRA_ID = "id"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_PIC = "pic"
        private const val EXTRA_ON = "on"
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

        private fun sendFor(context: Context, action: String, id: String?, on: Boolean = true) {
            context.startForegroundService(
                Intent(context, RideService::class.java).setAction(action).putExtra(EXTRA_ID, id).putExtra(EXTRA_ON, on),
            )
        }

        /** Connect to the saved partner [p] alone (between rides). */
        fun connect(context: Context, p: Partner) = sendFor(context, ACTION_CONNECT, p.deviceId)

        /** Add the saved partner [p] to the group; during a ride they join it as soon as they're linked. */
        fun addRider(context: Context, p: Partner) = sendFor(context, ACTION_ADD_RIDER, p.deviceId)

        /** Put [riderId], someone on this ride, in this phone's partner list. */
        fun saveRider(context: Context, riderId: String) = sendFor(context, ACTION_SAVE_RIDER, riderId)

        /** Take [riderId] out of the group. They stay a saved partner. */
        fun removeRider(context: Context, riderId: String) = sendFor(context, ACTION_REMOVE_RIDER, riderId)

        /** Mute or unmute [riderId] for everyone, for this ride. */
        fun setMuted(context: Context, riderId: String, muted: Boolean) = sendFor(context, ACTION_MUTE, riderId, muted)

        /** Mute or unmute everyone else at once. */
        fun setAllMuted(context: Context, muted: Boolean) = sendFor(context, ACTION_MUTE_ALL, null, muted)

        /** Mute or unmute this rider's own mic, for this ride. */
        fun setMicMuted(context: Context, muted: Boolean) = sendFor(context, ACTION_MUTE_MIC, null, muted)

        /** Remove the saved partner [p] (between rides). */
        fun forget(context: Context, p: Partner) = sendFor(context, ACTION_FORGET, p.deviceId)

        fun confirmPair(context: Context, p: Partner) {
            context.startForegroundService(
                Intent(context, RideService::class.java).setAction(ACTION_CONFIRM_PAIR)
                    .putExtra(EXTRA_ID, p.deviceId).putExtra(EXTRA_NAME, p.name).putExtra(EXTRA_PIC, p.pic.encode()),
            )
        }
    }
}
