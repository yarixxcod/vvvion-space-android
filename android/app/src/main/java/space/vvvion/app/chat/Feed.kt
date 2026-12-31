package space.vvvion.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class Author(val who: Person, val admin: Boolean, val premium: Boolean)
internal data class PostCard(val kind: String, val id: String, val title: String, val note: String, val path: String, val thumb: String?, val embed: String?)
internal data class Post(
    val id: String, val parentId: String?, val at: Long, val mine: Boolean, val author: Author, val text: String?, val nodes: List<PostNode>?,
    val likes: Int, val liked: Boolean, val replies: Int, val files: List<ChatFile>, val cards: List<PostCard>,
)
internal fun readPost(row: JSONObject): Post {
    val author = row.optJSONObject("author") ?: JSONObject()
    return Post(row.optString("id"), row.text("parentId"), serverTime(row.optString("createdAt")), row.optBoolean("mine"), Author(readPerson(author), author.optBoolean("admin"), author.optBoolean("premium")),
        row.text("text"), if (row.has("nodes")) readNodes(row.optJSONArray("nodes")) else null, row.optInt("likes"), row.optBoolean("liked"), row.optInt("replies"),
        row.optJSONArray("files").each { ChatFile(it.optString("id"), it.optString("name"), it.optString("mime"), it.optLong("size"), url = it.text("url")) },
        row.optJSONArray("cards").each { PostCard(it.optString("kind"), it.optString("id"), it.optString("title"), it.optString("note"), it.optString("path"), it.text("thumb"), it.text("embed")) })
}
/** The words of a rich post for the clipboard. */
internal fun postWords(nodes: List<PostNode>): String {
    val out = StringBuilder()
    fun walk(node: PostNode) { when (node) { is PostNode.Words -> out.append(node.text.replace(Regex("\\s+"), " ")); is PostNode.Mark -> { node.kids.forEach(::walk); if (node.tag in setOf("p", "div", "h1", "h2", "h3", "h4", "li", "tr", "br", "pre", "blockquote")) out.append('\n') } } }
    nodes.forEach(::walk)
    return out.toString().replace(Regex(" *\\n[ \\n]*"), "\n").trim()
}
internal fun Post.flipped() = copy(liked = !liked, likes = maxOf(0, likes + if (liked) -1 else 1))
/** Pages meet at their edges when somebody writes between two requests: a post is never shown twice. */
internal fun addPage(old: List<Post>, more: List<Post>): List<Post> { val ids = old.mapTo(HashSet()) { it.id }; return old + more.filter { it.id !in ids } }

internal data class FeedFilter(val query: String = "", val sort: String = "newest", val after: Long = 0, val before: Long = 0, val minLikes: Int = 0, val liked: Boolean = false) {
    /** Something besides the words and the usual order narrows the feed. */
    val narrow get() = after > 0 || before > 0 || minLikes > 0 || liked
    fun address(offset: Int): String {
        val parts = ArrayList<String>()
        if (query.isNotBlank()) parts += "q=" + escape(query.trim())
        parts += "sort=$sort"
        if (after > 0) parts += "after=" + escape(stamp(after))
        if (before > 0) parts += "before=" + escape(stamp(before))
        if (minLikes > 0) parts += "minLikes=$minLikes"
        if (liked) parts += "liked=1"
        if (offset > 0) parts += "offset=$offset"
        return "/circle/wall?" + parts.joinToString("&")
    }
    private fun stamp(at: Long) = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(at))
}

