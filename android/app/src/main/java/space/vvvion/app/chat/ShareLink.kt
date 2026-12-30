package space.vvvion.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** Something that is given out: by a link that opens for everyone, as words, or as the file itself. */
internal class ToShare(
    val title: String, /** What a person with the link sees. */ val note: String, /** Null: there is no account to keep the page. */ val link: (suspend () -> String)?,
    val words: (suspend () -> String)? = null, val file: (suspend () -> Unit)? = null,
)
/** Gives out what is made in one talk with the assistant. Absent where there is no account or no such talk. */
internal class Sharer(private val wire: ChatWire, private val chat: () -> String?, val show: (ToShare) -> Unit) {
    private suspend fun ask(path: String, vararg pairs: Pair<String, Any?>): String {
        val id = chat() ?: throw WireError(404, tr("Диалог ещё не сохранён", "The chat is not saved yet", "Диалог әлі сақталмаған"))
        return wire.post(path, body(*pairs).put("chatId", id)).optString("url").ifEmpty { throw WireError(502, tr("Ссылка не создалась", "The link was not created", "Сілтеме жасалмады")) }
    }
    /** The page alone, without the talk around it. A page too small to have a place of its own goes with its answer. */
    suspend fun page(code: String, turn: String) = try { ask("/projects", "action" to "share", "code" to code) } catch (error: WireError) { if (error.status != 404 || turn.isEmpty()) throw error; talk(turn) }
    /** One answer with its question, steps and files; the whole talk without [turn]. */
    suspend fun talk(turn: String? = null) = if (turn == null) ask("/ai/act", "action" to "share") else ask("/ai/act", "action" to "share", "messageId" to turn)
}
internal val LocalSharer = compositionLocalOf<Sharer?> { null }
/** The answer the files below belong to. */
internal val LocalTurnId = compositionLocalOf { "" }
internal fun talkNote() = tr("Откроется копия разговора: ваш вион, шаги, файлы и страницы. Вход не нужен. Новые сообщения в неё не попадут.", "It opens a copy of the chat: your vion, the steps, files and pages. No sign-in. New messages do not get into it.", "Әңгіменің көшірмесі ашылады: вионыңыз, қадамдар, файлдар мен беттер. Кіру қажет емес. Жаңа хабарламалар оған түспейді.")
internal fun pageNote() = tr("Страница откроется целиком в любом браузере. Вход не нужен. После правок ссылка останется той же.", "The page opens whole in any browser. No sign-in. The link stays the same after edits.", "Бет кез келген браузерде толық ашылады. Кіру қажет емес. Түзетуден кейін сілтеме сол күйінде қалады.")
/** Words as a file of their own, to hand them to another app. */
internal suspend fun handText(context: Context, name: String, text: String) = ChatFiles.hand(context, File(ChatFiles.folder(context, "export"), name.replace('/', ' ').take(90)).apply { parentFile?.mkdirs(); writeText(text) }, ChatFile("", name, webMime(name), 0), true)

@Composable
internal fun ShareSheet(what: ToShare, onClose: () -> Unit) = Sheet(tr("Поделиться", "Share", "Бөлісу"), onClose) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    /** The link is made once, whatever is done with it then. */
    fun linked(name: String, then: (String) -> Unit) { if (busy.isEmpty()) scope.launch { busy = name; try { if (link.isEmpty()) link = what.link?.invoke().orEmpty(); if (link.isNotEmpty()) then(link) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = "" } } }
    fun away(work: suspend () -> Unit) { if (busy.isEmpty()) scope.launch { busy = "away"; try { work(); onClose() } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = "" } } }
    Text(what.title, fontSize = 16.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    if (what.link != null) {
        Text(what.note, Modifier.padding(top = 4.dp, bottom = 14.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        if (link.isNotEmpty()) Text(link, Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.soft).padding(15.dp, 12.dp), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
        MainButton(if (busy == "send") tr("Создаю ссылку…", "Making the link…", "Сілтеме жасалуда…") else tr("Поделиться ссылкой", "Share the link", "Сілтемемен бөлісу"), Modifier.fillMaxWidth(), busy.isEmpty()) { linked("send") { ChatFiles.shareText(context, it) } }
        MainButton(if (busy == "copy") tr("Создаю ссылку…", "Making the link…", "Сілтеме жасалуда…") else tr("Скопировать ссылку", "Copy the link", "Сілтемені көшіру"), Modifier.padding(top = 8.dp).fillMaxWidth(), busy.isEmpty(), quiet = true) { linked("copy") { copyText(context, it) } }
        Spacer(Modifier.height(6.dp))
    }
    what.file?.let { ActionRow(Icons.File, tr("Отправить файлом", "Send as a file", "Файл ретінде жіберу")) { away(it) } }
    what.words?.let { ActionRow(Lucide.Lines, tr("Отправить текстом", "Send as text", "Мәтін ретінде жіберу")) { away { ChatFiles.shareText(context, it().take(90_000)) } } }
}
