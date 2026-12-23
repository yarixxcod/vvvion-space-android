package space.vvvion.shell

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class ChatActivity(
    val steps: Map<String, ChatToolStep> = emptyMap(),
    val sources: Map<String, ChatSource> = emptyMap(),
    val image: String? = null,
) {
    fun update(event: ChatEvent, origin: String): ChatActivity {
        val nextSteps = event.toolStep?.let { step ->
            (steps + (step.id to step)).entries.takeLastBounded(20)
        } ?: steps
        val nextSources = (sources + event.sources.associateBy(ChatSource::url)).entries.takeLastBounded(12)
        val imageUrl = event.image?.let { value ->
            if (value.startsWith("/") && !value.startsWith("//")) {
                runCatching { safeDownloadUrl(origin, value).toString() }.getOrNull()
            } else safeChatUrl(value)
        }
        return ChatActivity(nextSteps, nextSources, imageUrl ?: image)
    }
}

private val privateChatImage = Regex("/api/disk/[A-Za-z0-9_-]{8,80}")

private fun <K, V> Set<Map.Entry<K, V>>.takeLastBounded(limit: Int): Map<K, V> =
    toList().takeLast(limit).associate { it.key to it.value }

@Composable
internal fun AgentSwitch(@StringRes label: Int, checked: Boolean, update: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(checked, role = Role.Switch, onValueChange = update),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
internal fun ChatActivityCard(activity: ChatActivity, api: NativeApi) {
    val uriHandler = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        activity.steps.values.forEach { step ->
            val state = when (step.status) {
                "done" -> R.string.next_step_done
                "error" -> R.string.next_step_error
                else -> R.string.next_step_working
            }
            Text(
                stringResource(R.string.next_step, step.label, stringResource(state)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            step.detail?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        activity.sources.values.forEach { source ->
            TextButton(onClick = { runCatching { uriHandler.openUri(source.url) } }) {
                Text(source.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        activity.image?.let { url ->
            val label = stringResource(R.string.next_image_open)
            val privatePath = url.removePrefix(api.origin).takeIf { it.matches(privateChatImage) }
            if (privatePath != null) {
                SectionImagePreview(api, privatePath, stringResource(R.string.native_chat_image_link))
            } else {
                OutlinedButton(onClick = { runCatching { uriHandler.openUri(url) } }) { Text(label) }
            }
        }
    }
}
