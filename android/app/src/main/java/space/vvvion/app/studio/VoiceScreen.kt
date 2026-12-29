package space.vvvion.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** The kind of a sound by its first bytes. */
internal fun soundKind(head: ByteArray): String = when { head.size < 4 -> "mp3"; head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() -> "ogg"; head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() -> "wav"; else -> "mp3" }
private fun engineName(id: String) = when (id) { "elevenlabs" -> "ElevenLabs"; "qwen-cloud" -> "Qwen Cloud"; "fish" -> "Fish Audio"; "qwen" -> "Qwen3-TTS"; "openai" -> "OpenAI"; "siliconflow" -> "SiliconFlow"; "own" -> tr("голос сохранён вами", "kept by you", "сіз сақтаған дауыс"); else -> tr("голос ответов ИИ", "the voice of AI answers", "ЖИ жауаптарының дауысы") }

private fun deedName(id: String) = when (id) {
    "speak" -> tr("Озвучка", "Speech", "Дыбыстау"); "clone" -> tr("Копия голоса", "Voice copy", "Дауыс көшірмесі"); "talk" -> tr("Диалог", "Dialogue", "Диалог"); "change" -> tr("Смена голоса", "Voice change", "Дауыс ауыстыру")
    "sound" -> tr("Звуки", "Sounds", "Дыбыстар"); "clean" -> tr("Очистка", "Clean-up", "Тазалау"); else -> tr("Новый голос", "New voice", "Жаңа дауыс")
}
private fun deedIcon(id: String) = when (id) { "speak" -> Icons.Mic; "clone" -> Lucide.Waves; "talk" -> Lucide.Bubbles; "change" -> Lucide.Swap; "sound" -> Lucide.Loud; "clean" -> Lucide.Wand; else -> Icons.Spark }

