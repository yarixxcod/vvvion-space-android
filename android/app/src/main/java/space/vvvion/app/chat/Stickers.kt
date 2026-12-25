package space.vvvion.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

internal data class StickerItem(val code: String, val url: String, val label: String)
internal data class StickerPack(val id: String, val title: String, val items: List<StickerItem>, val own: Boolean = false, val mine: Boolean = false, val added: Boolean = false, val author: String = "")
internal fun readPack(row: JSONObject) = StickerPack(row.optString("id"), row.optString("title"), row.optJSONArray("items").each { StickerItem(it.optString("code"), it.optString("url"), it.optString("label")) },
    row.optBoolean("own"), row.optBoolean("mine"), row.optBoolean("added"), row.optString("author"))

private var packs by mutableStateOf<List<StickerPack>?>(null)
private fun put(pack: StickerPack) { packs = packs.orEmpty().let { all -> if (all.any { it.id == pack.id }) all.map { if (it.id == pack.id) pack else it } else listOf(pack) + all } }
private suspend fun refreshPacks(wire: ChatWire): Boolean = try { packs = wire.get("/circle/stickers").optJSONArray("packs").each(::readPack).filter { it.own || it.items.isNotEmpty() }; true } catch (_: WireError) { false }

private const val STICKER_BYTES = 512 * 1024
/** PNG and WebP go as they are if they fit, so a moving sticker stays moving. Anything else becomes a WebP of up to 512 pixels. */
internal fun stickerBytes(file: File): Pair<ByteArray, String>? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, size)
    if (size.outWidth <= 0) return null
    val kind = size.outMimeType.orEmpty()
    val raw = if (file.length() <= STICKER_BYTES && (kind == "image/png" || kind == "image/webp")) file.readBytes() else null
    val moving = raw != null && kind == "image/webp" && raw.size > 21 && String(raw, 12, 4, Charsets.ISO_8859_1) == "VP8X" && raw[20].toInt() and 2 != 0
    if (raw != null && (moving || maxOf(size.outWidth, size.outHeight) <= 512)) return raw to kind
    var sample = 1
    while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= 512) sample *= 2
    val picture = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val scale = minOf(1f, 512f / maxOf(picture.width, picture.height))
    val small = if (scale < 1f) Bitmap.createScaledBitmap(picture, maxOf(1, (picture.width * scale).toInt()), maxOf(1, (picture.height * scale).toInt()), true) else picture
    var quality = 92
    while (quality > 30) {
        val out = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        small.compress(if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP, quality, out)
        if (out.size() <= STICKER_BYTES) return out.toByteArray() to "image/webp"
        quality -= 15
    }
    return null
}

/** The sheet of stickers: "+" makes a pack of one's own, as in Telegram. A model gets only the built-in ones. */
@Composable
internal fun StickerSheet(onClose: () -> Unit, ai: Boolean = false, onPick: (String, String) -> Unit) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    var failed by remember { mutableStateOf(false) }
    var at by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { failed = !refreshPacks(wire) && packs == null }
    Sheet(null, onClose, scroll = false) {
        val ready = packs?.filter { !ai || !it.own }
        if (ready == null) { if (failed) Hint(null, tr("Стикеры не загрузились", "The stickers did not load", "Стикерлер жүктелмеді")) else Box(Modifier.fillMaxWidth().height(260.dp), Alignment.Center) { Spinner() }; return@Sheet }
        val now = if (at == "+") null else ready.firstOrNull { it.id == at } ?: ready.firstOrNull()
        Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (!ai) Box(Modifier.size(42.dp).clip(CircleShape).background(if (at == "+") p.accent else p.soft).clickable(role = Role.Button) { at = "+" }.semantics { contentDescription = tr("Новый набор стикеров", "New sticker pack", "Жаңа стикер жинағы") }, Alignment.Center) { Glyph(Icons.Plus, 20.dp, if (at == "+") p.accentFg else p.fg) }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) { for (pack in ready) Pill(pack.title, pack == now) { at = pack.id } }
        }
        if (at == "+") NewPack { put(it); at = it.id } else if (now != null) PackGrid(now, now.mine, onPick)
    }
}

