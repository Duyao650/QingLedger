package com.qingledger.app

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AttachmentEditor(value: String, change: (String) -> Unit, busy: (Boolean) -> Unit, error: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = AttachmentCodec.decode(value)
    var importing by remember { mutableStateOf(false) }
    val pending = remember { items.toMutableList() }
    DisposableEffect(Unit) {
        onDispose {
            val activity = context as? ComponentActivity
            if (activity?.isChangingConfigurations == false) activity.lifecycleScope.launch(Dispatchers.IO) {
                val kept = LedgerDatabase.get(context).dao().snapshot().flatMap { it.media }.map { it.file }.toSet()
                pending.filter { it.file !in kept }.forEach { LocalMedia.file(context, it).delete() }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris ->
        if (uris.isNotEmpty()) {
            if (items.size + uris.size > 6) error("最多添加 6 个附件") else scope.launch {
                importing = true; busy(true)
                val imported = mutableListOf<Attachment>()
                try {
                    withContext(Dispatchers.IO) { uris.forEach { imported.add(LocalMedia.import(context, it)) } }
                    pending.addAll(imported); change(AttachmentCodec.encode(items + imported))
                } catch (e: Exception) {
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { imported.forEach { LocalMedia.file(context, it).delete() } }
                    error(e.message ?: "附件导入失败")
                } finally { importing = false; busy(false) }
            }
        }
    }
    CatCard(elevation = 0, radius = 18) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StoryIcon(CatGlyph.Heart, MaterialTheme.colorScheme.secondary, Modifier.size(20.dp))
                Text("图片／视频（选填）", modifier = Modifier.weight(1f).padding(start = 9.dp),
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(enabled = !importing && items.size < 6, onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }) { Text(if (importing) "导入中…" else "添加") }
            }
            if (items.isNotEmpty()) {
                AttachmentGrid(items, if (importing) null else { item -> change(AttachmentCodec.encode(items.filter { it.file != item.file })) })
                Spacer(Modifier.height(11.dp))
            }
        }
    }
}

@Composable
fun AttachmentGrid(items: List<Attachment>, remove: ((Attachment) -> Unit)? = null) {
    var selected by remember { mutableStateOf<Attachment?>(null) }
    val columns = if (items.size <= 2) items.size.coerceAtLeast(1) else 3
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { item ->
                    Box(Modifier.weight(1f).aspectRatio(if (items.size == 1) 1.5f else 1f).clip(RoundedCornerShape(12.dp)).clickable { selected = item }) {
                        MediaThumbnail(item, Modifier.fillMaxSize())
                        if (item.video) Surface(color = Color.Black.copy(alpha = .6f), shape = RoundedCornerShape(20.dp), modifier = Modifier.align(Alignment.Center)) {
                            Icon(Icons.Default.PlayArrow, "播放视频", Modifier.padding(8.dp), tint = Color.White)
                        }
                        remove?.let { action -> IconButton(onClick = { action(item) }, modifier = Modifier.align(Alignment.TopEnd).size(34.dp).background(Color.Black.copy(alpha = .55f), RoundedCornerShape(17.dp))) {
                            Icon(Icons.Default.Close, "移除附件", tint = Color.White, modifier = Modifier.size(18.dp))
                        } }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    selected?.let { MediaViewer(it) { selected = null } }
}

@Composable
fun MediaThumbnail(item: Attachment, modifier: Modifier = Modifier, fit: Boolean = false) {
    val context = LocalContext.current
    var loaded by remember(item.file, fit) { mutableStateOf(false) }
    val bitmap by produceState<android.graphics.Bitmap?>(null, item.file, fit) {
        value = withContext(Dispatchers.IO) { runCatching { LocalMedia.thumbnail(context, item, if (fit) 1536 else 512) }.getOrNull() }
        loaded = true
    }
    if (bitmap != null) Image(requireNotNull(bitmap).asImageBitmap(), if (item.video) "视频附件" else "图片附件", modifier, contentScale = if (fit) ContentScale.Fit else ContentScale.Crop)
    else Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text(if (loaded) "附件无法预览" else "加载中…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MediaViewer(item: Attachment, dismiss: () -> Unit) {
    val context = LocalContext.current
    var player by remember { mutableStateOf<VideoView?>(null) }
    var videoError by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { player?.pause() }
    DisposableEffect(Unit) { onDispose { player?.stopPlayback() } }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
            if (item.video) {
                AndroidView(factory = { ctx -> VideoView(ctx).apply {
                    player = this
                    val videoView = this
                    setMediaController(MediaController(ctx).apply { setAnchorView(videoView) })
                    setVideoURI(Uri.fromFile(LocalMedia.file(context, item)))
                    setOnPreparedListener { start() }
                    setOnErrorListener { _, _, _ -> videoError = true; true }
                } }, modifier = Modifier.fillMaxSize())
                if (videoError) Text("无法播放此视频", color = Color.White, modifier = Modifier.align(Alignment.Center))
            } else MediaThumbnail(item, Modifier.fillMaxSize(), fit = true)
            IconButton(onClick = dismiss, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = .5f), RoundedCornerShape(24.dp))) {
                Icon(Icons.Default.Close, "关闭附件", tint = Color.White)
            }
        }
    }
}

@Composable
fun MomentsPage(entries: List<Entry>, edit: (Entry) -> Unit) {
    val moments = entries.filter { !it.income && !it.saving && it.transferId.isEmpty() && it.media.isNotEmpty() }
    LazyColumn(contentPadding = PaddingValues(start = CatGutter, end = CatGutter, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (moments.isEmpty()) item {
            EmptyState("暂无小事", "给支出添加图片或视频后会显示在这里", CatGlyph.Heart)
        }
        items(moments, key = { it.id }) { entry ->
            CatCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { edit(entry) }, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(39.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center) {
                            val art = categoryArtwork(entry.category, income = false)
                            if (art != null) CatArt(art, Modifier.size(26.dp))
                            else StoryIcon(CatGlyph.Heart, MaterialTheme.colorScheme.secondary, Modifier.size(19.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entry.category, fontWeight = FontWeight.Bold)
                            Text(java.time.LocalDate.parse(entry.day).format(java.time.format.DateTimeFormatter.ofPattern("yy-MM-dd")), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("¥ ${Money.display(entry.cents)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (entry.note.isNotBlank()) Text(entry.note, fontSize = 15.sp, lineHeight = 23.sp)
                    AttachmentGrid(entry.media)
                }
            }
        }
    }
}
