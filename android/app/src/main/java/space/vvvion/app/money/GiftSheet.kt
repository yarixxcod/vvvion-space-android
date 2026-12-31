package space.vvvion.app

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.util.UUID

/** The picture of a gift, by its name in the shop. */
@Composable
internal fun GiftArt(sku: String, modifier: Modifier) {
    val pictures = LocalPictures.current
    val id = sku.removePrefix("gift:")
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(LocalPalette.current.soft), Alignment.Center) { Glyph(Lucide.Gift, 26.dp, LocalPalette.current.faint); if (pictures != null && Regex("[a-z0-9-]+").matches(id)) AsyncImage(LocalWire.current.picture("/gifts/$id-v2-384.webp"), null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}
internal fun handleTyped(text: String) = text.trim().removePrefix("@").lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(20)

/** Chooses a gift and sends it by a username. [to]: whose profile it was opened from. */
@Composable
internal fun GiftSheet(store: MoneyStore, to: String, /** The username of this person: a gift for oneself is one tap away. */ me: String, onTopUp: () -> Unit, onClose: () -> Unit) = Sheet(tr("Подарить", "Send a gift", "Сыйлау"), onClose) {
    val p = LocalPalette.current
    var handle by remember { mutableStateOf(to) }
    var mine by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<Ware?>(null) }
    // The same gift asked again after a lost answer is not paid twice.
    val order = remember(chosen?.sku, handle, note) { UUID.randomUUID().toString() }
    LaunchedEffect(Unit) { store.loadShop() }
    val gifts = store.gifts
    if (gifts.isEmpty()) {
        if (store.wares == null && store.waresProblem == null) Box(Modifier.fillMaxWidth().height(180.dp), Alignment.Center) { Spinner(32.dp) }
        else Hint(tr("Подарков сейчас нет", "There are no gifts now", "Қазір сыйлық жоқ"), store.waresProblem)
        return@Sheet
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in gifts.chunked(3)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            for (gift in row) {
                val on = chosen?.sku == gift.sku
                Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (on) p.tint else Color.Transparent).border(if (on) 2.dp else 1.dp, if (on) p.accent else p.hair, RoundedCornerShape(20.dp)).clickable(role = Role.RadioButton) { chosen = gift }.semantics { selected = on }.padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    GiftArt(gift.sku, Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(gift.title, Modifier.padding(top = 6.dp), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    CoinText(coins(gift.price), color = p.accentText, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
        if (to.isEmpty() && me.isNotEmpty()) SlidingTabs(listOf("me" to tr("Себе", "For me", "Өзіме"), "other" to tr("Другому", "For someone", "Басқаға")), if (mine) "me" else "other", Modifier.fillMaxWidth()) { mine = it == "me"; handle = if (mine) me else "" }
        if (mine) Unit else if (to.isEmpty()) Line(tr("Кому", "To", "Кімге"), handle, tr("юзернейм", "username", "пайдаланушы аты"), KeyboardType.Ascii, prefix = "@") { handle = handleTyped(it) }
        else Text(tr("Получит ", "Goes to ", "Алушы: ") + "@$to", Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 15.sp)
        if (!mine) Line(tr("Пара слов к подарку", "A few words with it", "Сыйлыққа бірер сөз"), note, tr("Можно оставить пустым", "May stay empty", "Бос қалдыруға болады")) { note = it.take(300) }
        val price = chosen?.price ?: 0
        val sum = store.balance
        val short = sum != null && price > sum
        if (short) Text(tr("Не хватает: ", "You are short of ", "Жетпейді: ") + vubles(price - (sum ?: 0)), color = p.danger, fontSize = 15.sp)
        MainButton(when { store.busy -> tr("Отправляю…", "Sending…", "Жіберудемін…"); chosen == null -> tr("Выберите подарок", "Choose a gift", "Сыйлықты таңдаңыз"); short -> tr("Пополнить кошелёк", "Top up the wallet", "Әмиянды толтыру"); mine -> tr("Подарить себе за ", "Buy for myself for ", "Өзіме сыйлау: ") + coins(price); else -> tr("Подарить за ", "Send for ", "Сыйлау: ") + coins(price) }, Modifier.fillMaxWidth(), !store.busy && chosen != null && (short || handle.length >= 3)) {
            if (short) onTopUp() else chosen?.let { gift -> store.act("gift", "sku" to gift.sku, "to" to handle, "note" to if (mine) "" else note.trim(), "order" to order, path = "/shop", said = tr("Подарок отправлен", "The gift is sent", "Сыйлық жіберілді"), key = order) { onClose() } }
        }
    }
}