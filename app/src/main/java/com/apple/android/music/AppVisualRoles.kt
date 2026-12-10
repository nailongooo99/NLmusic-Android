// COUI typography and icon roles map to the uploaded COUI 17 components.
// Glasmio glyph rendering is reached only in the iOS branch.
package com.apple.android.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.*
import io.github.suqi8.coui.kmp.theme.COUITheme

internal object AppTypography {
    val body: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.bodyXL else IosTypography.body
    val caption1: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.bodyXS else IosTypography.caption1
    val caption2: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.caption else IosTypography.caption2
    val footnote: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.bodyS else IosTypography.footnote
    val headline: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.headlineXS else IosTypography.headline
    val largeTitle: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.displayS else IosTypography.largeTitle
    val subheadline: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.bodyM else IosTypography.subheadline
    val title1: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.headlineL else IosTypography.title1
    val title2: androidx.compose.ui.text.TextStyle
        @Composable @ReadOnlyComposable get() = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.headlineM else IosTypography.title2
}

@Composable
internal fun AppIcon(symbol: SfSymbol, contentDescription: String?, modifier: Modifier = Modifier,
                     tint: Color = Color.Unspecified, size: Dp = 24.dp) {
    if (LocalColorOsFluidStyle.current) AppIcon(symbol.systemName, contentDescription, modifier, tint, size)
    else if (tint == Color.Unspecified) SfIcon(symbol, contentDescription, modifier, size = size)
    else SfIcon(symbol, contentDescription, modifier, tint, size)
}

@Composable
internal fun AppIcon(systemName: String, contentDescription: String?, modifier: Modifier = Modifier,
                     tint: Color = Color.Unspecified, size: Dp = 24.dp) {
    if (LocalColorOsFluidStyle.current) {
        Icon(colorOsIcon(systemName), contentDescription, modifier = modifier.size(size),
            tint = if (tint == Color.Unspecified) LocalContentColor.current else tint)
    } else if (tint == Color.Unspecified) {
        SfIcon(systemName, contentDescription, modifier, size = size)
    } else {
        SfIcon(systemName, contentDescription, modifier, tint, size)
    }
}

internal fun colorOsIcon(systemName: String): ImageVector = when (systemName) {
    "music.note" -> COUIIcons.Music
    "music.note.square.stack.fill" -> COUIIcons.Playlist
    "person.fill" -> COUIIcons.Contacts
    "person.crop.circle" -> COUIIcons.ContactsCircle
    "play.circle" -> ColorOsPlaybackIcons.playCircle
    "heart" -> COUIIcons.Favorites
    "heart.fill" -> COUIIcons.FavoritesFill
    "arrow.down.circle" -> COUIIcons.Download
    "icloud" -> COUIIcons.CloudFill
    "info.circle" -> COUIIcons.Info
    "magnifyingglass" -> COUIIcons.Search
    "play.fill" -> COUIIcons.Play
    "pause.fill" -> COUIIcons.Pause
    "forward.fill" -> ColorOsPlaybackIcons.next
    "backward.fill" -> ColorOsPlaybackIcons.previous
    "ellipsis" -> COUIIcons.More
    "xmark" -> COUIIcons.Close
    "chevron.left" -> COUIIcons.ChevronBackward
    "chevron.right" -> COUIIcons.ChevronForward
    "chevron.down" -> COUIIcons.ExpandMore
    "chevron.up.chevron.down" -> COUIIcons.ExpandMore
    "arrow.clockwise" -> COUIIcons.Refresh
    "checkmark" -> COUIIcons.Ok
    "trash" -> COUIIcons.Delete
    "megaphone" -> COUIIcons.Promotions
    "externaldrive" -> ColorOsPlaybackIcons.storage
    "antenna.radiowaves.left.and.right" -> COUIIcons.Carrier
    "curlybraces" -> ColorOsPlaybackIcons.script
    "chart.bar.xaxis" -> ColorOsPlaybackIcons.chart
    "square.grid.2x2" -> ColorOsPlaybackIcons.grid
    "waveform" -> COUIIcons.Recording
    "square.and.arrow.up" -> COUIIcons.UploadCloud
    "square.and.arrow.down" -> COUIIcons.Download
    "text.badge.plus" -> ColorOsPlaybackIcons.addList
    "speaker.fill" -> COUIIcons.VolumeOff
    "speaker.wave.2.fill" -> COUIIcons.VolumeUp
    "shuffle" -> ColorOsPlaybackIcons.shuffle
    "repeat" -> ColorOsPlaybackIcons.repeat
    "repeat.1" -> ColorOsPlaybackIcons.repeatOne
    "backward.end.fill" -> ColorOsPlaybackIcons.previous
    "forward.end.fill" -> ColorOsPlaybackIcons.next
    "music.note.list" -> COUIIcons.Playlist
    "gearshape" -> COUIIcons.Settings
    "house" -> COUIIcons.Home
    "text.bubble" -> COUIIcons.Messages
    "quote.bubble" -> COUIIcons.Messages
    "list.bullet", "list.number" -> COUIIcons.ListView
    "desktopcomputer" -> COUIIcons.ScreenMirroring
    "airplay.audio" -> COUIIcons.ScreenMirroring
    "heart.slash" -> ColorOsPlaybackIcons.heartOff
    "plus" -> COUIIcons.Add
    "minus" -> COUIIcons.Remove
    "arrow.up.arrow.down" -> COUIIcons.Sort
    "arrow.up" -> COUIIcons.UploadCloud
    "arrow.down" -> COUIIcons.Download
    "text.alignleft" -> COUIIcons.Notes
    "bubble.left" -> COUIIcons.Messages
    "house.fill" -> COUIIcons.Home
    "gear" -> COUIIcons.Settings
    "icloud.fill" -> COUIIcons.CloudFill
    "arrow.down.circle.fill" -> COUIIcons.Download
    "clock", "clock.fill" -> COUIIcons.Recent
    "timer" -> COUIIcons.Timer
    "mic" -> COUIIcons.Mic
    "square.3.layers.3d" -> COUIIcons.Layers
    "dot.radiowaves.left.and.right", "radio.fill" -> COUIIcons.Carrier
    else -> COUIIcons.Info
}

