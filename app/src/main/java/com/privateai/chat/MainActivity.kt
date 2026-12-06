package com.privateai.chat

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privateai.chat.core.ActionType
import com.privateai.chat.core.BrowserEngine
import com.privateai.chat.core.Busy
import com.privateai.chat.core.ChatEffect
import com.privateai.chat.core.ChatMessage
import com.privateai.chat.core.LocationPermission
import com.privateai.chat.core.MemoryManager
import com.privateai.chat.core.ModelCatalog
import com.privateai.chat.core.ModelChoice
import com.privateai.chat.core.Role as ChatRole
import com.privateai.chat.core.SearchPermission
import com.privateai.chat.core.SearchSource
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { App(vm, ::openUrl) } }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
        }
    }
}

private enum class Screen { CHAT, SETTINGS, MEMORY }

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val green = Color(0xFF1E5B4F)
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF7FD3BE), primaryContainer = Color(0xFF1E5B4F))
    } else {
        lightColorScheme(primary = green, primaryContainer = Color(0xFFD5F2E9))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun App(vm: ChatViewModel, openUrl: (String) -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.CHAT) }

    // Location permission is only asked when a search needs it and the user enabled Location.
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.onLocationPermissionResult(it)
    }
    LaunchedEffect(Unit) {
        vm.permissionRequests.collect { permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
    }
    LaunchedEffect(Unit) {
        vm.effects.collect { if (it is ChatEffect.OpenUrl) openUrl(it.url) }
    }

    when (screen) {
        Screen.CHAT -> ChatScreen(vm, openUrl, onSettings = { screen = Screen.SETTINGS })
        Screen.SETTINGS -> {
            BackHandler { screen = Screen.CHAT }
            SettingsScreen(vm, onBack = { screen = Screen.CHAT }, onMemory = { vm.refreshMemory(); screen = Screen.MEMORY })
        }
        Screen.MEMORY -> {
            BackHandler { screen = Screen.SETTINGS }
            MemoryScreen(vm, onBack = { screen = Screen.SETTINGS })
        }
    }
}

// ------------------------------------------------------------------------------------------ chat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreen(vm: ChatViewModel, openUrl: (String) -> Unit, onSettings: () -> Unit) {
    val chat by vm.chat.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_chat_title)) },
            text = { Text(stringResource(R.string.clear_chat_body)) },
            confirmButton = { TextButton(onClick = { vm.clearChat(); confirmClear = false }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { confirmClear = true }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.clear_chat))
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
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

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (chat.messages.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.empty_chat),
                            Modifier.fillMaxWidth().padding(top = 48.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(chat.messages, key = { it.id }) { msg ->
                    MessageBubble(msg, openUrl) { action -> vm.onAction(msg.id, action) }
                }
                if (chat.busy == Busy.THINKING || chat.busy == Busy.SEARCHING) {
                    item {
                        StatusIndicator(
                            if (chat.busy == Busy.THINKING) stringResource(R.string.thinking) else stringResource(R.string.searching),
                        )
                    }
                }
            }
            InputBar(busy = chat.busy != Busy.IDLE, onSend = vm::send, onStop = vm::stop)
        }
    }
}

@Composable
private fun StatusIndicator(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage, openUrl: (String) -> Unit, onAction: (ActionType) -> Unit) {
    val isUser = msg.role == ChatRole.USER
    Box(Modifier.fillMaxWidth(), contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .background(
                    if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(
                        topStart = 16.dp, topEnd = 16.dp,
                        bottomStart = if (isUser) 16.dp else 4.dp, bottomEnd = if (isUser) 4.dp else 16.dp,
                    ),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(msg.text, style = MaterialTheme.typography.bodyLarge)
            if (msg.sources.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.sources), style = MaterialTheme.typography.labelMedium)
                msg.sources.forEachIndexed { i, s ->
                    Text(
                        "${i + 1}. ${s.title.ifBlank { s.url }}",
                        style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { openUrl(s.url) }.padding(vertical = 2.dp),
                    )
                }
            }
            if (msg.actions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    msg.actions.forEach { a ->
                        val primary = a == ActionType.SEARCH_YES || a == ActionType.LOCATION_YES || a == ActionType.REMEMBER_YES
                        if (primary) {
                            Button(onClick = { onAction(a) }) { Text(actionLabel(a)) }
                        } else {
                            OutlinedButton(onClick = { onAction(a) }) { Text(actionLabel(a)) }
                        }
                    }
                }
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

@Composable
private fun InputBar(busy: Boolean, onSend: (String) -> Unit, onStop: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Surface(tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.message_hint)) },
                maxLines = 5,
            )
            Spacer(Modifier.size(8.dp))
            if (busy) {
                OutlinedButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
            } else {
                Button(onClick = { onSend(text); text = "" }, enabled = text.isNotBlank()) { Text(stringResource(R.string.send)) }
            }
        }
    }
}

