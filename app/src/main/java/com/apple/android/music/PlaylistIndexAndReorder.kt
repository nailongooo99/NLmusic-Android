package com.apple.android.music

import android.icu.text.AlphabeticIndex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import kotlinx.coroutines.Job
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.Normalizer
import java.util.Locale

private val alphabetIndex by lazy {
    AlphabeticIndex<Any>(Locale.SIMPLIFIED_CHINESE).addLabels(Locale.ENGLISH).buildImmutableIndex()
}
internal fun playlistIndexLetter(name: String): String {
    val normalized = Normalizer.normalize(name.trim(), Normalizer.Form.NFD)
    val first = normalized.firstOrNull()?.uppercaseChar()
    if (first != null && first in 'A'..'Z') return first.toString()
    if (normalized.isBlank()) return "#"
    return runCatching { alphabetIndex.getBucket(alphabetIndex.getBucketIndex(name.trim()))?.label }
        .getOrNull()?.takeIf { it.length == 1 && it[0] in 'A'..'Z' } ?: "#"
}
internal fun playlistSortName(song: MusicTrack, sort: PlaylistSort): String =
    if (sort == PlaylistSort.ARTIST_ASC || sort == PlaylistSort.ARTIST_DESC) song.artist else song.title

@Composable
internal fun PlaylistAlphabetRail(songs: List<MusicTrack>, sort: PlaylistSort,
    state: LazyListState, hasMore: Boolean, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val colors = LocalGlassColors.current
    val firstByLetter = remember(songs, sort) {
        buildMap { songs.forEachIndexed { index, song -> putIfAbsent(playlistIndexLetter(playlistSortName(song, sort)), index) } }
    }
    val descending = sort == PlaylistSort.TITLE_DESC || sort == PlaylistSort.ARTIST_DESC
    val letters = (if (descending) ('Z' downTo 'A') else ('A'..'Z')).map(Char::toString) + "#"
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val cell = minOf(maxHeight / letters.size, 19.dp)
        var jumpJob by remember { mutableStateOf<Job?>(null) }
        var activeLetter by remember { mutableStateOf<String?>(null) }
        fun jump(letter: String) {
            val target = firstByLetter[letter] ?: return
            jumpJob?.cancel()
            jumpJob = scope.launch {
                val base = state.layoutInfo.totalItemsCount - songs.size - if (hasMore) 1 else 0
                if (base >= 0 && base + target < state.layoutInfo.totalItemsCount) state.scrollToItem(base + target)
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(colors.container.copy(alpha = .90f))
            .pointerInput(letters, firstByLetter, songs.size, hasMore) {
                var y = 0f
                fun move(position: Float) {
                    val index = ((position / size.height.coerceAtLeast(1)) * letters.size).toInt().coerceIn(letters.indices)
                    val next = letters[index]
                    if (activeLetter != next) { activeLetter = next; jump(next) }
                }
                detectVerticalDragGestures(
                    onDragStart = { y = it.y; move(y) },
                    onVerticalDrag = { change, delta -> change.consume(); y += delta; move(y) },
                    onDragEnd = { activeLetter = null },
                    onDragCancel = { activeLetter = null })
            }, horizontalAlignment = Alignment.CenterHorizontally) {
            letters.forEach { letter ->
                val target = firstByLetter[letter]
                Box(Modifier.fillMaxWidth().height(cell)
                    .semantics { contentDescription = "跳转 $letter" }
                    .clickable(enabled = target != null) {
                        jump(letter)
                    }, contentAlignment = Alignment.Center) {
                    Text(letter, color = if (letter == activeLetter) colors.content else if (target != null) colors.accent else colors.tertiaryContent,
                        fontSize = if (cell < 15.dp) 9.sp else 11.sp, maxLines = 1)
                }
            }
        }
    }
}

/** Changes stay in a complete local draft until Save; cancel never mutates the stored playlist. */
@Composable
internal fun PlaylistReorderDialog(collection: MusicCollection, user: UserData,
    onDismiss: () -> Unit, onSaved: () -> Unit) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var draft by remember(collection.id) { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var dragging by remember { mutableStateOf<String?>(null) }
    val edge = with(LocalDensity.current) { 42.dp.toPx() }
    LaunchedEffect(collection.id) {
        try { draft = user.localSongs(collection).distinctBy { it.libraryKey } }
        catch (c: CancellationException) { throw c }
        catch (_: Exception) { error = "读取完整歌单失败" }
        finally { loading = false }
    }
    AppAlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = androidx.compose.ui.res.stringResource(R.string.localized_66a27f71556c)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_f10d88414c34))
            if (loading) LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_46b815463a3a))
            else LazyColumn(state = state, modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp), flingBehavior = appScrollFlingBehavior()) {
                items(draft, key = { it.libraryKey }) { song ->
                    val key = song.libraryKey
                    val rowState = rememberSongRowState(song, MusicRuntime.player(androidx.compose.ui.platform.LocalContext.current.applicationContext))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (dragging == key || rowState.current) LocalGlassColors.current.accent.copy(alpha = .16f)
                            else if (LocalTransparentBackgroundControls.current) androidx.compose.ui.graphics.Color.Transparent else LocalGlassColors.current.container).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Artwork(song.cover, song.platform, song.title, Modifier.size(40.dp), track = song)
                        Column(Modifier.weight(1f)) {
                            Text(song.title, style = AppTypography.body, maxLines = 1)
                            Text(song.artist, color = LocalGlassColors.current.secondaryContent, style = AppTypography.caption1, maxLines = 1)
                            SongRowStatus(rowState)
                        }
                        Box(Modifier.size(44.dp).semantics { contentDescription = "长按拖动 ${song.title}" }
                            .pointerInput(key, saving) {
                                if (saving) return@pointerInput
                                var center = 0f
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragging = key
                                        val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                                        center = info?.let { it.offset + it.size / 2f } ?: 0f
                                    },
                                    onDragCancel = { dragging = null },
                                    onDragEnd = { dragging = null },
                                    onDrag = { change, delta ->
                                        change.consume()
                                        center += delta.y
                                        val layout = state.layoutInfo
                                        val target = layout.visibleItemsInfo.minByOrNull { kotlin.math.abs(center - (it.offset + it.size / 2f)) }
                                        val from = draft.indexOfFirst { it.libraryKey == key }
                                        val to = draft.indexOfFirst { it.libraryKey == target?.key }
                                        if (from >= 0 && to >= 0 && from != to) {
                                            draft = draft.toMutableList().apply { add(to, removeAt(from)) }
                                        }
                                        if (center < layout.viewportStartOffset + edge && state.canScrollBackward)
                                            scope.launch { state.scrollBy(-edge / 3f) }
                                        else if (center > layout.viewportEndOffset - edge && state.canScrollForward)
                                            scope.launch { state.scrollBy(edge / 3f) }
                                    })
                            }, contentAlignment = Alignment.Center) {
                            AppIcon("line.3.horizontal", null, size = 24.dp)
                        }
                    }
                }
            }
            if (error.isNotBlank()) InfoNote(error)
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !loading && !saving && error.isBlank() && draft.isNotEmpty(),
                onClick = {
                    scope.launch {
                        saving = true
                        try { user.saveLocalPlaylist(collection, draft); onSaved() }
                        catch (c: CancellationException) { throw c }
                        catch (_: Exception) { error = "排序保存失败，原歌单未被主动删除" }
                        finally { saving = false }
                    }
                }) { Text(if (saving) "正在保存…" else "保存排序") }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !saving, onClick = onDismiss) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
}
