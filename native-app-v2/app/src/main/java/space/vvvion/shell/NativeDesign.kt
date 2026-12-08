package space.vvvion.shell

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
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
    reduceMotion: Boolean,
    pick: (String) -> Unit,
    icon: @Composable (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale >= 1.5f
    Surface(color = colors.surfaceContainer, contentColor = colors.onSurface) {
        Row(
            Modifier.fillMaxWidth().selectableGroup().windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(vertical = 3.dp),
        ) {
            tabs.forEach { (id, label) ->
                val active = selected == id
                val width by animateDpAsState(
                    if (active) 50.dp else 34.dp,
                    animationSpec = if (reduceMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "navigation indicator",
                )
                Column(
                    Modifier.weight(if (largeText && active) 1.7f else 1f)
                        .heightIn(min = 56.dp)
                        .selectable(active, role = Role.Tab, onClick = { pick(id) })
                        .then(if (largeText && !active) Modifier.semantics { contentDescription = label } else Modifier)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Box(
                        Modifier.width(width).height(30.dp).background(
                            if (active) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        CompositionLocalProvider(LocalContentColor provides
                            if (active) colors.onPrimaryContainer else colors.onSurfaceVariant) { icon(id) }
                    }
                    if (!largeText || active) {
                        Text(label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                            color = if (active) colors.onSurface else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
