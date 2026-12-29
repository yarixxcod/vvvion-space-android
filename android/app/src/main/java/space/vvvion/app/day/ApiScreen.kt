package space.vvvion.app

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class ApiKeyRow(val id: String, val name: String, val mask: String, val at: Long, val usedAt: Long, val requests: Int)
internal data class ApiModelRow(val id: String, val name: String, val type: String)
/** A limit of 0 means there is none. */
internal data class ApiDesk(val enabled: Boolean, val premium: Boolean, val maxKeys: Int, val used: Triple<Long, Long, Long>, val caps: Triple<Long, Long, Long>, val perMinute: Int, val openai: String, val anthropic: String, val keys: List<ApiKeyRow>, val models: List<ApiModelRow>)
private fun three(row: JSONObject?) = Triple(row?.optLong("requests") ?: 0, row?.optLong("tokens") ?: 0, row?.optLong("images") ?: 0)
internal fun readApi(row: JSONObject) = ApiDesk(row.optBoolean("enabled"), row.optBoolean("premium"), row.optInt("maxKeys"), three(row.optJSONObject("usage")), three(row.optJSONObject("limits")), row.optJSONObject("limits")?.optInt("perMinute") ?: 0, row.optString("openaiBase"), row.optString("anthropicBase"),
    row.optJSONArray("keys").each { ApiKeyRow(it.optString("id"), it.optString("name"), it.optString("mask"), it.optLong("at"), it.optLong("usedAt"), it.optInt("requests")) }, row.optJSONArray("models").each { ApiModelRow(it.optString("id"), it.optString("name"), it.optString("type")) })

internal class ApiStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    var desk by mutableStateOf<ApiDesk?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    /** The key itself: the server shows it once and does not keep it. */
    var fresh by mutableStateOf<String?>(null)
    /** Revoked here a moment ago: they fold away before the list comes back without them. */
    var leaving by mutableStateOf(emptySet<String>()); private set
    suspend fun load() { try { desk = readApi(wire.get("/apikeys")); problem = null; missing = false } catch (error: WireError) { if (error.status == 404) missing = true else problem = error.message } }
    fun create(name: String, done: () -> Unit) { if (busy) return; busy = true; scope.launch { try { fresh = wire.post("/apikeys", body("action" to "create", "name" to name.trim().ifEmpty { tr("Основной", "Main", "Негізгі") })).text("key"); done(); load() } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = false } } }
    fun revoke(row: ApiKeyRow) {
        leaving = leaving + row.id
        scope.launch {
            try { wire.post("/apikeys", body("action" to "revoke", "id" to row.id)); delay(320); desk = desk?.let { now -> now.copy(keys = now.keys.filter { it.id != row.id }) }; load() }
            catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { leaving = leaving - row.id }
        }
    }
}
internal val API_TOOLS = listOf("curl" to "curl", "python" to "Python", "node" to "Node", "claude" to "Claude Code", "codex" to "Codex", "cursor" to "Cursor", "video" to "Video", "voice" to "Voice")
/** The same first steps as on the site. */
internal fun apiSample(tool: String, desk: ApiDesk, key: String = "vvvion-sk-…"): String {
    val chat = desk.models.firstOrNull { it.type == "chat" }?.id ?: "model"; val film = desk.models.firstOrNull { it.type == "video" }?.id ?: "video-model"
    return when (tool) {
        "python" -> "from openai import OpenAI\n\nclient = OpenAI(\n    base_url=\"${desk.openai}\",\n    api_key=\"$key\",\n)\nanswer = client.chat.completions.create(\n    model=\"$chat\",\n    messages=[{\"role\": \"user\", \"content\": \"ping\"}],\n)\nprint(answer.choices[0].message.content)"
        "node" -> "import OpenAI from \"openai\";\n\nconst client = new OpenAI({\n  baseURL: \"${desk.openai}\",\n  apiKey: \"$key\",\n});\nconst answer = await client.chat.completions.create({\n  model: \"$chat\",\n  messages: [{ role: \"user\", content: \"ping\" }],\n});\nconsole.log(answer.choices[0].message.content);"
        "claude" -> "export ANTHROPIC_BASE_URL=${desk.anthropic}\nexport ANTHROPIC_AUTH_TOKEN=$key\nexport ANTHROPIC_MODEL=$chat\nexport ANTHROPIC_SMALL_FAST_MODEL=$chat\nclaude"
        "codex" -> "[model_providers.vvvion]\nname = \"VVVion\"\nbase_url = \"${desk.openai}\"\nenv_key = \"VVVION_API_KEY\""
        "cursor" -> "Base URL: ${desk.openai}\nAPI key: $key\nModel: $chat"
        "video" -> "curl ${desk.openai}/videos \\\n  -H \"Authorization: Bearer $key\" \\\n  -H \"Content-Type: application/json\" \\\n  -d '{\"model\":\"$film\",\"prompt\":\"Рассвет над степью\",\"seconds\":\"5\",\"size\":\"1280x720\"}'\n\ncurl \"${desk.openai}/videos/video_ID?wait=60\" \\\n  -H \"Authorization: Bearer $key\"\n\ncurl ${desk.openai}/videos/video_ID/content \\\n  -H \"Authorization: Bearer $key\" -o clip.mp4"
        "voice" -> "curl ${desk.openai}/audio/speech \\\n  -H \"Authorization: Bearer $key\" \\\n  -H \"Content-Type: application/json\" \\\n  -d '{\"model\":\"vvvion-voice\",\"voice\":\"VVVion\",\"input\":\"Привет!\",\"response_format\":\"mp3\"}' -o voice.mp3"
        else -> "curl ${desk.openai}/chat/completions \\\n  -H \"Authorization: Bearer $key\" \\\n  -H \"Content-Type: application/json\" \\\n  -d '{\"model\":\"$chat\",\"messages\":[{\"role\":\"user\",\"content\":\"ping\"}]}'"
    }
}
private fun grouped(value: Long): String = String.format(java.util.Locale("ru"), "%,d", value)

