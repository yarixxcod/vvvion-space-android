package space.vvvion.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

internal enum class NativeWidth { Compact, Medium, Expanded }

internal fun nativeWindowWidth(widthDp: Int): NativeWidth = when {
    widthDp >= 840 -> NativeWidth.Expanded
    widthDp >= 600 -> NativeWidth.Medium
    else -> NativeWidth.Compact
}

@Composable
internal fun NativeBrandMark(modifier: Modifier = Modifier) {
    Image(painter = painterResource(R.drawable.vv_brand_mark), contentDescription = null,
        modifier = modifier.defaultMinSize(minWidth = 32.dp, minHeight = 32.dp).clip(CircleShape))
}

@Composable
internal fun NativeBackdrop(modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.background))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeDock(
    tabs: List<Pair<String, String>>,
    selected: String,
    pick: (String) -> Unit,
    icon: @Composable (String) -> Unit,
) {
    val proto = chatPrototypePalette()
    val largeText = LocalDensity.current.fontScale >= 1.5f
    Surface(color = proto.canvas, contentColor = proto.ink) {
        Column {
        HorizontalDivider(color = proto.line)
        Row(
            Modifier.fillMaxWidth().selectableGroup().windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = 9.dp),
        ) {
            tabs.forEach { (id, label) ->
                val active = selected == id
                Column(
                    Modifier.weight(if (largeText && active) 1.7f else 1f)
                        .heightIn(min = 51.dp)
                        .selectable(active, role = Role.Tab, onClick = { pick(id) })
                        .then(if (largeText && !active) Modifier.semantics { contentDescription = label } else Modifier)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Box(Modifier.size(23.dp), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides
                            if (active) proto.lavender else proto.muted) { icon(id) }
                    }
                    if (!largeText || active) {
                        Text(label, fontFamily = chatInter, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                            color = if (active) proto.lavender else proto.muted)
                    }
                }
            }
        }
        }
    }
}
