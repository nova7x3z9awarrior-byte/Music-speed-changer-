package com.example.musicspeed.feature.library

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.data.local.entity.PlaylistEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.RepeatMode
import com.example.musicspeed.domain.model.SortOrder
import com.example.musicspeed.feature.LibraryFilterTab
import com.example.musicspeed.feature.MainViewModel
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun LibraryScreen(
    viewModel: MainViewModel,
    onOpenEditor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tracks by viewModel.filteredTracks.collectAsState()
    val allTracks by viewModel.allTracks.collectAsState()
    val favoriteIds by viewModel.favoriteIds.collectAsState()
    val queueItems by viewModel.queueItems.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()
    val activeTab by viewModel.libraryTab.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val playerState by viewModel.playerState.collectAsState()

    var showSortMenu by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var trackForPlaylistDialog by remember { mutableStateOf<TrackEntity?>(null) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importAudioFiles(uris)
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.importFolder(it) }
    }

    val scanPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.scanDeviceMusic()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + Scan / Import Actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Music Library",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${allTracks.size} track(s) offline",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalIconButton(
                    onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                    modifier = Modifier.size(48.dp).testTag("import_audio_button")
                ) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = "Import Audio Files")
                }
                FilledTonalIconButton(
                    onClick = { folderPickerLauncher.launch(null) },
                    modifier = Modifier.size(48.dp).testTag("import_folder_button")
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = "Add Music Folder")
                }
                FilledTonalButton(
                    onClick = {
                        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Manifest.permission.READ_MEDIA_AUDIO
                        } else {
                            Manifest.permission.READ_EXTERNAL_STORAGE
                        }
                        scanPermissionLauncher.launch(perm)
                    },
                    enabled = !isScanning,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("scan_device_button")
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Scan")
                }
            }
        }

        // Search & Sort row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = viewModel::setSearchQuery,
                placeholder = { Text("Search title, artist, album...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).testTag("library_search_input")
            )

            Box {
                FilledTonalIconButton(
                    onClick = { showSortMenu = true },
                    modifier = Modifier.size(48.dp).testTag("library_sort_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort tracks")
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    val options = listOf(
                        SortOrder.TITLE_ASC to "Alphabetical",
                        SortOrder.ARTIST_ASC to "Artist",
                        SortOrder.ALBUM_ASC to "Album",
                        SortOrder.DURATION_DESC to "Duration",
                        SortOrder.RECENTLY_ADDED to "Recently Added"
                    )
                    options.forEach { (ord, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            leadingIcon = {
                                if (sortOrder == ord) Icon(Icons.Rounded.Check, contentDescription = null)
                            },
                            onClick = {
                                viewModel.setSortOrder(ord)
                                showSortMenu = false
                            }
                        )
                    }
                }
            }
        }

        // Filter Chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val tabs = listOf(
                LibraryFilterTab.ALL to "All",
                LibraryFilterTab.FAVORITES to "Favorites",
                LibraryFilterTab.RECENT to "Recent",
                LibraryFilterTab.PLAYLISTS to "Playlists",
                LibraryFilterTab.QUEUE to "Queue (${queueItems.size})"
            )
            items(tabs) { (tab, label) ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = {
                        selectedPlaylist = null
                        viewModel.setLibraryTab(tab)
                    },
                    label = { Text(label) },
                    modifier = Modifier.testTag("library_tab_${tab.name.lowercase()}")
                )
            }
        }

        // Tab content
        when (activeTab) {
            LibraryFilterTab.PLAYLISTS -> {
                PlaylistsSection(
                    playlists = playlists,
                    selectedPlaylist = selectedPlaylist,
                    allTracks = allTracks,
                    viewModel = viewModel,
                    onSelectPlaylist = { selectedPlaylist = it },
                    onCreatePlaylist = { showCreatePlaylistDialog = true },
                    onPlayTrack = {
                        viewModel.playTrack(it)
                        onOpenEditor()
                    }
                )
            }
            LibraryFilterTab.QUEUE -> {
                QueueSection(
                    queueItems = queueItems,
                    allTracks = allTracks,
                    shuffleEnabled = playerState.shuffleEnabled,
                    repeatMode = playerState.repeatMode,
                    onToggleShuffle = viewModel.coordinator::toggleShuffle,
                    onCycleRepeat = viewModel.coordinator::cycleRepeatMode,
                    onPlayTrack = {
                        viewModel.playTrack(it)
                        onOpenEditor()
                    },
                    onRemoveQueueItem = viewModel::removeFromQueue
                )
            }
            else -> {
                if (tracks.isEmpty()) {
                    EmptyLibraryCard(
                        onImportFiles = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                        onScanDevice = {
                            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                Manifest.permission.READ_MEDIA_AUDIO
                            } else {
                                Manifest.permission.READ_EXTERNAL_STORAGE
                            }
                            scanPermissionLauncher.launch(perm)
                        }
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 96.dp),
                        modifier = Modifier.fillMaxSize().testTag("library_track_list")
                    ) {
                        items(tracks, key = { it.id }) { track ->
                            TrackRowCard(
                                track = track,
                                isPlayingThis = playerState.currentTrack?.id == track.id,
                                isFavorite = track.id in favoriteIds,
                                onClick = {
                                    viewModel.playTrack(track)
                                    onOpenEditor()
                                },
                                onToggleFavorite = { viewModel.toggleFavorite(track.id) },
                                onPlayNext = { viewModel.playNextInQueue(track.id) },
                                onAddToQueue = { viewModel.addToQueue(track.id) },
                                onAddToPlaylist = { trackForPlaylistDialog = track }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.createPlaylist(name)
                    showCreatePlaylistDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }

    trackForPlaylistDialog?.let { track ->
        AlertDialog(
            onDismissRequest = { trackForPlaylistDialog = null },
            title = { Text("Add to Playlist") },
            text = {
                if (playlists.isEmpty()) {
                    Text("No playlists yet. Create one from the Playlists tab.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        playlists.forEach { pl ->
                            OutlinedButton(
                                onClick = {
                                    viewModel.addTrackToPlaylist(pl.id, track.id)
                                    trackForPlaylistDialog = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(pl.name)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { trackForPlaylistDialog = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun TrackRowCard(
    track: TrackEntity,
    isPlayingThis: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isPlayingThis) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("track_card_${track.id}")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(50.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlayingThis) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!track.artworkUri.isNullOrBlank()) {
                        AsyncImage(
                            model = track.artworkUri,
                            contentDescription = "Album art for ${track.title}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = track.format,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = "${FormatUtils.formatTimeMs(track.durationMs)} • ${FormatUtils.formatFileSize(track.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Toggle favorite",
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Track options")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Play Next") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                        onClick = {
                            onPlayNext()
                            menuExpanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Queue") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                        onClick = {
                            onAddToQueue()
                            menuExpanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Playlist") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                        onClick = {
                            onAddToPlaylist()
                            menuExpanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryCard(
    onImportFiles: () -> Unit,
    onScanDevice: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.LibraryMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Text(
                text = "Your Offline Audio Studio",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Import MP3, WAV, FLAC, M4A, or OGG files via Storage Access Framework, or scan your device library.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onImportFiles, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Import Audio")
                }
                OutlinedButton(onClick = onScanDevice, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Scan Device")
                }
            }
        }
    }
}

@Composable
private fun PlaylistsSection(
    playlists: List<PlaylistEntity>,
    selectedPlaylist: PlaylistEntity?,
    allTracks: List<TrackEntity>,
    viewModel: MainViewModel,
    onSelectPlaylist: (PlaylistEntity?) -> Unit,
    onCreatePlaylist: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit
) {
    if (selectedPlaylist == null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onCreatePlaylist,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Create Playlist")
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                items(playlists, key = { it.id }) { pl ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth().clickable { onSelectPlaylist(pl) }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(pl.name, style = MaterialTheme.typography.titleMedium)
                            }
                            IconButton(onClick = { viewModel.deletePlaylist(pl.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete playlist")
                            }
                        }
                    }
                }
            }
        }
    } else {
        val entries by viewModel.observePlaylistTracks(selectedPlaylist.id).collectAsState(initial = emptyList())
        val map = allTracks.associateBy { it.id }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onSelectPlaylist(null) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to playlists")
                }
                Text(selectedPlaylist.name, style = MaterialTheme.typography.titleLarge)
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                items(entries) { entry ->
                    map[entry.trackId]?.let { t ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().clickable { onPlayTrack(t) }
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(t.title, style = MaterialTheme.typography.titleSmall)
                                    Text(t.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSection(
    queueItems: List<com.example.musicspeed.data.local.entity.QueueItemEntity>,
    allTracks: List<TrackEntity>,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onRemoveQueueItem: (Long) -> Unit
) {
    val map = allTracks.associateBy { it.id }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = shuffleEnabled,
                onClick = onToggleShuffle,
                label = { Text("Shuffle") },
                leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = repeatMode != RepeatMode.OFF,
                onClick = onCycleRepeat,
                label = { Text("Repeat: ${repeatMode.name}") },
                leadingIcon = {
                    Icon(
                        if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            )
        }
        if (queueItems.isEmpty()) {
            Text(
                "Queue is empty. Use track menu to Add to Queue or Play Next.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                items(queueItems, key = { it.queueId }) { qItem ->
                    val track = map[qItem.trackId]
                    if (track != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth().clickable { onPlayTrack(track) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { onRemoveQueueItem(qItem.queueId) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove from queue")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
