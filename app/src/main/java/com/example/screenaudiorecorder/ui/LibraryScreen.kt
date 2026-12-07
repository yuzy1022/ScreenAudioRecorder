package com.example.screenaudiorecorder.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.screenaudiorecorder.data.RecordMode
import com.example.screenaudiorecorder.data.RecordingEntry
import com.example.screenaudiorecorder.data.RecordingLibrary
import com.example.screenaudiorecorder.service.RecordingService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(modifier: Modifier) {
    val items by RecordingLibrary.items.collectAsState()
    var query by remember { mutableStateOf("") }
    var tagFilter by remember { mutableStateOf<String?>(null) }
    var modeFilter by remember { mutableStateOf<RecordMode?>(null) }
    val allTags = remember(items) { items.flatMap { it.tags }.distinct().sorted() }

    val filtered = items.filter { e ->
        (modeFilter == null || e.mode == modeFilter) &&
            (tagFilter == null || tagFilter in e.tags) &&
            (query.isBlank() || e.name.contains(query, true) || e.tags.any { it.contains(query, true) })
    }

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        Text("녹화 목록", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            placeholder = { Text("파일명 또는 태그 검색") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(modeFilter == RecordMode.SCREEN, { modeFilter = if (modeFilter == RecordMode.SCREEN) null else RecordMode.SCREEN }, { Text("화면") }) }
            item { FilterChip(modeFilter == RecordMode.AUDIO, { modeFilter = if (modeFilter == RecordMode.AUDIO) null else RecordMode.AUDIO }, { Text("오디오") }) }
            items(allTags) { t -> FilterChip(tagFilter == t, { tagFilter = if (tagFilter == t) null else t }, { Text("#$t") }) }
        }
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (items.isEmpty()) "아직 녹화한 파일이 없습니다." else "조건에 맞는 녹화가 없습니다.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(filtered, key = { it.id }) { RecordingRow(it) }
            }
        }
    }
}

@Composable
private fun RecordingRow(e: RecordingEntry) {
    val ctx = LocalContext.current
    val thumb by rememberBitmap(e.thumbPath, 320)
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val uri = Uri.parse(e.uri)

    fun open() {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, e.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { Toast.makeText(ctx, "파일을 열 수 없습니다. (삭제되었거나 이동됨)", Toast.LENGTH_SHORT).show() }
    }

    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open() }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(width = 112.dp, height = 72.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val b = thumb
            if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            else Icon(if (e.mode == RecordMode.SCREEN) Icons.Default.Videocam else Icons.Default.GraphicEq, null)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${RecordingService.formatElapsed(e.durationMs)} · ${formatSize(e.sizeBytes)} · " +
                    SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.getDefault()).format(Date(e.createdAt)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (e.tags.isNotEmpty()) {
                Text(e.tags.joinToString(" ") { "#$it" }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "더보기") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("공유") }, leadingIcon = { Icon(Icons.Default.Share, null) }, onClick = {
                    menu = false
                    val send = Intent(Intent.ACTION_SEND).setType(e.mime).putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.startActivity(Intent.createChooser(send, e.name))
                })
                DropdownMenuItem(text = { Text("삭제") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = {
                    menu = false; confirmDelete = true
                })
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("녹화 삭제") },
            text = { Text("'${e.name}' 파일을 기기에서 삭제할까요? 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    runCatching {
                        if (DocumentsContract.isDocumentUri(ctx, uri)) DocumentsContract.deleteDocument(ctx.contentResolver, uri)
                        else ctx.contentResolver.delete(uri, null, null)
                    }
                    RecordingLibrary.remove(ctx, e.id)
                }) { Text("파일 삭제") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmDelete = false; RecordingLibrary.remove(ctx, e.id) }) { Text("목록에서만 제거") }
                    TextButton(onClick = { confirmDelete = false }) { Text("취소") }
                }
            },
        )
    }
}
