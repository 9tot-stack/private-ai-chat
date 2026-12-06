package com.privateai.chat.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privateai.chat.ChatViewModel
import com.privateai.chat.R
import com.privateai.chat.core.BrowserEngine
import com.privateai.chat.core.LocationPermission
import com.privateai.chat.core.MemoryManager
import com.privateai.chat.core.ModelCatalog
import com.privateai.chat.core.ModelChoice
import com.privateai.chat.core.SearchPermission
import com.privateai.chat.core.SearchSource
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: ChatViewModel, onBack: () -> Unit, onMemory: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Group(stringResource(R.string.search_permission)) {
                Choice(s.searchPermission == SearchPermission.ALWAYS_ASK, R.string.search_always_ask, R.string.search_always_ask_desc) {
                    vm.updateSettings { it.copy(searchPermission = SearchPermission.ALWAYS_ASK) }
                }
                Choice(s.searchPermission == SearchPermission.AUTO_SEARCH, R.string.search_auto, R.string.search_auto_desc) {
                    vm.updateSettings { it.copy(searchPermission = SearchPermission.AUTO_SEARCH) }
                }
                Choice(s.searchPermission == SearchPermission.NEVER_SEARCH, R.string.search_never, R.string.search_never_desc) {
                    vm.updateSettings { it.copy(searchPermission = SearchPermission.NEVER_SEARCH) }
                }
            }

            if (s.searchPermission != SearchPermission.NEVER_SEARCH) {
                Group(stringResource(R.string.search_source)) {
                    Toggle(s.useWikipedia, R.string.wikipedia, R.string.wikipedia_desc) { on -> vm.updateSettings { it.copy(useWikipedia = on) } }
                    Divider()
                    Choice(s.searchSource == SearchSource.BROWSER, R.string.source_browser, R.string.source_browser_desc) {
                        vm.updateSettings { it.copy(searchSource = SearchSource.BROWSER) }
                    }
                    if (s.searchSource == SearchSource.BROWSER) {
                        Column(Modifier.padding(start = 40.dp, bottom = 4.dp)) {
                            BrowserEngine.entries.forEach { engine ->
                                SmallChoice(s.browserEngine == engine, engine.displayName) {
                                    vm.updateSettings { it.copy(browserEngine = engine) }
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
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().padding(start = 40.dp, end = 8.dp, bottom = 8.dp),
                        )
                    }
                }
            }

            Group(stringResource(R.string.location)) {
                Choice(s.locationPermission == LocationPermission.NEVER, R.string.location_never, R.string.location_never_desc) {
                    vm.updateSettings { it.copy(locationPermission = LocationPermission.NEVER) }
                }
                Choice(s.locationPermission == LocationPermission.ASK_EVERY_TIME, R.string.location_ask, R.string.location_ask_desc) {
                    vm.updateSettings { it.copy(locationPermission = LocationPermission.ASK_EVERY_TIME) }
                }
                Choice(s.locationPermission == LocationPermission.WHILE_USING_APP, R.string.location_while_using, R.string.location_while_using_desc) {
                    vm.updateSettings { it.copy(locationPermission = LocationPermission.WHILE_USING_APP) }
                }
            }

            Group(stringResource(R.string.model)) {
                val ram = Formatter.formatShortFileSize(context, vm.totalRamBytes)
                ModelChoice.entries.forEach { choice ->
                    val spec = choice.spec ?: ModelCatalog.pick(vm.totalRamBytes)
                    val title = if (choice == ModelChoice.AUTO) stringResource(R.string.model_auto, spec.displayName) else spec.displayName
                    val desc = when (choice) {
                        ModelChoice.AUTO -> stringResource(R.string.model_auto_desc, ram)
                        ModelChoice.GEMMA4_E2B -> stringResource(R.string.model_gemma_e2b_desc)
                        ModelChoice.GEMMA4_E4B -> stringResource(R.string.model_gemma_e4b_desc)
                        ModelChoice.QWEN3_1_7B -> stringResource(R.string.model_qwen_17_desc)
                        ModelChoice.QWEN3_0_6B -> stringResource(R.string.model_qwen_06_desc)
                    } + if (choice != ModelChoice.AUTO) " " + stringResource(R.string.model_size, Formatter.formatShortFileSize(context, spec.approxBytes)) else ""
                    val warn = choice.spec != null && vm.totalRamBytes < spec.recommendedRamBytes
                    Choice(s.modelChoice == choice, title, if (warn) desc + "\n" + stringResource(R.string.model_ram_warning) else desc) {
                        vm.updateSettings { it.copy(modelChoice = choice) }
                    }
                }
                TextButton(onClick = vm::deleteModel, modifier = Modifier.padding(start = 4.dp)) {
                    Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.delete_model))
                }
            }

            Group(stringResource(R.string.memory)) {
                Row(
                    Modifier.fillMaxWidth().selectable(selected = false, onClick = onMemory, role = Role.Button).padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.memory_open), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                }
            }

            Group(stringResource(R.string.privacy)) {
                Row(Modifier.padding(16.dp)) {
                    Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.size(12.dp))
                    Text(stringResource(R.string.privacy_body), style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    stringResource(R.string.licenses),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
        )
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), content = content)
        }
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun Choice(selected: Boolean, title: Int, desc: Int, onClick: () -> Unit) =
    Choice(selected, stringResource(title), stringResource(desc), onClick)

@Composable
private fun Choice(selected: Boolean, title: String, desc: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp))
        Column(Modifier.padding(top = 6.dp, end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SmallChoice(selected: Boolean, title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Toggle(on: Boolean, title: Int, desc: Int, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = on, onValueChange = onChange, role = Role.Switch).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = on, onCheckedChange = null)
    }
}

// ------------------------------------------------------------------------------------------ memory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val notes by vm.memoryNotes.collectAsStateWithLifecycle()
    val fmt = remember { DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.US) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.memory_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(stringResource(R.string.memory_info), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                AddNoteRow(onAdd = vm::addMemory)
                Spacer(Modifier.height(8.dp))
                if (notes.isEmpty()) {
                    Text(stringResource(R.string.memory_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
                }
            }
            items(notes, key = { it.id }) { note ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.animateItem()) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(note.text, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.memory_saved_on, fmt.format(Date(note.createdAt))),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { vm.deleteMemory(note.id) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete_note)) }
                    }
                }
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
            shape = RoundedCornerShape(20.dp),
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