@Composable
private fun NewPack(onMade: (StickerPack) -> Unit) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().heightIn(min = 220.dp), Arrangement.spacedBy(12.dp)) {
        Text(tr("Свой набор", "Your own pack", "Өз жинағыңыз"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(tr("Назовите набор и добавьте картинки PNG или WebP. Другие фото приложение само превратит в стикеры.", "Name the pack and add PNG or WebP pictures. The app turns other photos into stickers itself.", "Жинаққа ат қойып, PNG не WebP суреттерін қосыңыз. Басқа фотоларды қолданба өзі стикерге айналдырады."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(24.dp)).padding(horizontal = 17.dp), verticalAlignment = Alignment.CenterVertically) { Field(name, { name = it.take(40) }, tr("Название набора", "Name of the pack", "Жинақ атауы"), Modifier.weight(1f)) }
        MainButton(tr("Создать", "Create", "Құру"), Modifier.fillMaxWidth(), name.isNotBlank() && !busy) { busy = true; scope.launch {
            try { wire.post("/circle/act", body("action" to "pack-new", "title" to name.trim())).optJSONObject("pack")?.let { onMade(readPack(it)) } } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = false }
        } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PackGrid(pack: StickerPack, edit: Boolean, onPick: (String, String) -> Unit) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    val host = LocalHost.current
    val pictures = LocalPictures.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var adding by remember(pack.id) { mutableStateOf<String?>(null) }
    var removing by remember(pack.id) { mutableStateOf(false) }
    var sure by remember(pack.id) { mutableStateOf(false) }
    fun add(uris: List<Uri>) { if (adding == null) scope.launch {
        try {
            uris.take(30).forEachIndexed { index, uri ->
                adding = "${index + 1} / ${minOf(30, uris.size)}"
                val file = ChatFiles.take(context, uri)
                val ready = file?.let { withContext(Dispatchers.IO) { stickerBytes(it.file).also { _ -> file.file.delete() } } }
                if (ready == null) context.toast(tr("Картинка не читается", "The picture cannot be read", "Сурет оқылмайды"))
                else wire.send("/circle/sticker?pack=${escape(pack.id)}", ready.first, ready.second).optJSONObject("pack")?.let { put(readPack(it)) }
            }
        } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { adding = null }
    } }
    fun change(vararg pairs: Pair<String, Any?>, done: () -> Unit) { scope.launch { try { wire.post("/circle/act", body("packId" to pack.id, *pairs)); done() } catch (error: WireError) { context.toast(error.message.orEmpty()) } } }
    LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(min = 180.dp, max = 330.dp)) {
        if (edit && pack.items.size < 120) item(key = "+") { Column(Modifier.aspectRatio(1f).padding(5.dp).clip(RoundedCornerShape(18.dp)).background(p.soft).border(1.5.dp, p.edge, RoundedCornerShape(18.dp)).clickable(adding == null, role = Role.Button) { host.pickPhotos(::add) }.semantics { contentDescription = tr("Добавить стикеры", "Add stickers", "Стикер қосу") }, Arrangement.Center, Alignment.CenterHorizontally) {
            if (adding != null) { Spinner(22.dp); Text(adding.orEmpty(), color = p.muted, fontSize = 11.sp) } else Glyph(Icons.Plus, 26.dp, p.accentText)
        } }
        items(pack.items, key = { it.code }) { item ->
            Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(16.dp)).combinedClickable(role = Role.Button, onLongClick = if (edit) { { haptic.performHapticFeedback(HapticFeedbackType.LongPress); removing = !removing } } else null) {
                if (removing) change("action" to "pack-drop-sticker", "stickerId" to item.code.removePrefix("u-")) { put(pack.copy(items = pack.items.filter { it.code != item.code })) } else onPick(item.code, item.url)
            }.padding(8.dp)) {
                if (pictures != null) AsyncImage(wire.picture(item.url), item.label, pictures, Modifier.fillMaxSize())
                if (removing) Box(Modifier.align(Alignment.TopEnd).size(24.dp).clip(CircleShape).background(p.danger), Alignment.Center) { Glyph(Icons.Close, 14.dp, p.bg) }
            }
        }
    }
    if (edit) {
        if (pack.items.isEmpty()) Text(tr("Набор пуст. Нажмите «+» и выберите картинки.", "The pack is empty. Tap “+” and choose pictures.", "Жинақ бос. «+» басып, суреттерді таңдаңыз."), Modifier.fillMaxWidth().padding(8.dp), color = p.muted, fontSize = 13.5.sp, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), Arrangement.spacedBy(6.dp)) {
            MainButton(tr("Из файлов", "From files", "Файлдардан"), enabled = adding == null, quiet = true) { host.pickFiles(::add) }
            if (pack.items.isNotEmpty()) MainButton(if (removing) tr("Готово", "Done", "Дайын") else tr("Убрать стикеры", "Remove stickers", "Стикерлерді алу"), quiet = true) { removing = !removing }
            MainButton(if (sure) tr("Точно удалить", "Delete for sure", "Иә, өшіру") else tr("Удалить набор", "Delete the pack", "Жинақты өшіру"), quiet = true) { if (sure) change("action" to "pack-delete") { packs = packs?.filter { it.id != pack.id } } else sure = true }
        }
    } else if (pack.own) MainButton(tr("Убрать набор", "Remove the pack", "Жинақты алып тастау"), Modifier.padding(top = 8.dp), quiet = true) { change("action" to "pack-remove") { packs = packs?.filter { it.id != pack.id } } }
}

/** A sticker of somebody else opens the pack it came from. */
@Composable
internal fun PackSheet(people: PeopleStore, code: String, onClose: () -> Unit) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    var pack by remember(code) { mutableStateOf<StickerPack?>(null) }
    var problem by remember(code) { mutableStateOf<String?>(null) }
    LaunchedEffect(code) { try { pack = wire.post("/circle/act", body("action" to "pack-of", "sticker" to code)).optJSONObject("pack")?.let(::readPack) } catch (error: WireError) { problem = error.message } }
    Sheet(pack?.title, onClose, scroll = false) {
        val now = pack
        if (now == null) { if (problem != null) Hint(null, problem) else Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { Spinner() }; return@Sheet }
        if (now.author.isNotEmpty()) Text(tr("Автор", "Author", "Авторы") + ": " + now.author, Modifier.padding(bottom = 8.dp), color = p.muted, fontSize = 13.5.sp)
        LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(max = 320.dp)) { items(now.items, key = { it.code }) { item -> Box(Modifier.aspectRatio(1f).padding(8.dp)) { if (pictures != null) AsyncImage(wire.picture(item.url), item.label, pictures, Modifier.fillMaxSize()) } } }
        if (!now.mine) MainButton(if (now.added) tr("Убрать набор", "Remove the pack", "Жинақты алып тастау") else tr("Добавить набор", "Add the pack", "Жинақты қосу"), Modifier.padding(top = 12.dp).fillMaxWidth(), !people.busy, quiet = now.added) {
            people.act("action" to if (now.added) "pack-remove" else "pack-add", "packId" to now.id) { refreshPacks(wire); onClose() }
        }
    }
}