@Composable
internal fun VoiceScreen(store: VoiceStore, low: Dp) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val player = LocalVoice.current
    val context = LocalContext.current
    /** Whose voice is being chosen: -1 nobody's, -2 the one of the whole text, else the line of the talk. */
    var choosing by remember { mutableIntStateOf(-1) }
    LaunchedEffect(shown) { if (shown) store.load() }
    if (store.voices == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { if (store.problem != null) Hint(tr("Studio не загрузилась", "Studio did not load", "Studio жүктелмеді"), store.problem, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } else Spinner(32.dp) }; return }
    Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = low + 16.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp)) { for (id in VOICE_DEEDS) Chip(deedName(id), store.deed == id, deedIcon(id)) { store.deed = id } }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            val deed = store.deed
            if (!store.works(deed)) Hint(tr("Пока не подключено", "Not connected yet", "Әзірге қосылмаған"), when (deed) {
                "speak", "talk" -> tr("Голоса добавляет администратор в админке, раздел Voice Studio.", "An administrator adds voices in the admin panel, Voice Studio.", "Дауыстарды әкімші Voice Studio бөлімінде қосады.")
                "clone" -> tr("Для копии голоса нужен движок. Администратор добавляет его ключ в админке, раздел Voice Studio: Fish Audio, SiliconFlow, ElevenLabs или Qwen.", "A copy needs an engine. An administrator adds its key in the admin panel: Fish Audio, SiliconFlow, ElevenLabs or Qwen.", "Дауыс көшірмесіне қозғалтқыш керек. Әкімші оның кілтін қосады: Fish Audio, SiliconFlow, ElevenLabs немесе Qwen.")
                else -> tr("Эта функция работает через ElevenLabs. Ключ добавляет администратор в админке, раздел Voice Studio.", "This works through ElevenLabs. An administrator adds the key in the admin panel.", "Бұл ElevenLabs арқылы жұмыс істейді. Кілтті әкімші қосады.")
            }, action = tr("Проверить снова", "Check again", "Қайта тексеру")) { scope.launch { store.load() } }
            else {
                if (deed in setOf("clone", "change", "clean")) Sample(store)
                if (deed in setOf("speak", "clone", "sound", "design")) Words(store)
                if (deed == "talk") Talk(store) { choosing = it }
                if (deed == "speak" || deed == "change") store.voice?.let { voice -> Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(6.dp)) { PlateRow(Lucide.Waves, voice.name, listOf(engineName(voice.engine), voice.note).filter { it.isNotEmpty() }.distinct().joinToString(", "), Hue.Green.ink(p)) { choosing = -2 } } }
                    ?: Hint(null, tr("Подходящих голосов пока нет. Сохраните свой в «Копии голоса».", "There are no fitting voices yet. Keep your own in “Voice copy”.", "Сәйкес дауыс жоқ. Өзіңіздікін «Дауыс көшірмесінде» сақтаңыз."))
                if (deed == "design") Text(tr("Возраст, тембр, темп, настроение, хотя бы 20 символов. Голос выдуманный и никого не копирует.", "Age, timbre, pace, mood, at least 20 characters. The voice is invented and copies nobody.", "Жасы, тембрі, қарқыны, көңіл күйі, кемінде 20 таңба. Дауыс ойдан шығарылған."), Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                else Manner(store)
                IconButton(deedIcon(deed), if (store.busy) tr("Готовлю…", "Working…", "Дайындалуда…") else when (deed) { "speak", "clone" -> tr("Озвучить", "Make the sound", "Дыбыстау"); "talk" -> tr("Собрать диалог", "Make the dialogue", "Диалог құрастыру"); "change" -> tr("Сменить голос", "Change the voice", "Дауысты ауыстыру"); "clean" -> tr("Убрать шум", "Remove the noise", "Шуды алып тастау"); "sound" -> tr("Создать звук", "Make the sound", "Дыбыс жасау"); else -> tr("Придумать голос", "Invent a voice", "Дауыс ойлап табу") },
                    Modifier.fillMaxWidth(), enabled = store.ready, busy = store.busy) { player.stop(); store.make { player.toggle(it.id, it.file) } }
                if (deed == "design" && store.variants.isNotEmpty()) Variants(store)
            }
            if (store.made.isNotEmpty()) { PartHead(tr("Готово", "Done", "Дайын")); for (saying in store.made) SayingCard(store, saying, player, context, scope) }
            else Text(tr("Готовый звук можно сохранить и отправить. На сервере он не хранится.", "The finished sound can be saved and shared. It is not kept on the server.", "Дайын дыбысты сақтауға және жіберуге болады. Серверде сақталмайды."), Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
    if (choosing != -1) { val at = choosing; VoiceList(store, if (at >= 0 && at < store.lines.size) store.voiceOf(at) else store.voice, { if (at >= 0 && at < store.lines.size) store.line(store.lines[at].key, voice = it.id) else store.choose(it) }) { choosing = -1 } }
}
/** The words to say, or the description of a sound or of a voice. */
@Composable
private fun Words(store: VoiceStore) {
    val p = LocalPalette.current
    val (hint, name) = when (store.deed) {
        "sound" -> tr("Дождь по жестяной крыше, вдалеке гром", "Rain on a tin roof, distant thunder", "Қаңылтыр шатырдағы жаңбыр, алыстан күн күркірі") to tr("Какой нужен звук", "What sound you need", "Қандай дыбыс керек")
        "design" -> tr("Пожилой сказочник, низкий тёплый голос, говорит неторопливо", "An old storyteller, a low warm voice, unhurried", "Қарт ертекші, жуан жылы дауыс, асықпай сөйлейді") to tr("Опишите голос", "Describe the voice", "Дауысты сипаттаңыз")
        else -> tr("Что озвучить? Напишите или вставьте текст", "What to read? Type or paste a text", "Нені дыбыстау керек? Мәтін жазыңыз не қойыңыз") to tr("Текст для озвучки", "The text to read", "Дыбысталатын мәтін")
    }
    Column(Modifier.fillMaxWidth().plate(p, p.ok, 26.dp).padding(16.dp)) {
        BasicTextField(store.text, { store.text = it.take(store.most + 400) }, Modifier.fillMaxWidth().heightIn(min = if (store.deed in setOf("speak", "clone")) 130.dp else 76.dp).semantics { contentDescription = name }, textStyle = TextStyle(color = p.fg, fontSize = 17.sp, lineHeight = 25.sp), cursorBrush = SolidColor(p.accent), maxLines = 14,
            decorationBox = { inner -> Box { if (store.text.isEmpty()) Text(hint, color = p.faint, fontSize = 17.sp, lineHeight = 25.sp); inner() } })
        Text("${store.text.length} / ${store.most}", Modifier.align(Alignment.End), color = if (store.text.length > store.most) p.danger else p.faint, fontSize = 13.sp)
    }
}
/** Pace, manner and the kind of the file. */
@Composable
private fun Manner(store: VoiceStore) {
    val p = LocalPalette.current
    var fine by remember { mutableStateOf(false) }
    @Composable fun Choices(title: String, content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(title, Modifier.padding(end = 4.dp), color = p.muted, fontSize = 14.sp); content() }
    Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(vertical = 10.dp, horizontal = 4.dp), Arrangement.spacedBy(8.dp)) {
        if (store.deed == "speak" && store.voice?.engine != "site" || store.deed == "clone") Choices(tr("Скорость", "Speed", "Жылдамдық")) { for (speed in listOf(.8, .9, 1.0, 1.1, 1.2)) Chip("$speed×", store.speed == speed) { store.speed = speed } }
        if (store.deed == "sound") Choices(tr("Длина", "Length", "Ұзақтығы")) { for (seconds in listOf(0, 3, 5, 10, 20)) Chip(if (seconds == 0) tr("Сама", "Auto", "Өзі") else "$seconds " + tr("с", "s", "с"), store.seconds == seconds) { store.seconds = seconds } }
        Choices(tr("Файл", "File", "Файл")) { for (kind in listOf("mp3", "wav", "ogg")) Chip(kind.uppercase(), store.format == kind) { store.format = kind } }
        if (store.deed == "sound") Box(Modifier.padding(horizontal = 6.dp)) { Tick(tr("Без шва, чтобы звучал по кругу", "Seamless, to play in a loop", "Айналып ойнайтын"), store.loop) { store.loop = it } }
        if (store.deed == "clone" && store.engines.size > 1) Choices(tr("Движок", "Engine", "Қозғалтқыш")) { for (engine in store.engines) Chip(engineName(engine), store.engine == engine) { store.engine = engine } }
        if (store.tonal) {
            ActionRow(Lucide.Sliders, tr("Тонкая настройка", "Fine tuning", "Дәл баптау")) { fine = !fine }
            if (fine) for ((title, note, value, set) in listOf<Knob>(
                Knob(tr("Ровность", "Steadiness", "Тұрақтылық"), tr("меньше: живее, больше: спокойнее", "less is livelier, more is calmer", "аз болса жанды, көп болса сабырлы"), store.tone.steady) { store.tone = store.tone.copy(steady = it) },
                Knob(tr("Сходство", "Likeness", "Ұқсастық"), tr("насколько близко к образцу", "how close to the sample", "үлгіге қаншалықты жақын"), store.tone.like) { store.tone = store.tone.copy(like = it) },
                Knob(tr("Выразительность", "Expression", "Мәнерлілік"), tr("подчёркивает манеру речи", "stresses the manner of speech", "сөйлеу мәнерін күшейтеді"), store.tone.style) { store.tone = store.tone.copy(style = it) },
            )) Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { Text(title, fontSize = 15.sp); Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp); androidx.compose.material3.Slider(value.toFloat(), { set((it * 20).toInt() / 20.0) }, Modifier.semantics { contentDescription = title }, colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.line)) }
        }
    }
}
private data class Knob(val title: String, val note: String, val value: Double, val set: (Double) -> Unit)
/** Who says what, line by line. */
@Composable
private fun Talk(store: VoiceStore, onVoice: (Int) -> Unit) {
    val p = LocalPalette.current
    store.lines.forEachIndexed { at, line -> Column(Modifier.fillMaxWidth().plate(p, if (at % 2 == 0) p.accent else p.ok, 24.dp).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { onVoice(at) }.semantics(true) { contentDescription = tr("Сменить голос реплики", "Change the voice of the line", "Реплика дауысын ауыстыру") }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(Lucide.Waves, 17.dp, p.accentText); Text(store.voiceOf(at)?.name.orEmpty(), Modifier.weight(1f, false), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Glyph(Lucide.Chevron, 14.dp, p.muted) }
            if (store.lines.size > 1) RoundButton(Icons.Close, tr("Убрать реплику", "Remove the line", "Репликаны алып тастау"), { store.dropLine(line.key) })
        }
        Field(line.text, { store.line(line.key, text = it.take(1_000)) }, tr("Что говорит этот голос", "What this voice says", "Бұл дауыс не айтады"), Modifier.fillMaxWidth().padding(end = 8.dp), lines = 6)
    } }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { IconButton(Icons.Plus, tr("Ещё реплика", "One more line", "Тағы реплика"), quiet = true, enabled = store.lines.size < 20) { store.addLine() }; Text("${store.lines.sumOf { it.text.length }} / 3000", color = p.faint, fontSize = 13.sp) }
}
@Composable
private fun Variants(store: VoiceStore) {
    val p = LocalPalette.current
    val player = LocalVoice.current
    PartHead(tr("Варианты", "Variants", "Нұсқалар"))
    Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(10.dp), Arrangement.spacedBy(4.dp)) {
        if (store.works("clone")) Line(tr("Имя, чтобы оставить голос себе", "A name to keep the voice", "Дауысты сақтау үшін атау"), store.name) { store.name = it.take(40) }
        store.variants.forEachIndexed { at, file -> Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            RoundButton(if (player.playing == file.name && !player.paused) Icons.Pause else Icons.Play, tr("Слушать вариант ${at + 1}", "Play variant ${at + 1}", "${at + 1}-нұсқаны тыңдау"), { player.toggle(file.name, file) })
            Text(tr("Вариант ", "Variant ", "Нұсқа ") + (at + 1), Modifier.weight(1f)); if (store.works("clone")) MainButton(tr("Оставить", "Keep", "Қалдыру"), quiet = true, enabled = !store.keeping) { store.keepVariant(file) { store.name = ""; store.deed = "speak" } }
        } }
    }
}
@Composable
private fun SayingCard(store: VoiceStore, saying: Saying, player: VoicePlayback, context: Context, scope: CoroutineScope) {
    val p = LocalPalette.current
    val on = player.playing == saying.id
    fun file(): ChatFile { val kind = soundKind(saying.file.inputStream().use { input -> ByteArray(4).also { input.read(it) } }); return ChatFile(saying.id, "vvvion-voice-${saying.id.takeLast(12).substringBefore('.')}.$kind", when (kind) { "ogg" -> "audio/ogg"; "wav" -> "audio/wav"; else -> "audio/mpeg" }, saying.file.length()) }
    Column(Modifier.fillMaxWidth().plate(p, round = 22.dp).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        Text(saying.text, Modifier.padding(end = 8.dp), fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AccentButton(if (on && !player.paused) Icons.Pause else Icons.Play, if (on && !player.paused) tr("Пауза", "Pause", "Кідірту") else tr("Слушать", "Play", "Тыңдау"), { player.toggle(saying.id, saying.file) })
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), Arrangement.spacedBy(5.dp)) { Text(saying.voice + if (on && player.total > 0) ", ${duration(player.at.toInt())} / ${duration(player.total.toInt())}" else "", color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Bar(if (on && player.total > 0) player.at / player.total else 0f, p.accent, Modifier.height(4.dp)) }
            RoundButton(Icons.Save, tr("Сохранить", "Save", "Сақтау"), { scope.launch { ChatFiles.keepFile(context, saying.file, file().name) } })
            RoundButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), { scope.launch { ChatFiles.hand(context, saying.file, file(), true) } })
            RoundButton(Icons.Trash, tr("Удалить", "Delete", "Өшіру"), { if (on) player.stop(); store.forget(saying) })
        }
    }
}
/** The sample of a voice: recorded here or taken from a file, with the permission of its owner. */
@Composable
private fun Sample(store: VoiceStore) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val player = LocalVoice.current
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    fun finish() { recording = false; val taken = recorder.finish(); if (taken == null || seconds < 3) context.toast(tr("Нужно хотя бы 3 секунды", "At least 3 seconds are needed", "Кемінде 3 секунд керек")) else store.sample = taken }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    LaunchedEffect(recording) { while (recording) { seconds = recorder.seconds; if (seconds >= if (store.deed == "clone") 60 else 240) finish(); delay(250) } }
    Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Text(if (store.deed == "clone") tr("Образец голоса", "The sample of the voice", "Дауыс үлгісі") else tr("Ваша запись", "Your recording", "Сіздің жазбаңыз"), fontWeight = FontWeight.SemiBold)
        val sample = store.sample
        if (recording) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.danger.copy(alpha = .14f)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Box(Modifier.size(12.dp).clip(CircleShape).background(p.danger)); Text(tr("Запись ", "Recording ", "Жазылуда ") + duration(seconds), Modifier.weight(1f), fontWeight = FontWeight.Medium); MainButton(tr("Готово", "Done", "Дайын"), onClick = ::finish) }
        else if (sample != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.soft), verticalAlignment = Alignment.CenterVertically) { RoundButton(if (player.playing == "sample" && !player.paused) Icons.Pause else Icons.Play, tr("Слушать образец", "Play the sample", "Үлгіні тыңдау"), { player.toggle("sample", sample.file) }); Text(sample.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); RoundButton(Icons.Close, tr("Убрать образец", "Remove the sample", "Үлгіні алып тастау"), { player.stop(); store.sample = null }) }
        else {
            Text(when (store.deed) { "clone" -> tr("Лучше 10–30 секунд спокойной речи одного человека без музыки. Подойдёт аудио или видео до 12 МБ.", "Best is 10–30 seconds of calm speech of one person without music. Audio or video up to 12 MB.", "Бір адамның музыкасыз 10–30 секунд сабырлы сөзі жақсы. 12 МБ дейін аудио не бейне."); "change" -> tr("Слова, паузы и интонация останутся, сменится только голос. До 12 МБ.", "Words, pauses and intonation stay, only the voice changes. Up to 12 MB.", "Сөздер мен интонация қалады, тек дауыс өзгереді. 12 МБ дейін."); else -> tr("Уберём шум, эхо и музыку, оставим речь. Аудио или видео до 12 МБ.", "Noise, echo and music go, the speech stays. Audio or video up to 12 MB.", "Шуды, жаңғырықты, музыканы алып тастап, сөзді қалдырамыз. 12 МБ дейін.") }, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                IconButton(Icons.Mic, tr("Записать", "Record", "Жазу"), Modifier.weight(1f)) { host.askMicrophone { if (it) { player.stop(); seconds = 0; recording = recorder.start() } } }
                IconButton(Lucide.Clip, tr("Файл", "File", "Файл"), Modifier.weight(1f), quiet = true) { host.pickFiles { uris -> uris.firstOrNull()?.let { uri -> store.scope.launch { val taken = ChatFiles.take(context, uri); if (taken == null || !taken.mime.startsWith("audio/") && !taken.mime.startsWith("video/") || taken.size > SAMPLE_MOST) context.toast(tr("Нужна запись или видео до 12 МБ", "A recording or a video up to 12 MB is needed", "12 МБ дейін жазба не бейне керек")) else store.sample = taken } } } }
            }
        }
        if (store.deed == "clone") Line(tr("Что сказано в образце", "What is said in the sample", "Үлгіде не айтылған"), store.words, tr("Необязательно, но так точнее", "Optional, but closer with it", "Міндетті емес, бірақ дәлірек")) { store.words = it.take(1_000) }
        if (store.deed != "clean") Tick(tr("Это мой голос, или его владелец разрешил так его использовать", "This is my voice, or its owner allowed this use", "Бұл менің дауысым немесе иесі рұқсат берген"), store.consent) { store.consent = it }
        if (store.deed == "clone" && sample != null && store.consent) {
            Line(tr("Имя, чтобы сохранить голос", "A name to keep the voice", "Дауысты сақтау үшін атау"), store.name) { store.name = it.take(40) }
            IconButton(Icons.Bookmark, tr("Сохранить голос", "Keep the voice", "Дауысты сақтау"), Modifier.fillMaxWidth(), quiet = true, enabled = store.name.isNotBlank(), busy = store.keeping) { store.keep(sample.file, store.name, store.words.trim()) { store.name = "" } }
            Text(tr("Без сохранения запись нигде не остаётся. Сохранённый голос видите только вы и можете удалить в любой момент.", "Without keeping, the recording stays nowhere. Only you see a kept voice and can delete it any time.", "Сақтамасаңыз, жазба еш жерде қалмайды. Сақталған дауысты тек сіз көресіз."), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
@Composable
private fun VoiceList(store: VoiceStore, now: Timbre?, onPick: (Timbre) -> Unit, onClose: () -> Unit) = Sheet(tr("Голос", "Voice", "Дауыс"), onClose, scroll = false) {
    val p = LocalPalette.current
    val player = LocalVoice.current
    val wire = LocalWire.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val all = if (store.deed == "change") store.changers else store.all
    var sure by remember { mutableStateOf("") }
    if (all.size > 8) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(48.dp).clip(CircleShape).background(p.soft).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(Lucide.Find, 18.dp, p.muted); Field(query, { query = it.take(40) }, tr("Имя, язык, характер", "Name, language, character", "Аты, тілі, мінезі"), Modifier.weight(1f), capital = false) }
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) { items(all.filter { query.isBlank() || (it.name + " " + it.note).contains(query.trim(), true) }, key = { it.id }) { voice -> val on = voice.id == now?.id
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(18.dp)).background(if (on) p.tint else androidx.compose.ui.graphics.Color.Transparent).border(1.dp, if (on) p.edge else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(18.dp)).clickable(role = Role.RadioButton) { onPick(voice); onClose() }.padding(start = 12.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) { Text(voice.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(listOf(engineName(voice.engine), voice.note).filter { it.isNotEmpty() }.joinToString(", "), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (voice.preview.startsWith("https://")) RoundButton(if (player.playing == voice.id && !player.paused) Icons.Pause else Icons.Play, tr("Послушать: ", "Listen: ", "Тыңдау: ") + voice.name, { store.scope.launch { val file = File(ChatFiles.folder(context, "voice-studio"), "preview-" + voice.id.filter { it.isLetterOrDigit() }); try { if (file.length() == 0L) wire.fetch(voice.preview, file); player.toggle(voice.id, file) } catch (error: WireError) { context.toast(error.message.orEmpty()) } } })
            if (voice.engine == "own") {
                RoundButton(if (player.playing == voice.id && !player.paused) Icons.Pause else Icons.Play, tr("Послушать: ", "Listen: ", "Тыңдау: ") + voice.name, { store.scope.launch { store.recording(voice)?.let { player.toggle(voice.id, it) } } })
                RoundButton(Icons.Trash, if (sure == voice.id) tr("Нажмите ещё раз, чтобы удалить", "Tap again to delete", "Өшіру үшін тағы басыңыз") else tr("Удалить: ", "Delete: ", "Өшіру: ") + voice.name, { if (sure == voice.id) { sure = ""; store.drop(voice) } else { sure = voice.id; context.toast(tr("Нажмите ещё раз, чтобы удалить голос", "Tap again to delete the voice", "Дауысты өшіру үшін тағы басыңыз")) } }, tint = if (sure == voice.id) p.danger else null)
            }
            if (on) Glyph(Icons.Check, 19.dp, p.accentText, Modifier.padding(end = 10.dp))
        }
    } }
}
