package com.apple.android.music

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

internal data class NailongRootUiState(val dataLoaded: Boolean, val gate: VersionGate)

/** Activity-retained entry state. Does not construct the audio engine or touch GPU
 * code before MainActivity has drawn its original shader-free first frame. */
internal class NailongRootViewModel : ViewModel() {
    internal class Entry(
        val updater: UpdateManager,
        val announcement: AnnouncementRepository,
        val uiState: StateFlow<NailongRootUiState>,
    )
    private var entry: Entry? = null

    fun initialize(context: Context, user: UserData): Entry {
        entry?.let { return it }
        val app = context.applicationContext
        val updater = UpdateManager(app)
        val announcement = AnnouncementRepository(app)
        val state = snapshotFlow { NailongRootUiState(user.dataLoaded, updater.gate) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000),
                NailongRootUiState(user.dataLoaded, updater.gate))
        return Entry(updater, announcement, state).also { entry = it }
    }
}
