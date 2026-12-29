package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Currency
import java.util.Date
import java.util.Locale

internal fun skyIcon(code: Int): ImageVector = when (skyKind(code)) { "sun" -> Lucide.Sun; "part" -> Lucide.CloudSun; "storm" -> Lucide.Storm; "snow" -> Lucide.Snow; "rain" -> Lucide.Rain; "fog" -> Lucide.Fog; else -> Lucide.Cloud }
private fun skyWord(code: Int) = when (skyKind(code)) {
    "sun" -> tr("Ясно", "Clear", "Ашық"); "part" -> tr("Переменная облачность", "Partly cloudy", "Аздап бұлтты"); "storm" -> tr("Гроза", "Thunderstorm", "Найзағай"); "snow" -> tr("Снег", "Snow", "Қар")
    "rain" -> tr("Дождь", "Rain", "Жаңбыр"); "fog" -> tr("Туман", "Fog", "Тұман"); else -> tr("Облачно", "Cloudy", "Бұлтты")
}
internal fun degrees(value: Int) = (if (value > 0) "+" else if (value < 0) "−" else "") + kotlin.math.abs(value) + "°"
private fun dayWord(date: String): String {
    val at = try { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(date) } catch (_: ParseException) { null } ?: return date
    return if (dayKey(at.time) == dayKey(System.currentTimeMillis())) tr("Сегодня", "Today", "Бүгін") else SimpleDateFormat("EEEE, d MMM", Locale(chatLang())).format(at).replaceFirstChar { it.titlecase(Locale(chatLang())) }
}

