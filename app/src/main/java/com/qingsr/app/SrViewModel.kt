package com.qingsr.app

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ItemStatus(val label: String) {
    WAITING("等待"),
    RUNNING("处理中"),
    DONE("完成"),
    FAILED("失败"),
    CANCELLED("已取消"),
}

data class SrItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val width: Int,
    val height: Int,
    val thumb: Bitmap? = null,
    val status: ItemStatus = ItemStatus.WAITING,
    val progress: Float = 0f,
    val resultFile: String? = null,
    val resultName: String? = null,
    val resultFormat: SrFormat? = null,
    val outWidth: Int = 0,
    val outHeight: Int = 0,
    val savedUri: String? = null,
    val error: String? = null,
    val elapsedMs: Long = 0L,
) {
    val isDone: Boolean get() = status == ItemStatus.DONE && resultFile != null
}

data class SrUiState(
    val items: List<SrItem> = emptyList(),
    val selectedId: Long? = null,
    val model: SrModel = SrModel.GENERAL,
    val scale: Int = 4,
    val format: SrFormat = SrFormat.PNG,
    val jpgQuality: Int = 92,
    val autoSave: Boolean = true,
    val processing: Boolean = false,
    val currentId: Long? = null,
    val elapsedSec: Long = 0L,
    val message: String? = null,
    val previewOriginal: Bitmap? = null,
    val previewResult: Bitmap? = null,
    val previewForId: Long? = null,
) {
    val selected: SrItem? get() = items.firstOrNull { it.id == selectedId }
    val pendingCount: Int get() = items.count { it.status != ItemStatus.DONE }
    val doneCount: Int get() = items.count { it.isDone }
    val overallProgress: Float
        get() {
            if (items.isEmpty()) return 0f
            val sum = items.sumOf {
                when (it.status) {
                    ItemStatus.DONE -> 1.0
                    ItemStatus.RUNNING -> it.progress.toDouble()
                    else -> 0.0
                }
            }
            return (sum / items.size).toFloat().coerceIn(0f, 1f)
        }
}

class SrViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext get() = getApplication<Application>().applicationContext

    private val _state = MutableStateFlow(SrUiState())
    val state: StateFlow<SrUiState> = _state.asStateFlow()

    private var nextId = 1L
    private var processJob: Job? = null
    private var previewJob: Job? = null

    // ---------- 选图 / 队列 ----------

    fun addUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val existing = _state.value.items.map { it.uri.toString() }.toSet()
            val fresh = uris.filter { it.toString() !in existing }
            if (fresh.isEmpty()) {
                showMessage("这些图片已经在队列里了")
                return@launch
            }
            val added = withContext(Dispatchers.IO) {
                fresh.mapNotNull { uri ->
                    val dims = ImageSupport.readDimensions(appContext, uri) ?: return@mapNotNull null
                    SrItem(
                        id = nextId++,
                        uri = uri,
                        name = ImageSupport.displayName(appContext, uri),
                        width = dims.width,
                        height = dims.height,
                        thumb = ImageSupport.decodeOrientedPreview(appContext, uri, 192),
                    )
                }
            }
            if (added.isEmpty()) {
                showMessage("没能读出图片尺寸，换一张试试")
                return@launch
            }
            _state.update { current ->
                val items = current.items + added
                current.copy(
                    items = items,
                    selectedId = current.selectedId ?: added.first().id,
                )
            }
            if (_state.value.previewForId != _state.value.selectedId) {
                _state.value.selectedId?.let { loadPreview(it) }
            }
            if (added.size > 1) showMessage("已加入 ${added.size} 张，批量队列就绪")
        }
    }

    fun select(id: Long) {
        if (_state.value.selectedId == id) return
        _state.update { it.copy(selectedId = id) }
        loadPreview(id)
    }

    fun removeSelected() {
        val current = _state.value
        if (current.processing) return
        val target = current.selected ?: return
        target.resultFile?.let { runCatching { File(it).delete() } }
        val items = current.items.filter { it.id != target.id }
        _state.update {
            it.copy(
                items = items,
                selectedId = items.firstOrNull()?.id,
                previewOriginal = null,
                previewResult = null,
                previewForId = null,
            )
        }
        items.firstOrNull()?.let { loadPreview(it.id) }
    }

    fun clearAll() {
        if (_state.value.processing) return
        _state.value.items.forEach { item ->
            item.resultFile?.let { runCatching { File(it).delete() } }
        }
        _state.update {
            it.copy(
                items = emptyList(),
                selectedId = null,
                previewOriginal = null,
                previewResult = null,
                previewForId = null,
            )
        }
    }

    // ---------- 参数 ----------

    fun setModel(model: SrModel) = _state.update { it.copy(model = model) }
    fun setScale(scale: Int) = _state.update { it.copy(scale = scale) }
    fun setFormat(format: SrFormat) = _state.update { it.copy(format = format) }
    fun setJpgQuality(quality: Int) = _state.update { it.copy(jpgQuality = quality.coerceIn(50, 100)) }
    fun setAutoSave(enabled: Boolean) = _state.update { it.copy(autoSave = enabled) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun showMessage(text: String) = _state.update { it.copy(message = text) }

    // ---------- 处理 ----------

    fun start() {
        val snapshot = _state.value
        if (snapshot.processing || snapshot.items.isEmpty()) return
        val queue = snapshot.items.filter { it.status != ItemStatus.DONE }
        if (queue.isEmpty()) {
            showMessage("队列里的图都处理完了")
            return
        }
        // 失败/已取消的重置为等待，允许重跑
        _state.update { current ->
            current.copy(
                items = current.items.map {
                    if (it.status == ItemStatus.FAILED || it.status == ItemStatus.CANCELLED) {
                        it.copy(status = ItemStatus.WAITING, progress = 0f, error = null)
                    } else {
                        it
                    }
                },
                processing = true,
                elapsedSec = 0L,
            )
        }

        val model = snapshot.model
        val scale = snapshot.scale
        val format = snapshot.format
        val quality = snapshot.jpgQuality
        val autoSave = snapshot.autoSave
        val startedAt = System.currentTimeMillis()

        processJob = viewModelScope.launch {
            val ticker = launch {
                while (isActive) {
                    _state.update {
                        it.copy(elapsedSec = (System.currentTimeMillis() - startedAt) / 1000)
                    }
                    delay(500)
                }
            }
            var doneNow = 0
            var failedNow = 0
            try {
                for (queued in queue) {
                    updateItem(queued.id) {
                        it.copy(status = ItemStatus.RUNNING, progress = 0f, error = null)
                    }
                    _state.update { it.copy(currentId = queued.id, selectedId = queued.id) }
                    loadPreview(queued.id)
                    try {
                        val result = SuperResolutionEngine.upscale(
                            context = appContext,
                            uri = queued.uri,
                            baseFileName = queued.name,
                            model = model,
                            scale = scale,
                            format = format,
                            jpgQuality = quality,
                        ) { done, total ->
                            updateItem(queued.id) { item ->
                                item.copy(progress = if (total > 0) done.toFloat() / total else 0f)
                            }
                        }
                        var savedUri: String? = null
                        var saveError: String? = null
                        if (autoSave) {
                            try {
                                savedUri = withContext(Dispatchers.IO) {
                                    ImageSupport.publishToGallery(
                                        appContext, result.file, result.fileName, format.mime,
                                    ).toString()
                                }
                            } catch (error: Throwable) {
                                if (error is CancellationException) throw error
                                saveError = error.message ?: "保存到相册失败"
                            }
                        }
                        updateItem(queued.id) {
                            it.copy(
                                status = ItemStatus.DONE,
                                progress = 1f,
                                resultFile = result.file.absolutePath,
                                resultName = result.fileName,
                                resultFormat = format,
                                outWidth = result.width,
                                outHeight = result.height,
                                savedUri = savedUri,
                                elapsedMs = result.elapsedMs,
                                error = saveError,
                            )
                        }
                        doneNow++
                        if (_state.value.selectedId == queued.id) loadPreview(queued.id)
                    } catch (error: CancellationException) {
                        updateItem(queued.id) {
                            it.copy(status = ItemStatus.CANCELLED, progress = 0f)
                        }
                        throw error
                    } catch (error: Throwable) {
                        failedNow++
                        updateItem(queued.id) {
                            it.copy(
                                status = ItemStatus.FAILED,
                                progress = 0f,
                                error = error.message ?: error.javaClass.simpleName,
                            )
                        }
                    }
                }
                showMessage(
                    when {
                        failedNow == 0 && autoSave -> "超分完成 $doneNow 张，已存入相册「小晴超分」"
                        failedNow == 0 -> "超分完成 $doneNow 张，点保存存入相册"
                        else -> "完成 $doneNow 张，失败 $failedNow 张，点失败项看原因"
                    },
                )
            } catch (error: CancellationException) {
                _state.update { current ->
                    current.copy(
                        items = current.items.map {
                            if (it.status == ItemStatus.WAITING || it.status == ItemStatus.RUNNING) {
                                it.copy(status = ItemStatus.CANCELLED, progress = 0f)
                            } else {
                                it
                            }
                        },
                    )
                }
                showMessage("已取消，未处理完的图保留在队列里")
            } finally {
                ticker.cancel()
                _state.update { it.copy(processing = false, currentId = null) }
            }
        }
    }

    fun cancel() {
        processJob?.cancel()
    }

    // ---------- 保存 ----------

    fun saveSelected() {
        val item = _state.value.selected ?: return
        saveItems(listOf(item))
    }

    fun saveAll() {
        saveItems(_state.value.items.filter { it.isDone && it.savedUri == null })
    }

    private fun saveItems(targets: List<SrItem>) {
        val pending = targets.filter { it.isDone && it.savedUri == null }
        if (pending.isEmpty()) {
            showMessage("没有待保存的结果")
            return
        }
        viewModelScope.launch {
            var saved = 0
            var failed = 0
            for (item in pending) {
                try {
                    val uri = withContext(Dispatchers.IO) {
                        ImageSupport.publishToGallery(
                            appContext,
                            File(item.resultFile!!),
                            item.resultName ?: "超分结果.png",
                            item.resultFormat?.mime ?: "image/png",
                        )
                    }
                    updateItem(item.id) { it.copy(savedUri = uri.toString(), error = null) }
                    saved++
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    failed++
                    updateItem(item.id) {
                        it.copy(error = error.message ?: "保存到相册失败")
                    }
                }
            }
            showMessage(
                if (failed == 0) "已保存 $saved 张到相册「小晴超分」"
                else "保存成功 $saved 张，失败 $failed 张",
            )
        }
    }

    // ---------- 预览 ----------

    private fun loadPreview(id: Long) {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val item = _state.value.items.firstOrNull { it.id == id } ?: return@launch
            val (original, result) = withContext(Dispatchers.IO) {
                val originalBmp = ImageSupport.decodeOrientedPreview(appContext, item.uri, 1600)
                val resultBmp = item.resultFile?.let { path ->
                    val file = File(path)
                    if (file.exists()) ImageSupport.decodeFilePreview(file, 1600) else null
                }
                originalBmp to resultBmp
            }
            // 加载期间用户可能已切到别的图，只在仍选中时落状态
            if (_state.value.selectedId == id) {
                _state.update {
                    it.copy(
                        previewOriginal = original,
                        previewResult = result,
                        previewForId = id,
                    )
                }
            }
        }
    }

    private fun updateItem(id: Long, transform: (SrItem) -> SrItem) {
        _state.update { current ->
            current.copy(items = current.items.map { if (it.id == id) transform(it) else it })
        }
    }

    override fun onCleared() {
        OrtModelLoader.release()
        super.onCleared()
    }
}