internal data class Source(val id: String, val title: String, val note: String, val mime: String, val bytes: Long, val url: String?)
/** What is being written. It waits here if the editor is closed. */
internal data class PostDraft(val words: TextFieldValue = TextFieldValue(""), val files: List<Picked> = emptyList(), val clips: List<Source> = emptyList(), val megas: List<Source> = emptyList()) {
    val empty get() = words.text.isBlank() && files.isEmpty() && clips.isEmpty() && megas.isEmpty()
    /** The words and the marks of the site for a video and a file of the big disk. */
    fun body(): String {
        val marks = clips.map { "⟦screen:${it.id}⟧" } + megas.map { "⟦mega:${it.id}⟧" }
        val room = POST_MAX - marks.sumOf { it.length + 1 }
        return (listOf(words.text.trim().take(maxOf(0, room))) + marks).filter { it.isNotEmpty() }.joinToString("\n")
    }
}
internal const val POST_MAX = 20_000
internal const val POST_FILES = 10
private const val MB = 1_000_000L
/** The same limits as on the site. Null: the file fits. */
internal fun postFileProblem(mime: String, size: Long): String? = when {
    mime.startsWith("image/") -> if (size > 3 * MB) tr("Фото больше 3 МБ", "The photo exceeds 3 MB", "Фото 3 МБ-тан үлкен") else null
    mime == "video/mp4" || mime == "video/webm" -> if (size > 12 * MB) tr("Видео больше 12 МБ", "The video exceeds 12 MB", "Бейне 12 МБ-тан үлкен") else null
    mime == "application/pdf" || mime == "text/plain" || mime == "application/zip" -> if (size > 8 * MB) tr("Файл больше 8 МБ", "The file exceeds 8 MB", "Файл 8 МБ-тан үлкен") else null
    else -> tr("Подойдут фото, видео MP4 и WebM, PDF, текст и ZIP", "Photos, MP4 and WebM videos, PDF, text and ZIP will do", "Фото, MP4 және WebM бейне, PDF, мәтін және ZIP жарайды")
}

/** The feed: the page of posts with its filters, one open discussion and what is being written. */
internal class FeedStore(val scope: CoroutineScope, val wire: ChatWire, private val context: Context) {
    var posts by mutableStateOf<List<Post>?>(null); private set
    var filter by mutableStateOf(FeedFilter()); private set
    var hasMore by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var loadingMore by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    /** The server has no feed for the app yet: the page of the site shows it. */
    var missing by mutableStateOf(false); private set
    var thread by mutableStateOf<String?>(null); private set
    var talk by mutableStateOf<List<Post>?>(null); private set
    var talkProblem by mutableStateOf<String?>(null); private set
    /** The editor of a new post is open. */
    var writing by mutableStateOf(false)
    var draft by mutableStateOf(PostDraft())
    var answer by mutableStateOf(PostDraft())
    /** How much of a post has gone; 1: it is being checked. Null: nothing is sent. */
    var sending by mutableStateOf<Float?>(null); private set
    /** Grows when the menu asks for the top of the feed. */
    var toTop by mutableStateOf(0)
    private var next = 0
    private var job: Job? = null
    private var readAt = 0L

    fun start() { if (posts == null || System.currentTimeMillis() - readAt > 60_000) refresh() }
    fun narrow(value: FeedFilter) { if (value == filter) return; val typed = value.query != filter.query; filter = value; refresh(if (typed) 320 else 0) }
    fun refresh(after: Long = 0) {
        job?.cancel()
        loading = true
        job = scope.launch {
            delay(after)
            try {
                val page = wire.get(filter.address(0))
                posts = page.optJSONArray("posts").each(::readPost)
                hasMore = page.optBoolean("hasMore")
                next = page.optInt("nextOffset")
                problem = null
                readAt = System.currentTimeMillis()
            } catch (error: WireError) {
                if (error.status == 404 && posts == null) missing = true
                problem = error.message
            }
            loading = false
        }
    }
    fun more() {
        if (loadingMore || loading || !hasMore) return
        loadingMore = true
        val asked = filter
        scope.launch {
            try {
                val page = wire.get(asked.address(next))
                if (asked == filter && !loading) { posts = addPage(posts.orEmpty(), page.optJSONArray("posts").each(::readPost)); hasMore = page.optBoolean("hasMore"); next = page.optInt("nextOffset") }
            } catch (_: WireError) { delay(1_500) }
            loadingMore = false
        }
    }
    fun open(id: String) { if (thread != id) { thread = id; talk = null; answer = PostDraft() }; readTalk() }
    fun close() { thread = null }
    fun readTalk() {
        val id = thread ?: return
        talkProblem = null
        scope.launch { try { val rows = wire.get("/circle/wall?id=${escape(id)}").optJSONArray("posts").each(::readPost); if (thread == id) talk = rows } catch (error: WireError) { if (thread == id && talk == null) talkProblem = error.message } }
    }

