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
    val p = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(p.elev).border(1.dp, p.hair, shape)) {
        val sky = store.sky
        val dollar = remember(store.rates) { exchange(1.0, "USD", BASE, store.rates) }
        val next = store.events.firstOrNull()
        val wait = if (store.ready || store.problem != null) "—" else "…"
        Part(if (sky != null) skyIcon(sky.code) else Lucide.Cloud, sky?.let { degrees(it.temp) } ?: if (store.ready) tr("Город", "City", "Қала") else wait, if (sky == null && store.ready) tr("Выбрать", "Choose", "Таңдау") else sky?.city?.ifEmpty { null } ?: tr("Погода", "Weather", "Ауа райы")) { onOpen("weather") }
        Rule()
        Part(Lucide.Swap, dollar?.let { sumText(it) + " ₽" } ?: wait, tr("за доллар", "per dollar", "доллар үшін")) { onOpen("fx") }
        Rule()
        Part(Lucide.Days, next?.let { if (dayKey(it.at) == dayKey(System.currentTimeMillis())) clock(it.at) else listDay(it.at) } ?: if (store.ready) tr("Нет дел", "Free", "Іс жоқ") else wait, next?.title?.ifEmpty { null } ?: tr("Календарь", "Calendar", "Күнтізбе")) { onOpen("calendar") }
    }
}
private fun listDay(at: Long) = SimpleDateFormat("d MMM", Locale(chatLang())).format(Date(at))
@Composable
private fun Rule() = Box(Modifier.padding(vertical = 14.dp).width(1.dp).fillMaxHeight().background(LocalPalette.current.hair))
@Composable
private fun RowScope.Part(icon: ImageVector, value: String, note: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.weight(1f).heightIn(min = 72.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(icon, 16.dp, p.accentText); Text(value, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Text(note, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The weather of one city: now and the days ahead. */
@Composable
internal fun WeatherScreen(store: DayStore, home: String, low: Dp) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(shown) { if (shown) store.load(home) }
    Refreshable({ store.load(home) }, Modifier.fillMaxSize()) {
        val sky = store.sky
        Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = low + 16.dp), Arrangement.spacedBy(16.dp)) {
            when {
                sky != null -> {
                    Card { Column(Modifier.padding(14.dp), Arrangement.spacedBy(16.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { choosing = true }.semantics(true) { contentDescription = tr("Сменить город", "Change the city", "Қаланы ауыстыру") }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Glyph(Lucide.Pin, 18.dp, p.accentText); Text(sky.city, Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Glyph(Lucide.Chevron, 16.dp, p.muted)
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column { Text(degrees(sky.temp), fontSize = 56.sp, lineHeight = 62.sp, fontWeight = FontWeight.Bold); Text(skyWord(sky.code), color = p.muted) }
                            Glyph(skyIcon(sky.code), 72.dp, p.accentText)
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                            Fact(tr("Ощущается", "Feels like", "Сезіледі"), degrees(sky.feels)); Fact(tr("Ветер", "Wind", "Жел"), "${sky.wind} " + tr("км/ч", "km/h", "км/сағ")); Fact(tr("Влажность", "Humidity", "Ылғалдылық"), "${sky.humidity}%")
                        }
                    } }
                    if (sky.days.isNotEmpty()) Card { for (day in sky.days) Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Glyph(skyIcon(day.code), 21.dp, p.accentText)
                        Text(dayWord(day.date), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(degrees(day.min), color = p.muted); Text(degrees(day.max), Modifier.widthIn(min = 40.dp), fontWeight = FontWeight.SemiBold)
                    } }
                    MainButton(tr("Подробный прогноз на сайте", "Full forecast on the site", "Сайттағы толық болжам"), Modifier.fillMaxWidth(), quiet = true) { host.open("$SITE/?place=services&svc=weather&web=1") }
                }
                store.problem != null -> Hint(tr("Погода не загрузилась", "The weather did not load", "Ауа райы жүктелмеді"), store.problem, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load(home) } }
                store.ready -> Hint(tr("Выберите город", "Choose a city", "Қаланы таңдаңыз"), tr("Покажем погоду сейчас и на ближайшие дни.", "See the weather now and for the days ahead.", "Қазіргі және алдағы күндердің ауа райын көрсетеміз."), action = tr("Указать город", "Enter a city", "Қаланы көрсету")) { choosing = true }
                else -> Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { Spinner(30.dp) }
            }
        }
    }
    if (choosing) Sheet(tr("Город", "City", "Қала"), { choosing = false }) {
        var city by remember { mutableStateOf(store.sky?.city.orEmpty()) }
        Line(tr("Название", "Name", "Атауы"), city, onDone = { store.choose(city) { choosing = false } }) { city = it.take(60) }
        MainButton(tr("Показать погоду", "Show the weather", "Ауа райын көрсету"), Modifier.padding(top = 16.dp).fillMaxWidth(), enabled = !store.busy && city.trim().length >= 2) { store.choose(city) { choosing = false } }
    }
}
@Composable
private fun RowScope.Fact(name: String, value: String) {
    val p = LocalPalette.current
    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(p.soft).padding(horizontal = 10.dp, vertical = 10.dp), Arrangement.spacedBy(2.dp)) { Text(value, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1); Text(name, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
