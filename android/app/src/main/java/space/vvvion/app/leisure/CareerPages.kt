package space.vvvion.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The book is paper in every theme.
private val Ink = Color(0xFF33241A)
private val InkSoft = Color(0xFF7A6350)
private val Red = Color(0xFF8A3B32)
private val Sheet = Brush.horizontalGradient(0f to Color(0xFFD9C6A4), .04f to Color(0xFFEFE3C9), .1f to Color(0xFFF7EEDB), 1f to Color(0xFFF5EBD6))
private val Bound = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 20.dp, bottomEnd = 20.dp)
private val Old = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.62f) })
private val ROMANS = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII", "XIII", "XIV", "XV")

/** The story as a book: a chapter for every place and two notes of Vova in each. A note touched is felt by him on the scene. */
@Composable
internal fun CareerVolume(book: CareerBook, s: Career, onFeel: (String) -> Unit, onTurn: () -> Unit) {
    val context = LocalContext.current
    var at by remember { mutableIntStateOf(s.stage - 1) }
    var contents by remember { mutableStateOf(false) }
    val turn = remember { Animatable(1f) }
    var turned by remember { mutableIntStateOf(0) }
    LaunchedEffect(turned) { if (turned == 0) return@LaunchedEffect; turn.snapTo(0f); turn.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
    fun known(chapter: Int) = chapter < s.stage || s.branches > 0
    fun go(chapter: Int) { at = chapter; contents = false; turned++; onTurn() }
    CompositionLocalProvider(LocalContentColor provides Ink) {
        Column(Modifier.fillMaxWidth().clip(Bound).background(Sheet).drawBehind { drawRect(Red, size = size.copy(width = 4.dp.toPx())) }) {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PaperButton(Lucide.Lines, tr("Оглавление", "Contents", "Мазмұны"), true) { contents = !contents; onTurn() }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Сорок два шага", "Forty-Two Steps", "Қырық екі қадам"), color = Ink, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 16.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
                    Text(tr("Записки Вовы", "The notes of Vova", "Вованың жазбалары"), color = InkSoft, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center)
                }
                PaperButton(Icons.Share, tr("Рассказать о карьере", "Share the career", "Мансаппен бөлісу"), true) { val name = book.stageOf(s).name.now
                    ChatFiles.shareText(context, tr("Мой Вова дослужился до места «$name» во Fusion Catering. А кем станет ваш?", "My Vova is a $name at Fusion Catering now. Who will yours become?", "Менің Вовам Fusion Catering-де «$name» болды. Сіздікі кім болады?") + "\n$SITE/?place=play&view=play") }
            }
            Box(Modifier.fillMaxWidth().padding(start = 4.dp).height(1.dp).background(Ink.copy(alpha = .15f)))
            if (contents) Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)) { book.stages.forEachIndexed { chapter, one -> val open = known(chapter)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (chapter == at) Ink.copy(alpha = .08f) else Color.Transparent).clickable(open, role = Role.Button) { go(chapter) }.semantics { selected = chapter == at }.padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(ROMANS[chapter], Modifier.width(38.dp), color = Red, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 15.sp)
                    Text(if (open) one.title.now else "…", Modifier.weight(1f), color = if (open) Ink else InkSoft, fontFamily = FontFamily.Serif, fontSize = 16.sp, lineHeight = 21.sp)
                    if (open) Text(one.name.now, Modifier.widthIn(max = 116.dp), color = InkSoft, fontFamily = FontFamily.Serif, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.End)
                } } }
            else {
                val chapter = book.stages[at]; val open = book.pagesOpen(s, at)
                Column(Modifier.fillMaxWidth().graphicsLayer { transformOrigin = TransformOrigin(0f, .5f); cameraDistance = 14f * density; rotationY = -55f * (1f - turn.value); alpha = .2f + .8f * turn.value }.padding(start = 24.dp, end = 18.dp, top = 16.dp, bottom = 4.dp)) {
                    Box(Modifier.fillMaxWidth().height(132.dp).border(1.dp, Ink.copy(alpha = .4f)).padding(3.dp).border(1.dp, Ink.copy(alpha = .4f)).padding(1.dp).clip(RoundedCornerShape(1.dp)).clearAndSetSemantics { }, Alignment.TopCenter) {
                        StillPicture(careerRoom(chapter.room), Modifier.fillMaxSize(), ContentScale.Crop, filter = Old)
                        StillPicture(careerVova(at + 1), Modifier.wrapContentHeight(Alignment.Top, unbounded = true).padding(top = 8.dp).size(232.dp, 300.dp), filter = Old)
                    }
                    Text(tr("Глава", "Chapter", "Тарау") + " " + ROMANS[at], Modifier.fillMaxWidth().padding(top = 14.dp), color = InkSoft, fontFamily = FontFamily.Serif, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = .8.sp, textAlign = TextAlign.Center)
                    Text(chapter.title.now, Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp).semantics { heading() }, color = Ink, fontFamily = FontFamily.Serif, fontSize = 22.sp, lineHeight = 28.sp, textAlign = TextAlign.Center)
                    Opening(chapter.text.now)
                    Text("⁂", Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp).clearAndSetSemantics { }, color = Red, fontSize = 16.sp, textAlign = TextAlign.Center)
                    chapter.pages.forEachIndexed { one, page ->
                        if (one > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.copy(alpha = .2f)))
                        val part = (CareerBook.PAGE_AT[one] * 100).toInt()
                        if (one < open) Text(page.text.now, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onFeel(page.mood) }.padding(horizontal = 4.dp, vertical = 11.dp), color = Ink, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 16.sp, lineHeight = 25.sp)
                        else Text(tr("Запись появится, когда полоска дойдёт до $part%", "The note appears when the bar reaches $part%", "Жазба жолақ $part%-ға жеткенде шығады"), Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 11.dp), color = InkSoft, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    PaperButton(Lucide.Left, tr("Предыдущая глава", "The chapter before", "Алдыңғы тарау"), at > 0) { go(at - 1) }
                    Text("${at + 1} / ${book.stages.size}", color = InkSoft, fontFamily = FontFamily.Serif, fontSize = 14.sp)
                    PaperButton(Lucide.Next, tr("Следующая глава", "The next chapter", "Келесі тарау"), at < book.stages.lastIndex && known(at + 1)) { go(at + 1) }
                }
            }
        }
    }
}
@Composable
private fun PaperButton(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) = Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).clickable(on, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, 20.dp, if (on) Ink else Ink.copy(alpha = .3f)) }

/** The first words of a chapter: a big red letter two lines high, as in an old book. A screen reader hears the whole text at once. */
@Composable
private fun Opening(words: String) {
    val style = TextStyle(color = Ink, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 27.sp)
    val cap = TextStyle(color = Red, fontFamily = FontFamily.Serif, fontSize = 50.sp, lineHeight = 54.sp)
    val measure = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics { text = AnnotatedString(words) }) {
        val density = LocalDensity.current; val gap = with(density) { 8.dp.roundToPx() }; val room = constraints.maxWidth
        val (letter, rest) = words.take(1) to words.drop(1)
        val split = remember(words, room, density) {
            val beside = (room - measure.measure(letter, cap).size.width - gap).coerceAtLeast(1)
            val laid = measure.measure(rest, style, constraints = Constraints(maxWidth = beside))
            if (laid.lineCount <= 2) rest.length else laid.getLineEnd(1)
        }
        Column {
            Row { Text(letter, Modifier.padding(end = 8.dp), style = cap); Text(rest.take(split).trimEnd(), Modifier.weight(1f), style = style, maxLines = 2) }
            if (split < rest.length) Text(rest.drop(split).trimStart(), style = style)
        }
    }
}
