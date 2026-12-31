package space.vvvion.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.util.UUID

/** The screen under a dialog: there the context is only a wrapper. */
internal tailrec fun Context.screen(): ComponentActivity? = when (this) { is ComponentActivity -> this; is ContextWrapper -> baseContext.screen(); else -> null }
/** Asks another screen or Android for something and gives the answer to [onResult]. */
@Composable
internal fun <I, O> rememberAsk(contract: ActivityResultContract<I, O>, onResult: (O) -> Unit): (I) -> Unit {
    val screen = LocalContext.current.screen()
    val back = rememberUpdatedState(onResult)
    val key = remember { "ask-" + UUID.randomUUID() }
    val door = remember { arrayOfNulls<ActivityResultLauncher<I>>(1) }
    DisposableEffect(screen) {
        door[0] = screen?.activityResultRegistry?.register(key, contract) { back.value(it) }
        onDispose { door[0]?.unregister(); door[0] = null }
    }
    return { door[0]?.launch(it) }
}

/** Only so many things leave in one message. */
internal const val ATTACH_MOST = 10

/**
 * Everything that can be put into a message: the photos of the phone, files, vubles, a place, a post of one's own and a friend.
 * [onStage]: what was chosen goes to [SendStage], where it is looked at and gets its words.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachPanel(people: PeopleStore, store: RoomStore, first: String = "photo", onClose: () -> Unit, onAsk: () -> Unit, onStage: (List<Picked>) -> Unit) {
    val p = LocalPalette.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember { mutableStateOf(first) }
    var up by remember { mutableStateOf(false) }
    val chosen = remember { mutableStateListOf<Snap>() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val part by animateFloatAsState(if (up || tab != "photo") .9f else .64f, Motion.lively(), label = "panel")
    fun take(uris: List<Uri>) { if (busy) return; busy = true; scope.launch {
        val ready = uris.take(ATTACH_MOST).mapNotNull { uri -> ChatFiles.take(context, uri) }
        if (ready.size < minOf(uris.size, ATTACH_MOST)) context.toast(tr("Файл не читается", "The file cannot be read", "Файл оқылмайды"))
        if (uris.size > ATTACH_MOST) context.toast(tr("За раз можно отправить 10 файлов", "10 files can go at once", "Бірден 10 файл жіберуге болады"))
        busy = false
        if (ready.isNotEmpty()) onStage(ready)
    } }
    ModalBottomSheet(onClose, sheetState = state, containerColor = p.bg, contentColor = p.fg, scrimColor = Color.Black.copy(alpha = .5f), shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), contentWindowInsets = { WindowInsets(0) }) {
        Box(Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * part).dp).tapBuzz(context).navigationBarsPadding().imePadding()) {
            when (tab) {
                "photo" -> PhotoTab(chosen, { up = it }, ::take)
                "file" -> FileTab(store, onClose, ::take)
                "money" -> MoneyTab(store, onClose)
                "place" -> PlaceTab(store, onClose)
                "post" -> PostTab(store, onClose)
                else -> ContactTab(people, store, onClose)
            }
            if (busy) Box(Modifier.fillMaxSize().background(p.bg.copy(alpha = .6f)).clickable(enabled = false) { }, Alignment.Center) { Spinner(36.dp) }
            Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (chosen.isNotEmpty() && tab == "photo") Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    IsleButton(Icons.Close, tr("Снять выбор", "Clear the choice", "Таңдауды алып тастау"), { chosen.clear() })
                    MainButton(tr("Далее", "Next", "Әрі қарай") + ": ${chosen.size}", Modifier.weight(1f), !busy) { take(chosen.map { it.uri }) }
                } else Row(Modifier.fillMaxWidth().isle(p, RoundedCornerShape(26.dp)).horizontalScroll(rememberScrollState()).padding(5.dp), Arrangement.spacedBy(2.dp)) {
                    @Composable fun door(key: String, icon: ImageVector, words: String, run: () -> Unit = { tab = key }) {
                        val on = tab == key
                        // The open one is always in sight.
                        val near = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                        LaunchedEffect(on) { if (on) near.bringIntoView() }
                        Column(Modifier.bringIntoViewRequester(near).widthIn(min = 66.dp).clip(RoundedCornerShape(21.dp)).background(if (on) p.tint else Color.Transparent).clickable(role = Role.Tab, onClick = run).semantics { selected = on }.padding(horizontal = 7.dp, vertical = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                            Glyph(icon, 21.dp, if (on) p.accentText else p.muted)
                            Text(words, color = if (on) p.accentText else p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                        }
                    }
                    door("photo", Icons.Image, tr("Галерея", "Gallery", "Галерея"))
                    door("file", Icons.File, tr("Файл", "File", "Файл"))
                    if (!store.room.saved) door("money", Lucide.Bank, tr("Вубли", "Vubles", "Вубль"))
                    door("place", Lucide.Pin, tr("Геопозиция", "Location", "Орын"))
                    door("post", Icons.News, tr("Статья", "Post", "Мақала"))
                    door("contact", Lucide.Person, tr("Контакт", "Contact", "Контакт"))
                    door("ask", Icons.Spark, tr("Спросить ИИ", "Ask AI", "ЖИ-ден сұрау"), onAsk)
                }
            }
        }
    }
}
private val UNDER = 104.dp

// ---------- photos ----------

@Composable
private fun PhotoTab(chosen: MutableList<Snap>, onUp: (Boolean) -> Unit, onTake: (List<Uri>) -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    var sight by remember { mutableStateOf(Gallery.sight(context)) }
    var turn by remember { mutableIntStateOf(0) }
    val all by produceState<List<Snap>?>(null, sight, turn) { value = if (sight == Sight.NONE) emptyList() else Gallery.read(context) }
    var album by remember { mutableStateOf<Long?>(null) }
    var albums by remember { mutableStateOf(false) }
    // New photos and a wider permission are seen on the way back.
    DisposableEffect(Unit) {
        val life = context.screen()?.lifecycle
        val seen = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) { sight = Gallery.sight(context); turn++ } }
        life?.addObserver(seen)
        onDispose { life?.removeObserver(seen) }
    }
    val ask = rememberAsk(ActivityResultContracts.RequestMultiplePermissions()) { answer ->
        sight = Gallery.sight(context); turn++
        // Android does not ask any more: only its settings can allow it.
        if (sight == Sight.NONE && answer.isNotEmpty() && context.screen()?.shouldShowRequestPermissionRationale(Gallery.wanted[0]) == false) try { AppLock.errand(); context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))) } catch (_: android.content.ActivityNotFoundException) { }
    }
    val camera = rememberAsk(ActivityResultContracts.StartActivityForResult()) { result -> if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let { onTake(listOf(it)) } }
    val rows = remember(all, album) { all.orEmpty().filter { album == null || it.album == album } }
    val grid = rememberLazyGridState()
    val high by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 60 } }
    LaunchedEffect(high) { onUp(high) }
    LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(start = 3.dp, end = 3.dp, bottom = UNDER), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
            Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 5.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val name = album?.let { id -> all?.firstOrNull { it.album == id }?.albumName }
                Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable(all?.isNotEmpty() == true, role = Role.Button) { albums = true }.heightIn(min = 44.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Text(name ?: tr("Недавние", "Recent", "Соңғылар"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1); Glyph(Icons.Down, 17.dp, p.muted)
                }
                Text(tr("Из другого приложения", "From another app", "Басқа қолданбадан"), Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { host.pickPhotos(onTake) }.padding(horizontal = 10.dp, vertical = 12.dp), color = p.accentText, fontSize = 14.sp)
            }
        }
        if (sight != Sight.ALL) item(span = { GridItemSpan(maxLineSpan) }, key = "ask") {
            Column(Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(20.dp)).background(p.soft).padding(16.dp), Arrangement.spacedBy(10.dp)) {
                Text(if (sight == Sight.NONE) tr("Разрешите доступ к фото, и вся галерея будет здесь", "Allow access to photos, and the whole gallery will be here", "Фотоларға рұқсат беріңіз, сонда бүкіл галерея осында болады") else tr("Видны только выбранные фото", "Only the photos you chose are here", "Тек таңдалған фотолар көрінеді"), lineHeight = 21.sp)
                MainButton(if (sight == Sight.NONE) tr("Открыть галерею", "Show the gallery", "Галереяны ашу") else tr("Показать остальные", "Show the others", "Қалғандарын көрсету"), Modifier.fillMaxWidth()) { AppLock.errand(); ask(Gallery.wanted) }
            }
        }
        item(key = "camera") { Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(p.tint).clickable(role = Role.Button) { camera(Intent(context, CameraActivity::class.java)) }.semantics { contentDescription = tr("Снять", "Take a photo", "Түсіру") }, Alignment.Center) { Glyph(Icons.CameraShot, 30.dp, p.accentText) } }
        items(rows, key = { it.id }, contentType = { "snap" }) { snap ->
            val at = chosen.indexOfFirst { it.id == snap.id }
            fun turnOn() { if (at >= 0) chosen.removeAt(at) else if (chosen.size < ATTACH_MOST) chosen += snap else context.toast(tr("За раз можно отправить 10 файлов", "10 files can go at once", "Бірден 10 файл жіберуге болады")) }
            Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Image, onClickLabel = tr("Открыть в редакторе", "Open in the editor", "Өңдегіште ашу")) { if (chosen.isEmpty()) onTake(listOf(snap.uri)) else turnOn() }) {
                SnapArt(snap, Modifier.fillMaxSize().padding(if (at >= 0) 7.dp else 0.dp).clip(RoundedCornerShape(if (at >= 0) 12.dp else 0.dp)))
                if (snap.video) Text(duration(snap.seconds), Modifier.align(Alignment.BottomStart).padding(5.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 7.dp), color = Color.White, fontSize = 12.sp, lineHeight = 17.sp)
                Box(Modifier.align(Alignment.TopEnd).size(44.dp).clickable(role = Role.Checkbox, onClick = ::turnOn).semantics { selected = at >= 0; contentDescription = tr("Выбрать", "Select", "Таңдау") }.padding(8.dp), Alignment.TopEnd) {
                    Box(Modifier.size(25.dp).clip(CircleShape).background(if (at >= 0) p.accent else Color.Black.copy(alpha = .28f)).border(1.7.dp, Color.White, CircleShape), Alignment.Center) { if (at >= 0) Text("${at + 1}", color = p.accentFg, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        if (all == null) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { Spinner() } }
    }
    if (albums) Sheet(tr("Альбомы", "Albums", "Альбомдар"), { albums = false }) {
        val groups = remember(all) { all.orEmpty().groupBy { it.album }.values.sortedByDescending { it.size } }
        ActionRow(Icons.Image, tr("Недавние", "Recent", "Соңғылар"), note = "${all.orEmpty().size}") { album = null; albums = false }
        for (group in groups) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { album = group[0].album; albums = false }.padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            SnapArt(group[0], Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
            Text(group[0].albumName.ifEmpty { tr("Без названия", "Untitled", "Атаусыз") }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${group.size}", color = p.muted, fontSize = 14.sp)
        }
    }
}

// ---------- files ----------

@Composable
private fun FileTab(store: RoomStore, onClose: () -> Unit, onTake: (List<Uri>) -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    var shelf by remember { mutableStateOf("disk") }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val chosen = remember { mutableStateListOf<Pair<String, Source>>() }
    val kept by produceState<List<Source>?>(null, shelf) { value = null; failed = false; try { value = store.sources(shelf) } catch (_: WireError) { failed = true } }
    fun send() { if (busy) return; busy = true; store.scope.launch {
        // One after another: they come in the order they were chosen.
        for (one in chosen.toList()) { val trouble = store.give(UUID.randomUUID().toString(), "action" to "place", "source" to one.first, "id" to one.second.id); if (trouble != null) { context.toast(trouble.message.orEmpty()); break }; chosen -= one }
        busy = false
        if (chosen.isEmpty()) onClose()
    } }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp)) {
        PlateRow(Lucide.Device, tr("С телефона", "From the phone", "Телефоннан"), tr("До 10 файлов, каждый до 200 МБ", "Up to 10 files, 200 MB each", "10 файлға дейін, әрқайсысы 200 МБ-қа дейін")) { host.pickFiles(onTake) }
        Text(tr("Из хранилища VVVion", "From the storage of VVVion", "VVVion қоймасынан"), Modifier.padding(start = 4.dp, top = 4.dp), fontWeight = FontWeight.SemiBold)
        SlidingTabs(listOf("disk" to tr("Диск", "Disk", "Диск"), "mega" to tr("Мегадиск", "Megadisk", "Мегадиск")), shelf, Modifier.fillMaxWidth()) { shelf = it }
        SearchField(query, { query = it }, tr("Название файла", "File name", "Файл атауы"))
        val rows = kept?.filter { query.isBlank() || it.title.contains(query.trim(), true) }
        when {
            failed -> Hint(null, tr("Список не загрузился", "The list did not load", "Тізім жүктелмеді"))
            rows == null -> Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { Spinner() }
            rows.isEmpty() -> Hint(null, tr("Здесь пока пусто", "Nothing here yet", "Мұнда әзірге бос"))
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = UNDER + if (chosen.isEmpty()) 0.dp else 60.dp)) { items(rows, key = { it.id }) { row ->
                val on = chosen.any { it.second.id == row.id }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (on) p.tint else Color.Transparent).clickable(role = Role.Checkbox) { if (on) chosen.removeAll { it.second.id == row.id } else if (chosen.size < ATTACH_MOST) chosen += shelf to row else context.toast(tr("За раз можно отправить 10 файлов", "10 files can go at once", "Бірден 10 файл жіберуге болады")) }.semantics { selected = on }.padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    FileMark(row.title, row.mime)
                    Column(Modifier.weight(1f)) { Text(row.title, maxLines = 1, overflow = TextOverflow.MiddleEllipsis); if (row.bytes > 0) Text(sizeText(row.bytes), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
                    Tick(on)
                }
            } }
        }
    }
    if (chosen.isNotEmpty()) Box(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, bottom = UNDER - 6.dp), Alignment.BottomCenter) { MainButton(if (busy) tr("Отправляю…", "Sending…", "Жіберудемін…") else tr("Отправить", "Send", "Жіберу") + ": ${chosen.size}", Modifier.fillMaxWidth(), !busy) { send() } }
}
@Composable
private fun Tick(on: Boolean) {
    val p = LocalPalette.current
    Box(Modifier.size(24.dp).clip(CircleShape).background(if (on) p.accent else Color.Transparent).border(1.6.dp, if (on) p.accent else p.faint, CircleShape), Alignment.Center) { if (on) Glyph(Icons.Check, 14.dp, p.accentFg) }
}

// ---------- vubles ----------

@Composable
private fun MoneyTab(store: RoomStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var balance by remember { mutableStateOf<Long?>(null) }
    var sum by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var who by remember { mutableStateOf<Person?>(null) }
    var members by remember { mutableStateOf<List<Person>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    // The same transfer asked again after a lost answer is not made twice.
    val key = remember(sum, note, who) { UUID.randomUUID().toString() }
    LaunchedEffect(Unit) { try { balance = store.wire.get("/bank").optLong("balance") } catch (_: WireError) { }; if (store.room.group) try { members = store.members().filter { it.id != store.meId } } catch (_: WireError) { } }
    val amount = sum.toLongOrNull() ?: 0
    val short = balance?.let { amount > it } == true
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = UNDER), Arrangement.spacedBy(10.dp)) {
        Text(if (store.room.group) tr("Кому перевести", "Who gets it", "Кімге аудару") else tr("Перевод: ", "To ", "Аударым: ") + store.room.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        for (one in members) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (who?.id == one.id) p.tint else p.soft).clickable(role = Role.RadioButton) { who = one }.padding(9.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Face(one.name, one.image, 38.dp, id = one.id); Text(one.name, Modifier.weight(1f), maxLines = 1); Tick(who?.id == one.id) }
        Line(tr("Сколько вублей", "How many vubles", "Қанша вубль"), sum, "0", KeyboardType.Number) { next -> sum = next.filter(Char::isDigit).trimStart('0').take(9) }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (some in listOf(50, 100, 500, 1000, 5000)) CoinText(coins(some.toLong()), Modifier.clip(CircleShape).background(p.soft).clickable(role = Role.Button) { sum = "$some" }.padding(horizontal = 15.dp, vertical = 11.dp), fontSize = 15.sp) }
        Line(tr("Сообщение к переводу", "A note", "Аударымға хабар"), note, tr("Можно оставить пустым", "May stay empty", "Бос қалдыруға болады")) { note = it.take(140) }
        balance?.let { CoinText((if (short) tr("Не хватает. На счёте ", "Not enough. You have ", "Жетпейді. Шотта ") else tr("На счёте ", "You have ", "Шотта ")) + coins(it), color = if (short) p.danger else p.muted, fontSize = 15.sp) }
        MainButton(if (busy) tr("Перевожу…", "Sending…", "Аударудамын…") else tr("Перевести", "Send", "Аудару") + if (amount > 0) " " + coins(amount) else "", Modifier.fillMaxWidth(), !busy && amount > 0 && !short && (!store.room.group || who != null || members.size == 1)) {
            busy = true
            store.scope.launch {
                val trouble = store.give(key, "action" to "money", "amount" to amount, "note" to note.trim(), "toId" to who?.id)
                busy = false
                if (trouble == null) { Buzz.done(context); onClose() } else { Buzz.fail(context); context.toast(trouble.message.orEmpty()) }
            }
        }
    }
}

// ---------- a place ----------

@Composable
private fun PlaceTab(store: RoomStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kept = remember { context.getSharedPreferences("app", android.content.Context.MODE_PRIVATE) }
    val spot = remember { MapSpot(kept.getFloat("mapLat", 43.238f).toDouble(), kept.getFloat("mapLon", 76.945f).toDouble(), if (kept.contains("mapLat")) 14f else 4f) }
    var looking by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val key = remember { UUID.randomUUID().toString() }
    fun find() { if (looking) return; looking = true; scope.launch { val here = WhereAmI.now(context); looking = false; if (here != null) spot.go(here.latitude, here.longitude) else context.toast(tr("Место не определилось. Включите геолокацию или подвиньте карту", "The place was not found. Turn on location or move the map", "Орын анықталмады. Геолокацияны қосыңыз немесе картаны жылжытыңыз")) } }
    val ask = rememberAsk(ActivityResultContracts.RequestMultiplePermissions()) { if (WhereAmI.allowed(context)) find() else context.toast(tr("Без разрешения можно выбрать место на карте", "Without it, choose the place on the map", "Рұқсатсыз орынды картадан таңдауға болады")) }
    LaunchedEffect(Unit) { if (WhereAmI.allowed(context)) find() }
    LaunchedEffect(spot.x, spot.y) { kotlinx.coroutines.delay(700); name = WhereAmI.name(context, spot.lat, spot.lon) }
    Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = UNDER - 8.dp), Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp))) {
            MapView(spot, true, Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.CenterEnd).padding(10.dp), Arrangement.spacedBy(8.dp)) {
                IsleButton(Icons.Plus, tr("Ближе", "Zoom in", "Жақындату"), { spot.zoom = (spot.zoom + 1).coerceAtMost(19f) })
                IsleButton(Lucide.Minus, tr("Дальше", "Zoom out", "Алыстату"), { spot.zoom = (spot.zoom - 1).coerceAtLeast(3f) })
                IsleButton(Lucide.Plane, tr("Где я", "Where I am", "Мен қайдамын"), { if (WhereAmI.allowed(context)) find() else { AppLock.errand(); ask(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)) } })
            }
            if (looking) Box(Modifier.align(Alignment.TopCenter).padding(10.dp).isle(p, CircleShape).padding(10.dp)) { Spinner(20.dp) }
        }
        Text(name.ifEmpty { "%.5f, %.5f".format(java.util.Locale.ROOT, spot.lat, spot.lon) }, Modifier.padding(horizontal = 6.dp), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        MainButton(tr("Отправить это место", "Send this place", "Осы орынды жіберу"), Modifier.fillMaxWidth(), !busy) {
            busy = true
            kept.edit().putFloat("mapLat", spot.lat.toFloat()).putFloat("mapLon", spot.lon.toFloat()).apply()
            store.scope.launch { val trouble = store.give(key, "action" to "spot", "lat" to spot.lat, "lon" to spot.lon); busy = false; if (trouble == null) onClose() else context.toast(trouble.message.orEmpty()) }
        }
    }
}

// ---------- a post and a friend ----------

@Composable
private fun PostTab(store: RoomStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    val rows by produceState<List<Source>?>(null) { try { value = store.sources("mine") } catch (_: WireError) { failed = true } }
    val now = rows
    when {
        failed -> Hint(null, tr("Список не загрузился", "The list did not load", "Тізім жүктелмеді"))
        now == null -> Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { Spinner() }
        now.isEmpty() -> Hint(tr("У вас ещё нет записей", "You have no posts yet", "Сізде әлі жазба жоқ"), tr("Напишите что-нибудь в ленту, и этим можно будет поделиться здесь", "Write something in the feed, and you will be able to share it here", "Таспаға бірдеңе жазыңыз, сонда оны осында бөлісуге болады"))
        else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentPadding = PaddingValues(bottom = UNDER), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(tr("Мои записи", "My posts", "Менің жазбаларым"), Modifier.padding(start = 4.dp, bottom = 4.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
            items(now, key = { it.id }) { row -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.soft).clickable(busy.isEmpty(), role = Role.Button) {
                busy = row.id
                store.scope.launch { val trouble = store.give(UUID.randomUUID().toString(), "action" to "place", "source" to "post", "id" to row.id); busy = ""; if (trouble == null) onClose() else context.toast(trouble.message.orEmpty()) }
            }.padding(14.dp), Arrangement.spacedBy(4.dp)) {
                Text(row.title, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 21.sp)
                Text(if (busy == row.id) tr("Отправляю…", "Sending…", "Жіберудемін…") else serverTime(row.note).let { "${dayName(it)}, ${clock(it)}" }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
            } }
        }
    }
}
@Composable
private fun ContactTab(people: PeopleStore, store: RoomStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    val rows = people.friends.filter { query.isBlank() || it.name.contains(query.trim(), true) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp)) {
        Text(tr("Чьим контактом поделиться", "Whose contact to share", "Кімнің контактісімен бөлісу"), Modifier.padding(start = 4.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        SearchField(query, { query = it }, tr("Имя друга", "Name of a friend", "Дос аты"))
        if (rows.isEmpty()) Hint(null, if (people.friends.isEmpty()) tr("Здесь будут ваши друзья", "Your friends will be here", "Мұнда достарыңыз болады") else tr("Никого не нашлось", "Nobody found", "Ешкім табылмады"))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = UNDER)) { items(rows, key = { it.id }) { row ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(busy.isEmpty(), role = Role.Button) {
                busy = row.id
                store.scope.launch { val trouble = store.give(UUID.randomUUID().toString(), "action" to "contact", "personId" to row.id); busy = ""; if (trouble == null) onClose() else context.toast(trouble.message.orEmpty()) }
            }.padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Face(row.name, row.image, 46.dp, id = row.id); Text(row.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); if (busy == row.id) Spinner(20.dp) }
        } }
    }
}

// ---------- before it is sent ----------

/** What was chosen, big, with the editor, the words under it and the time. One photo comes here through the editor. */
@Composable
internal fun SendStage(files: List<Picked>, words: String, onWords: (String) -> Unit, onClose: () -> Unit, onLater: (suspend (List<Picked>, Long, (Float) -> Unit) -> Boolean)?, onSend: (List<Picked>) -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    var now by remember { mutableStateOf(files) }
    val pager = rememberPagerState { now.size }
    var timing by remember { mutableStateOf(false) }
    var going by remember { mutableStateOf<Float?>(null) }
    var film by remember { mutableStateOf<Picked?>(null) }
    fun edit(file: Picked, then: (Boolean) -> Unit = { }) = host.edit(file.file, false) { ready -> if (ready != null) now = now.map { if (it == file) edited(file, ready) else it }; then(ready != null) }
    // One photo opens in the editor at once; closing the editor leaves it as it was.
    LaunchedEffect(Unit) { files.singleOrNull()?.takeIf { editable(it.mime) }?.let { edit(it) } }
    Dialog({ if (going == null) onClose() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(p.bg).tapBuzz(context).safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                IsleButton(Icons.Close, tr("Не отправлять", "Do not send", "Жібермеу"), { if (going == null) onClose() })
                Text(if (now.size > 1) "${pager.currentPage + 1} / ${now.size}" else "", Modifier.weight(1f).padding(start = 6.dp), fontWeight = FontWeight.SemiBold)
                val at = now.getOrNull(pager.currentPage)
                if (now.size > 1 && at != null) IsleButton(Icons.Trash, tr("Убрать", "Remove", "Алып тастау"), { if (going == null) { at.file.delete(); now = now - at } })
                if (at != null && editable(at.mime)) IsleButton(Icons.Edit, tr("Обрезать, украсить, подписать", "Crop, draw and write", "Қию, безендіру, жазу"), { edit(at) })
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { now.getOrNull(it)?.file?.path ?: it }) { page ->
                val file = now.getOrNull(page) ?: return@HorizontalPager
                Box(Modifier.fillMaxSize().padding(12.dp), Alignment.Center) {
                    if (file.mime.startsWith("image/")) AsyncImage(file.file, file.name, LocalPictures.current ?: coil.Coil.imageLoader(context), Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit)
                    else if (file.mime.startsWith("video/")) ShotTile(ChatFile("stage-" + file.file.name, file.name, file.mime, file.size, file.file.path), Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)), null, false, { }, { }) { film = file }
                    else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(p.soft).padding(26.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                        FileMark(file.name, file.mime, 76.dp)
                        Text(file.name, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text(sizeText(file.size), color = p.muted, fontSize = 14.sp)
                    }
                }
            }
            TextLeft(words.length, TEXT_MAX)
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).isle(p, RoundedCornerShape(24.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Field(words, onWords, tr("Добавить подпись", "Add a caption", "Жазу қосу"), Modifier.weight(1f).padding(vertical = 12.dp), lines = 5) }
                if (going != null) Box(Modifier.size(48.dp), Alignment.Center) { androidx.compose.material3.CircularProgressIndicator({ going ?: 0f }, Modifier.size(34.dp), p.accent, 3.dp, p.hair) }
                else {
                    if (onLater != null) IsleButton(Lucide.Clock, tr("Отправить позже", "Send later", "Кейін жіберу"), { timing = true })
                    SendButton(Icons.Send, tr("Отправить", "Send", "Жіберу"), if (onLater == null) null else ({ timing = true })) { if (now.isNotEmpty() && words.trim().length <= TEXT_MAX) onSend(now) }
                }
            }
        }
        if (timing && onLater != null) TimeSheet(tr("Отправить позже", "Send later", "Кейін жіберу"), tr("Отправить", "Send", "Жіберу:"), null, { timing = false }) { at -> going = 0f; onLater(now, at) { going = it }.also { going = null; if (it) onClose() } }
        film?.let { file -> VideoScreen(ChatFile("stage-" + file.file.name, file.name, file.mime, file.size, file.file.path), { }) { film = null } }
    }
}
