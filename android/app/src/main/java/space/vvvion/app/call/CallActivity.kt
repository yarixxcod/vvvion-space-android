package space.vvvion.app

import android.Manifest
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

/** The screen of a call. Also over the lock screen, and small in a corner while the person does something else. */
class CallActivity : ComponentActivity() {
    private var small by mutableStateOf(false)
    private var ask: (() -> Unit)? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = ask; ask = null
        if (may(Manifest.permission.RECORD_AUDIO)) next?.invoke()
        else { toast(tr("Без микрофона собеседник вас не услышит", "The other side cannot hear you without the microphone", "Микрофонсыз әңгімелесуші сізді естімейді")); CallCenter.hangUp(this); finish() }
    }
    private fun may(what: String) = checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A call may come before any chat was opened.
        FaceMarks.wake(this)
        CallCenter.revive(this, intent)
        if (CallCenter.look == null) { finish(); return }
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
        onBackPressedDispatcher.addCallback(this) { if (!shrink()) moveTaskToBack(true) }
        val pictures = coil.ImageLoader.Builder(this).apply { (CallCenter.wire(this@CallActivity) as? BackendWire)?.let { okHttpClient(it.pictures) } }.respectCacheHeaders(false).build()
        setContentView(ComposeView(this).apply { setContent { ChatTheme(ChatPalette.Dark, pictures, CallCenter.wire(this@CallActivity)) {
            val look = CallCenter.look
            LaunchedEffect(look == null) { if (look == null) finish() }
            if (look != null) CallScreen(look, small, { video -> take(video) }, { CallCenter.hangUp(this@CallActivity) }, ::camera) { if (!shrink()) moveTaskToBack(true) }
        } } })
        act(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); act(intent) }
    private fun act(intent: Intent) {
        val what = intent.getStringExtra(CallCenter.EXTRA)
        intent.removeExtra(CallCenter.EXTRA)
        when (what) { "dial" -> need(CallCenter.look?.camera == true) { CallCenter.begin(this) }; "answer" -> take(CallCenter.look?.call?.video == true) }
    }
    private fun need(video: Boolean, then: () -> Unit) {
        val missing = listOfNotNull(Manifest.permission.RECORD_AUDIO, if (video) Manifest.permission.CAMERA else null, if (Build.VERSION.SDK_INT >= 31) Manifest.permission.BLUETOOTH_CONNECT else null).filterNot(::may)
        if (missing.none { it != Manifest.permission.BLUETOOTH_CONNECT }) then() else { ask = then; permission.launch(missing.toTypedArray()) }
    }
    private fun take(video: Boolean) {
        // Answering from the lock screen: the talk goes on over it, nothing else of the phone opens.
        if (Build.VERSION.SDK_INT >= 26 && getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true && !may(Manifest.permission.RECORD_AUDIO)) getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        need(video) { CallCenter.answer(this, video && may(Manifest.permission.CAMERA)) }
    }
    private fun camera(on: Boolean) { if (!on || may(Manifest.permission.CAMERA)) CallCenter.line?.camera(on) else { ask = { if (may(Manifest.permission.CAMERA)) CallCenter.line?.camera(true) }; permission.launch(arrayOf(Manifest.permission.CAMERA)) } }

    private fun shrink(): Boolean {
        val now = CallCenter.look ?: return false
        if (Build.VERSION.SDK_INT < 26 || !packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) || !(now.peerCamera || now.camera) || now.phase != CallPhase.TALKING && now.phase != CallPhase.WEAK) return false
        return try { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4)).build()) } catch (_: RuntimeException) { false }
    }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); shrink() }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) { super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig); small = isInPictureInPictureMode }
}

private fun words(look: CallLook, now: Long): String = when (look.phase) {
    CallPhase.INCOMING -> if (look.call.video) tr("Входящий видеозвонок", "Incoming video call", "Кіріс бейнеқоңырау") else tr("Входящий звонок", "Incoming call", "Кіріс қоңырау")
    CallPhase.DIALING -> tr("Вызываю", "Ringing", "Шақырылуда")
    CallPhase.CONNECTING -> tr("Соединяю", "Connecting", "Байланыстырылуда")
    CallPhase.WEAK -> tr("Слабая связь", "Weak connection", "Байланыс әлсіз")
    CallPhase.TALKING -> callClock(now - look.since)
    CallPhase.OVER -> when (look.call.reason) {
        "declined" -> tr("Звонок отклонён", "Call declined", "Қоңырау қабылданбады"); "missed" -> tr("Нет ответа", "No answer", "Жауап жоқ"); "busy" -> tr("Занято", "Busy", "Бос емес"); "lost" -> tr("Связь прервалась", "Connection lost", "Байланыс үзілді")
        "elsewhere" -> tr("Ответили на другом устройстве", "Answered on another device", "Басқа құрылғыда жауап берілді"); "failed" -> tr("Звонок не начался", "The call did not start", "Қоңырау басталмады"); else -> tr("Звонок завершён", "Call ended", "Қоңырау аяқталды")
    }
}
internal fun callClock(ms: Long): String { val all = (ms / 1000).coerceAtLeast(0); val hours = all / 3600; return if (hours > 0) "%d:%02d:%02d".format(hours, all / 60 % 60, all % 60) else "%d:%02d".format(all / 60, all % 60) }

