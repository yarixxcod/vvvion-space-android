package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** The stations of src/lib/radio/stations.ts. The sound goes from a station straight to the phone. */
internal class RadioStation(private val ru: String, private val en: String, private val kk: String, val stream: String) {
    val look get() = stationOf(stream)
    val about get() = tr(ru, en, kk)
    val song get() = Song(stream, stream, look?.name.orEmpty(), about, "")
}
private fun record(code: String) = "https://radiorecord.hostingradio.ru/${code}96.aacp"
internal val RADIO = listOf(
    RadioStation("Танцевальные хиты", "Dance hits", "Би хиттері", record("rr_main")), RadioStation("Фонк без пауз", "Non-stop phonk", "Үздіксіз фонк", record("phonk")),
    RadioStation("Спокойный фон для дел", "Calm beats to work to", "Жұмысқа баяу ырғақ", "https://ice1.somafm.com/groovesalad-128-mp3"), RadioStation("Мягкая электроника", "Soft electronic", "Жұмсақ электроника", record("chil")),
    RadioStation("Рок и альтернатива", "Rock and alternative", "Рок пен альтернатива", record("rock")), RadioStation("Хиты прошлых лет", "Hits of the past", "Өткен жылдар хиттері", record("gold")),
    RadioStation("Русские хиты", "Russian hits", "Орыс хиттері", record("russianhits")), RadioStation("Дип-хаус для вечера", "Deep house for the evening", "Кешке арналған дип-хаус", record("deep")),
    RadioStation("Вейпорвейв и сити-поп", "Vaporwave and city pop", "Вейпорвейв пен сити-поп", "https://radio.plaza.one/mp3"), RadioStation("Эмбиент для сна", "Ambient for sleep", "Ұйқыға арналған эмбиент", "https://ice1.somafm.com/dronezone-128-mp3"),
)