@Composable
private fun ModelSetup(vm: ChatViewModel, status: ModelStatus, modifier: Modifier) {
    val context = LocalContext.current
    fun size(b: Long) = Formatter.formatShortFileSize(context, b)
    Column(modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.Center) {
        when (status) {
            is ModelStatus.NeedsDownload -> {
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.setup_body, size(status.spec.approxBytes)))
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.setup_model, status.spec.displayName), style = MaterialTheme.typography.bodySmall)
                status.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (it == "space") stringResource(R.string.not_enough_space, size(status.spec.approxBytes))
                        else stringResource(R.string.download_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Button(onClick = vm::startDownload) {
                    Text(stringResource(if (status.error == null) R.string.download else R.string.retry))
                }
            }
            is ModelStatus.Downloading -> {
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                val fraction = if (status.total > 0) (status.done.toFloat() / status.total).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.downloading, size(status.done), size(status.total)))
                Text(stringResource(R.string.keep_app_open), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = vm::cancelDownload) { Text(stringResource(R.string.cancel_download)) }
            }
            is ModelStatus.Loading -> StatusIndicator(stringResource(R.string.loading_model))
            is ModelStatus.LoadFailed -> {
                Text(stringResource(R.string.load_failed), color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(16.dp))
                Button(onClick = vm::deleteModel) { Text(stringResource(R.string.delete_model)) }
            }
            is ModelStatus.Ready -> Unit
        }
    }
}