    private fun change(id: String, how: (Post) -> Post) { posts = posts?.map { if (it.id == id) how(it) else it }; talk = talk?.map { if (it.id == id) how(it) else it } }
    fun like(post: Post, on: Boolean = !post.liked) {
        if (on == post.liked) return
        change(post.id) { it.flipped() }
        scope.launch {
            try { val said = wire.post("/circle/act", body("action" to "post-like", "postId" to post.id, "on" to on)); change(post.id) { if (it.liked == on) it.copy(likes = said.optInt("likes")) else it } }
            catch (error: WireError) { change(post.id) { if (it.liked == on) it.flipped() else it }; context.toast(error.message.orEmpty()) }
        }
    }
    fun delete(post: Post) = scope.launch {
        val before = posts to talk
        posts = posts?.filter { it.id != post.id }
        talk = talk?.filter { it.id != post.id }
        if (post.parentId == null && thread == post.id) thread = null
        if (post.parentId != null) change(post.parentId) { it.copy(replies = maxOf(0, it.replies - 1)) }
        try { wire.post("/circle/act", body("action" to "post-delete", "postId" to post.id)) } catch (error: WireError) { posts = before.first; talk = before.second; context.toast(error.message.orEmpty()) }
    }
    suspend fun link(post: Post): String = "https://vvvion.space" + wire.post("/circle/act", body("action" to "post-share", "postId" to post.id)).optString("path")
    fun sharing(post: Post) = scope.launch { try { ChatFiles.shareText(context, link(post)) } catch (error: WireError) { context.toast(error.message.orEmpty()) } }
    suspend fun report(post: Post, reason: String, comment: String) { wire.post("/circle/act", body("action" to "post-report", "postId" to post.id, "reason" to reason, "comment" to comment)) }
    suspend fun preview(words: String): Post? = wire.post("/circle/act", body("action" to "post-preview", "text" to words)).let { row -> readPost(row) }
    suspend fun sources(tab: String): List<Source> = wire.get("/circle/wall?sources=$tab").optJSONArray("items").each { Source(it.optString("id"), it.optString("title"), it.optString("note"), it.optString("mime"), it.optLong("bytes"), it.text("url")) }

    /** Photos lose their size and their hidden notes before they are sent; the rest goes as it is. */
    suspend fun attach(taken: Picked): Picked {
        val ready = if (taken.mime.startsWith("image/") && taken.mime != "image/gif") redraw(context, taken, 1_600).also { if (it.file != taken.file) taken.file.delete() } else taken
        val kind = if (ready.mime == "application/x-zip-compressed" || ready.mime == "application/octet-stream" && ready.name.endsWith(".zip", true)) "application/zip" else ready.mime
        postFileProblem(kind, ready.size)?.let { ready.file.delete(); throw WireError(400, it) }
        return ready.copy(mime = kind)
    }
    var later by mutableStateOf<List<LaterItem>>(emptyList()); private set
    private suspend fun askLater() {
        later = wire.get("/circle/wall?later=1").optJSONArray("posts").each { row -> if (!row.has("dueAt")) null else LaterItem(row.optString("id"), row.optString("plain"), serverTime(row.optString("dueAt")), note = row.optJSONArray("files").each { it.optString("name") }.joinToString(", ").ifEmpty { tr("Запись", "Post", "Жазба") }) }
    }
    fun readLater() = scope.launch { try { askLater() } catch (_: WireError) { } }
    suspend fun changeLater(id: String, what: String, at: Long?): Boolean = try { wire.post("/circle/act", body("action" to "post-later", "postId" to id, "do" to what, "dueAt" to at?.let(::laterStamp))); true }
        catch (error: WireError) { context.toast(error.message.orEmpty()); false } finally { try { askLater() } catch (_: WireError) { }; if (what == "now") refresh() }
    suspend fun publish(what: PostDraft, parent: String?, at: Long? = null): Boolean {
        if (sending != null || what.empty) return false
        if (what.files.sumOf { it.size } > 20 * MB) { context.toast(tr("Вложения вместе больше 20 МБ", "The files together exceed 20 MB", "Файлдар бірге 20 МБ-тан үлкен")); return false }
        sending = 0f
        return try {
            wire.form("/circle/wall", buildMap { put("body", what.body()); if (parent != null) put("parentId", parent); if (at != null) put("dueAt", laterStamp(at)) }, what.files) { part -> scope.launch { if (sending != null) sending = part } }
            for (file in what.files) file.file.delete()
            if (at != null) { draft = PostDraft(); readLater() } else if (parent == null) { draft = PostDraft(); refresh(); toTop++ } else { answer = PostDraft(); change(parent) { it.copy(replies = it.replies + 1) }; readTalk() }
            true
        } catch (error: WireError) { context.toast(error.message.orEmpty()); false } finally { sending = null }
    }
}
