package com.privateai.chat.ui

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privateai.chat.ChatViewModel
import com.privateai.chat.ModelStatus
import com.privateai.chat.R
import com.privateai.chat.core.ActionType
import com.privateai.chat.core.Busy
import com.privateai.chat.core.ChatMessage
import com.privateai.chat.core.MessageKind
import com.privateai.chat.core.Role

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel, openUrl: (String) -> Unit, onSettings: () -> Unit) {
    val chat by vm.chat.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text(stringResource(R.string.clear_chat_title)) },
            text = { Text(stringResource(R.string.clear_chat_body)) },
            confirmButton = { TextButton(onClick = { vm.clearChat(); confirmClear = false }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.size(4.dp))
                            val name = (model as? ModelStatus.Ready)?.spec?.displayName
                            Text(
                                if (name != null) stringResource(R.string.subtitle_ready, name) else stringResource(R.string.subtitle_offline),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.Delete, stringResource(R.string.clear_chat)) }
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (model !is ModelStatus.Ready) {
                ModelSetup(vm, model, Modifier.weight(1f))
                return@Column
            }

            val listState = rememberLazyListState()
            val lastText = chat.messages.lastOrNull()?.text
            LaunchedEffect(chat.messages.size, lastText, chat.busy) {
                val count = listState.layoutInfo.totalItemsCount
                if (count > 0) listState.animateScrollToItem(count - 1)
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (chat.messages.isEmpty()) {
                    EmptyState(onPick = { vm.send(it) })
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        val lastAssistantId = chat.messages.lastOrNull { it.role == Role.ASSISTANT }?.id
                        items(chat.messages, key = { it.id }) { msg ->
                            MessageRow(
                                msg = msg,
                                streaming = chat.busy == Busy.WRITING && msg.id == lastAssistantId,
                                openUrl = openUrl,
                                onAction = { vm.onAction(msg.id, it) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(key = "status") {
                            AnimatedVisibility(
                                visible = chat.busy == Busy.THINKING || chat.busy == Busy.SEARCHING,
                                enter = fadeIn(), exit = fadeOut(),
                            ) {
                                StatusRow(searching = chat.busy == Busy.SEARCHING)
                            }
                        }
                    }
                }
            }
            InputBar(
                text = input,
                onText = { input = it },
                busy = chat.busy != Busy.IDLE,
                onSend = { vm.send(input); input = "" },
                onStop = vm::stop,
            )
        }
    }
}

// ------------------------------------------------------------------------------------------ pieces

@Composable
private fun AiAvatar(size: Int = 28) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text("✦", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyState(onPick: (String) -> Unit) {
    val suggestions = listOf(
        stringResource(R.string.suggest_1), stringResource(R.string.suggest_2),
        stringResource(R.string.suggest_3), stringResource(R.string.suggest_4),
    )
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AiAvatar(size = 64)
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.empty_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestions.forEach { s ->
                AssistChip(onClick = { onPick(s) }, label = { Text(s) }, shape = RoundedCornerShape(20.dp))
            }
        }
    }
}

