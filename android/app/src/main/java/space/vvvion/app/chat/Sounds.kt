package space.vvvion.app

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun toneName(tone: String) = when (tone) {
    "vv_message" -> tr("Капля", "Drop", "Тамшы"); "vv_ready" -> tr("Искра", "Spark", "Ұшқын"); "vv_glass" -> tr("Стекло", "Glass", "Шыны"); "vv_wood" -> tr("Дерево", "Wood", "Ағаш")
    "vv_bell" -> tr("Колокольчик", "Bell", "Қоңырау"); "vv_coin" -> tr("Монета", "Coin", "Тиын"); "vv_alert" -> tr("Внимание", "Attention", "Назар"); "phone" -> tr("Как в телефоне", "As in the phone", "Телефондағыдай")
    "none" -> tr("Без звука", "Silent", "Дыбыссыз"); else -> tr("Своя мелодия", "Your melody", "Өз әуеніңіз")
}
private fun buzzName(buzz: String) = when (buzz) {
    "off" -> tr("Нет", "None", "Жоқ"); "short" -> tr("Короткая", "Short", "Қысқа"); "double" -> tr("Двойная", "Double", "Қос"); "triple" -> tr("Тройная", "Triple", "Үштік"); else -> tr("Длинная", "Long", "Ұзақ")
}
private fun kindName(kind: String) = when (kind) {
    "messages" -> tr("Сообщения от людей", "Messages from people", "Адамдардан хабарлама"); "ai" -> tr("Ответы ИИ и агента", "AI and agent replies", "ЖИ мен агент жауаптары"); "calendar" -> tr("Календарь", "Calendar", "Күнтізбе")
    "money" -> tr("Вубли и платежи", "Vubles and payments", "Вубль мен төлем"); "subs" -> tr("Подписки", "Subscriptions", "Жазылымдар"); else -> tr("Безопасность", "Security", "Қауіпсіздік")
}

/** "Звуки и вибрация": what every kind of notification sounds and feels like. */
@Composable
internal fun SoundSheet(onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var kind by remember { mutableStateOf("") }
    var turn by remember { mutableIntStateOf(0) }
    fun phone() = try { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra("app_package", context.packageName).putExtra("app_uid", context.applicationInfo.uid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: android.content.ActivityNotFoundException) { }
    Sheet(if (kind.isEmpty()) tr("Звуки и вибрация", "Sounds and vibration", "Дыбыс және діріл") else kindName(kind), { if (kind.isEmpty()) onClose() else kind = "" }) {
        if (kind.isEmpty()) {
            if (!AppNotifier.canNotify(context)) Note(tr("Уведомления выключены в настройках телефона. Нажмите, чтобы включить.", "Notifications are off in the settings of the phone. Tap to turn them on.", "Хабарландырулар телефон баптауында өшірулі. Қосу үшін басыңыз.")) { phone() }
            else if (NotifySound.silentPhone(context)) Note(tr("Телефон сейчас в режиме без звука, поэтому мелодий не будет слышно.", "The phone is in silent mode now, so the melodies are not heard.", "Телефон қазір дыбыссыз режимде, сондықтан әуен естілмейді."), null)
            if (Build.VERSION.SDK_INT < 26) { Hint(null, tr("На этой версии Android звук и вибрация меняются в настройках телефона.", "On this version of Android sound and vibration are changed in the settings of the phone.", "Android-тың бұл нұсқасында дыбыс пен діріл телефон баптауында өзгереді."), action = tr("Открыть настройки", "Open settings", "Баптауды ашу")) { phone() }; return@Sheet }
            for (item in NotifySound.KINDS) {
                val now = remember(item, turn) { NotifySound.now(context, item) }
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { kind = item }.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Glyph(when (item) { "messages" -> Lucide.Bubble; "ai" -> Icons.Spark; "calendar" -> Icons.Bell; "money" -> Lucide.Bank; "subs" -> Lucide.Bag; else -> Lucide.Shield }, 21.dp, p.accentText)
                    Column(Modifier.weight(1f)) { Text(kindName(item), fontWeight = FontWeight.Medium); Text(toneName(now[0]) + ", " + tr("вибрация", "vibration", "діріл") + ": " + buzzName(now[1]).lowercase(), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
                    Glyph(Lucide.Next, 16.dp, p.muted)
                }
            }
            Text(tr("Несколько сообщений подряд в одном чате звучат один раз. Пока открыт сам чат, приложение только коротко вибрирует.", "Several messages in a row in one chat sound once. While the app is open it only vibrates briefly.", "Бір чаттағы қатар хабарламалар бір рет естіледі. Қолданба ашық кезде тек қысқа дірілдейді."), Modifier.padding(12.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
            ActionRow(Lucide.Cog, tr("Настройки уведомлений телефона", "Notification settings of the phone", "Телефонның хабарландыру баптаулары"), onClick = ::phone)
        } else {
            val now = remember(kind, turn) { NotifySound.now(context, kind) }
            Head(tr("Мелодия", "Melody", "Әуен"))
            for (tone in NotifySound.TONES) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp)).background(if (now[0] == tone) p.tint else Color.Transparent).clickable(role = Role.RadioButton) { NotifySound.choose(context, kind, tone, ""); NotifySound.play(context, tone); turn++ }.semantics { selected = now[0] == tone }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(toneName(tone), Modifier.weight(1f)); if (now[0] == tone) Glyph(Icons.Check, 19.dp, p.accentText)
            }
            Head(tr("Вибрация", "Vibration", "Діріл"))
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) { for (line in NotifySound.BUZZES.toList().chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { for (buzz in line) {
                val on = now[1] == buzz
                Box(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(15.dp)).background(if (on) p.accent.copy(alpha = .2f) else p.soft).border(1.dp, if (on) p.accent else p.hair, RoundedCornerShape(15.dp)).clickable(role = Role.RadioButton) { NotifySound.choose(context, kind, "", buzz); NotifySound.shake(context, buzz); turn++ }.semantics { selected = on }, Alignment.Center) { Text(buzzName(buzz), fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            } } }
            MainButton(tr("Прислать пример", "Send an example", "Мысал жіберу"), Modifier.padding(top = 16.dp).fillMaxWidth(), quiet = true) {
                if (!AppNotifier.show(context, "sample-$kind-${System.currentTimeMillis()}", kind, kindName(kind), tr("Так это звучит", "This is how it sounds", "Дыбысы осындай"), "", false)) phone()
            }
        }
    }
}
@Composable
private fun Head(text: String) = Text(text, Modifier.padding(start = 6.dp, top = 12.dp, bottom = 6.dp).semantics { heading() }, color = LocalPalette.current.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
@Composable
private fun Note(text: String, onClick: (() -> Unit)?) {
    val p = LocalPalette.current
    Text(text, Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.tint).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(13.dp), fontSize = 14.sp, lineHeight = 20.sp)
}
