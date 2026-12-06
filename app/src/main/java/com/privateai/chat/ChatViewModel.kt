package com.privateai.chat

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.chat.core.ActionType
import com.privateai.chat.core.AppSettings
import com.privateai.chat.core.ChatController
import com.privateai.chat.core.ChatEffect
import com.privateai.chat.core.ChatState
import com.privateai.chat.core.MemoryManager
import com.privateai.chat.core.MemoryNote
import com.privateai.chat.core.ModelCatalog
import com.privateai.chat.core.ModelSpec
import com.privateai.chat.core.SearchManager
import com.privateai.chat.llm.LlamaCpp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface ModelStatus {
    data class NeedsDownload(val spec: ModelSpec, val error: String? = null) : ModelStatus
    data class Downloading(val spec: ModelSpec, val done: Long, val total: Long) : ModelStatus
    data class Loading(val spec: ModelSpec) : ModelStatus
    data class Ready(val spec: ModelSpec) : ModelStatus
    data class LoadFailed(val spec: ModelSpec) : ModelStatus
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val secure = KeystoreSecureStore(File(app.filesDir, "secure"))
    val settingsManager = SettingsManager(app, secure)
    private val memory = MemoryManager(secure)
    private val llm = LlamaCpp()
    private val downloader = ModelDownloader(File(app.filesDir, "models"))

    val totalRamBytes: Long = (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
        .let { am -> ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem }

    // ---- location permission hand-off between the chat logic and the Activity's permission dialog
    private val _permissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val permissionRequests: SharedFlow<Unit> = _permissionRequests
    private var pendingPermission: CompletableDeferred<Boolean>? = null

    private suspend fun askLocationPermission(): Boolean {
        val d = CompletableDeferred<Boolean>()
        pendingPermission = d
        _permissionRequests.emit(Unit)
        return d.await()
    }

    fun onLocationPermissionResult(granted: Boolean) {
        pendingPermission?.complete(granted)
        pendingPermission = null
    }

    private val controller = ChatController(
        scope = viewModelScope,
        llm = llm,
        memory = memory,
        search = SearchManager({ settingsManager.current }),
        location = LocationHelper(app, ::askLocationPermission),
        settings = { settingsManager.current },
        store = secure,
        contextSize = { llm.contextSize },
    )

    val chat: StateFlow<ChatState> = controller.state
    val effects: SharedFlow<ChatEffect> = controller.effects
    val settings: StateFlow<AppSettings> = settingsManager.settings

    private val _model = MutableStateFlow<ModelStatus>(ModelStatus.Loading(currentSpec()))
    val model: StateFlow<ModelStatus> = _model.asStateFlow()

    private val _memoryNotes = MutableStateFlow<List<MemoryNote>>(emptyList())
    val memoryNotes: StateFlow<List<MemoryNote>> = _memoryNotes.asStateFlow()

    private var modelJob: Job? = null

    init {
        prepareModel()
    }

    fun currentSpec(): ModelSpec = ModelCatalog.pick(totalRamBytes, settingsManager.current.modelChoice)

    /** Loads the model if downloaded, otherwise shows the download screen. Never downloads by itself. */
    private fun prepareModel() {
        modelJob?.cancel()
        val spec = currentSpec()
        if (!downloader.isDownloaded(spec)) {
            _model.value = ModelStatus.NeedsDownload(spec)
            return
        }
        modelJob = viewModelScope.launch {
            _model.value = ModelStatus.Loading(spec)
            val ok = llm.load(downloader.fileFor(spec).absolutePath, spec.contextSize)
            _model.value = if (ok) ModelStatus.Ready(spec) else ModelStatus.LoadFailed(spec)
        }
    }

    fun startDownload() {
        val spec = currentSpec()
        if (!downloader.hasSpaceFor(spec)) {
            _model.value = ModelStatus.NeedsDownload(spec, error = "space")
            return
        }
        modelJob?.cancel()
        modelJob = viewModelScope.launch {
            _model.value = ModelStatus.Downloading(spec, 0, spec.approxBytes)
            try {
                downloader.download(spec) { done, total ->
                    _model.value = ModelStatus.Downloading(spec, done, if (total > 0) total else spec.approxBytes)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _model.value = ModelStatus.NeedsDownload(spec)
                throw e
            } catch (e: Exception) {
                _model.value = ModelStatus.NeedsDownload(spec, error = "network")
                return@launch
            }
            prepareModel()
        }
    }

    fun cancelDownload() {
        modelJob?.cancel()
        _model.value = ModelStatus.NeedsDownload(currentSpec())
    }

    fun deleteModel() {
        controller.stop()
        viewModelScope.launch {
            llm.unload()
            ModelSpec.entries.forEach(downloader::delete)
            prepareModel()
        }
    }

    // ---- chat
    fun send(text: String) = controller.send(text)
    fun stop() = controller.stop()
    fun onAction(id: Long, action: ActionType) = controller.onAction(id, action)

    fun clearChat() {
        controller.clearChat()
        _memoryNotes.value = emptyList()
    }

    // ---- settings / memory
    fun updateSettings(change: (AppSettings) -> AppSettings) {
        val before = settingsManager.current.modelChoice
        settingsManager.update(change)
        if (settingsManager.current.modelChoice != before) {
            viewModelScope.launch { llm.unload(); prepareModel() }
        }
    }

    fun refreshMemory() { _memoryNotes.value = memory.notes() }

    fun deleteMemory(id: Long) { memory.delete(id); refreshMemory() }

    /** A note typed in by the user on the Memory page. */
    fun addMemory(text: String): MemoryManager.AddResult = memory.addManual(text).also { refreshMemory() }

    override fun onCleared() {
        llm.close()
    }
}