@Composable
internal fun CallScreen(look: CallLook, small: Boolean, onTake: (Boolean) -> Unit, onEnd: () -> Unit, onCamera: (Boolean) -> Unit, onShrink: () -> Unit) {
    val p = LocalPalette.current
    val pictures = LocalPictures.current
    val wire = LocalWire.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val line = CallCenter.line
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(500) } }
    val talking = look.phase == CallPhase.TALKING || look.phase == CallPhase.WEAK
    val film = line?.there?.takeIf { look.peerCamera && talking }
    val own = line?.here?.takeIf { look.camera }
    val name = look.call.peer.name.ifBlank { tr("Участник", "Member", "Қатысушы") }
    var tools by remember { mutableStateOf(true) }
    LaunchedEffect(film != null, tools, look.phase) { if (film != null && tools && talking) { delay(5_000); tools = false } else if (film == null) tools = true }
    // Before the talk the person sees themselves on the whole screen, as in a mirror.
    val mirror = film == null && own != null && !talking
    Box(Modifier.fillMaxSize().background(Color(0xFF0C0C0E)).then(if (film != null) Modifier.clickable(remember { MutableInteractionSource() }, null) { tools = !tools } else Modifier)) {
        val face = look.call.peer.image
        if (!face.isNullOrEmpty() && pictures != null && film == null && Build.VERSION.SDK_INT >= 31) AsyncImage(wire.picture(face), null, pictures, Modifier.fillMaxSize().blur(70.dp).graphicsLayer { alpha = .42f }, contentScale = ContentScale.Crop)
        else if (film == null) Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(p.wash.copy(alpha = .22f), Color.Transparent))))
        if (film != null && line != null) Film(film, line, false, false, Modifier.fillMaxSize()) else if (mirror && own != null && line != null) Film(own, line, look.front, false, Modifier.fillMaxSize())
        if (small) return@Box
        if (film != null || mirror) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .5f), .24f to Color.Transparent, .62f to Color.Transparent, 1f to Color.Black.copy(alpha = .66f))))
        Column(Modifier.fillMaxSize().tapBuzz(context).safeDrawingPadding()) {
            AnimatedVisibility(tools, enter = fadeIn(), exit = fadeOut()) { Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                if (look.phase != CallPhase.INCOMING && look.phase != CallPhase.OVER) Knob(Icons.ArrowDown, tr("Свернуть", "Minimise", "Жию"), Color.White.copy(alpha = .14f), 46, null, onClick = onShrink) else Spacer(Modifier.size(46.dp))
                if (film != null) Column(Modifier.weight(1f)) { Text(name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(words(look, now), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White.copy(alpha = .75f), fontSize = 13.sp, lineHeight = 17.sp) }
            } }
            // Over a video the pictures stand under the name and go away with the buttons.
            if (film != null) AnimatedVisibility(tools && talking, Modifier.align(Alignment.CenterHorizontally), enter = fadeIn(), exit = fadeOut()) { Signs(look) }
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp), Arrangement.spacedBy(16.dp, if (mirror) Alignment.Top else Alignment.CenterVertically), Alignment.CenterHorizontally) { if (film == null) {
                if (!mirror) Waves(look.phase == CallPhase.INCOMING || look.phase == CallPhase.DIALING) { Face(name, face, 136.dp, id = look.call.peer.id) }
                Text(name, color = Color.White, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(words(look, now), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White.copy(alpha = .78f), fontSize = 17.sp)
                if (talking) Signs(look)
                if (talking && !look.peerMicrophone) Text(tr("Собеседник выключил микрофон", "The other side is muted", "Әңгімелесушінің микрофоны өшірулі"), color = Color.White.copy(alpha = .6f), fontSize = 14.sp)
            } }
            AnimatedVisibility(tools, enter = fadeIn(), exit = fadeOut()) { Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 26.dp)) {
                if (look.phase == CallPhase.INCOMING) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    Knob(Icons.Close, tr("Отклонить", "Decline", "Қабылдамау"), RED, 72, tr("Отклонить", "Decline", "Қабылдамау"), onClick = onEnd)
                    if (look.call.video) Knob(Lucide.Phone, tr("Ответить без видео", "Answer without video", "Бейнесіз жауап беру"), Color.White.copy(alpha = .16f), 72, tr("Без видео", "Voice only", "Бейнесіз")) { onTake(false) }
                    Knob(if (look.call.video) Lucide.Cam else Lucide.Phone, tr("Ответить", "Answer", "Жауап беру"), GREEN, 72, tr("Ответить", "Answer", "Жауап беру")) { onTake(look.call.video) }
                } else if (look.phase != CallPhase.OVER) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Switch(Lucide.Loud, tr("Динамик", "Speaker", "Динамик"), look.loud) { line?.loud(!look.loud) }
                    Switch(if (look.camera) Lucide.Cam else Lucide.CamOff, tr("Камера", "Camera", "Камера"), look.camera) { onCamera(!look.camera) }
                    if (look.camera) Switch(Icons.Again, tr("Повернуть", "Flip", "Бұру"), false) { line?.turn() }
                    Switch(if (look.microphone) Lucide.Mic else Lucide.MicOff, tr("Микрофон", "Microphone", "Микрофон"), look.microphone) { line?.microphone(!look.microphone) }
                    Knob(Lucide.Phone, tr("Завершить звонок", "End the call", "Қоңырауды аяқтау"), RED, 60, tr("Завершить", "End", "Аяқтау"), 135f, onEnd)
                }
            } }
        }
        if (own != null && line != null && !mirror && talking) Film(own, line, look.front, true, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(top = 66.dp, end = 14.dp).size(108.dp, 156.dp).clip(RoundedCornerShape(20.dp)))
    }
}
private val RED = Color(0xFFE5484D)
private val GREEN = Color(0xFF30A46C)