@Composable
internal fun ApiScreen(store: ApiStore, low: Dp, onShop: () -> Unit) {
    val p = LocalPalette.current
    val shown = LocalShown.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var naming by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf<ApiKeyRow?>(null) }
    var tool by remember { mutableStateOf("curl") }
    var kind by remember { mutableStateOf("chat") }
    var words by remember { mutableStateOf("") }
    LaunchedEffect(shown) { if (shown) store.load() }
    val desk = store.desk
    Refreshable({ store.load() }, Modifier.fillMaxSize()) {
        if (desk == null) { if (store.problem != null || store.missing) Hint(tr("Страница не загрузилась", "The page did not load", "Бет жүктелмеді"), if (store.missing) tr("Сервер ещё не обновлён.", "The server is not updated yet.", "Сервер әлі жаңартылмаған.") else store.problem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } else Box(Modifier.align(Alignment.Center)) { Spinner(34.dp) } }
        else LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "top") { Column(Modifier.fillMaxWidth().plate(p, Hue.Green.ink(p), 30.dp).padding(18.dp), Arrangement.spacedBy(14.dp)) {
                Text(tr("Модели VVVion в ваших программах", "VVVion models in your own programs", "VVVion модельдері өз бағдарламаларыңызда"), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
                Address("OpenAI", desk.openai); Address("Anthropic", desk.anthropic)
                if (!desk.enabled) Text(tr("Сервис выключен: ключи работают только у администраторов.", "The service is off: keys work for administrators only.", "Қызмет өшірулі: кілттер тек әкімшілерде жұмыс істейді."), color = p.danger, fontSize = 14.sp, lineHeight = 19.sp)
            } }
            if (!desk.premium) item(key = "premium") { Column(Modifier.fillMaxWidth().plate(p, p.accent, 26.dp).padding(16.dp), Arrangement.spacedBy(10.dp)) {
                Text(tr("API открывается с Premium", "API opens with Premium", "API Premium-мен ашылады"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(tr("Ключи сохраняются. Без подписки запросы стоят, после продления снова идут.", "Keys stay. Without Premium requests stop and go on after a renewal.", "Кілттер сақталады. Жазылымсыз сұраулар тоқтайды."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                MainButton(tr("Открыть Premium", "Get Premium", "Premium алу"), Modifier.fillMaxWidth(), onClick = onShop)
            } }
            item(key = "use") { Column(Modifier.fillMaxWidth().plate(p, round = 26.dp).padding(16.dp), Arrangement.spacedBy(12.dp)) {
                Text(tr("За последние сутки", "In the last 24 hours", "Соңғы тәулікте"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Meter(tr("Запросы", "Requests", "Сұраулар"), desk.used.first, desk.caps.first); Meter(tr("Токены", "Tokens", "Токендер"), desk.used.second, desk.caps.second); Meter(tr("Картинки", "Images", "Суреттер"), desk.used.third, desk.caps.third)
                if (desk.perMinute > 0) Text(tr("Не больше ${desk.perMinute} запросов в минуту", "Up to ${desk.perMinute} requests a minute", "Минутына ${desk.perMinute} сұрауға дейін"), color = p.muted, fontSize = 13.sp)
            } }
            item(key = "keys") { PartHead(tr("Ключи", "Keys", "Кілттер")) { if (desk.premium) MainButton(tr("Создать", "Create", "Жасау")) { naming = true } } }
            store.fresh?.let { key -> item(key = "fresh") { Column(Modifier.fillMaxWidth().plate(p, p.ok, 26.dp).padding(16.dp), Arrangement.spacedBy(10.dp)) {
                Text(tr("Новый ключ. Он показан один раз", "The new key. It is shown once", "Жаңа кілт. Ол бір рет көрсетіледі"), fontWeight = FontWeight.SemiBold)
                SelectionContainer { Text(key, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { IconButton(Icons.Copy, tr("Скопировать", "Copy", "Көшіру"), Modifier.weight(1f)) { copyText(context, key) }; MainButton(tr("Я сохранил", "I saved it", "Сақтадым"), Modifier.weight(1f), quiet = true) { store.fresh = null } }
            } } }
            if (desk.keys.isEmpty()) item(key = "none") { Hint(null, if (desk.premium) tr("Ключей пока нет. Создайте первый, это секунда.", "No keys yet. The first one takes a second.", "Кілттер әлі жоқ. Біріншісін жасаңыз.") else tr("Ключей нет", "No keys", "Кілттер жоқ")) }
            items(desk.keys, key = { it.id }) { row -> AnimatedVisibility(row.id !in store.leaving, exit = shrinkVertically() + fadeOut()) {
                Row(Modifier.fillMaxWidth().plate(p, round = 22.dp).padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Mark(Lucide.Key, if (desk.premium) p.ok else p.muted, 42.dp)
                    Column(Modifier.weight(1f)) {
                        Text(row.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(row.mask, color = p.muted, fontFamily = FontFamily.Monospace, fontSize = 13.sp, maxLines = 1)
                        Text(listOf(tr("за сутки: ", "in 24 h: ", "тәулікте: ") + row.requests, if (row.usedAt > 0) tr("был в деле ", "used ", "қолданылды ") + listTime(row.usedAt) else tr("ещё не использовался", "not used yet", "әлі қолданылмаған")).joinToString(", "), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                    RoundButton(Icons.Trash, tr("Отозвать ключ", "Revoke the key", "Кілтті қайтарып алу"), { gone = row }, tint = p.danger)
                }
            } }
            item(key = "start") { PartHead(tr("Быстрый старт", "Quick start", "Жылдам бастау")) }
            item(key = "tools") { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for ((id, name) in API_TOOLS) Chip(name, tool == id) { tool = id } } }
            item(key = "code") { val code = apiSample(tool, desk); Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.well).border(1.dp, p.hair, RoundedCornerShape(22.dp))) {
                SelectionContainer { Text(code, Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 56.dp), fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp) }
                Box(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(16.dp)).background(p.elev)) { RoundButton(Icons.Copy, tr("Скопировать пример", "Copy the example", "Мысалды көшіру"), { copyText(context, code) }) }
            } }
            item(key = "models") { Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
                PartHead(tr("Модели", "Models", "Модельдер"))
                val kinds = listOf("chat" to tr("Чат", "Chat", "Чат"), "image" to tr("Картинки", "Images", "Суреттер"), "video" to tr("Видео", "Video", "Бейне"), "audio" to tr("Голос", "Voice", "Дауыс")).filter { (id, _) -> desk.models.any { it.type == id } }
                if (kinds.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for ((id, name) in kinds) Chip(name, kind == id) { kind = id } }
                if (desk.models.size > 8) SearchField(words, { words = it }, tr("Найти модель", "Find a model", "Модельді табу"))
            } }
            items(desk.models.filter { it.type == kind && (words.isBlank() || it.name.contains(words.trim(), true) || it.id.contains(words.trim(), true)) }, key = { it.type + ":" + it.id }) { row ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { copyText(context, row.id) }.padding(horizontal = 10.dp, vertical = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis); if (row.id != row.name) Text(row.id, color = p.muted, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }; Glyph(Icons.Copy, 17.dp, p.faint) }
            }
            item(key = "note") { Text(tr("Ключ личный: запросы по нему идут от вашего имени. Не публикуйте его. Работают чат, поток, инструменты, картинки, видео и озвучка.", "The key is personal: requests with it are made in your name. Do not publish it.", "Кілт жеке: ол бойынша сұраулар сіздің атыңыздан жасалады. Жарияламаңыз."), Modifier.padding(6.dp), color = p.muted, fontSize = 13.sp, lineHeight = 19.sp) }
        }
    }
    if (naming) Sheet(tr("Новый ключ", "A new key", "Жаңа кілт"), { naming = false }) {
        var name by remember { mutableStateOf("") }
        Line(tr("Для чего он", "What it is for", "Не үшін керек"), name, tr("Например, Cursor", "For example, Cursor", "Мысалы, Cursor")) { name = it.take(40) }
        IconButton(Lucide.Key, tr("Создать ключ", "Create the key", "Кілт жасау"), Modifier.padding(top = 10.dp).fillMaxWidth(), busy = store.busy) { store.create(name) { naming = false } }
    }
    gone?.let { row -> Sheet(tr("Отозвать ключ «${row.name}»?", "Revoke the key “${row.name}”?", "«${row.name}» кілтін қайтарып алу керек пе?"), { gone = null }) {
        Text(tr("Он сразу перестанет работать и исчезнет из списка. Вернуть его нельзя.", "It stops working at once and leaves the list. It cannot be brought back.", "Ол бірден тоқтап, тізімнен жоғалады. Қайтару мүмкін емес."), color = p.muted, lineHeight = 22.sp)
        ActionRow(Icons.Trash, tr("Отозвать", "Revoke", "Қайтарып алу"), danger = true) { store.revoke(row); gone = null }
    } }
}
@Composable
private fun Address(name: String, value: String) {
    val p = LocalPalette.current
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.well).clickable(role = Role.Button) { copyText(context, value) }.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name, color = p.muted, fontSize = 13.sp); Text(value.removePrefix("https://"), fontFamily = FontFamily.Monospace, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Glyph(Icons.Copy, 18.dp, p.accentText)
    }
}
@Composable
private fun Meter(name: String, used: Long, cap: Long) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row { Text(name, Modifier.weight(1f), fontSize = 15.sp); Text(grouped(used) + if (cap > 0) " / " + grouped(cap) else "", color = p.muted, fontSize = 14.sp, style = TextStyle(fontFeatureSettings = "tnum")) }
        if (cap > 0) Bar(used.toFloat() / cap, if (used >= cap * .9) p.danger else p.accent)
    }
}
