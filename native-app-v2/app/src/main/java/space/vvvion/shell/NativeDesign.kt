package space.vvvion.shell

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun NativeBrandMark(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.vv_brand_mark),
        contentDescription = null,
        modifier = modifier.size(44.dp).clip(CircleShape),
    )
}

@Composable
internal fun NativeBackdrop(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        drawRect(colors.background)
        val center = Offset(size.width * .92f, 0f)
        val glow = colors.primary.copy(alpha = .14f)
        drawRect(Brush.radialGradient(listOf(glow, Color.Transparent),
            center = center, radius = (size.width * .96f).coerceAtLeast(1f)))
        repeat(3) { ring ->
            drawCircle(colors.primary.copy(alpha = .09f - ring * .018f),
                radius = size.width * (.3f + ring * .14f), center = center,
                style = Stroke(1.dp.toPx()))
        }
    }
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
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            shape = RoundedCornerShape(29.dp),
            color = colors.surfaceContainerHigh,
            shadowElevation = 6.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .72f)),
        ) {
            Row(
                Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 5.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                tabs.forEach { (id, label) ->
                    val active = selected == id
                    val width by animateDpAsState(
                        if (active) 50.dp else 35.dp,
                        animationSpec = if (reduceMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "navigation pill",
                    )
                    Column(
                        Modifier.weight(1f).heightIn(min = 60.dp).clip(RoundedCornerShape(22.dp))
                            .selectable(active, role = Role.Tab, onClick = { pick(id) })
                            .padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    ) {
                        Box(
                            Modifier.width(width).height(29.dp).background(
                                if (active) colors.primaryContainer else Color.Transparent, CircleShape,
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            CompositionLocalProvider(LocalContentColor provides
                                if (active) colors.onPrimaryContainer else colors.onSurfaceVariant) {
                                icon(id)
                            }
                        }
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) colors.onSurface else colors.onSurfaceVariant,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}