@Composable
internal fun SoundRoom(store: LeisureStore, low: Dp) {
    val host = LocalHost.current
    val music = LocalMusic.current
    val scope = rememberCoroutineScope()
    var part by store::sound
    var adding by remember { mutableStateOf(false) }
    var show by remember { mutableStateOf<PodcastShow?>(null) }
    var about by remember { mutableStateOf<Episode?>(null) }
    var artist by remember { mutableStateOf("") }
    var sleep by remember { mutableStateOf(false) }
    val catalog = store.catalog?.takeIf { it.total > 0 }
    val mine = store.mine?.takeIf { it.total > 0 || store.left > 0 }
    val online = store.online
    val tabs = listOfNotNull("all" to tr("Всё", "All", "Бәрі"), "music" to tr("Музыка", "Music", "Музыка"), "mine" to tr("Моя музыка", "My music", "Менің музыкам"), "radio" to tr("Радио", "Radio", "Радио"), "podcasts" to tr("Подкасты", "Podcasts", "Подкасттар"))
    fun wants(one: String) = part == "all" || part == one
    Refreshable({ store.loadSound() }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(top = 8.dp, bottom = low + 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "tabs") { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(7.dp)) { for ((id, name) in tabs) Chip(name, id == part) { part = id }; if (music != null) Chip(tr("Таймер сна", "Sleep timer", "Ұйқы таймері"), music.sleepAt != 0L, Lucide.Moon) { sleep = true } } }
            if (music != null) {
                if (part == "all" || part == "mine") item(key = "wave") { WaveCard(music) }
                if (part == "all" || part == "music") item(key = "dj") { DjCard(music) }
                if (part == "all" && music.recent.size > 1) item(key = "recent") { Strip(tr("Недавно слушали", "Listened recently", "Жақында тыңдалған"), music.recent, { it.id }) { song -> Disc(song.title, song.artist, song, music) { host.play(music.recent, music.recent.indexOf(song)) } } }
            }
            if (wants("music")) {
                item(key = "music") { CommonMusic(store, online, music, host, part == "all", { part = "music" }) { artist = it } }
                if (catalog != null) shelf(store, false, catalog, "", host, part == "all") { artist = it }
            }
            if (part == "mine" && music != null) own(music, host)
            if (music != null && (part == "all" || part == "mine")) {
                val lists = music.lists.filter { it.count > 0 && (part == "all" || !it.liked) }
                if (lists.isNotEmpty()) item(key = "my-lists") { Strip(tr("Мои плейлисты", "My playlists", "Плейлисттерім"), lists, { it.id }) { list -> Disc(listName(list), tracks(list.count), list.face, music, if (list.liked) Lucide.HeartFull else Lucide.Queue) { store.run { music.songsOf(list).takeIf { it.isNotEmpty() }?.let { host.play(it, 0) } } } } }
            }
            if (part == "mine" && mine != null) shelf(store, true, mine, tr("Из моего Хранилища", "From my Storage", "Менің Қоймамнан"), host) { artist = it }
            if (wants("radio")) {
                item(key = "radio-head") { Head(tr("Прямой эфир", "On air", "Тікелей эфир")) }
                if (part == "all") item(key = "radio") { LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { itemsIndexed(RADIO, key = { _, it -> it.stream }) { at, one -> StationCard(one, music, Modifier.width(150.dp)) { if (music?.song?.url == one.stream) music.toggle() else host.play(RADIO.map { it.song }, at) } } } }
                else items(RADIO.chunked(2), key = { it[0].stream }) { two -> Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) { for (one in two) StationCard(one, music, Modifier.weight(1f)) { if (music?.song?.url == one.stream) music.toggle() else host.play(RADIO.map { it.song }, RADIO.indexOf(one)) } } }
            }
            if (wants("podcasts")) podcasts(store, music, host, { adding = true }, { show = it }) { about = it }
        }
    }
    // The song that has just begun gets to the server a moment later.
    if (music != null) LaunchedEffect(music.song?.src) { if (music.recent.isNotEmpty()) kotlinx.coroutines.delay(1_800); music.loadRecent() }
    if (adding) FindShow(store) { adding = false }
    show?.let { ShowSheet(store, it, music, { one -> about = one }) { show = null } }
    about?.let { EpisodeSheet(store, it, music) { about = null } }
    if (artist.isNotEmpty() && music != null) ArtistSheet(music, artist, { host.open(it) }) { artist = "" }
    if (sleep && music != null) SleepSheet(music) { sleep = false }
}
/** The endless music: one press, and it goes on by itself. The colours move only while it plays, and only the picture is drawn again. */
@Composable
private fun WaveCard(music: MusicStore) {
    val on = MusicSync.wave && music.song != null
    val moving = on && music.playing
    val turn = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(moving) { while (moving && kotlinx.coroutines.currentCoroutineContext()[androidx.compose.ui.MotionDurationScale]?.scaleFactor != 0f) turn.animateTo(turn.value + 360f, androidx.compose.animation.core.tween(24_000, easing = androidx.compose.animation.core.LinearEasing)) }
    Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(176.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF17112B)).drawWithCache {
        val r = size.width * .62f
        fun glow(color: Long) = Brush.radialGradient(0f to Color(color), .45f to Color(color).copy(alpha = .5f), 1f to Color.Transparent, center = Offset.Zero, radius = r)
        val spots = listOf(Triple(glow(0xFFFF7A59), Offset(size.width * .62f, size.height * .1f), 1f), Triple(glow(0xFF8B5CF6), Offset(size.width * .12f, size.height * .2f), -1f), Triple(glow(0xFF22B8CF), Offset(size.width * .95f, size.height * .85f), 1f))
        onDrawBehind { for ((brush, at, way) in spots) { val a = Math.toRadians((turn.value * way + at.x).toDouble()); translate(at.x + (kotlin.math.cos(a) * r * .22).toFloat(), at.y + (kotlin.math.sin(a) * r * .22).toFloat()) { drawCircle(brush, r, Offset.Zero) } } }
    }.clickable(role = Role.Button) { music.ride() }.padding(18.dp)) {
        Row(Modifier.align(Alignment.BottomStart), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(Color.White), Alignment.Center) { if (music.starting || on && music.waiting) Spinner(26.dp, Color(0xFF17112B)) else MorphGlyph(if (moving) Lucide.PauseFull else Lucide.PlayFull, 23.dp, Color(0xFF17112B)) }
            Column(Modifier.weight(1f)) {
                Text(tr("Моя волна", "My wave", "Менің толқыным"), color = Color.White, fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.ExtraBold)
                val song = music.song
                Text(if (on && song != null) listOf(music.title(song), music.artist(song)).filter { it.isNotEmpty() }.joinToString(" · ") else tr("Музыка без конца по вашему вкусу", "Endless music to your taste", "Талғамыңызға сай шексіз музыка"), color = Color.White.copy(alpha = .9f), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
/** Any words about a mood or an occasion, and a model puts the songs together from what is here. */
@Composable
internal fun DjCard(music: MusicStore) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var wish by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var mix by remember { mutableStateOf<SongMix?>(null) }
    var kept by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun ask(words: String) {
        val clean = words.trim()
        if (clean.length < 2 || busy.isNotEmpty()) return
        busy = clean; focus.clearFocus()
        scope.launch { try { val next = music.mix(clean); mix = next; kept = false; wish = ""; if (next.songs.isNotEmpty()) host.play(next.songs, 0) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = "" } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        val hint = tr("ИИ-диджей: что поставить?", "AI DJ: what shall I play?", "ЖИ-диджей: не қояйын?")
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(54.dp).clip(CircleShape).background(p.elev).border(1.dp, p.line, CircleShape).padding(start = 18.dp, end = 5.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Glyph(Icons.Spark, 20.dp, p.accentText)
            androidx.compose.foundation.text.BasicTextField(wish, { wish = it.take(300) }, Modifier.weight(1f).semantics { contentDescription = hint }, enabled = busy.isEmpty(), textStyle = androidx.compose.ui.text.TextStyle(color = p.fg, fontSize = 16.sp), singleLine = true, cursorBrush = androidx.compose.ui.graphics.SolidColor(p.accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences, imeAction = androidx.compose.ui.text.input.ImeAction.Go), keyboardActions = androidx.compose.foundation.text.KeyboardActions { ask(wish) },
                decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (wish.isEmpty()) Text(busy.ifEmpty { hint }, color = p.muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } })
            val on = wish.trim().length > 1
            Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) p.accent else p.soft).clickable(enabled = on && busy.isEmpty(), role = Role.Button) { ask(wish) }.semantics { contentDescription = tr("Подобрать музыку", "Pick the music", "Музыка таңдау") }, Alignment.Center) { if (busy.isNotEmpty()) Spinner(20.dp) else Glyph(Icons.Up, 19.dp, if (on) p.accentFg else p.faint) }
        }
        val ready = mix
        if (ready == null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(7.dp)) {
            for (idea in listOf(tr("Спокойное на вечер", "Calm for the evening", "Кешке тыныш әндер"), tr("Для тренировки", "For a workout", "Жаттығуға"), tr("В дорогу", "For the road", "Жолға"), tr("Сосредоточиться", "To focus", "Зейін қоюға"), tr("Когда грустно", "When it is sad", "Көңілсіз кезде"))) Chip(idea, false) { ask(idea) }
        } else Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.soft).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 60.dp).clickable(role = Role.Button) { host.play(ready.songs, 0) }.padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Glyph(Lucide.PlayFull, 18.dp, p.accentText)
                Column { Text(ready.name, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(tracks(ready.songs.size), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
            }
            RoundButton(if (kept) Icons.Check else Lucide.ListAdd, tr("Сохранить как плейлист", "Save as a playlist", "Плейлист етіп сақтау"), { if (!kept) { kept = true; music.create(ready.name, ready.songs) { context.toast(tr("Плейлист сохранён", "Playlist saved", "Плейлист сақталды")) } } })
            RoundButton(Icons.Close, tr("Убрать подборку", "Remove the mix", "Таңдаманы алу"), { mix = null }, tint = p.muted)
        }
    }
}
/** A card with the cover of a song or, without one, an icon. */
@Composable
private fun Disc(name: String, note: String, face: Song?, music: MusicStore, icon: ImageVector = Lucide.Queue, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.width(118.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(bottom = 6.dp), Arrangement.spacedBy(7.dp)) {
        if (face != null) Cover(music, face, Modifier.size(118.dp), 18.dp, 28.dp) else Box(Modifier.size(118.dp).clip(RoundedCornerShape(18.dp)).background(p.tint), Alignment.Center) { Glyph(icon, 34.dp, p.accentText) }
        Text(name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(note, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun Head(text: String, side: (@Composable () -> Unit)? = null) = PartHead(text, Modifier.padding(horizontal = 16.dp), side)

@Composable
private fun StationCard(one: RadioStation, music: MusicStore?, modifier: Modifier, onClick: () -> Unit) {
    val look = one.look ?: return
    val on = music?.song?.url == one.stream
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(look.from), Color(look.to)))).clickable(role = Role.Button, onClick = onClick).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(look.mark, color = Color.White, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Black)
            Box(Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = .28f)), Alignment.Center) { if (on && music?.waiting == true) Spinner(20.dp, Color.White) else MorphGlyph(if (on && music?.playing == true) Icons.Pause else Icons.Play, 16.dp, Color.White) }
        }
        Column { Text(look.name, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(one.about, color = Color.White.copy(alpha = .84f), fontSize = 12.sp, lineHeight = 16.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

// ---------- the shelves of music ----------

/** [brief]: among the other sections only the playlists and what is new. */
private fun LazyListScope.shelf(store: LeisureStore, own: Boolean, shelf: MusicShelf, title: String, host: ChatHost, brief: Boolean = false, onArtist: (String) -> Unit) {
    val id = if (own) "own" else "site"
    if (title.isNotEmpty()) item(key = "$id-head") { Head(title) { Tag("${shelf.total}", LocalPalette.current.muted) } }
    if (!brief) item(key = "$id-tools") { ShelfTools(store, own) }
    if (own && store.left > 0) item(key = "$id-left") { Text(tr("Разбираю музыку: осталось ${store.left}", "Sorting the music: ${store.left} left", "Музыканы реттеудемін: ${store.left} қалды"), Modifier.padding(horizontal = 20.dp), color = LocalPalette.current.muted, fontSize = 14.sp) }
    if (shelf.lists.isNotEmpty()) item(key = "$id-lists") { Strip(tr("Плейлисты", "Playlists", "Плейлисттер"), shelf.lists, { it.id }) { list -> Disc(list.name, list.about.ifEmpty { tracks(list.count) }, list.cover, Lucide.Queue, false) { start(store, own, "list=" + list.id, host) } } }
    if (shelf.fresh.isNotEmpty()) { item(key = "$id-new") { Head(tr("Новое в VVVion", "New in VVVion", "VVVion жаңалығы")) }; itemsIndexed(shelf.fresh.take(6), key = { _, it -> "$id-new-" + it.src }) { at, song -> SongLine(song, shelf.fresh, at) } }
    if (brief) return
    if (shelf.faces.isNotEmpty()) item(key = "$id-faces") { Strip(tr("Исполнители", "Artists", "Орындаушылар"), shelf.faces, { it.key }) { one -> Disc(one.name, one.about.ifEmpty { tracks(one.count) }, one.image, Lucide.Person, true) { onArtist(one.name) } } }
    val mixes = shelf.mixes.filter { it.id != "day" }
    if (mixes.isNotEmpty()) item(key = "$id-mixes") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Head(tr("Собрано по жанрам", "Made by genre", "Жанр бойынша")); Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(7.dp)) { for (mix in mixes) Chip("${mix.name}  ${mix.count}", false, Icons.Play) { start(store, own, "mix=" + escape(mix.id), host) } } } }
    if (shelf.discs.isNotEmpty()) item(key = "$id-discs") { Strip(tr("Альбомы", "Albums", "Альбомдар"), shelf.discs, { it.key }) { one -> Album(one) { start(store, own, "album=" + escape(one.key), host) } } }
}
private fun tracks(count: Int) = tr("Треков: $count", "Tracks: $count", "Трек: $count")
private fun start(store: LeisureStore, own: Boolean, pick: String, host: ChatHost, mixed: Boolean = false, done: () -> Unit = {}) = store.run(done) { val songs = store.songs(own, pick); if (songs.isEmpty()) store.context.toast(tr("Здесь пока пусто", "Nothing here yet", "Мұнда әзірге бос")) else host.play(if (mixed) songs.shuffled() else songs, 0) }

