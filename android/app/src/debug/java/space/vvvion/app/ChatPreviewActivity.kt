package space.vvvion.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Debug visual fixture of the native chats: sample answers, no account and no network. */
class ChatPreviewActivity : ComponentActivity() {
    private lateinit var desk: ChatDesk
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val light = intent.getBooleanExtra("light", false)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
        window.decorView.setBackgroundColor(if (light) 0xFFFFFCF8.toInt() else 0xFF141417.toInt())
        desk = ChatDesk(this, SampleWire(), coil.ImageLoader.Builder(this).build())
        desk.palette = if (light) ChatPalette.Light else ChatPalette.Dark
        desk.visible = true
        val host = ChatHost({ }, { }, { }, { it(false) }, { }, { })
        setContentView(ComposeView(this).apply { setContent { Box(Modifier.safeDrawingPadding()) { ChatRoot(desk, host) { } } } })
        when (intent.getStringExtra("screen")) {
            "list" -> desk.place = "people"
            "room" -> { desk.place = "people"; desk.people.show("room-felmochka") }
            "digest" -> { desk.place = "people"; desk.scope.launch { desk.people.show("room-felmochka").join(); delay(400); desk.people.open?.ask("") } }
            "ai" -> desk.ai.open("chat-sample-1")
            "ask" -> { desk.ai.draft = "Что решили?"; desk.ai.submit() }
        }
    }
    override fun onDestroy() { desk.close(); super.onDestroy() }
}

