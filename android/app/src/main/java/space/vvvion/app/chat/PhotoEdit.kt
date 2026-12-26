package space.vvvion.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.exifinterface.media.ExifInterface
import com.canhub.cropper.CropImageOptions
import com.canhub.cropper.CropImageView
import ja.burhanrashid52.photoeditor.OnPhotoEditorListener
import ja.burhanrashid52.photoeditor.PhotoEditor
import ja.burhanrashid52.photoeditor.PhotoEditorView
import ja.burhanrashid52.photoeditor.TextStyleBuilder
import ja.burhanrashid52.photoeditor.ViewType
import ja.burhanrashid52.photoeditor.shape.ShapeBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** What to edit: a file of the app, for a round face or for anything else. The answer is a new file, or null. */
internal data class PhotoTask(val file: File, val face: Boolean)
internal class PhotoContract : ActivityResultContract<PhotoTask, File?>() {
    override fun createIntent(context: Context, input: PhotoTask) = Intent(context, PhotoActivity::class.java).putExtra("file", input.file.path).putExtra("face", input.face)
    override fun parseResult(resultCode: Int, intent: Intent?) = if (resultCode == Activity.RESULT_OK) intent?.getStringExtra("file")?.let(::File)?.takeIf { it.isFile } else null
}
internal fun editable(mime: String) = mime == "image/jpeg" || mime == "image/png" || mime == "image/webp" || mime == "image/heic" || mime == "image/heif"

/** The photo upright and not larger than needed. */
internal fun readPhoto(file: File, most: Int): Bitmap? = try {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, size)
    var step = 1
    while (maxOf(size.outWidth, size.outHeight) / (step * 2) >= most) step *= 2
    val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = step })
    if (raw == null) null else {
        val exif = ExifInterface(file.path)
        val fit = minOf(1f, most.toFloat() / maxOf(raw.width, raw.height))
        val turn = Matrix().apply { if (exif.isFlipped) postScale(-1f, 1f); postRotate(exif.rotationDegrees.toFloat()); postScale(fit, fit) }
        if (turn.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, turn, true)
    }
} catch (_: IOException) { null } catch (_: OutOfMemoryError) { null } catch (_: IllegalArgumentException) { null }

private const val MOST = 2560
private val INKS = listOf(Color.White, Color(0xFF141417), Color(0xFFE5484D), Color(0xFFF5A524), Color(0xFFF6D860), Color(0xFF30A46C), Color(0xFF3E8EF7), Color(0xFFC4B5E8), Color(0xFFE86BA8))

/** Cuts, colours, draws and writes on a photo. Cutting is CanHub's cropper, drawing and texts are PhotoEditor; both are open libraries. */
class PhotoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only files the app has put into its own cache.
        val file = File(intent.getStringExtra("file").orEmpty())
        if (!file.canonicalPath.startsWith(cacheDir.canonicalPath + File.separator) || !file.isFile) { finish(); return }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
        onBackPressedDispatcher.addCallback(this) { finish() }
        setContentView(ComposeView(this).apply { setContent {
            ChatTheme(ChatPalette.Dark, null, OfflineWire) { Editor(file, intent.getBooleanExtra("face", false), ::finish) { ready -> setResult(Activity.RESULT_OK, Intent().putExtra("file", ready.path)); finish() } }
        } })
    }
}