/** All the music in one place: one search, one chart, then everything else. What is connected only adds to it and is not told apart. */
@Composable
private fun CommonMusic(store: LeisureStore, shelf: OnlineShelf?, music: MusicStore?, host: ChatHost, brief: Boolean, onWhole: () -> Unit, onArtist: (String) -> Unit) {
    val p = LocalPalette.current
    var find by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<Pair<String, OnlineFound>?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var whole by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val text = find.trim()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(text, Net.on) {
        trouble = null
        if (text.length < 2) { found = null; return@LaunchedEffect }
        kotlinx.coroutines.delay(400)
        try { found = text to store.findMusic(text) } catch (error: WireError) { trouble = error.message }
    }
    fun open(pick: String) = store.run({}) { val songs = store.onlineSongs(pick); if (songs.isEmpty()) store.context.toast(tr("Здесь пока пусто", "Nothing here yet", "Мұнда әзірге бос")) else host.play(songs, 0) }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        if (brief) Head(tr("Музыка", "Music", "Музыка")) { Chip(tr("Вся музыка", "All music", "Барлық музыка"), false) { onWhole() } }
        val hint = tr("Песня, исполнитель или альбом", "A song, an artist or an album", "Ән, орындаушы не альбом")
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(50.dp).clip(CircleShape).background(p.elev).border(1.dp, p.line, CircleShape).padding(start = 17.dp, end = 4.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            Glyph(Lucide.Find, 18.dp, p.muted)
            androidx.compose.foundation.text.BasicTextField(find, { find = it.take(100) }, Modifier.weight(1f).semantics { contentDescription = hint }, textStyle = androidx.compose.ui.text.TextStyle(color = p.fg, fontSize = 16.sp), singleLine = true, cursorBrush = androidx.compose.ui.graphics.SolidColor(p.accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { focus.clearFocus() }),
                decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (find.isEmpty()) Text(hint, color = p.muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } })
            if (text.length > 1 && found?.first != text && trouble == null) Spinner(20.dp)
            if (find.isNotEmpty()) RoundButton(Icons.Close, tr("Очистить поиск", "Clear the search", "Іздеуді тазалау"), { find = "" }, tint = p.muted)
        }
        trouble?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = p.danger, fontSize = 14.sp, lineHeight = 19.sp) }
        val answer = found?.second
        if (text.length > 1) {
            if (answer != null) {
                if (answer.artists.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(answer.artists, key = { it.first }) { (name, image) -> Disc(name, tr("Исполнитель", "Artist", "Орындаушы"), image, Lucide.Person, true) { focus.clearFocus(); onArtist(name) } } }
                Column { answer.songs.forEachIndexed { at, song -> SongLine(song, answer.songs, at) } }
                if (answer.artists.isEmpty() && answer.songs.isEmpty()) Text(tr("Ничего не нашлось", "Nothing found", "Ештеңе табылмады"), Modifier.padding(horizontal = 20.dp), color = p.muted, fontSize = 14.sp)
            }
            return@Column
        }
        if (shelf == null || shelf.chart.isEmpty()) store.chart?.takeIf { it.all.isNotEmpty() }?.let { Chart(it) }
        else {
            Head(tr("Чарт", "Chart", "Чарт"))
            Column { shelf.chart.take(if (whole) 100 else 6).forEachIndexed { at, song -> SongLine(song, shelf.chart, at) } }
            if (shelf.chart.size > 6) Row(Modifier.padding(horizontal = 16.dp)) { Chip(if (whole) tr("Свернуть чарт", "Fold the chart", "Чартты жию") else tr("Весь чарт: ", "The whole chart: ", "Бүкіл чарт: ") + shelf.chart.size, false) { whole = !whole } }
        }
        if (shelf != null && shelf.fresh.isNotEmpty()) Strip(tr("Новые альбомы", "New albums", "Жаңа альбомдар"), shelf.fresh, { it.id }) { one -> Disc(one.name, one.artist, one.image, Lucide.Queue, false) { open("album:" + one.id) } }
    }
}