/**
 * COUI 17 has no transport-skip or playback-mode glyphs. Its Play.kt is a filled
 * triangle and Back.kt uses a rounded 24dp stroke. Extend those two conventions
 * for the missing music-specific roles; never reuse the message Forward glyph.
 * CurrentMusicX PlayerControls.kt confirms the skip / repeat / shuffle semantics.
 */
private object ColorOsPlaybackIcons {
    private fun fill(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black))
        }.build()

    private fun outline(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(pathData = addPathNodes(path), stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }.build()

    val playCircle by lazy { outline("COUIPlayCircle", "M12,2A10,10 0 1,0 12,22A10,10 0 1,0 12,2M10,8L16,12L10,16Z") }
    val storage by lazy { outline("COUIStorage", "M4,6H20L22,15V19H2V15ZM2,15H22M17,17H19") }
    val script by lazy { outline("COUIScript", "M8,3H6Q4,3 4,5V9Q4,12 2,12Q4,12 4,15V19Q4,21 6,21H8M16,3H18Q20,3 20,5V9Q20,12 22,12Q20,12 20,15V19Q20,21 18,21H16") }
    val chart by lazy { outline("COUIChart", "M3,3V21H21M7,17V12M12,17V6M17,17V9") }
    val grid by lazy { outline("COUIGrid", "M3,3H10V10H3ZM14,3H21V10H14ZM3,14H10V21H3ZM14,14H21V21H14Z") }
    val addList by lazy { outline("COUIAddList", "M3,5H21M3,10H21M3,15H12M3,20H12M18,14V22M14,18H22") }
    val next by lazy { fill("COUITransportNext", "M5,5v14l11,-7zM18,5h2v14h-2z") }
    val previous by lazy { fill("COUITransportPrevious", "M19,5v14L8,12zM4,5h2v14H4z") }
    val shuffle by lazy { outline("COUIShuffle",
        "M3,6H5C10,6 14,18 19,18H21M17,14L21,18L17,22M3,18H5C10,18 14,6 19,6H21M17,2L21,6L17,10") }
    private const val LOOP = "M5,10V7Q5,5 7,5H20M16,1L20,5L16,9M19,14V17Q19,19 17,19H4M8,15L4,19L8,23"
    val repeat by lazy { outline("COUIRepeat", LOOP) }
    val repeatOne by lazy { outline("COUIRepeatOne", LOOP + "M11,11L13,9V15") }
    val heartOff by lazy { outline("COUIHeartOff",
        "M20,10C22,4 15,1 12,7C8,1 1,4 4,11C6,15 9,18 12,21L16,17M3,3L21,21") }
}
