package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** The page of services. The list and the covers come from the site; a service itself opens as its page. */
@Composable
internal fun ServicesScreen(store: SearchStore, low: Dp, onOpen: (Service) -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    LaunchedEffect(shown) { if (shown) store.load() }
    Refreshable({ store.load() }, Modifier.fillMaxSize()) {
        val all = store.services
        val trouble = store.trouble
        if (all == null) { if (trouble != null) Hint(tr("Сервисы не загрузились", "The services did not load", "Қызметтер жүктелмеді"), trouble, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } else Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner(30.dp) } }
        else LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize().softTop(), rememberLazyGridState(), contentPadding = PaddingValues(14.dp, 10.dp, 14.dp, low + 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "head", span = { GridItemSpan(maxLineSpan) }) { Column(Modifier.padding(start = 4.dp, bottom = 4.dp)) {
                Text(tr("На каждый день", "Everyday essentials", "Күн сайын"), Modifier.semantics { heading() }, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                Text(tr("Полезное в одном месте", "Useful tools in one place", "Пайдалы құралдар бір жерде"), color = p.muted, fontSize = 14.5.sp, lineHeight = 20.sp)
            } }
            items(all, key = { it.id }) { service -> Tile(service) { onOpen(service) } }
        }
    }
}

@Composable
private fun Tile(service: Service, onClick: () -> Unit) {
    val p = LocalPalette.current
    val loader = LocalPictures.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val wire = LocalWire.current
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(lerp(p.elev, p.accent, .42f), lerp(p.elev, p.accent, .12f)))).holds({ HoldMenu(service.title, service.text, { Badge(Lucide.Compass, 48.dp, listOf(p.subtle, p.line), p.accentText) }, deeds = listOfNotNull(Deed(Lucide.Next, tr("Открыть", "Open", "Ашу"), run = onClick), homeDeed(context, service.title, SITE + service.path, wire.picture(service.cover)), shareDeed(context, SITE + service.path), copyDeed(context, SITE + service.path))) }, sink = false, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = service.title }) {
        if (loader != null) AsyncImage(LocalWire.current.picture(service.cover), null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.45f to Color.Transparent, 1f to Color.Black.copy(alpha = .78f))))
        if (service.fresh) Text(tr("Новое", "New", "Жаңа"), Modifier.padding(11.dp).clip(CircleShape).background(Color(0xFFD6F4E9)).padding(horizontal = 9.dp, vertical = 3.dp), color = Color(0xFF153B2E), fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
        Column(Modifier.align(Alignment.BottomStart).padding(13.dp)) {
            Text(service.title, color = Color.White, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(service.text, Modifier.padding(top = 2.dp), color = Color.White.copy(alpha = .78f), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