/** Songs with a heart and those that lie on the phone. */
private fun LazyListScope.own(music: MusicStore, host: ChatHost) {
    item(key = "own-load") { LaunchedEffect(music.liked.size, music.lists.size, Net.on) { music.loadOwn() } }
    fun part(id: String, title: String, songs: List<Song>?, none: String, note: String) {
        item(key = "$id-head") { Head(title) { if (!songs.isNullOrEmpty()) Chip(tr("Смешать", "Shuffle", "Аралас"), false, Lucide.Shuffle) { host.play(songs.shuffled(), 0) } } }
        if (songs == null) item(key = "$id-wait") { Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { Spinner() } }
        else if (songs.isEmpty()) item(key = "$id-none") { Text(none, Modifier.padding(horizontal = 20.dp), color = LocalPalette.current.muted, fontSize = 14.sp, lineHeight = 20.sp) }
        else {
            itemsIndexed(songs.take(if (id in music.unfolded) 400 else 6), key = { _, it -> "$id-" + it.src }) { at, song -> SongLine(song, songs, at) }
            if (songs.size > 6) item(key = "$id-more") { Row(Modifier.padding(horizontal = 16.dp)) { Chip(if (id in music.unfolded) tr("Свернуть", "Show less", "Жию") else tr("Показать все: ", "Show all: ", "Бәрін көрсету: ") + songs.size, false) { music.unfold(id) } } }
            if (note.isNotEmpty()) item(key = "$id-note") { Text(note, Modifier.padding(horizontal = 20.dp), color = LocalPalette.current.muted, fontSize = 13.sp, lineHeight = 18.sp) }
        }
    }
    part("hearts", tr("Мне нравится", "Liked", "Ұнайтындар"), music.hearted, tr("Нажмите сердце в плеере, и песня появится здесь.", "Press the heart in the player and the song appears here.", "Плеердегі жүрекшені басыңыз, ән осында шығады."), "")
    part("kept", tr("Без сети", "Offline", "Желісіз"), music.kept, tr("Загруженные в VVVion песни, которые вы слушали, сохраняются здесь сами и играют без сети.", "Songs uploaded to VVVion that you have played are kept here by themselves and play without a network.", "VVVion-ға жүктелген, сіз тыңдаған әндер осында өзі сақталып, желісіз ойнайды."),
        tr("Сохраняются сами, когда вы их слушаете. Редкие уходят, если мало места.", "Kept by themselves as you listen. Rare ones leave when there is little room.", "Тыңдаған сайын өзі сақталады. Орын аз болса, сирек тыңдалатындары өшеді."))
}

