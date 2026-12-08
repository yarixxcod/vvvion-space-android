package space.vvvion.shell

import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

internal data class NativeTurn(val id: String, val prompt: String, val answer: String = "", val complete: Boolean = false)
internal const val NativeDraftLimit = 12_000
private const val NativeContextBudget = 44_000

internal data class NativeAgentTools(val web: Boolean = true, val image: Boolean = true, val files: Boolean = false) {
    fun payload(): JSONObject = JSONObject()
        .put("web", web).put("image", image).put("files", files).put("fallback", true)
}

internal fun chatPayload(
    turns: List<NativeTurn>, prompt: String, model: String, chatId: String,
    tools: NativeAgentTools = NativeAgentTools(),
): JSONObject {
    var remaining = NativeContextBudget - prompt.length
    val previous = turns.asReversed().filter { it.complete && it.answer.isNotBlank() }.take(15).takeWhile {
        remaining -= it.prompt.length + it.answer.length
        remaining >= 0 && it.answer.length <= 24_000
    }
    val messages = JSONArray()
    fun add(role: String, content: String) {
        messages.put(JSONObject().put("role", role).put("content", content))
    }
    previous.asReversed().forEach { add("user", it.prompt); add("assistant", it.answer) }
    add("user", prompt)
    return JSONObject().put("kind", "builtin").put("model", model)
        .put("messages", messages).put("stream", true)
        .put("timeZone", TimeZone.getDefault().id).put("chatId", chatId).put("agent", tools.payload())
}