/** The day in one line above the services: the weather, the dollar and the nearest event. Each part leads to its own screen. */
@Composable
internal fun TodayStrip(store: DayStore, onOpen: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        val sky = store.sky
        val dollar = remember(store.rates) { exchange(1.0, "USD", BASE, store.rates) }
        val next = store.events.firstOrNull()
        val wait = if (store.ready || store.problem != null) "—" else "…"
        Part(if (sky != null) skyIcon(sky.code) else Lucide.Cloud, sky?.let { degrees(it.temp) } ?: if (store.ready) tr("Город", "City", "Қала") else wait, if (sky == null && store.ready) tr("Выбрать", "Choose", "Таңдау") else sky?.city?.ifEmpty { null } ?: tr("Погода", "Weather", "Ауа райы")) { onOpen("weather") }
        Part(Lucide.Swap, dollar?.let { sumText(it) + " ₽" } ?: wait, tr("за доллар", "per dollar", "доллар үшін")) { onOpen("fx") }
        Part(Lucide.Days, next?.let { if (dayKey(it.at) == dayKey(System.currentTimeMillis())) clock(it.at) else listDay(it.at) } ?: if (store.ready) tr("Нет дел", "Free", "Іс жоқ") else wait, next?.title?.ifEmpty { null } ?: tr("Календарь", "Calendar", "Күнтізбе")) { onOpen("calendar") }
    }
}
private fun listDay(at: Long) = SimpleDateFormat("d MMM", Locale(chatLang())).format(Date(at))
@Composable
private fun RowScope.Part(icon: ImageVector, value: String, note: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 72.dp).plate(p, round = 20.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(icon, 16.dp, p.accentText); Text(value, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Text(note, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun windFrom(at: Int) = when (((at + 22) / 45) % 8) {
    0 -> tr("северный", "north", "солтүстік"); 1 -> tr("северо-восточный", "north-east", "солтүстік-шығыс"); 2 -> tr("восточный", "east", "шығыс"); 3 -> tr("юго-восточный", "south-east", "оңтүстік-шығыс")
    4 -> tr("южный", "south", "оңтүстік"); 5 -> tr("юго-западный", "south-west", "оңтүстік-батыс"); 6 -> tr("западный", "west", "батыс"); else -> tr("северо-западный", "north-west", "солтүстік-батыс")
}
private fun sunWord(uv: Int) = when { uv <= 2 -> tr("слабое", "low", "әлсіз"); uv <= 5 -> tr("среднее", "moderate", "орташа"); uv <= 7 -> tr("сильное", "high", "күшті"); else -> tr("опасное", "very high", "қауіпті") }

/** The weather: now, by hours, for the days ahead, what to wear, and the cities a person follows. */
@Composable
internal fun WeatherScreen(store: DayStore, home: String, low: Dp, guest: Boolean = false) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var choosing by remember { mutableStateOf(false) }
    var day by remember { mutableIntStateOf(-1) }
    LaunchedEffect(shown) { if (shown) { store.load(home); store.look() } }
    Refreshable({ store.load(home) }, Modifier.fillMaxSize()) {
        val sky = store.sky
        Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = low + 16.dp), Arrangement.spacedBy(12.dp)) {
            when {
                sky != null -> {
                    val tone = when (skyKind(sky.code)) { "sun", "part" -> Hue.Amber.ink(p); "rain", "snow", "storm" -> Hue.Blue.ink(p); else -> p.accent }
                    LaunchedEffect(sky.city, shown) { if (shown) store.draw(sky.city) }
                    val map = store.outline?.takeIf { it.first == sky.city.lowercase() }?.second
                    Box(Modifier.fillMaxWidth().plate(p, tone, 30.dp)) {
                    if (map != null) { CityOutline(map, Modifier.matchParentSize()); Text("© OpenStreetMap", Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 6.dp), color = p.faint, fontSize = 10.sp, lineHeight = 13.sp) }
                    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(14.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { choosing = true }.semantics(true) { contentDescription = tr("Сменить город", "Change the city", "Қаланы ауыстыру") }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                                Glyph(Lucide.Pin, 18.dp, tone); Text(sky.city, Modifier.weight(1f, false), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Glyph(Lucide.Chevron, 16.dp, p.muted)
                            }
                            if (!guest) { val on = store.cities.any { it.equals(sky.city, true) }; RoundButton(if (on) Icons.Heart else Icons.HeartLine, if (on) tr("Не следить за городом", "Unfollow the city", "Қаланы бақыламау") else tr("Следить за городом", "Follow the city", "Қаланы бақылау"), { store.follow(sky.city, !on) }, on = on, enabled = !store.busy) }
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column { Text(degrees(sky.temp), fontSize = 64.sp, lineHeight = 70.sp, fontWeight = FontWeight.Bold); Text(skyWord(sky.code), fontSize = 17.sp, lineHeight = 23.sp); Text(tr("Ощущается ", "Feels like ", "Сезіледі ") + degrees(sky.feels) + (sky.days.firstOrNull()?.let { " · ${degrees(it.min)}…${degrees(it.max)}" } ?: ""), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
                            Glyph(skyIcon(sky.code), 84.dp, tone)
                        }
                    } }
                    val hours = remember(sky) { hoursAhead(sky.days, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) }
                    if (hours.isNotEmpty()) { PartHead(tr("По часам", "By the hour", "Сағат бойынша")); Hours(hours) }
                    if (sky.advice.isNotEmpty() && chatLang() == "ru") Row(Modifier.fillMaxWidth().plate(p, round = 22.dp).padding(14.dp), Arrangement.spacedBy(12.dp)) { Mark(Icons.Spark, p.accentText, 40.dp); Column(Modifier.weight(1f)) { Text("Что надеть", fontWeight = FontWeight.SemiBold); Text(sky.advice, color = p.muted, fontSize = 15.sp, lineHeight = 21.sp) } }
                    Details(sky)
                    if (sky.days.isNotEmpty()) { PartHead(tr("Ближайшие дни", "The days ahead", "Алдағы күндер")); Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(6.dp)) { sky.days.forEachIndexed { index, one -> Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).clickable(one.hours.isNotEmpty(), role = Role.Button) { day = index }.padding(horizontal = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Glyph(skyIcon(one.code), 22.dp, p.accentText)
                        Column(Modifier.weight(1f)) { Text(dayWord(one.date), maxLines = 1, overflow = TextOverflow.Ellipsis); if (one.rain >= 20) Text(tr("Осадки ", "Rain or snow ", "Жауын-шашын ") + "${one.rain}%", color = Hue.Blue.ink(p), fontSize = 13.sp, lineHeight = 17.sp) }
                        Text(degrees(one.min), color = p.muted); Text(degrees(one.max), Modifier.widthIn(min = 40.dp), fontWeight = FontWeight.SemiBold)
                        if (one.hours.isNotEmpty()) Glyph(Lucide.Next, 15.dp, p.faint)
                    } } } }
                }
                store.problem != null -> Hint(tr("Погода не загрузилась", "The weather did not load", "Ауа райы жүктелмеді"), store.problem, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load(home) } }
                store.ready -> Hint(tr("Выберите город", "Choose a city", "Қаланы таңдаңыз"), tr("Покажем погоду сейчас, по часам и на ближайшие дни.", "See the weather now, by the hour and for the days ahead.", "Қазіргі, сағаттық және алдағы күндердің ауа райын көрсетеміз."), action = tr("Указать город", "Enter a city", "Қаланы көрсету")) { choosing = true }
                else -> Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { Spinner(30.dp) }
            }
            val others = store.cities.filter { !it.equals(sky?.city, true) }
            if (others.isNotEmpty()) { PartHead(tr("Мои города", "My cities", "Менің қалаларым")); Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(6.dp)) { for (city in others) { val there = store.seen[city.lowercase()]
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).clickable(!store.busy, role = Role.Button) { store.choose(city) { } }.padding(start = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(there?.let { skyIcon(it.code) } ?: Lucide.Cloud, 22.dp, p.accentText); Text(city, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Text(there?.let { degrees(it.temp) } ?: "…", fontWeight = FontWeight.SemiBold); RoundButton(Icons.Close, tr("Не следить: ", "Unfollow: ", "Бақыламау: ") + city, { store.follow(city, false) }) }
            } } }
        }
    }
    store.sky?.days?.getOrNull(day)?.let { one -> Sheet(dayWord(one.date), { day = -1 }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Mark(skyIcon(one.code), p.accentText, 60.dp); Column(Modifier.weight(1f)) { Text("${degrees(one.min)} … ${degrees(one.max)}", fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold); Text(listOfNotNull(skyWord(one.code), if (one.sunrise.isNotEmpty()) tr("солнце ", "sun ", "күн ") + "${one.sunrise} – ${one.sunset}" else null).joinToString(", "), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) } }
        Box(Modifier.padding(top = 14.dp)) { Hours(one.hours) }
    } }
    if (choosing) Sheet(tr("Город", "City", "Қала"), { choosing = false }) {
        var city by remember { mutableStateOf("") }
        Line(tr("Название", "Name", "Атауы"), city, store.sky?.city.orEmpty(), onDone = { store.choose(city) { choosing = false } }) { city = it.take(60) }
        for (known in (store.cities + home).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }) ActionRow(Lucide.Pin, known) { store.choose(known) { choosing = false } }
        MainButton(if (store.busy) tr("Ищу…", "Looking…", "Іздеуде…") else tr("Показать погоду", "Show the weather", "Ауа райын көрсету"), Modifier.padding(top = 16.dp).fillMaxWidth(), enabled = !store.busy && city.trim().length >= 2) { store.choose(city) { choosing = false } }
    }
}
/** The streets and the water of the city, dim, behind the words. They come up softly and fade out towards the foot of the card. */
@Composable
private fun CityOutline(map: CityDraw, modifier: Modifier) {
    val p = LocalPalette.current
    val seen = remember(map) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(map) { seen.animateTo(1f, androidx.compose.animation.core.tween(700)) }
    val ink = p.fg; val water = Hue.Blue.ink(p); val back = p.elev
    androidx.compose.foundation.Canvas(modifier.semantics { }) {
        val k = maxOf(size.width / 1_000f, size.height / 620f)
        withTransform({ translate((size.width - 1_000f * k) / 2, (size.height - 620f * k) / 2); scale(k, k, androidx.compose.ui.geometry.Offset.Zero) }) {
            val round = androidx.compose.ui.graphics.StrokeCap.Round; val join = androidx.compose.ui.graphics.StrokeJoin.Round
            drawPath(map.water, water, seen.value * .22f, androidx.compose.ui.graphics.drawscope.Stroke(9f, cap = round, join = join))
            drawPath(map.streets, ink, seen.value * .09f, androidx.compose.ui.graphics.drawscope.Stroke(1.8f, cap = round, join = join))
            drawPath(map.roads, ink, seen.value * .17f, androidx.compose.ui.graphics.drawscope.Stroke(3.6f, cap = round, join = join))
        }
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(back.copy(alpha = 0f), back.copy(alpha = .75f)), size.height * .45f, size.height))
    }
}
/** The hours as columns: the higher the mark, the warmer. */
@Composable
private fun Hours(hours: List<SkyHour>) {
    val p = LocalPalette.current
    val least = hours.minOf { it.temp }
    val span = (hours.maxOf { it.temp } - least).coerceAtLeast(1)
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().plate(p, round = 24.dp), contentPadding = PaddingValues(8.dp, 14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) { items(hours) { hour ->
        Column(Modifier.width(62.dp).semantics(true) { }, Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) {
            Text(hour.label, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
            Glyph(skyIcon(hour.code), 22.dp, p.accentText)
            Box(Modifier.height(66.dp), Alignment.BottomCenter) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(degrees(hour.temp), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold); Box(Modifier.width(26.dp).height((6 + 34 * (hour.temp - least) / span).dp).clip(RoundedCornerShape(8.dp)).background(p.accent.copy(alpha = .55f))) } }
            Text(if (hour.rain > 0) "${hour.rain}%" else "–", color = if (hour.rain >= 30) Hue.Blue.ink(p) else p.faint, fontSize = 12.sp, lineHeight = 16.sp)
        }
    } }
}
@Composable
private fun Details(sky: Sky) {
    val more = sky.more
    val today = sky.days.firstOrNull()
    val uv = today?.uv ?: more?.uv
    val km = tr("км/ч", "km/h", "км/сағ")
    val rows = listOfNotNull(
        Triple(Lucide.Waves, tr("Ветер", "Wind", "Жел"), "${sky.wind} $km" + (more?.from?.takeIf { sky.wind > 0 }?.let { ", " + windFrom(it) } ?: "") + (more?.gust?.takeIf { it > sky.wind }?.let { tr(", порывы $it", ", gusts $it", ", екпіні $it") } ?: "")),
        Triple(Lucide.Rain, tr("Влажность", "Humidity", "Ылғалдылық"), "${sky.humidity}%"),
        more?.pressure?.let { Triple(Lucide.Gauge, tr("Давление", "Pressure", "Қысым"), tr("${Math.round(it * .750062)} мм рт. ст.", "$it hPa", "${Math.round(it * .750062)} мм сын. бағ.")) },
        today?.takeIf { it.sunrise.isNotEmpty() }?.let { Triple(Lucide.Sun, tr("Восход и закат", "Sunrise, sunset", "Шығуы, батуы"), "${it.sunrise} – ${it.sunset}") },
        uv?.let { Triple(Lucide.Sun, tr("Солнце, UV", "Sun, UV", "Күн, UV"), "$it, ${sunWord(it)}") },
        more?.visibility?.let { Triple(Icons.Eye, tr("Видимость", "Visibility", "Көріну"), "$it " + tr("км", "km", "км")) },
        more?.cloud?.let { Triple(Lucide.Cloud, tr("Облачность", "Clouds", "Бұлттылық"), "$it%") },
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for (pair in rows.chunked(2)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) { for ((icon, name, value) in pair) Fact(icon, name, value); if (pair.size == 1) Spacer(Modifier.weight(1f)) } }
}
@Composable
private fun RowScope.Fact(icon: ImageVector, name: String, value: String) {
    val p = LocalPalette.current
    Column(Modifier.weight(1f).fillMaxHeight().plate(p, round = 20.dp).padding(13.dp).semantics(true) { }, Arrangement.spacedBy(5.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(icon, 16.dp, p.accentText); Text(name, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }; Text(value, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp) }
}

private val FIRST = listOf("USD", "EUR", "KZT", "CNY", "GBP", "TRY")
private fun moneyName(code: String) = try { Currency.getInstance(code).getDisplayName(Locale(chatLang())).replaceFirstChar { it.titlecase(Locale(chatLang())) } } catch (_: IllegalArgumentException) { code }

/** The rates and a converter over them. */
@Composable
internal fun RatesScreen(store: DayStore, low: Dp) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var amount by rememberSaveable { mutableStateOf("100") }
    var from by rememberSaveable { mutableStateOf("USD") }
    var to by rememberSaveable { mutableStateOf(BASE) }
    /** Which side of the converter is being chosen. */
    var side by remember { mutableStateOf("") }
    LaunchedEffect(shown) { if (shown) store.load() }
    val codes = remember(store.rates) { (FIRST.filter { it in store.rates } + store.rates.keys.sorted()).distinct() - BASE }
    Refreshable({ store.load() }, Modifier.fillMaxSize()) {
        if (codes.isEmpty()) {
            if (store.ready || store.problem != null) Hint(tr("Курсы не загрузились", "The rates did not load", "Бағамдар жүктелмеді"), store.problem ?: tr("Источник сейчас не отвечает.", "The source does not answer now.", "Дереккөз қазір жауап бермейді."), Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } }
            else Box(Modifier.align(Alignment.Center)) { Spinner(30.dp) }
            return@Refreshable
        }
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item(key = "swap") { Card(Modifier.padding(bottom = 12.dp)) { Column(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp)) {
                Line(tr("Сумма", "Amount", "Сома"), amount, kind = KeyboardType.Decimal) { text -> amount = text.filter { it.isDigit() || it == '.' || it == ',' }.take(12) }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Coin(from) { side = "from" }
                    RoundButton(Lucide.Swap, tr("Поменять местами", "Swap", "Орнын ауыстыру"), { val was = from; from = to; to = was })
                    Coin(to) { side = "to" }
                }
                val result = exchange(amount.replace(',', '.').toDoubleOrNull() ?: 0.0, from, to, store.rates)
                Text(result?.let { sumText(it) + " " + to } ?: "—", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
            } } }
            items(codes, key = { it }) { code ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { from = code; to = BASE }.padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(width = 52.dp, height = 36.dp).clip(RoundedCornerShape(10.dp)).background(p.tint), Alignment.Center) { Text(code, color = p.accentText, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold) }
                    Text(moneyName(code), Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(exchange(1.0, code, BASE, store.rates)?.let { sumText(it) + " ₽" }.orEmpty(), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
                }
            }
            item(key = "site") { MainButton(tr("Графики на сайте", "Charts on the site", "Сайттағы графиктер"), Modifier.padding(top = 12.dp).fillMaxWidth(), quiet = true) { host.open("$SITE/?place=services&svc=fx&web=1") } }
        }
    }
    if (side.isNotEmpty()) Sheet(tr("Валюта", "Currency", "Валюта"), { side = "" }) {
        for (code in listOf(BASE) + codes) ActionRow(if (code == (if (side == "from") from else to)) Icons.Check else Lucide.Swap, "$code, ${moneyName(code)}") { if (side == "from") from = code else to = code; side = "" }
    }
}
@Composable
private fun RowScope.Coin(code: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(14.dp)).background(p.soft).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(code, fontWeight = FontWeight.SemiBold); Glyph(Lucide.Chevron, 14.dp, p.muted) }
}