@Composable
private fun MessageRow(
    msg: ChatMessage,
    streaming: Boolean,
    openUrl: (String) -> Unit,
    onAction: (ActionType) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (msg.role == Role.USER) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 6.dp),
                modifier = Modifier.widthIn(max = 300.dp),
            ) {
                Text(msg.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        return
    }

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        AiAvatar()
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            when (msg.kind) {
                MessageKind.NORMAL, MessageKind.SEARCH_ANSWER ->
                    MarkdownText(if (streaming) msg.text + " ▍" else msg.text, Modifier.padding(top = 3.dp))
                MessageKind.NOTICE, MessageKind.MEMORY_PROMPT -> Surface(
                    color = if (msg.kind == MessageKind.MEMORY_PROMPT) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp),
                ) {
                    Text(msg.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                }
            }
            if (msg.sources.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                SourceChips(msg, openUrl)
            }
            if (msg.actions.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                ActionButtons(msg.actions, onAction)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceChips(msg: ChatMessage, openUrl: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        msg.sources.forEachIndexed { i, s ->
            AssistChip(
                onClick = { openUrl(s.url) },
                label = { Text("${i + 1}. ${s.title.ifBlank { s.url }}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(16.dp)) },
                modifier = Modifier.widthIn(max = 260.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionButtons(actions: List<ActionType>, onAction: (ActionType) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEach { a ->
            when (a) {
                ActionType.SEARCH_YES, ActionType.LOCATION_YES -> Button(onClick = { onAction(a) }) { Text(actionLabel(a)) }
                ActionType.REMEMBER_YES -> Button(onClick = { onAction(a) }) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(actionLabel(a))
                }
                ActionType.ANSWER_ANYWAY -> FilledTonalButton(onClick = { onAction(a) }) { Text(actionLabel(a)) }
                else -> OutlinedButton(onClick = { onAction(a) }) { Text(actionLabel(a)) }
            }
        }
    }
}

@Composable
private fun actionLabel(a: ActionType): String = stringResource(
    when (a) {
        ActionType.SEARCH_YES, ActionType.LOCATION_YES -> R.string.action_yes
        ActionType.SEARCH_NO, ActionType.LOCATION_NO -> R.string.action_no
        ActionType.ANSWER_ANYWAY -> R.string.action_answer_anyway
        ActionType.REMEMBER_YES -> R.string.action_remember
        ActionType.REMEMBER_NO -> R.string.action_dont_remember
    },
)

/** "Thinking..." with three bouncing dots, or "Searching the web...". */
@Composable
private fun StatusRow(searching: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AiAvatar()
        Spacer(Modifier.size(10.dp))
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp)) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TypingDots()
                Spacer(Modifier.size(10.dp))
                Text(
                    stringResource(if (searching) R.string.searching else R.string.thinking),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TypingDots() {
    val transition = rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i ->
            val a by transition.animateFloat(
                initialValue = 0.25f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(500, delayMillis = i * 160), RepeatMode.Reverse),
                label = "dot$i",
            )
            Box(Modifier.size(7.dp).alpha(a).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        }
    }
}

@Composable
private fun InputBar(text: String, onText: (String) -> Unit, busy: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        TextField(
            value = text,
            onValueChange = onText,
            modifier = Modifier.weight(1f),
            placeholder = { Text(stringResource(R.string.message_hint)) },
            maxLines = 6,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )
        Spacer(Modifier.size(8.dp))
        if (busy) {
            val stopLabel = stringResource(R.string.stop)
            FilledIconButton(
                onClick = onStop,
                modifier = Modifier.size(56.dp).semantics { contentDescription = stopLabel },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface,
                ),
            ) {
                // Stop: a rounded square.
                Box(Modifier.size(16.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surface))
            }
        } else {
            FilledIconButton(onClick = onSend, enabled = text.isNotBlank(), modifier = Modifier.size(56.dp)) {
                Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.send))
            }
        }
    }
}

// ------------------------------------------------------------------------------- first launch

@Composable
private fun ModelSetup(vm: ChatViewModel, status: ModelStatus, modifier: Modifier) {
    val context = LocalContext.current
    fun size(b: Long) = Formatter.formatShortFileSize(context, b)
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AiAvatar(size = 72)
        Spacer(Modifier.height(24.dp))
        when (status) {
            is ModelStatus.NeedsDownload -> {
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.setup_body, size(status.spec.approxBytes)),
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.setup_model, status.spec.displayName), style = MaterialTheme.typography.labelLarge)
                status.error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (it == "space") stringResource(R.string.not_enough_space, size(status.spec.approxBytes))
                        else stringResource(R.string.download_failed),
                        color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(24.dp))
                Button(onClick = vm::startDownload, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text(stringResource(if (status.error == null) R.string.download else R.string.retry))
                }
            }
            is ModelStatus.Downloading -> {
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(24.dp))
                val fraction = if (status.total > 0) (status.done.toFloat() / status.total).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.downloading, size(status.done), size(status.total)), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.keep_app_open), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                OutlinedButton(onClick = vm::cancelDownload) { Text(stringResource(R.string.cancel_download)) }
            }
            is ModelStatus.Loading -> {
                StatusRowSimple(stringResource(R.string.loading_model))
            }
            is ModelStatus.LoadFailed -> {
                Text(stringResource(R.string.load_failed), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = vm::deleteModel) { Text(stringResource(R.string.delete_model)) }
            }
            is ModelStatus.Ready -> Unit
        }
    }
}

@Composable
private fun StatusRowSimple(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TypingDots()
        Spacer(Modifier.size(10.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
