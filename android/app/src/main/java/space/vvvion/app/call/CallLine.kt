package space.vvvion.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpParameters
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One call over WebRTC (io.getstream:stream-webrtc-android, the open library of Google). The sound and the picture go straight to the other
 * device; the server only passes the letters that introduce them to each other. The same letters as on the site (src/lib/calls/client.ts).
 */
internal class CallLine(private val app: Context, private val wire: ChatWire, private val scope: CoroutineScope, var mine: Boolean, video: Boolean) {
    var id = ""
    var over = false; private set
    val egl: EglBase = EglBase.create()
    /** Pictures for the screen; null while there is nothing to show. */
    var here by mutableStateOf<VideoTrack?>(null); private set
    var there by mutableStateOf<VideoTrack?>(null); private set

    private val sound = CallSound(app)
    private val device = JavaAudioDeviceModule.builder(app).setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported()).setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported()).createAudioDeviceModule()
    private val factory: PeerConnectionFactory = run {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
        PeerConnectionFactory.builder().setAudioDeviceModule(device).setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)).setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
    }
    private val source: AudioSource = factory.createAudioSource(MediaConstraints())
    private val voice: AudioTrack = factory.createAudioTrack("vv-voice", source)
    private var film: VideoSource? = null
    private var lens: CameraVideoCapturer? = null
    private var helper: SurfaceTextureHelper? = null
    private var pc: PeerConnection? = null
    private var ice: List<PeerConnection.IceServer> = emptyList()
    private var since = 0L
    private var following: Job? = null
    private var begun = false
    private val early = ArrayList<IceCandidate>()
    private val letters = Channel<JSONObject>(Channel.UNLIMITED)
    private var posting: Job? = null
    private var restart: Job? = null
    private var tries = 0
    private var written = false
    private var caring: Job? = null
    private var thin = false
    private val proof = CallProof { signs -> CallCenter.patch { copy(signs = signs) } }
    private val net = app.getSystemService(ConnectivityManager::class.java)
    private var way: Network? = null
    /** From Wi-Fi to mobile and back: the old way is dead long before the connection notices it. */
    private val roads = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { scope.launch { val moved = way != null && way != network; way = network; if (moved && CallCenter.look?.since != 0L) again(400) } }
    }

    init {
        sound.begin(video)
        if (mine) sound.ringback(true)
        if (video) scope.launch { camera(true) }
        posting = scope.launch { post() }
        try { net?.registerDefaultNetworkCallback(roads) } catch (_: RuntimeException) { }
    }

    // ---------- the letters ----------

    fun follow(first: JSONObject) {
        ice = first.optJSONArray("ice").each { row ->
            val urls = row.optJSONArray("urls")?.let { list -> (0 until list.length()).map(list::optString) }.orEmpty()
            if (urls.isEmpty()) null else PeerConnection.IceServer.builder(urls).setUsername(row.optString("username")).setPassword(row.optString("credential")).createIceServer()
        }
        following = scope.launch {
            var state = first.optJSONObject("call")?.optString("state") ?: "ringing"
            if (state == "active") start()
            // The caller writes the offer while it still rings, so after the answer there is nothing left to wait for.
            else if (mine) try { offer(false) } catch (_: IOException) { }
            var misses = 0
            while (isActive && !over) {
                try {
                    val answer = wire.get("/calls?id=$id&device=${CallCenter.device(app)}&since=$since&state=$state&wait=1")
                    misses = 0
                    val call = readCall(answer.getJSONObject("call"))
                    state = call.state
                    CallCenter.patch { copy(call = call.copy(peer = if (call.peer.name.isBlank()) this.call.peer else call.peer)) }
                    if (state == "ended") { finish(call.reason ?: "done"); return@launch }
                    if (state == "active" && !begun) start()
                    for (letter in answer.optJSONArray("signals").each { it }) { since = maxOf(since, letter.optLong("id")); try { take(letter.optString("kind"), letter.optJSONObject("payload") ?: JSONObject()) } catch (_: IOException) { } }
                } catch (error: WireError) {
                    if (!error.offline && error.status != 429 || ++misses > 12) { finish("lost"); return@launch }
                    delay(minOf(4_000L, 500L * misses))
                } catch (_: org.json.JSONException) { finish("lost"); return@launch }
            }
        }
    }
    private fun say(kind: String, payload: JSONObject) { letters.trySend(JSONObject().put("kind", kind).put("payload", payload)) }
    /** Candidates come in a crowd: they travel together and in order. */
    private suspend fun post() {
        while (true) {
            val items = JSONArray().put(letters.receive())
            delay(if (items.getJSONObject(0).optString("kind") == "ice") 60 else 10)
            while (items.length() < 30) items.put(letters.tryReceive().getOrNull() ?: break)
            for (attempt in 0..4) try { wire.post("/calls", body("action" to "signal", "id" to id, "device" to CallCenter.device(app), "items" to items)); break }
                catch (error: WireError) { if (over || !error.offline && error.status != 429) break; delay(400L * (attempt + 1)) }
        }
    }
    private suspend fun start() {
        begun = true
        sound.ringback(false)
        CallCenter.patch { if (phase == CallPhase.DIALING || phase == CallPhase.INCOMING) copy(phase = CallPhase.CONNECTING) else this }
        if (mine && !written) try { offer(false) } catch (_: IOException) { finish("lost") }
    }

    // ---------- the connection ----------

    private fun build(): PeerConnection = pc ?: run {
        val config = PeerConnection.RTCConfiguration(ice).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN; continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            // One path for everything, and the addresses are looked for before they are needed.
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE; rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE; iceCandidatePoolSize = 1 }
        (factory.createPeerConnection(config, Ears()) ?: throw IOException("peer")).also { pc = it }
    }
    private inner class Ears : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) = say("ice", JSONObject().put("candidate", candidate.sdp).put("sdpMid", candidate.sdpMid).put("sdpMLineIndex", candidate.sdpMLineIndex))
        override fun onTrack(transceiver: RtpTransceiver) { val track = transceiver.receiver.track(); if (track is VideoTrack) scope.launch { if (!over) there = track } }
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) { scope.launch { changed(state) } }
        override fun onSignalingChange(state: PeerConnection.SignalingState?) { }
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) { }
        override fun onIceConnectionReceivingChange(receiving: Boolean) { }
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) { }
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) { }
        override fun onAddStream(stream: MediaStream?) { }
        override fun onRemoveStream(stream: MediaStream?) { }
        override fun onDataChannel(channel: DataChannel?) { }
        override fun onRenegotiationNeeded() { }
    }
    private fun changed(state: PeerConnection.PeerConnectionState) {
        if (over) return
        when (state) {
            PeerConnection.PeerConnectionState.CONNECTED -> {
                restart?.cancel(); tries = 0
                tune(); care()
                val first = CallCenter.look?.since == 0L
                CallCenter.patch { copy(phase = CallPhase.TALKING, since = if (since == 0L) SystemClock.elapsedRealtime() else since) }
                if (first) { Buzz.done(app); CallService.start(app) }
            }
            PeerConnection.PeerConnectionState.DISCONNECTED -> { CallCenter.patch { copy(phase = CallPhase.WEAK) }; again(2_500) }
            PeerConnection.PeerConnectionState.FAILED -> { CallCenter.patch { copy(phase = CallPhase.WEAK) }; again(0) }
            else -> { }
        }
    }
    /** Another way to the other side. Only the caller proposes it, so the two never argue. */
    private fun again(after: Long) {
        if (!mine || over) return
        restart?.cancel()
        restart = scope.launch {
            delay(after)
            while (isActive && !over && ++tries <= 8) {
                try { offer(true) } catch (_: IOException) { }
                delay(6_000L + 2_000L * tries)
            }
        }
    }
    /** The voice goes first, the picture takes what is left. */
    private fun tune() {
        for (part in pc?.transceivers.orEmpty()) try {
            val shape = part.sender.parameters
            val first = shape.encodings.firstOrNull() ?: continue
            if (part.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) { first.bitratePriority = 4.0; first.networkPriority = 3 }
            else { first.maxBitrateBps = 1_600_000; first.maxFramerate = 30; first.active = !thin; shape.degradationPreference = RtpParameters.DegradationPreference.BALANCED }
            part.sender.parameters = shape
        } catch (_: RuntimeException) { }
    }
    /** When the net cannot carry the picture, it only spoils the voice: the picture waits until there is enough room again. */
    private fun care() {
        if (caring != null) return
        caring = scope.launch {
            var poor = 0; var fine = 0
            while (isActive && !over) {
                delay(2_500)
                val peer = pc ?: return@launch
                if (peer.connectionState() != PeerConnection.PeerConnectionState.CONNECTED || here == null && !thin) continue
                val room = suspendCancellableCoroutine<Double?> { wait -> peer.getStats { report -> if (wait.isActive) wait.resume(report.statsMap.values.firstOrNull { it.type == "candidate-pair" && it.members["nominated"] == true && it.members["availableOutgoingBitrate"] is Number }?.let { (it.members["availableOutgoingBitrate"] as Number).toDouble() }) } } ?: continue
                if (room < 110_000) { poor++; fine = 0 } else { fine++; poor = 0 }
                if (!thin && poor >= 3 || thin && fine >= 4) { thin = !thin; poor = 0; fine = 0; tune(); if (thin) app.toast(tr("Слабая сеть: видео на паузе, голос остаётся", "Weak network: the picture is paused, the voice stays", "Желі әлсіз: бейне тоқтады, дауыс қалды")) }
            }
        }
    }
    private fun both() = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
    private suspend fun offer(again: Boolean) {
        val peer = build()
        if (!again) {
            peer.addTransceiver(voice, both())
            // A picture is always agreed on, so a camera can be turned on later without a new agreement.
            val now = here
            if (now != null) peer.addTransceiver(now, both()) else peer.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, both())
        }
        val letter = write { peer.createOffer(it, MediaConstraints().apply { if (again) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true")) }) }
        set { peer.setLocalDescription(it, letter) }
        say("offer", JSONObject().put("type", "offer").put("sdp", letter.description).also { row -> proof.write(true, letter.description)?.let { row.put(it.first, it.second) } })
        written = true
        if (!again) tell()
    }
    private suspend fun take(kind: String, payload: JSONObject) {
        if (over) return
        when (kind) {
            "media" -> CallCenter.patch { copy(peerCamera = payload.optBoolean("camera"), peerMicrophone = payload.optBoolean("microphone", true)) }
            "ice" -> {
                val candidate = IceCandidate(payload.text("sdpMid"), payload.optInt("sdpMLineIndex"), payload.optString("candidate"))
                val peer = build()
                if (peer.remoteDescription != null) peer.addIceCandidate(candidate) else early += candidate
            }
            "proof" -> proof.open(payload.optString("nonce"))
            "offer", "answer" -> {
                val peer = build()
                set { peer.setRemoteDescription(it, SessionDescription(if (kind == "offer") SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER, payload.optString("sdp"))) }
                for (candidate in early) peer.addIceCandidate(candidate)
                early.clear()
                val word = proof.read(kind == "offer", payload.optString("sdp"), payload.optString(if (kind == "offer") "commit" else "nonce"))
                if (kind == "answer") { if (word != null) say("proof", JSONObject().put("nonce", word)); return }
                for (part in peer.transceivers) {
                    part.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
                    part.sender.setTrack(if (part.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) voice else here, false)
                }
                val letter = write { peer.createAnswer(it, MediaConstraints()) }
                set { peer.setLocalDescription(it, letter) }
                say("answer", JSONObject().put("type", "answer").put("sdp", letter.description).also { row -> proof.write(false, letter.description)?.let { row.put(it.first, it.second) } })
                tell()
            }
        }
    }
    private fun tell() { val now = CallCenter.look; say("media", JSONObject().put("camera", now?.camera == true).put("microphone", now?.microphone != false)) }
    private suspend fun write(ask: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { wait -> ask(object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) { if (wait.isActive) wait.resume(description) }
        override fun onCreateFailure(error: String?) { if (wait.isActive) wait.resumeWithException(IOException(error)) }
        override fun onSetSuccess() { }
        override fun onSetFailure(error: String?) { }
    }) }
    private suspend fun set(ask: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { wait -> ask(object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription?) { }
        override fun onCreateFailure(error: String?) { }
        override fun onSetSuccess() { if (wait.isActive) wait.resume(Unit) }
        override fun onSetFailure(error: String?) { if (wait.isActive) wait.resumeWithException(IOException(error)) }
    }) }

    // ---------- buttons ----------

    fun microphone(on: Boolean) { voice.setEnabled(on); CallCenter.patch { copy(microphone = on) }; if (begun) tell() }
    fun loud(on: Boolean) { sound.loud(on); CallCenter.patch { copy(loud = on) } }
    fun camera(on: Boolean) {
        if (over) return
        if (on && lens == null) {
            val eyes = Camera2Enumerator(app)
            val names = try { eyes.deviceNames } catch (_: RuntimeException) { emptyArray<String>() }
            val name = names.firstOrNull { eyes.isFrontFacing(it) } ?: names.firstOrNull()
            if (name == null) { app.toast(tr("Камера не найдена", "No camera found", "Камера табылмады")); CallCenter.patch { copy(camera = false) }; return }
            try {
                val room = SurfaceTextureHelper.create("vv-lens", egl.eglBaseContext)
                val made = factory.createVideoSource(false)
                val eye = eyes.createCapturer(name, null)
                eye.initialize(room, app, made.capturerObserver)
                eye.startCapture(1280, 720, 30)
                helper = room; film = made; lens = eye
                here = factory.createVideoTrack("vv-film", made)
                CallCenter.patch { copy(front = eyes.isFrontFacing(name)) }
            } catch (_: RuntimeException) { dark(); app.toast(tr("Камера занята другим приложением", "Another app uses the camera", "Камераны басқа қолданба пайдалануда")) }
        } else if (!on) dark()
        CallCenter.patch { copy(camera = here != null) }
        pc?.transceivers?.firstOrNull { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }?.sender?.setTrack(here, false)
        tune()
        if (begun) tell()
        if (on && here != null) CallService.start(app)
    }
    fun turn() { lens?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler { override fun onCameraSwitchDone(front: Boolean) { scope.launch { CallCenter.patch { copy(front = front) } } }; override fun onCameraSwitchError(error: String?) { } }) }
    private fun dark() {
        pc?.transceivers?.firstOrNull { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }?.sender?.setTrack(null, false)
        val track = here
        here = null
        try { lens?.stopCapture() } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        lens?.dispose(); lens = null
        // The screen lets the picture go first.
        scope.launch { delay(120); track?.dispose() }
        film?.let { old -> scope.launch { delay(160); old.dispose() } }; film = null
        helper?.dispose(); helper = null
    }

    fun finish(reason: String) {
        if (over) return
        over = true
        posting?.cancel(); restart?.cancel(); caring?.cancel()
        try { net?.unregisterNetworkCallback(roads) } catch (_: RuntimeException) { }
        sound.end()
        dark()
        there = null
        CallCenter.over(app, reason)
        val peer = pc
        pc = null
        following?.cancel()
        scope.launch {
            delay(260)
            peer?.dispose()
            voice.dispose(); source.dispose(); factory.dispose(); device.release(); egl.release()
        }
    }
}