private class Paper(context: Context, val base: Bitmap, onText: (View, String, Int) -> Unit) {
    val view = PhotoEditorView(context).apply { source.setImageBitmap(base); setBackgroundColor(android.graphics.Color.TRANSPARENT) }
    val editor: PhotoEditor = PhotoEditor.Builder(context, view).setPinchTextScalable(true).build().apply {
        setOnPhotoEditorListener(object : OnPhotoEditorListener {
            override fun onEditTextChangeListener(rootView: View, text: String, colorCode: Int) = onText(rootView, text, colorCode)
            override fun onAddViewListener(viewType: ViewType, numberOfAddedViews: Int) { }
            override fun onRemoveViewListener(viewType: ViewType, numberOfAddedViews: Int) { }
            override fun onStartViewChangeListener(viewType: ViewType) { }
            override fun onStopViewChangeListener(viewType: ViewType) { }
            override fun onTouchSourceImage(event: android.view.MotionEvent) { }
        })
    }
    /** The photo with everything on it, in its own size and not in the size of the screen. */
    fun flat(filter: FloatArray): Bitmap {
        editor.clearHelperBox()
        val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(base, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(filter) })
        if (view.width > 0 && !editor.isCacheEmpty) {
            view.source.visibility = View.INVISIBLE
            canvas.scale(base.width.toFloat() / view.width, base.height.toFloat() / view.height)
            view.draw(canvas)
            view.source.visibility = View.VISIBLE
        }
        return out
    }
}

