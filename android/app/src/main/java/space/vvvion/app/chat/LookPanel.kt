package space.vvvion.app

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Glass = Color.White.copy(alpha = .13f)
private const val WORDS = 600
/** A picture for the model: what is sent, and what is shown in the square. */
private class Pattern(val data: String, val view: ImageBitmap)

/** Under the pet, in place of the tray: a picture, words, and the looks it already has. The pet above changes while the model draws. */
@Composable
internal fun LookPanel(store: PetStore, kind: AiFaceKind, onFace: (AiFaceKind) -> Unit, onClose: () -> Unit) = Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(bottom = 12.dp), Arrangement.spacedBy(10.dp)) {
    val context = LocalContext.current
    val host = LocalHost.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf("") }
    var picture by remember { mutableStateOf<Pattern?>(null) }
    val drawing = store.drawing ?: store.now?.drawing
    val shelf = store.shelf
    LaunchedEffect(drawing == null) { if (drawing == null) store.loadShelf() }
    fun choose() = host.pickPhotos { uris -> uris.firstOrNull()?.let { uri -> scope.launch {
        val taken = withContext(Dispatchers.IO) { lookPicture(context, uri) }
        if (taken == null) context.toast(tr("Эту картинку открыть не удалось. Выберите другую", "This picture did not open. Choose another one", "Бұл сурет ашылмады. Басқасын таңдаңыз")) else picture = Pattern(taken.first, taken.second)
    } } }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Внешность", "Look", "Келбеті"), Modifier.weight(1f).semantics { heading() }, color = Color.White, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.size(46.dp).clip(CircleShape).background(Glass).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = tr("Назад к еде", "Back to the food", "Тағамға оралу") }, Alignment.Center) { Glyph(Icons.Close, 20.dp, Color.White) }
    }
    if (drawing != null) Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(min = 84.dp).clip(RoundedCornerShape(23.dp)).background(Glass).padding(horizontal = 18.dp, vertical = 12.dp).semantics(true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(15.dp), Alignment.CenterVertically) {
        Spinner(26.dp, Color.White)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            val ready = store.sketch?.size ?: 0
            Text(if (ready > 0) tr("Рисую. Деталей уже $ready", "Drawing. $ready details so far", "Салып жатырмын. Бөлшектер: $ready") else tr("Рассматриваю и придумываю", "Looking and thinking it up", "Қарап, ойлап жатырмын"), color = Color.White, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
            Text(tr("Обычно это меньше двух минут. Экран можно закрыть", "It usually takes less than two minutes. You may close the screen", "Әдетте екі минуттан аз. Экранды жабуға болады"), color = Color.White.copy(alpha = .76f), fontSize = 13.sp, lineHeight = 18.sp)
        }
    } else if (store.lookless) Text(tr("Менять внешность можно будет, когда сервер обновится", "The look can be changed when the server is updated", "Келбетін сервер жаңарғанда өзгертуге болады"), Modifier.padding(horizontal = 18.dp, vertical = 10.dp), color = Color.White.copy(alpha = .82f), fontSize = 15.sp, lineHeight = 21.sp)
    else {
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            val now = picture
            Box(Modifier.size(76.dp).clip(RoundedCornerShape(23.dp)).background(Glass).clickable(role = Role.Button) { if (now == null) choose() else picture = null }.semantics { contentDescription = if (now == null) tr("Добавить картинку", "Add a picture", "Сурет қосу") else tr("Убрать картинку", "Remove the picture", "Суретті алып тастау") }, Alignment.Center) {
                if (now == null) Glyph(Lucide.Photo, 26.dp, Color.White) else { Image(now.view, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(23.dp).clip(CircleShape).background(Color.Black.copy(alpha = .66f)), Alignment.Center) { Glyph(Icons.Close, 13.dp, Color.White) } }
            }
            BasicTextField(words, { words = it.take(WORDS) }, Modifier.weight(1f).heightIn(min = 76.dp, max = 120.dp).clip(RoundedCornerShape(23.dp)).background(Glass).padding(horizontal = 16.dp, vertical = 13.dp).semantics { contentDescription = tr("Каким он должен быть", "What it should be like", "Ол қандай болуы керек") },
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp, lineHeight = 22.sp), cursorBrush = SolidColor(Color.White), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorationBox = { inner -> Box { if (words.isEmpty()) Text(tr("Рыжий кот в очках и зелёном шарфе", "A ginger cat in glasses and a green scarf", "Көзілдірік пен жасыл шарф таққан жирен мысық"), color = Color.White.copy(alpha = .62f), fontSize = 16.sp, lineHeight = 22.sp); inner() } })
        }
        val empty = shelf != null && shelf.left < 1
        val ready = !empty && !store.busy && (picture != null || words.trim().length > 1)
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = if (ready) 1f else .13f)).clickable(ready, role = Role.Button) {
            focus.clearFocus(); scope.launch { if (store.draw(words.trim(), picture?.data.orEmpty())) { words = ""; picture = null } }
        }, Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { val ink = if (ready) Color(0xFF14151A) else Color.White.copy(alpha = .66f); Glyph(Icons.Spark, 19.dp, ink); Text(if (store.busy) tr("Отправляю…", "Sending…", "Жіберілуде…") else tr("Преобразить", "Transform", "Өзгерту"), color = ink, fontWeight = FontWeight.SemiBold) }
        Text(if (empty) tr("На сегодня превращения закончились: их ${shelf?.limit} за сутки", "No more transformations today: ${shelf?.limit} a day", "Бүгінгі өзгертулер бітті: тәулігіне ${shelf?.limit}")
            else tr("Картинка, описание или всё вместе.", "A picture, words or both.", "Сурет, сипаттама немесе екеуі де.") + if (shelf != null) tr(" Сегодня осталось ", " Left today: ", " Бүгін қалды: ") + shelf.left else "", Modifier.padding(horizontal = 18.dp).fillMaxWidth(), color = Color.White.copy(alpha = .76f), fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
    }
    val worn = store.now?.lookId.orEmpty()
    // The ready figures are all here, one touch away; the ones made by the person are in a row of their own.
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp)) { for (one in AiFaceKind.entries) {
        val on = worn.isEmpty() && one == kind
        Box(Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(19.dp)).background(Color.White.copy(alpha = if (on) .24f else .09f)).border(2.dp, if (on) Color.White else Color.Transparent, RoundedCornerShape(19.dp)).clickable(drawing == null && !store.busy, role = Role.RadioButton) { if (!on) onFace(one) }.semantics { selected = on; contentDescription = one.title }, Alignment.Center) { AiFace(one, FaceMood.CALM, 42.dp) }
    } }
    if (!shelf?.looks.isNullOrEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        for (one in shelf?.looks.orEmpty()) key(one.id) {
            Box {
                LookTile(remember(one) { Skin(kind, one.code) }, one.title.ifEmpty { tr("Без имени", "No name", "Атаусыз") }, worn == one.id, drawing == null) { if (worn != one.id) store.change("action" to "look-wear", "id" to one.id) }
                if (worn == one.id && drawing == null) Box(Modifier.align(Alignment.TopEnd).size(44.dp).clip(CircleShape).clickable(role = Role.Button) { scope.launch { if (store.act(false, "action" to "look-drop", "id" to one.id) != null) store.loadShelf() } }.semantics { contentDescription = tr("Удалить облик", "Delete the look", "Келбетті жою") }, Alignment.TopEnd) { Box(Modifier.padding(5.dp).size(27.dp).clip(CircleShape).background(Color.Black.copy(alpha = .62f)), Alignment.Center) { Glyph(Icons.Trash, 14.dp, Color.White) } }
            }
        }
    }
}
@Composable
private fun LookTile(skin: Skin, title: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) = Column(Modifier.width(88.dp).clip(RoundedCornerShape(23.dp)).background(Color.White.copy(alpha = if (on) .24f else .09f)).border(2.dp, if (on) Color.White else Color.Transparent, RoundedCornerShape(23.dp)).clickable(enabled, role = Role.RadioButton, onClick = onClick).semantics(true) { selected = on }.padding(horizontal = 6.dp, vertical = 9.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
    AiFace(skin, FaceMood.CALM, 56.dp)
    Text(title, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
/** Small enough to send and large enough for a model to see the markings of a cat. */
private fun lookPicture(context: android.content.Context, uri: android.net.Uri): Pair<String, ImageBitmap>? {
    if (context.contentResolver.getType(uri)?.startsWith("image/") == false) return null
    val file = java.io.File.createTempFile("look", null, context.cacheDir)
    return try {
        (context.contentResolver.openInputStream(uri) ?: return null).use { from -> file.outputStream().use { from.copyTo(it) } }
        val data = AiStore.smallPicture(file, 700_000, 896) ?: return null
        val bytes = Base64.decode(data.substringAfter(','), Base64.NO_WRAP)
        data to (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null).asImageBitmap()
    } catch (_: java.io.IOException) { null } catch (_: SecurityException) { null } catch (_: OutOfMemoryError) { null } finally { file.delete() }
}