/** What everybody listens to: the last seven days and all the time. */
@Composable
private fun Chart(chart: MusicChart) {
    val p = LocalPalette.current
    val host = LocalHost.current
    var week by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(chart.week.isNotEmpty()) }
    var whole by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val rows = if (week) chart.week else chart.all
    val songs = remember(rows) { rows.map { it.song } }
    Column(Modifier.fillMaxWidth()) {
        Head(tr("Чарт", "Chart", "Чарт")) { Chip(tr("Неделя", "Week", "Апта"), week) { week = true }; Chip(tr("Всё время", "All time", "Барлық уақыт"), !week) { week = false } }
        if (rows.isEmpty()) Hint(null, tr("На этой неделе ещё никто не слушал", "Nobody has listened this week yet", "Бұл аптада әлі ешкім тыңдаған жоқ"))
        rows.take(if (whole) 50 else 5).forEachIndexed { at, one -> Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.padding(start = 14.dp).width(34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${at + 1}", fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = if (at < 3) p.accentText else p.fg)
                if (week) { val move = one.move; Text(if (move == null) tr("нов.", "new", "жаңа") else if (move > 0) "▲$move" else if (move < 0) "▼${-move}" else "–", color = if (move == null) p.accentText else if (move > 0) p.ok else if (move < 0) p.danger else p.faint, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
            Box(Modifier.weight(1f)) { SongLine(one.song, songs, at, countText(one.plays)) }
        } }
        if (rows.size > 5) Box(Modifier.padding(start = 16.dp, top = 4.dp)) { Chip(if (whole) tr("Свернуть", "Show less", "Жию") else tr("Весь чарт: ${rows.size}", "The whole chart: ${rows.size}", "Бүкіл чарт: ${rows.size}"), false) { whole = !whole } }
    }
}
@Composable
private fun ShelfTools(store: LeisureStore, own: Boolean) {
    val host = LocalHost.current
    var busy by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        IconButton(Icons.Spark, tr("Микс дня", "Day mix", "Күн миксі"), Modifier.weight(1f), busy = busy == "day") { busy = "day"; start(store, own, "mix=day", host) { busy = "" } }
        IconButton(Lucide.Shuffle, tr("Все", "All", "Бәрі"), Modifier.weight(1f), quiet = true, busy = busy == "all") { busy = "all"; start(store, own, "", host, true) { busy = "" } }
        RoundButton(Icons.Search, tr("Все треки и поиск", "All tracks and search", "Барлық трек және іздеу"), { all = true })
    }
    if (all) AllSongs(store, own) { all = false }
}
@Composable
private fun AllSongs(store: LeisureStore, own: Boolean, onClose: () -> Unit) = WindowPage(if (own) tr("Моя музыка", "My music", "Менің музыкам") else tr("Загруженная музыка", "Uploaded music", "Жүктелген музыка"), onClose) {
    var rows by remember { mutableStateOf<List<Song>?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var words by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    suspend fun load() { trouble = null; try { rows = store.songs(own) } catch (error: WireError) { trouble = error.message } }
    LaunchedEffect(Unit) { load() }
    val found = remember(rows, words) { val parts = words.trim().lowercase().split(' ').filter { it.isNotEmpty() }; rows.orEmpty().filter { song -> val text = "${song.title} ${song.artist}".lowercase(); parts.all { it in text } } }
    Column(Modifier.fillMaxSize()) {
        SearchField(words, { words = it.take(80) }, tr("Песня или исполнитель", "A song or an artist", "Ән не орындаушы"), Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f).softTop(), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)) {
            if (rows == null) item { RoomWait(trouble) { scope.launch { load() } } }
            else if (found.isEmpty()) item { Hint(tr("Такой песни нет", "No such song", "Мұндай ән жоқ"), null) }
            itemsIndexed(found, key = { _, it -> it.src }) { at, song -> SongLine(song, found, at) }
        }
    }
}
@Composable
private fun <T> Strip(title: String, all: List<T>, id: (T) -> String, content: @Composable (T) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Head(title); LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(all, key = { id(it) }) { content(it) } } }
@Composable
private fun Art(image: String, icon: ImageVector, modifier: Modifier, round: Boolean = false) {
    val p = LocalPalette.current
    val pictures = LocalPictures.current
    Box(modifier.clip(if (round) CircleShape else RoundedCornerShape(18.dp)).background(p.soft), Alignment.Center) { Glyph(icon, 26.dp, p.faint); if (image.isNotEmpty() && pictures != null) AsyncImage(LocalWire.current.picture(through(image)), null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}
@Composable
private fun Disc(name: String, note: String, image: String, icon: ImageVector, round: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.width(118.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(bottom = 6.dp), Arrangement.spacedBy(7.dp), if (round) Alignment.CenterHorizontally else Alignment.Start) {
        Art(image, icon, Modifier.size(118.dp), round)
        Text(name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(note, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun Album(one: LibraryDisc, onClick: () -> Unit) {
    val music = LocalMusic.current
    if (music == null) Disc(one.name, one.artist, "", Lucide.Disc, false, onClick) else Disc(one.name, one.artist, one.song, music, onClick = onClick)
}
@Composable
private fun SongLine(song: Song, around: List<Song>, at: Int, /** How many times it was listened to. */ plays: String = "") {
    val p = LocalPalette.current
    val host = LocalHost.current
    val music = LocalMusic.current
    val menu = music?.let { rememberSongMenu(it) }
    val on = music?.song?.src == song.src
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).heightIn(min = 60.dp).clip(RoundedCornerShape(16.dp)).background(if (on) p.tint else Color.Transparent).holds(menu?.let { all -> { all.of(song, emptyList(), on) { host.play(around, at) } } }) { if (on) music?.toggle() else host.play(around, at) }.padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (music != null) Cover(music, song, Modifier.size(46.dp), 12.dp, 18.dp) else Art("", Lucide.Music, Modifier.size(46.dp))
        Column(Modifier.weight(1f)) { Text(song.title, color = if (on) p.accentText else p.fg, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (song.artist.isNotEmpty()) Text(song.artist, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (plays.isNotEmpty()) Row(Modifier.semantics(true) { contentDescription = tr("Прослушиваний: ", "Listens: ", "Тыңдалды: ") + plays }, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Glyph(Lucide.Headset, 13.dp, p.faint); Text(plays, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
        if (on) Glyph(if (music?.playing == true) Icons.Pause else Icons.Play, 17.dp, p.accentText, Modifier.padding(end = 6.dp))
    }
}
@Composable
private fun SleepSheet(music: MusicStore, onClose: () -> Unit) = Sheet(tr("Когда остановить звук", "When to stop the sound", "Дыбысты қашан тоқтату"), onClose) {
    val context = LocalContext.current
    for (minutes in listOf(15, 30, 45, 60)) ActionRow(Lucide.Moon, tr("Через $minutes мин", "In $minutes min", "$minutes минуттан кейін")) { music.sleep(minutes); context.toast(tr("Звук остановится через $minutes мин", "The sound stops in $minutes min", "Дыбыс $minutes минуттан кейін тоқтайды")); onClose() }
    if (!music.live) ActionRow(Lucide.Music, tr("После этого трека", "After this track", "Осы тректен кейін")) { music.sleep(-1); onClose() }
    if (music.sleepAt != 0L) ActionRow(Icons.Close, tr("Выключить таймер", "Turn the timer off", "Таймерді өшіру"), true) { music.sleep(0); onClose() }
}

// ---------- podcasts ----------

private fun long(seconds: Int): String { val h = seconds / 3600; return if (h > 0) "$h:" + (seconds % 3600 / 60).toString().padStart(2, '0') + ":" + (seconds % 60).toString().padStart(2, '0') else duration(seconds) }
private fun LazyListScope.podcasts(store: LeisureStore, music: MusicStore?, host: ChatHost, onAdd: () -> Unit, onShow: (PodcastShow) -> Unit, onAbout: (Episode) -> Unit) {
    val all = store.episodes
    item(key = "pod-head") { Head(tr("Мои подкасты", "My podcasts", "Подкасттарым")) { Chip(tr("Найти", "Find", "Табу"), false, Icons.Plus, onAdd) } }
    if (all == null) item(key = "pod-wait") { val scope = rememberCoroutineScope(); RoomWait(store.soundTrouble) { scope.launch { store.loadSound() } } }
    else if (store.shows.isEmpty()) item(key = "pod-none") { Hint(tr("Подкастов пока нет", "No podcasts yet", "Подкаст әлі жоқ"), tr("Найдите подкаст по названию или вставьте ссылку RSS.", "Find a podcast by name or paste an RSS link.", "Подкастты атауы бойынша табыңыз не RSS сілтемесін қойыңыз."), action = tr("Найти подкаст", "Find a podcast", "Подкаст табу"), onAction = onAdd) }
    else {
        item(key = "pod-shows") { LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(store.shows, key = { it.id }) { one -> Disc(one.title, tr("Выпусков: ${one.episodes}", "Episodes: ${one.episodes}", "Шығарылым: ${one.episodes}"), one.image, Lucide.Podcast, false) { onShow(one) } } } }
        if (all.isNotEmpty()) item(key = "pod-new") { Head(tr("Новые выпуски", "New episodes", "Жаңа шығарылымдар")) }
        itemsIndexed(all, key = { _, it -> "ep-" + it.id }) { at, one -> EpisodeLine(one, music, { host.play(all.map { it.song }, at) }) { onAbout(one) } }
    }
}
@Composable
private fun EpisodeLine(one: Episode, music: MusicStore?, onPlay: () -> Unit, onAbout: () -> Unit) {
    val p = LocalPalette.current
    val on = music?.song?.src == one.song.src
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).heightIn(min = 68.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onAbout).padding(horizontal = 8.dp, vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Art(one.image, Lucide.Podcast, Modifier.size(52.dp))
        Column(Modifier.weight(1f)) { Text(one.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(listOf(one.show, if (one.at > 0) listTime(one.at) else "", if (one.seconds > 0) long(one.seconds) else "").filter { it.isNotEmpty() }.joinToString(", "), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        RoundButton(if (on && music?.playing == true) Icons.Pause else Icons.Play, tr("Слушать", "Play", "Тыңдау"), { if (on) music?.toggle() else onPlay() }, on = on)
    }
}
@Composable
private fun EpisodeSheet(store: LeisureStore, first: Episode, music: MusicStore?, onClose: () -> Unit) = Sheet(null, onClose) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var digest by remember { mutableStateOf(first.digest) }
    var busy by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Art(first.image, Lucide.Podcast, Modifier.size(76.dp)); Column(Modifier.weight(1f)) { Text(first.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold); Text(first.show, color = p.muted, fontSize = 14.sp, lineHeight = 18.sp) } }
    IconButton(Icons.Play, tr("Слушать", "Play", "Тыңдау") + if (first.seconds > 0) "  " + long(first.seconds) else "", Modifier.fillMaxWidth()) { host.play(listOf(first.song), 0); onClose() }
    if (digest.isEmpty()) IconButton(Icons.Spark, if (busy) tr("Читаю описание…", "Reading the notes…", "Сипаттаманы оқудамын…") else tr("Коротко о выпуске", "A short digest", "Шығарылым қысқаша"), Modifier.padding(top = 8.dp).fillMaxWidth(), quiet = true, busy = busy) { busy = true; scope.launch { try { digest = store.digest(first) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = false } } }
    else Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.soft).padding(14.dp), Arrangement.spacedBy(8.dp)) { Text(digest.replace(Regex("(?m)^- "), "• ").replace("**", ""), fontSize = 15.sp, lineHeight = 22.sp); Text(tr("Выжимка ИИ по описанию автора, не по записи.", "An AI digest of the author's notes, not of the recording.", "Автор сипаттамасы бойынша ЖИ түйіні, жазба бойынша емес."), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
    if (first.chapters.isNotEmpty()) { PartHead(tr("Главы", "Chapters", "Тараулар")); for ((at, name) in first.chapters) Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { if (music?.song?.src == first.song.src) music.seek(at * 1_000L) else music?.play(listOf(first.song), 0, at * 1_000L) ?: host.play(listOf(first.song), 0) }.padding(horizontal = 8.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text(long(at), color = p.accentText, fontSize = 14.sp); Text(name, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp) } }
    if (first.notes.isNotBlank()) { PartHead(tr("Описание", "Notes", "Сипаттама")); Text(first.notes, Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 15.sp, lineHeight = 22.sp) }
}
@Composable
private fun ShowSheet(store: LeisureStore, show: PodcastShow, music: MusicStore?, onAbout: (Episode) -> Unit, onClose: () -> Unit) = Sheet(show.title, onClose, scroll = false) {
    val host = LocalHost.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sure by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<Episode>?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    suspend fun load() { trouble = null; try { rows = store.episodesOf(show) } catch (error: WireError) { trouble = error.message } }
    LaunchedEffect(show.id) { load() }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 540.dp)) {
        val all = rows
        if (all == null) item { RoomWait(trouble) { scope.launch { load() } } } else itemsIndexed(all, key = { _, it -> it.id }) { at, one -> EpisodeLine(one, music, { host.play(all.map { it.song }, at) }) { onAbout(one) } }
        item { ActionRow(Icons.Trash, if (sure) tr("Нажмите ещё раз, чтобы отписаться", "Tap again to unfollow", "Жазылымнан шығу үшін тағы басыңыз") else tr("Отписаться", "Unfollow", "Жазылымнан шығу"), true) { if (!sure) sure = true else scope.launch { try { store.unfollow(show); onClose() } catch (error: WireError) { context.toast(error.message.orEmpty()) } } } }
    }
}
@Composable
private fun FindShow(store: LeisureStore, onClose: () -> Unit) = Sheet(tr("Новый подкаст", "New podcast", "Жаңа подкаст"), onClose, scroll = false) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<FoundShow>?>(null) }
    val link = words.trim().startsWith("http")
    fun add(feed: String) { if (busy.isEmpty()) { busy = feed; scope.launch { try { store.follow(feed); context.toast(tr("Подкаст добавлен", "Podcast added", "Подкаст қосылды")); onClose() } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = "" } } } }
    SearchField(words, { words = it.take(1_500) }, tr("Название или ссылка RSS", "Name or RSS link", "Атауы не RSS сілтемесі"))
    IconButton(if (link) Icons.Plus else Icons.Search, if (link) tr("Добавить", "Add", "Қосу") else tr("Найти", "Find", "Табу"), Modifier.padding(vertical = 10.dp).fillMaxWidth(), enabled = words.isNotBlank(), busy = busy.isNotEmpty()) { if (link) add(words.trim()) else { busy = "find"; scope.launch { try { found = store.findShows(words.trim()) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = "" } } } }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        val all = found
        if (all != null && all.isEmpty()) item { Hint(tr("Ничего не нашлось", "Nothing found", "Ештеңе табылмады"), tr("Попробуйте другое название или ссылку RSS.", "Try another name or an RSS link.", "Басқа атауды не RSS сілтемесін байқап көріңіз.")) }
        items(all.orEmpty(), key = { it.feed }) { one -> Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { add(one.feed) }.padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Art(one.image, Lucide.Podcast, Modifier.size(48.dp)); Column(Modifier.weight(1f)) { Text(one.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(one.author, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }; if (busy == one.feed) Spinner(20.dp) else Glyph(Icons.Plus, 19.dp, p.accentText) } }
    }
}