@Composable
private fun Editor(file: File, face: Boolean, onClose: () -> Unit, onDone: (File) -> Unit) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("crop") }
    var base by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var look by remember { mutableStateOf(Look.NONE) }
    var tune by remember { mutableStateOf(Tune()) }
    var shape by remember { mutableStateOf(if (face) 1 to 1 else null) }
    var ink by remember { mutableStateOf(INKS[2]) }
    var thick by remember { mutableFloatStateOf(16f) }
    var writing by remember { mutableStateOf<Pair<View?, String>?>(null) }
    val crop = remember { CropImageView(context).apply {
        setImageCropOptions(CropImageOptions(fixAspectRatio = face, cropShape = if (face) CropImageView.CropShape.OVAL else CropImageView.CropShape.RECTANGLE, guidelines = CropImageView.Guidelines.ON_TOUCH, showProgressBar = false,
            borderCornerThickness = context.resources.displayMetrics.density * 4, borderCornerLength = context.resources.displayMetrics.density * 22, borderCornerOffset = 0f, borderLineThickness = context.resources.displayMetrics.density * 1.5f, backgroundColor = android.graphics.Color.argb(170, 12, 12, 14)))
    } }
    var paper by remember { mutableStateOf<Paper?>(null) }
    LaunchedEffect(file) { val read = withContext(Dispatchers.IO) { readPhoto(file, if (face) 1280 else MOST) }; if (read == null) failed = true else { base = read; crop.setImageBitmap(read) } }
    fun go(next: String) {
        if (next == tab || base == null) return
        if (tab == "crop") {
            val cut = crop.getCroppedImage() ?: return
            base = cut
            paper = Paper(context, cut) { view, text, _ -> writing = view to text }
        } else if (next == "crop") {
            // Drawings and texts become part of the photo; the colours stay adjustable.
            paper?.let { base = it.flat(lookMatrix(Look.NONE, Tune())) }
            crop.setImageBitmap(base)
            paper = null
        }
        paper?.editor?.setBrushDrawingMode(next == "draw")
        tab = next
    }
    LaunchedEffect(tab, ink, thick, paper) { if (tab == "draw") paper?.editor?.run { setBrushDrawingMode(true); setShape(ShapeBuilder().withShapeSize(thick).withShapeColor(ink.toArgb())) } }
    LaunchedEffect(look, tune, paper) { paper?.view?.source?.colorFilter = ColorMatrixColorFilter(lookMatrix(look, tune)) }
    fun save() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val sheet = paper
                val whole = if (sheet != null) sheet.flat(lookMatrix(look, tune)) else crop.getCroppedImage()?.let { cut -> if (look == Look.NONE && tune.same) cut else Paper(context, cut) { _, _, _ -> }.flat(lookMatrix(look, tune)) }
                if (whole == null) { busy = false; return@launch }
                val ready = withContext(Dispatchers.IO) {
                    val png = !face && file.extension.equals("png", true)
                    File(ChatFiles.folder(context, "out"), "${System.nanoTime()}-photo.${if (png) "png" else "jpg"}").also { target -> target.outputStream().use { whole.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it) } }
                }
                Buzz.done(context)
                onDone(ready)
            } catch (_: IOException) { busy = false; context.toast(tr("Не удалось сохранить фото", "Could not save the photo", "Фото сақталмады")) }
            catch (_: OutOfMemoryError) { busy = false; context.toast(tr("Не хватает памяти. Выберите фото поменьше", "Not enough memory. Choose a smaller photo", "Жад жетпейді. Кішірек фото таңдаңыз")) }
        }
    }
    Column(Modifier.fillMaxSize().tapBuzz(context).background(p.bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IsleButton(Icons.Close, tr("Закрыть без сохранения", "Close without saving", "Сақтамай жабу"), onClose)
            Text(tr("Редактор фото", "Photo editor", "Фото редакторы"), Modifier.weight(1f).padding(start = 6.dp), fontWeight = FontWeight.SemiBold)
            if (tab == "draw" || tab == "text") IsleButton(Lucide.Undo, tr("Отменить последнее", "Undo", "Соңғысын болдырмау"), { paper?.editor?.undo() })
            MainButton(tr("Готово", "Done", "Дайын"), enabled = base != null && !busy) { save() }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(12.dp), Alignment.Center) {
            val now = base
            val sheet = paper
            when {
                failed -> Hint(tr("Фото не открылось", "The photo did not open", "Фото ашылмады"), tr("Файл повреждён или это не фотография.", "The file is damaged or it is not a photo.", "Файл бүлінген немесе фото емес."))
                now == null -> Spinner(40.dp)
                tab == "crop" -> AndroidView({ crop }, Modifier.fillMaxSize())
                sheet != null -> {
                    val ratio = now.width.toFloat() / now.height
                    val wide = maxWidth.value / maxHeight.value > ratio
                    key(sheet) { AndroidView({ sheet.view }, if (wide) Modifier.fillMaxHeight().aspectRatio(ratio, true) else Modifier.fillMaxWidth().aspectRatio(ratio)) }
                }
            }
            if (busy) Box(Modifier.fillMaxSize().background(p.bg.copy(alpha = .6f)), Alignment.Center) { Spinner(40.dp) }
        }
        val row = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 12.dp)
        when (tab) {
            "crop" -> Row(row, Arrangement.spacedBy(8.dp)) {
                Chip(tr("Повернуть", "Rotate", "Бұру")) { crop.rotateImage(90) }
                Chip(tr("Отразить", "Flip", "Айналдыру")) { crop.flipImageHorizontally() }
                if (!face) for ((name, value) in listOf(tr("Свободно", "Free", "Еркін") to null, "1:1" to (1 to 1), "4:5" to (4 to 5), "3:4" to (3 to 4), "16:9" to (16 to 9), "9:16" to (9 to 16)))
                    Chip(name, shape == value) { shape = value; if (value == null) crop.clearAspectRatio() else crop.setAspectRatio(value.first, value.second) }
            }
            "looks" -> {
                val small = remember(base) { base?.let { val k = 180f / maxOf(it.width, it.height); Bitmap.createScaledBitmap(it, maxOf(1, (it.width * k).toInt()), maxOf(1, (it.height * k).toInt()), true).asImageBitmap() } }
                Row(row, Arrangement.spacedBy(8.dp)) { for (item in Look.entries) Column(Modifier.clip(RoundedCornerShape(16.dp)).background(if (look == item) p.tint else Color.Transparent).border(1.dp, if (look == item) p.accent else Color.Transparent, RoundedCornerShape(16.dp)).clickable(role = Role.RadioButton) { look = item }.semantics { selected = look == item }.padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (small != null) Image(small, null, Modifier.size(74.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(ColorMatrix(lookMatrix(item, Tune()))))
                    Text(item.title, Modifier.padding(top = 5.dp), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
                } }
            }
            "tune" -> Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 6.dp)) {
                Slide(tr("Яркость", "Brightness", "Жарықтық"), tune.light) { tune = tune.copy(light = it) }
                Slide(tr("Контраст", "Contrast", "Контраст"), tune.contrast) { tune = tune.copy(contrast = it) }
                Slide(tr("Цвет", "Colour", "Түс"), tune.colour) { tune = tune.copy(colour = it) }
                Slide(tr("Теплота", "Warmth", "Жылылық"), tune.warmth) { tune = tune.copy(warmth = it) }
            }
            else -> Column {
                if (tab == "draw") Row(Modifier.padding(horizontal = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Text(tr("Толщина", "Width", "Қалыңдық"), fontSize = 13.5.sp)
                    Slider(thick, { thick = it }, Modifier.weight(1f), valueRange = 5f..60f, colors = SliderDefaults.colors(p.accent, p.accent, inactiveTrackColor = p.line))
                }
                Row(row, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    if (tab == "text") Chip(tr("Добавить текст", "Add text", "Мәтін қосу"), true) { writing = null to "" }
                    for (color in INKS) Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.RadioButton) { ink = color }.semantics { selected = ink == color; contentDescription = tr("Цвет", "Colour", "Түс") }, Alignment.Center) { Box(Modifier.size(if (ink == color) 36.dp else 28.dp).clip(CircleShape).background(color).border(2.dp, if (ink == color) p.accent else p.line, CircleShape)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp).isle(p, RoundedCornerShape(28.dp)).padding(5.dp), Arrangement.SpaceBetween) {
            for ((id, icon, name) in listOf(Triple("crop", Lucide.Crop, tr("Обрезка", "Crop", "Қию")), Triple("looks", Lucide.Wand, tr("Эффекты", "Effects", "Эффект")), Triple("tune", Lucide.Sliders, tr("Цвет", "Colour", "Түс")), Triple("draw", Icons.Edit, tr("Рисунок", "Draw", "Сурет")), Triple("text", Lucide.Letters, tr("Текст", "Text", "Мәтін")))) {
                if (face && (id == "draw" || id == "text")) continue
                val on = tab == id
                Column(Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(24.dp)).background(if (on) p.tint else Color.Transparent).clickable(role = Role.Tab) { go(id); if (id == "text" && paper?.editor?.isCacheEmpty == true) writing = null to "" }.semantics { selected = on }, Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Glyph(icon, 20.dp, if (on) p.fg else p.muted); Text(name, color = if (on) p.fg else p.muted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                }
            }
        }
    }
    writing?.let { (view, first) ->
        var text by remember(view) { mutableStateOf(first) }
        Sheet(tr("Текст на фото", "Text on the photo", "Фотодағы мәтін"), { writing = null }) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(16.dp)).padding(14.dp)) { Field(text, { text = it.take(300) }, tr("Напишите что-нибудь", "Write something", "Бірдеңе жазыңыз"), Modifier.fillMaxWidth(), lines = 5) }
            MainButton(tr("Готово", "Done", "Дайын"), Modifier.padding(top = 12.dp).fillMaxWidth(), text.isNotBlank()) {
                val style = TextStyleBuilder().apply { withTextColor(ink.toArgb()); withTextSize(34f); withTextStyle(android.graphics.Typeface.BOLD) }
                paper?.editor?.run { if (view == null) addText(text.trim(), style) else editText(view, text.trim(), style) }
                writing = null
            }
        }
    }
}
@Composable
private fun Chip(text: String, on: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(if (on) p.accent else p.soft).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(horizontal = 16.dp), Alignment.Center) { Text(text, color = if (on) p.accentFg else p.fg, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}
@Composable
private fun Slide(name: String, value: Int, onChange: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.height(42.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(name, Modifier.width(84.dp), fontSize = 13.5.sp, maxLines = 1)
        Slider(value.toFloat(), { onChange(Math.round(it)) }, Modifier.weight(1f), valueRange = -100f..100f, colors = SliderDefaults.colors(p.accent, p.accent, inactiveTrackColor = p.line))
        Text("$value", Modifier.width(36.dp), color = p.muted, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
