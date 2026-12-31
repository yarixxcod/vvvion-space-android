package space.vvvion.app

import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi

/** Chats known to Android: their messages stand above other notices, and a chat can be made important or given a sound of its own. */
internal object Talks {
    private val ROOM = Regex("^/messages/([A-Za-z0-9_-]{8,80})$")
    @JvmStatic fun room(url: String?): String? = url?.let { ROOM.find(it)?.groupValues?.get(1) }

    @RequiresApi(30) @JvmStatic fun name(context: Context, notice: Notification.Builder, spec: NotifySpec, face: Bitmap?, open: Intent) {
        val id = "talk:" + (room(spec.url) ?: return)
        try {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return
            val name = spec.chat.ifEmpty { spec.title }
            val icon = if (face != null && spec.chat.isEmpty()) Icon.createWithBitmap(face) else Icon.createWithResource(context, R.drawable.ic_sc_messages)
            // Without the face only when it is new: the second drawing of the notice brings the picture.
            if (face != null || manager.getShortcuts(ShortcutManager.FLAG_MATCH_DYNAMIC or ShortcutManager.FLAG_MATCH_CACHED).none { it.id == id })
                manager.pushDynamicShortcut(ShortcutInfo.Builder(context, id).setLongLived(true).setShortLabel(NotifySpec.clip(name, 40)).setIcon(icon)
                    .setPerson(Person.Builder().setName(name).setIcon(icon).setKey(id).build()).setCategories(setOf(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION)).setIntent(open).build())
            notice.setShortcutId(id)
        } catch (_: RuntimeException) { }
    }
    /** Another account, or names must be hidden: no chat stays in the menu of the icon. */
    @JvmStatic fun clear(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return
            val ids = manager.getShortcuts(ShortcutManager.FLAG_MATCH_DYNAMIC or ShortcutManager.FLAG_MATCH_CACHED).map { it.id }.filter { it.startsWith("talk:") }
            if (ids.isNotEmpty()) manager.removeLongLivedShortcuts(ids)
        } catch (_: RuntimeException) { }
    }
}
