package space.vvvion.shell

import androidx.lifecycle.ViewModel

/** Keeps only the last confirmed identity and never serializes private chat content. */
internal class NativeChatRetainer {
    private data class Account(val origin: String, val owner: String?)
    private var account: Account? = null
    private var session: NativeChatSession? = null

    fun verified(origin: String, owner: String?): NativeChatSession {
        val key = Account(origin, owner)
        if (account == key) session?.let { return it }
        clear()
        account = key
        return NativeChatSession().also { session = it }
    }

    fun clear() {
        session?.close()
        session = null
        account = null
    }
}

internal class NativeChatViewModel : ViewModel() {
    val chats = NativeChatRetainer()

    override fun onCleared() {
        chats.clear()
    }
}