private class SampleWire : ChatWire {
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS'+00'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun ago(minutes: Int) = stamp.format(Date(System.currentTimeMillis() - minutes * 60_000L))
    private fun room(id: String, title: String, preview: String, minutes: Int, extra: JSONObject.() -> Unit = {}) = JSONObject().put("id", id).put("kind", "dm").put("title", title).put("preview", preview).put("at", ago(minutes)).put("unread", 0).put("peerId", "u-$id").apply(extra)
    private fun message(id: String, mine: Boolean, text: String, minutes: Int, extra: JSONObject.() -> Unit = {}) = JSONObject().put("id", id).put("userId", if (mine) "me" else "u").put("name", if (mine) "Ярослав" else "Felmochka").put("body", text).put("mine", mine).put("createdAt", ago(minutes)).put("read", minutes > 10).apply(extra)
    private fun file(id: String, name: String, mime: String, size: Int) = JSONArray().put(JSONObject().put("id", id).put("name", name).put("mime", mime).put("size", size))
    override fun signedIn() = true
    override suspend fun get(path: String): JSONObject = when {
        path == "/circle/rooms" -> JSONObject().put("me", JSONObject().put("id", "me").put("name", "Ярослав"))
            .put("rooms", JSONArray().put(room("room-felmochka", "Felmochka", "Наброски нового экрана", 3) { put("online", true) }).put(room("room-core", "Разработка Core", "ssh-fix-commands.txt", 95) { put("kind", "group"); put("unread", 3); put("files", true) })
                .put(room("room-aigerim", "Айгерим", "Утвердили лавандовый акцент, завтра отдаю макеты", 1500) { put("mine", true) }).put(room("room-saved", "Избранное", "Чек-лист релиза", 3000) { put("saved", true); put("peerId", JSONObject.NULL) }))
            .put("friends", JSONArray().put(JSONObject().put("id", "u-room-felmochka").put("name", "Felmochka"))).put("requests", JSONArray().put(JSONObject().put("id", "u9").put("name", "Борис")))
        path.startsWith("/circle/room?") -> JSONObject().put("hasMore", false).put("rows", JSONArray()
            .put(message("m1", true, "Посмотри вакансию https://hh.kz/vacancy/140210611 и приложение https://hh.kz/mobile", 1500))
            .put(message("m2", false, "Круто, сейчас гляну! Скинь ещё команды для SSH и голосовое с пояснением", 1490) { put("likes", 1); put("liked", true) })
            .put(message("m3", true, "", 60) { put("files", file("f1", "ssh-fix-commands.txt", "text/plain", 7100)) })
            .put(message("m4", true, "", 55) { put("files", file("v1", "voice.ogg", "audio/ogg", 99_000)) })
            .put(message("m5", false, "", 50) { put("files", file("f2", "budget-2026.pdf", "application/pdf", 1_468_006)) })
            .put(message("m6", true, "- Обсудили вакансию на **hh.kz**\n- Команды SSH лежат в `ssh-fix-commands.txt`", 20) { put("ai", true) })
            .put(message("m7", false, "Супер, спасибо", 6) { put("replyTo", JSONObject().put("id", "m3").put("name", "Ярослав").put("body", "")); put("editedAt", ago(5)) })
            .put(message("m8", true, "Завтра созвон в 11:00, ок?", 2)))
        path.startsWith("/circle/peek") -> JSONObject().put("text", "# Перезапуск и проверка SSH\nsudo systemctl restart sshd\nsudo ufw allow 22/tcp && ufw status")
        path.startsWith("/circle/link") -> JSONObject().put("title", "Мобильные приложения, HeadHunter").put("description", "Откликайтесь на вакансии и общайтесь с работодателями.")
        path == "/circle/stickers" -> JSONObject().put("packs", JSONArray().put(JSONObject().put("title", "Коты").put("items", JSONArray().put(JSONObject().put("code", "cat").put("url", "").put("label", "Кот")))))
        path == "/models" -> JSONObject("""{"default":"m","models":[{"id":"m","displayName":"GPT-5","type":"chat","contextKb":400,"premium":false}]}""")
        path == "/ai/chats" -> JSONObject().put("chats", JSONArray().put(JSONObject().put("id", "chat-sample-1").put("title", "План релиза").put("preview", "Готово").put("at", System.currentTimeMillis())))
        path.startsWith("/ai/chat?") -> JSONObject().put("title", "План релиза").put("messages", JSONArray()
            .put(JSONObject().put("id", "a1").put("role", "user").put("text", "Сравни два способа выкатки и дай команду").put("at", 1))
            .put(JSONObject().put("id", "a2").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("text", "## Коротко\nБерите **синий и зелёный** вариант: откат занимает секунды.\n\n| Способ | Откат | Память |\n|---|---|---|\n| Замена | минуты | меньше |\n| Два сервера | секунды | больше |\n\n```bash\n# проверка\nsystemctl status caddy\n```\n\n1. Проверьте место на диске\n2. Запустите новую версию")
                .put("steps", JSONArray().put(JSONObject().put("id", "s").put("label", "Ищу в интернете").put("detail", "blue green deploy").put("status", "done"))).put("sources", JSONArray().put(JSONObject().put("title", "Blue-green deployment").put("url", "https://martinfowler.com/bliki/BlueGreenDeployment.html")))))
        else -> JSONObject()
    }
    override suspend fun post(path: String, body: JSONObject, key: String): JSONObject { delay(150); return if (path == "/circle/ask") JSONObject().put("model", "GPT-5").put("text", "- Обсудили вакансию на **hh.kz**.\n- Передан файл **ssh-fix-commands.txt**.\n- Созвон **завтра в 11:00**, ответа ещё нет.") else JSONObject().put("id", "x-${System.nanoTime()}") }
    override fun events(path: String, body: JSONObject?, key: String, after: String): Flow<ServerEvent> = flow {
        if (path != "/chat") { delay(60_000); return@flow }
        for (part in listOf("Решили ", "созвониться ", "**завтра в 11:00**.")) { delay(120); emit(ServerEvent("", JSONObject().put("delta", part).toString(), "1")) }
        emit(ServerEvent("", """{"done":true}""", "2"))
    }
    override suspend fun download(path: String, into: File, onProgress: (Float) -> Unit) { throw WireError(0, "sample") }
    override suspend fun transcribe(file: File, mime: String) = ""
    override fun picture(address: String) = address
}
