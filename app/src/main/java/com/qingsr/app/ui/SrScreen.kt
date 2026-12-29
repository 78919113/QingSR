package com.qingsr.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingsr.app.ImageSupport
import com.qingsr.app.ItemStatus
import com.qingsr.app.SrFormat
import com.qingsr.app.SrItem
import com.qingsr.app.SrModel
import com.qingsr.app.SrUiState
import com.qingsr.app.SrViewModel
import com.qingsr.app.SuperResolutionMath
import java.io.File
import kotlinx.coroutines.delay

@Composable
fun SrScreen(viewModel: SrViewModel) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris -> viewModel.addUris(uris) }

    fun pickImages() {
        picker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    // 提示消息停留几秒后自动消失
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(4000)
            viewModel.clearMessage()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            TopBar(
                hasItems = state.items.isNotEmpty(),
                processing = state.processing,
                onPick = { pickImages() },
                onClear = { viewModel.clearAll() },
            )

            CanvasArea(
                state = state,
                onPick = { pickImages() },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
            )

            InfoLine(
                state = state,
                onRemove = { viewModel.removeSelected() },
            )

            if (state.items.isNotEmpty()) {
                QueueRow(
                    state = state,
                    onSelect = { viewModel.select(it) },
                )
            }

            AnimatedVisibility(visible = state.message != null) {
                Text(
                    text = state.message ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .fillMaxWidth(),
                )
            }

            BottomPanel(
                state = state,
                viewModel = viewModel,
                onShareSelected = {
                    val item = state.selected
                    val path = item?.resultFile
                    if (item != null && path != null) {
                        context.startActivity(
                            ImageSupport.shareIntent(
                                context,
                                listOf(File(path)),
                                item.resultFormat?.mime ?: "image/png",
                            ),
                        )
                    }
                },
                onShareAll = {
                    val files = state.items.filter { it.isDone }
                        .mapNotNull { it.resultFile?.let { path -> File(path) } }
                    if (files.isNotEmpty()) {
                        context.startActivity(
                            ImageSupport.shareIntent(context, files, "image/*"),
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun TopBar(
    hasItems: Boolean,
    processing: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "小晴超分",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "离线 · 本机推理 · 原图不动",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (hasItems && !processing) {
            TextButton(onClick = onClear) { Text("清空") }
        }
        FilledTonalButton(onClick = onPick, enabled = !processing) {
            Text("选图")
        }
    }
}

@Composable
private fun CanvasArea(
    state: SrUiState,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        val selected = state.selected
        if (selected == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp),
            ) {
                Text(
                    text = "把模糊的图变清晰",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "选一张或多张图片，通用 / 照片 / 动漫三种模式，2× 或 4× 放大。\n也可以从相册里分享图片到这里。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onPick) { Text("选择图片") }
            }
        } else {
            CompareCanvas(state = state, item = selected)
        }
    }
}

/**
 * 画布：原图/结果对比滑杆（左右拖动分隔线）+ 双指缩放/平移查看细节。
 * 未放大时横向拖动移动分隔线；放大后拖动平移，双指捏合缩放。
 */
@Composable
private fun CompareCanvas(state: SrUiState, item: SrItem) {
    val original = state.previewOriginal?.takeIf { state.previewForId == item.id }
        ?: item.thumb
    val result = state.previewResult?.takeIf { state.previewForId == item.id && item.isDone }

    var fraction by remember(item.id) { mutableFloatStateOf(0.5f) }
    var zoom by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val aspectW = if (item.isDone && item.outWidth > 0) item.outWidth else item.width
        val aspectH = if (item.isDone && item.outHeight > 0) item.outHeight else item.height
        val aspect = aspectW.toFloat() / aspectH.coerceAtLeast(1)
        val boxWidth = if (maxWidth / maxHeight > aspect) maxHeight * aspect else maxWidth
        val boxHeight = if (maxWidth / maxHeight > aspect) maxHeight else maxWidth / aspect

        Box(
            modifier = Modifier
                .width(boxWidth)
                .height(boxHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.08f))
                .pointerInput(item.id, result != null) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        if (gestureZoom != 1f) {
                            zoom = (zoom * gestureZoom).coerceIn(1f, 5f)
                            if (zoom == 1f) offset = Offset.Zero
                        }
                        if (zoom > 1f) {
                            offset += pan
                        } else if (result != null && size.width > 0) {
                            fraction = (fraction + pan.x / size.width).coerceIn(0.02f, 0.98f)
                        }
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = zoom,
                        scaleY = zoom,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            ) {
                if (original != null) {
                    Image(
                        bitmap = original.asImageBitmap(),
                        contentDescription = "原图",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.FillBounds,
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                if (result != null) {
                    // 结果图只露出分隔线左侧部分，内层宽度固定为整幅宽，保证两图严格对齐
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(boxWidth * fraction)
                            .clipToBounds(),
                    ) {
                        Image(
                            bitmap = result.asImageBitmap(),
                            contentDescription = "超分结果",
                            modifier = Modifier
                                .width(boxWidth)
                                .fillMaxHeight(),
                            contentScale = ContentScale.FillBounds,
                        )
                    }
                    // 分隔线 + 把手
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(2.dp)
                            .offset(x = boxWidth * fraction - 1.dp)
                            .background(Color.White),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = boxWidth * fraction - 14.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "‹›",
                            color = Color(0xFF0284C7),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    CornerLabel("超分后", Modifier.align(Alignment.TopStart))
                    CornerLabel("原图", Modifier.align(Alignment.TopEnd))
                }
            }

            if (item.status == ItemStatus.RUNNING) {
                Text(
                    text = "超分中 ${(item.progress * 100).toInt()}%",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        if (zoom > 1f) {
            TextButton(
                onClick = {
                    zoom = 1f
                    offset = Offset.Zero
                },
                modifier = Modifier.align(Alignment.BottomEnd),
            ) { Text("重置视图") }
        }
    }
}

@Composable
private fun CornerLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier
            .padding(8.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun InfoLine(state: SrUiState, onRemove: () -> Unit) {
    val item = state.selected ?: return
    val (outW, outH) = SuperResolutionMath.outputSize(item.width, item.height, state.scale)
    val warning = if (item.isDone) {
        null
    } else {
        SuperResolutionMath.validatePlan(item.width, item.height, state.scale, state.format)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = when {
                item.isDone -> {
                    val size = item.resultFile?.let { ImageSupport.formatBytes(File(it).length()) }
                    val saved = if (item.savedUri != null) " · 已存相册" else " · 未保存"
                    "${item.width}×${item.height} → ${item.outWidth}×${item.outHeight}" +
                        (size?.let { " · $it" } ?: "") +
                        " · 用时 ${"%.1f".format(item.elapsedMs / 1000.0)} 秒$saved"
                }
                item.status == ItemStatus.FAILED ->
                    "失败：${item.error ?: "未知错误"}"
                else ->
                    "${item.width}×${item.height} → ${outW}×${outH}（${state.model.title} ${state.scale}×）"
            }
            Text(
                text = warning ?: detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (warning != null || item.status == ItemStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!state.processing) {
            TextButton(onClick = onRemove) { Text("移除") }
        }
    }
}

@Composable
private fun QueueRow(state: SrUiState, onSelect: (Long) -> Unit) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(state.items, key = { it.id }) { item ->
            QueueItem(
                item = item,
                selected = item.id == state.selectedId,
                onClick = { onSelect(item.id) },
            )
        }
    }
}

@Composable
private fun QueueItem(item: SrItem, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (selected) 2.dp else 0.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = RoundedCornerShape(12.dp),
                )
                .clickable { onClick() },
        ) {
            item.thumb?.let { thumb ->
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = item.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            Text(
                text = when (item.status) {
                    ItemStatus.RUNNING -> "${(item.progress * 100).toInt()}%"
                    else -> item.status.label
                },
                color = Color.White,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(vertical = 2.dp),
                textAlign = TextAlign.Center,
            )
            if (item.status == ItemStatus.RUNNING) {
                LinearProgressIndicator(
                    progress = { item.progress },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
        }
        Text(
            text = item.name,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
private fun BottomPanel(
    state: SrUiState,
    viewModel: SrViewModel,
    onShareSelected: () -> Unit,
    onShareAll: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SegmentedControl(
                options = SrModel.entries.map { it to it.title },
                selected = state.model,
                enabled = !state.processing,
                onSelect = { viewModel.setModel(it) },
            )
            Text(
                text = state.model.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SegmentedControl(
                    options = listOf(2 to "2×", 4 to "4×"),
                    selected = state.scale,
                    enabled = !state.processing,
                    onSelect = { viewModel.setScale(it) },
                    modifier = Modifier.weight(1f),
                )
                SegmentedControl(
                    options = SrFormat.entries.map { it to it.label },
                    selected = state.format,
                    enabled = !state.processing,
                    onSelect = { viewModel.setFormat(it) },
                    modifier = Modifier.weight(1f),
                )
            }

            AnimatedVisibility(visible = state.format == SrFormat.JPG) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "JPG 质量 ${state.jpgQuality}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(96.dp),
                    )
                    Slider(
                        value = state.jpgQuality.toFloat(),
                        onValueChange = { viewModel.setJpgQuality(it.toInt()) },
                        valueRange = 50f..100f,
                        steps = 9,
                        enabled = !state.processing,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "完成后自动保存到相册",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = state.autoSave,
                    onCheckedChange = { viewModel.setAutoSave(it) },
                    enabled = !state.processing,
                )
            }

            if (state.doneCount > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.saveSelected() },
                        enabled = state.selected?.isDone == true &&
                            state.selected?.savedUri == null,
                        modifier = Modifier.weight(1f),
                    ) { Text("保存这张") }
                    OutlinedButton(
                        onClick = onShareSelected,
                        enabled = state.selected?.isDone == true,
                        modifier = Modifier.weight(1f),
                    ) { Text("分享这张") }
                    if (state.doneCount > 1) {
                        OutlinedButton(
                            onClick = { viewModel.saveAll() },
                            modifier = Modifier.weight(1f),
                        ) { Text("全部保存") }
                        OutlinedButton(
                            onClick = onShareAll,
                            modifier = Modifier.weight(1f),
                        ) { Text("分享全部") }
                    }
                }
            }

            if (state.processing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { state.overallProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "总进度 ${(state.overallProgress * 100).toInt()}% · " +
                                "已用 ${formatElapsed(state.elapsedSec)}" +
                                if (state.model.heavy) " · 照片模式较慢，请耐心等" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = { viewModel.cancel() }) {
                            Text("取消")
                        }
                    }
                }
            } else {
                Button(
                    onClick = { viewModel.start() },
                    enabled = state.items.isNotEmpty() && state.pendingCount > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(
                        text = when {
                            state.items.isEmpty() -> "先选图片"
                            state.pendingCount == 0 -> "全部处理完成"
                            state.pendingCount == 1 ->
                                "开始超分（${state.model.title} ${state.scale}×）"
                            else ->
                                "开始超分 ${state.pendingCount} 张（${state.model.title} ${state.scale}×）"
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun <T> SegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.Transparent
                },
                label = "segmentBg",
            )
            val fg by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "segmentFg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .clickable(enabled = enabled) { onSelect(value) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = fg,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

private fun formatElapsed(totalSec: Long): String {
    val minutes = totalSec / 60
    val seconds = totalSec % 60
    return if (minutes > 0) "${minutes}分${seconds}秒" else "${seconds}秒"
}