/** Where the voice goes: the ear, the speaker or a headset. Puts everything back afterwards. */
internal class CallSound(private val app: Context) {
    private val audio = app.getSystemService(AudioManager::class.java)
    private var before = AudioManager.MODE_NORMAL
    private var focus: AudioFocusRequest? = null
    private var tone: ToneGenerator? = null
    private var near: PowerManager.WakeLock? = null

    fun begin(video: Boolean) {
        val manager = audio ?: return
        if (manager.mode != AudioManager.MODE_IN_COMMUNICATION) before = manager.mode
        if (Build.VERSION.SDK_INT >= 26) focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build().also { manager.requestAudioFocus(it) }
        else @Suppress("DEPRECATION") manager.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        loud(video)
    }
    private fun headset(): AudioDeviceInfo? = if (Build.VERSION.SDK_INT < 31) null else audio?.availableCommunicationDevices?.firstOrNull { it.type in setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET) }
    fun loud(on: Boolean) {
        val manager = audio ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val all = manager.availableCommunicationDevices
                val to = if (on) all.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } else headset() ?: all.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                if (to != null) manager.setCommunicationDevice(to)
            } else @Suppress("DEPRECATION") { manager.isSpeakerphoneOn = on }
        } catch (_: RuntimeException) { }
        // At the ear the screen goes dark, so a cheek presses nothing.
        val power = app.getSystemService(PowerManager::class.java) ?: return
        if (on || headset() != null) near?.takeIf { it.isHeld }?.release()
        else if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) { val lock = near ?: power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "vvvion:call").apply { setReferenceCounted(false) }.also { near = it }; if (!lock.isHeld) lock.acquire(3 * 60 * 60 * 1000L) }
    }
    fun ringback(on: Boolean) {
        tone?.release(); tone = null
        if (on) try { tone = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70).apply { startTone(ToneGenerator.TONE_SUP_RINGTONE) } } catch (_: RuntimeException) { }
    }
    fun end() {
        ringback(false)
        near?.takeIf { it.isHeld }?.release()
        val manager = audio ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) manager.clearCommunicationDevice() else @Suppress("DEPRECATION") { manager.isSpeakerphoneOn = false }
            manager.mode = before
            if (Build.VERSION.SDK_INT >= 26) focus?.let(manager::abandonAudioFocusRequest) else @Suppress("DEPRECATION") manager.abandonAudioFocus(null)
        } catch (_: RuntimeException) { }
    }
}