@Composable
private fun Film(track: VideoTrack, line: CallLine, mirror: Boolean, over: Boolean, modifier: Modifier) = key(track) {
    AndroidView({ context -> SurfaceViewRenderer(context).apply {
        if (over) setZOrderMediaOverlay(true)
        init(line.egl.eglBaseContext, null)
        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        setEnableHardwareScaler(true)
        track.addSink(this)
    } }, modifier, onRelease = { view -> try { track.removeSink(view) } catch (_: IllegalStateException) { }; view.release() }, update = { it.setMirror(mirror) })
}
/** Rings go out from the face while a phone somewhere is ringing. */
@Composable
private fun Waves(on: Boolean, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Box(contentAlignment = Alignment.Center) {
        if (on) { val beat = rememberInfiniteTransition(label = "call"); for (turn in 0..1) {
            val grow by beat.animateFloat(0f, 1f, infiniteRepeatable(tween(2_200, easing = LinearOutSlowInEasing), RepeatMode.Restart, StartOffset(turn * 1_100)), label = "ring")
            Box(Modifier.size(136.dp).graphicsLayer { val k = 1f + grow * .75f; scaleX = k; scaleY = k; alpha = (1f - grow) * .8f }.border(2.dp, p.accent, CircleShape))
        } }
        content()
    }
}
@Composable
private fun Knob(icon: ImageVector, label: String, color: Color, size: Int, under: String?, turn: Float = 0f, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(size.dp).springy(touch).clip(CircleShape).background(color).clickable(touch, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, (size * .38f).dp, Color.White, Modifier.graphicsLayer { rotationZ = turn }) }
        if (under != null) Text(under, color = Color.White.copy(alpha = .85f), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1)
    }
}
/** Four pictures that both sides see alike when nobody stands between them. A touch tells what to do with them. */
@Composable
private fun Signs(look: CallLook) {
    val signs = look.signs ?: return
    var told by remember { mutableStateOf(false) }
    Column(Modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = .34f)).clickable(role = Role.Button) { told = !told }.semantics(true) { }.padding(horizontal = 18.dp, vertical = 11.dp).widthIn(max = 300.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { for (one in signs) Text(one.sign, Modifier.semantics { contentDescription = one.name }, fontSize = 27.sp, lineHeight = 34.sp) }
        if (told) {
            Text(signs.joinToString(", ") { it.name }, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            Text(tr("Назовите их друг другу. Если совпали, вас никто не подслушивает. Если разные, положите трубку.", "Say them to each other. If they match, nobody listens in. If they differ, hang up.", "Оларды бір-біріңізге айтыңыз. Сәйкес болса, ешкім тыңдамайды. Әртүрлі болса, тұтқаны қойыңыз."), color = Color.White.copy(alpha = .8f), fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
        }
    }
}
/** White while it works, dim glass while it does not. */
@Composable
private fun Switch(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Column(Modifier.widthIn(min = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(60.dp).springy(touch).clip(CircleShape).background(if (on) Color(0xFFF4F2EE) else Color.White.copy(alpha = .15f)).clickable(touch, androidx.compose.material3.ripple(), role = Role.Switch, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, 23.dp, if (on) Color(0xFF141417) else Color.White) }
        Text(label, color = Color.White.copy(alpha = .85f), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1)
    }
}
