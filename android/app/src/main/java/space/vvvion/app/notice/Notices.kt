package space.vvvion.app

import android.content.Context

/** One door for what the server tells over Google. */
internal object Notices {
    @JvmStatic fun receive(context: Context, data: Map<String, String>, title: String?, body: String?) {
        val app = context.applicationContext
        val call = data["call"]
        when (data["kind"]) {
            "call" -> { if (call != null) CallCenter.pushed(app, call, data["url"].orEmpty().removePrefix("/messages/"), data["title"].orEmpty(), data["icon"], data["video"] == "1"); return }
            "ping" -> { GooglePush.heard(app); return }
            // Set, changed or taken away on the site, in the bot or by the agent.
            "alarms" -> { AlarmBook.hear(app); return }
            // Read on another device.
            "read" -> { AppNotifier.cancelRead(app, data["id"].orEmpty(), data["ts"]?.toLongOrNull() ?: 0L); Deck.touch(app, Deck.TALKS); return }
            "call_over" -> { if (call != null) CallCenter.silence(app, call); return }
        }
        if (!GooglePush.first(app, data["n"])) return
        val spec = NotifySpec.fromMap(data, title, body)
        // The mark of the server has told the copies apart already: two equal messages are two messages.
        spec.marked = !data["n"].isNullOrEmpty()
        if (spec.channel == AppNotifier.CH_MESSAGES) Deck.touch(app, Deck.TALKS) else if (spec.channel == AppNotifier.CH_MONEY) Deck.touch(app, Deck.MONEY)
        // A check asked for in the settings shows itself in every case.
        if (data["test"] != "1") {
            if (MainActivity.isForeground()) { MainActivity.ui { Banners.notice(spec) }; return }
            if (!showsAway(data["seen"] == "1", spec.channel, MainActivity.sinceFront())) return
        }
        // Quiet hours: it waits in the shade without a sound and a pop-up.
        spec.hush = data["quiet"] == "1"
        AppNotifier.show(app, spec)
    }
    fun missing(context: Context) = !AppNotifier.canNotify(context)
}

/**
 * Whether a notice is shown while the app is closed. [seen]: the server thinks the person is on the site now. The page inside this very app
 * counts as the site for half a minute after it was left, so that mark says nothing right after it; and a message always comes.
 */
internal fun showsAway(seen: Boolean, channel: String, sinceFront: Long) = !seen || channel == AppNotifier.CH_MESSAGES || channel == AppNotifier.CH_SECURITY || sinceFront in 0..60_000
