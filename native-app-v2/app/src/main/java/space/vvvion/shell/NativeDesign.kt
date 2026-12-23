package space.vvvion.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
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
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.background(colors.background)) {
        val radius = size.width * .9f
        val glow = Offset(size.width * .85f, size.height * .08f)
        drawRect(Brush.radialGradient(listOf(colors.primary.copy(alpha = .15f), Color.Transparent), glow, radius))
        val secondary = Offset(size.width * .1f, size.height * .78f)
        drawRect(Brush.radialGradient(listOf(colors.secondary.copy(alpha = .075f), Color.Transparent), secondary, radius))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeDock(
    tabs: List<Pair<String, String>>,
    selected: String,
    pick: (String) -> Unit,
    icon: @Composable (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale >= 1.35f
    Box(Modifier.fillMaxWidth().windowInsetsPadding(
        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(horizontal = 10.dp, vertical = 6.dp)) {
        Surface(shape = RoundedCornerShape(26.dp), color = colors.surface.copy(alpha = .96f),
            contentColor = colors.onSurface, border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .45f))) {
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 3.dp, vertical = 3.dp)) {
            tabs.forEach { (id, label) ->
                val active = selected == id
                Column(
                    Modifier.weight(if (largeText && active) 1.7f else 1f)
                        .heightIn(min = 56.dp)
                        .selectable(active, role = Role.Tab, onClick = { pick(id) })
                        .then(if (largeText && !active) Modifier.semantics { contentDescription = label } else Modifier)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Box(Modifier.size(width = 45.dp, height = 27.dp).clip(CircleShape)
                        .background(if (active) colors.primaryContainer else Color.Transparent),
                        contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides
                            if (active) colors.onPrimaryContainer else colors.onSurfaceVariant) { icon(id) }
                    }
                    if (!largeText || active) {
                        Text(label, fontFamily = chatInter, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                            color = if (active) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
        }
        }
    }
}