// -------------------------------------------------------------------------------------- settings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(vm: ChatViewModel, onBack: () -> Unit, onMemory: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Section(stringResource(R.string.search_permission))
            Choice(s.searchPermission == SearchPermission.ALWAYS_ASK, R.string.search_always_ask, R.string.search_always_ask_desc) {
                vm.updateSettings { it.copy(searchPermission = SearchPermission.ALWAYS_ASK) }
            }
            Choice(s.searchPermission == SearchPermission.AUTO_SEARCH, R.string.search_auto, R.string.search_auto_desc) {
                vm.updateSettings { it.copy(searchPermission = SearchPermission.AUTO_SEARCH) }
            }
            Choice(s.searchPermission == SearchPermission.NEVER_SEARCH, R.string.search_never, R.string.search_never_desc) {
                vm.updateSettings { it.copy(searchPermission = SearchPermission.NEVER_SEARCH) }
            }

            if (s.searchPermission != SearchPermission.NEVER_SEARCH) {
                Section(stringResource(R.string.search_source))
                Choice(s.searchSource == SearchSource.BROWSER, R.string.source_browser, R.string.source_browser_desc) {
                    vm.updateSettings { it.copy(searchSource = SearchSource.BROWSER) }
                }
                if (s.searchSource == SearchSource.BROWSER) {
                    Column(Modifier.padding(start = 48.dp)) {
                        Text(stringResource(R.string.browser_engine), style = MaterialTheme.typography.labelLarge)
                        BrowserEngine.entries.forEach { engine ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .selectable(
                                        selected = s.browserEngine == engine,
                                        onClick = { vm.updateSettings { it.copy(browserEngine = engine) } },
                                        role = Role.RadioButton,
                                    )
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = s.browserEngine == engine, onClick = null)
                                Spacer(Modifier.size(8.dp))
                                Text(engine.displayName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                Choice(s.searchSource == SearchSource.BRAVE_API, R.string.source_brave, R.string.source_brave_desc) {
                    vm.updateSettings { it.copy(searchSource = SearchSource.BRAVE_API) }
                }
                if (s.searchSource == SearchSource.BRAVE_API) {
                    var key by remember { mutableStateOf(s.braveApiKey) }
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it; vm.updateSettings { st -> st.copy(braveApiKey = it) } },
                        label = { Text(stringResource(R.string.brave_key)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(start = 48.dp),
                    )
                }
            }

            if (s.searchPermission != SearchPermission.NEVER_SEARCH) {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(
                            value = s.useWikipedia,
                            onValueChange = { on -> vm.updateSettings { it.copy(useWikipedia = on) } },
                            role = Role.Switch,
                        )
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.wikipedia), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.wikipedia_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    Switch(checked = s.useWikipedia, onCheckedChange = null)
                }
            }

            Section(stringResource(R.string.location))
            Choice(s.locationPermission == LocationPermission.NEVER, R.string.location_never, R.string.location_never_desc) {
                vm.updateSettings { it.copy(locationPermission = LocationPermission.NEVER) }
            }
            Choice(s.locationPermission == LocationPermission.ASK_EVERY_TIME, R.string.location_ask, R.string.location_ask_desc) {
                vm.updateSettings { it.copy(locationPermission = LocationPermission.ASK_EVERY_TIME) }
            }
            Choice(s.locationPermission == LocationPermission.WHILE_USING_APP, R.string.location_while_using, R.string.location_while_using_desc) {
                vm.updateSettings { it.copy(locationPermission = LocationPermission.WHILE_USING_APP) }
            }

            Section(stringResource(R.string.model))
            val autoSpec = ModelCatalog.pick(vm.totalRamBytes, ModelChoice.AUTO)
            Choice(
                s.modelChoice == ModelChoice.AUTO,
                stringResource(R.string.model_auto, autoSpec.displayName),
                stringResource(R.string.model_auto_desc, Formatter.formatShortFileSize(context, vm.totalRamBytes)),
            ) { vm.updateSettings { it.copy(modelChoice = ModelChoice.AUTO) } }
            Choice(s.modelChoice == ModelChoice.STANDARD, R.string.model_standard, R.string.model_standard_desc) {
                vm.updateSettings { it.copy(modelChoice = ModelChoice.STANDARD) }
            }
            Choice(s.modelChoice == ModelChoice.SMALL, R.string.model_small, R.string.model_small_desc) {
                vm.updateSettings { it.copy(modelChoice = ModelChoice.SMALL) }
            }
            TextButton(onClick = vm::deleteModel) { Text(stringResource(R.string.delete_model)) }

            Section(stringResource(R.string.memory))
            OutlinedButton(onClick = onMemory) { Text(stringResource(R.string.memory_open)) }

            Section(stringResource(R.string.privacy))
            Text(stringResource(R.string.privacy_body), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
}

@Composable
private fun Choice(selected: Boolean, title: Int, desc: Int, onClick: () -> Unit) =
    Choice(selected, stringResource(title), stringResource(desc), onClick)

@Composable
private fun Choice(selected: Boolean, title: String, desc: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.size(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------------------------------- memory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val notes by vm.memoryNotes.collectAsStateWithLifecycle()
    val fmt = remember { DateFormat.getDateInstance(DateFormat.MEDIUM, java.util.Locale.US) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.memory_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            item {
                Text(stringResource(R.string.memory_info), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                AddNoteRow(onAdd = vm::addMemory)
                Spacer(Modifier.height(12.dp))
                if (notes.isEmpty()) Text(stringResource(R.string.memory_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(notes, key = { it.id }) { note ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(note.text, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.memory_saved_on, fmt.format(Date(note.createdAt))),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { vm.deleteMemory(note.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete_note))
                    }
                }
                HorizontalDivider()
            }
        }
    }
}


@Composable
private fun AddNoteRow(onAdd: (String) -> MemoryManager.AddResult) {
    var text by rememberSaveable { mutableStateOf("") }
    var duplicate by remember { mutableStateOf(false) }
    Column {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(MemoryManager.MAX_NOTE_LENGTH); duplicate = false },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.add_note_hint)) },
            maxLines = 3,
            isError = duplicate,
            supportingText = if (duplicate) {
                { Text(stringResource(R.string.note_duplicate)) }
            } else {
                null
            },
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                when (onAdd(text)) {
                    MemoryManager.AddResult.ADDED -> text = ""
                    MemoryManager.AddResult.DUPLICATE -> duplicate = true
                    MemoryManager.AddResult.EMPTY -> Unit
                }
            },
            enabled = text.isNotBlank(),
        ) { Text(stringResource(R.string.add_note)) }
    }
}
