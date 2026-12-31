package com.apple.android.music

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal object OfflineMode {
    fun online(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.let { it.getNetworkCapabilities(it.activeNetwork) }
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)

    @Composable fun rememberOnline(context: Context): State<Boolean> = produceState(online(context),context) {
        while(true) { value=online(context); delay(1500) }
    }
}
@Composable
internal fun OfflineHomeScreen(user: UserData, player: AudioPlayer, padding: PaddingValues, onSong: (MusicTrack)->Unit) {
    val context = LocalContext.current.applicationContext
    val known = (user.favorites.toList()+user.recent.toList()).distinctBy { it.libraryKey }
    var generation by remember { mutableIntStateOf(0) }
    val songs by produceState<List<MusicTrack>?>(null, generation, known, ListenSave.revision.intValue) {
        value = withContext(Dispatchers.IO) {
            val imported = try { user.localPlaylistSnapshots().flatMap { it.songs } }
                catch(c: kotlinx.coroutines.CancellationException) { throw c } catch(_: Exception) { emptyList() }
            val local = (known+imported).filter { track ->
                track.playableUri.startsWith("content://") && runCatching {
                    context.contentResolver.openFileDescriptor(android.net.Uri.parse(track.playableUri),"r")?.use { it.statSize != 0L } == true
                }.getOrDefault(false)
            }
            (local+DownloadedAudioIndex.all(context, known)+ListenSave.all(context)+
                runCatching { MusicResourceCache.allCompleteTracks(context) }.getOrDefault(emptyList())).distinctBy { it.libraryKey }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding=padding, verticalArrangement=Arrangement.spacedBy(8.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.ui_audit_2543b3c2d29c), {0f}) }
        item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_2c98badf6b75)) }
        item { AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_1e0a5a676e58), onClick={generation++}) }
        if(songs == null) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_offline)) }
        else if(songs.orEmpty().isEmpty()) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_81b828970e0d)) }
        items(songs.orEmpty().distinctBy { it.libraryKey },key={it.libraryKey}) { song ->
            SongRow(song,user,{ player.setQueue(songs.orEmpty()); onSong(it) },allowDownload=false)
        }
    }
}
