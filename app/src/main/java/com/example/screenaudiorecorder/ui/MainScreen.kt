package com.example.screenaudiorecorder.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.screenaudiorecorder.RecordingRequest
import com.example.screenaudiorecorder.data.RecordMode

@Composable
fun MainScreen(onStartRecording: (RecordingRequest) -> Unit, onOpenTimer: () -> Unit, onOpenInfo: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sheetMode by rememberSaveable { mutableStateOf<RecordMode?>(null) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.FiberManualRecord, null) }, label = { Text("녹화") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.VideoLibrary, null) }, label = { Text("녹화 목록") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Settings, null) }, label = { Text("설정") })
            }
        }
    ) { padding ->
        val m = Modifier.padding(padding)
        when (tab) {
            0 -> HomeScreen(m, onSelectMode = { sheetMode = it }, onOpenSettings = { tab = 2 }, onOpenTimer = onOpenTimer, onOpenInfo = onOpenInfo)
            1 -> LibraryScreen(m)
            else -> SettingsScreen(m)
        }
    }

    sheetMode?.let { mode ->
        PreRecordSheet(
            mode = mode,
            onDismiss = { sheetMode = null },
            onStart = { req -> sheetMode = null; onStartRecording(req) },
        )
    }
}
