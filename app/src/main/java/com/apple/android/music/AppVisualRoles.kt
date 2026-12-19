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
import com.itos.coui.icon.Icon as KitIcon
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
        KitIcon(imageVector = colorOsIcon(systemName), contentDescription = contentDescription, modifier = modifier.size(size),
            tint = if (tint == Color.Unspecified) LocalContentColor.current else tint)
    } else if (tint == Color.Unspecified) {
        SfIcon(systemName, contentDescription, modifier, size = size)
    } else {
        SfIcon(systemName, contentDescription, modifier, tint, size)
    }
}

internal fun colorOsIcon(systemName: String): ImageVector = when (systemName) {
    "opticaldisc" -> ColorOsPlaybackIcons.disc
    "line.3.horizontal" -> ColorOsPlaybackIcons.dragHandle
    "paintbrush" -> ColorOsPlaybackIcons.appearance
    "display" -> ColorOsPlaybackIcons.screen
    "photo" -> ColorOsPlaybackIcons.photo
    "circle.lefthalf.filled" -> ColorOsPlaybackIcons.contrast
    "paintpalette" -> ColorOsPlaybackIcons.palette
    "music.note" -> COUIIcons.Music
    "music.note.square.stack.fill" -> COUIIcons.Playlist
    "person.fill" -> COUIIcons.Contacts
    "person.crop.circle" -> COUIIcons.ContactsCircle
    "play.circle" -> ColorOsPlaybackIcons.playCircle
    "slider.horizontal.3" -> ColorOsPlaybackIcons.equalizer
    "speedometer" -> ColorOsPlaybackIcons.speedometer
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
    "chevron.up" -> ColorOsPlaybackIcons.chevronUp
    "chevron.up.chevron.down" -> ColorOsPlaybackIcons.expandCollapse
    "arrow.clockwise" -> COUIIcons.Refresh
    "checkmark" -> COUIIcons.Ok
    "trash" -> COUIIcons.Delete
    "megaphone" -> COUIIcons.Promotions
    "externaldrive" -> ColorOsPlaybackIcons.storage
    "antenna.radiowaves.left.and.right" -> COUIIcons.Carrier
    "curlybraces" -> ColorOsPlaybackIcons.script
    "chart.bar.xaxis" -> ColorOsPlaybackIcons.chart
    "square.grid.2x2" -> ColorOsPlaybackIcons.grid
    "waveform" -> ColorOsPlaybackIcons.waveform
    "waveform.badge.magnifyingglass" -> ColorOsPlaybackIcons.recognition
    "music.note.tv" -> ColorOsPlaybackIcons.discovery
    "folder" -> ColorOsPlaybackIcons.folder
    "tray.and.arrow.down" -> ColorOsPlaybackIcons.localImport
    "square.and.arrow.down.on.square" -> ColorOsPlaybackIcons.playlistImport
    "externaldrive.badge.icloud" -> ColorOsPlaybackIcons.backup
    "chart.bar.doc.horizontal" -> ColorOsPlaybackIcons.networkUsage
    "square.and.arrow.up" -> COUIIcons.UploadCloud
    "square.and.arrow.down" -> ColorOsPlaybackIcons.importFile
    "text.badge.plus" -> ColorOsPlaybackIcons.addList
    "speaker.fill" -> ColorOsPlaybackIcons.quietSpeaker
    "speaker.wave.2.fill" -> COUIIcons.VolumeUp
    "shuffle" -> ColorOsPlaybackIcons.shuffle
    "repeat" -> ColorOsPlaybackIcons.repeat
    "repeat.1" -> ColorOsPlaybackIcons.repeatOne
    "backward.end.fill" -> ColorOsPlaybackIcons.previous
    "forward.end.fill" -> ColorOsPlaybackIcons.next
    "music.note.list" -> ColorOsPlaybackIcons.queue
    "arrow.up.left.and.arrow.down.right", "arrow.down.right.and.arrow.up.left" -> ColorOsPlaybackIcons.fullscreen
    "gearshape" -> COUIIcons.Settings
    "house" -> COUIIcons.Home
    "text.bubble" -> ColorOsPlaybackIcons.lyrics
    "quote.bubble" -> ColorOsPlaybackIcons.quote
    "list.bullet" -> COUIIcons.ListView
    "list.number" -> ColorOsPlaybackIcons.numberedList
    "desktopcomputer" -> ColorOsPlaybackIcons.desktop
    "airplay.audio" -> ColorOsPlaybackIcons.airplay
    "heart.slash" -> ColorOsPlaybackIcons.heartOff
    "plus" -> COUIIcons.Add
    "minus" -> COUIIcons.Remove
    "arrow.up.arrow.down" -> COUIIcons.Sort
    "arrow.up" -> ColorOsPlaybackIcons.arrowUp
    "arrow.down" -> ColorOsPlaybackIcons.arrowDown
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
    "dot.radiowaves.left.and.right", "radio.fill" -> ColorOsPlaybackIcons.radio
    "star" -> ColorOsPlaybackIcons.star
    "star.fill" -> ColorOsPlaybackIcons.starFilled
    "sparkles" -> ColorOsPlaybackIcons.sparkles
    "safari", "safari.fill" -> ColorOsPlaybackIcons.compass
    "exclamationmark.triangle" -> ColorOsPlaybackIcons.warning
    else -> ColorOsPlaybackIcons.unknown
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

    // COUI 17 rounded 24dp outline convention for appearance-specific roles.
    val disc by lazy { outline("COUIDisc", "M12,2A10,10 0 1,0 12,22A10,10 0 1,0 12,2M12,9A3,3 0 1,0 12,15A3,3 0 1,0 12,9M12,5A7,7 0 0,1 19,12M5,12A7,7 0 0,0 12,19") }
    val dragHandle by lazy { outline("COUIDragHandle", "M5,7H19M5,12H19M5,17H19") }
    val appearance by lazy { outline("COUIAppearance", "M14,4L20,10L11,19L5,20L6,14ZM12,6L18,12M5,20L3,22") }
    val screen by lazy { outline("COUIScreen", "M3,4H21V17H3ZM12,17V21M8,21H16") }
    val photo by lazy { outline("COUIPhoto", "M3,4H21V20H3ZM4,17L9,12L13,16L16,13L21,18M16,8A1,1 0 1,0 18,8A1,1 0 1,0 16,8") }
    val contrast by lazy { outline("COUIContrast", "M12,3A9,9 0 1,0 12,21A9,9 0 1,0 12,3M12,3V21M12,7L17,5M12,12L20,9M12,17L20,14") }
    val palette by lazy { outline("COUIPalette", "M12,3A9,9 0 1,0 12,21H14A2,2 0 0,0 15,17A2,2 0 0,1 16,14H19A2,2 0 0,0 21,12A9,9 0 0,0 12,3M7,10H8M11,6H12M16,8H17M7,15H8") }
    val fullscreen by lazy { outline("COUIFullscreen", "M4,10V4H10M4,4L10,10M14,14L20,20M14,20H20V14") }
    val waveform by lazy { outline("COUIWaveform", "M3,12H5M7,8V16M11,4V20M15,7V17M19,10V14M21,12H22") }
    val recognition by lazy { outline("COUIRecognition", "M3,11V15M6,7V17M9,4V19M12,8V15M17,11A4,4 0 1,0 17,19A4,4 0 1,0 17,11M20,18L23,21") }
    val discovery by lazy { outline("COUIDiscoverMusic", "M4,4H20V19H4ZM8,22H16M10,9V15M10,9L16,7V13M7.5,16A2,1.5 0 1,0 11.5,16A2,1.5 0 1,0 7.5,16M13.5,14A2,1.5 0 1,0 17.5,14A2,1.5 0 1,0 13.5,14") }
    val folder by lazy { outline("COUIFolder", "M3,6H10L12,8H21V20H3Z") }
    val localImport by lazy { outline("COUILocalImport", "M3,13H7L9,17H15L17,13H21V21H3ZM12,2V12M8,8L12,12L16,8") }
    val playlistImport by lazy { outline("COUIPlaylistImport", "M3,4H21M3,9H21M3,14H12M3,19H12M18,12V21M14,17L18,21L22,17") }
    val backup by lazy { outline("COUIBackup", "M3,15H21V21H3ZM6,18H8M7,12A4,4 0 0,1 7,4A5,5 0 0,1 16,5A3.5,3.5 0 0,1 19,12") }
    val networkUsage by lazy { outline("COUINetworkUsage", "M3,21H21M6,17V10M12,17V4M18,17V7M4,6L6,4L8,6M16,12L18,14L20,12") }
    val radio by lazy { outline("COUIRadio", "M4,8H20V21H4ZM6,8L18,3M7,12H17M8,16A2,2 0 1,0 12,16A2,2 0 1,0 8,16M15,15H18M15,18H18") }
    private const val STAR_PATH="M12,2L15,9L22,9L17,14L19,22L12,17L5,22L7,14L2,9L9,9Z"
    val star by lazy { outline("COUIStar", STAR_PATH) }
    val starFilled by lazy { fill("COUIStarFilled", STAR_PATH) }
    val sparkles by lazy { outline("COUISparkles", "M10,3L12,9L18,11L12,13L10,19L8,13L2,11L8,9ZM20,2V8M17,5H23M20,16V22M17,19H23") }
    val compass by lazy { outline("COUICompass", "M12,2A10,10 0 1,0 12,22A10,10 0 1,0 12,2M16,7L14,14L7,17L10,10Z") }
    val warning by lazy { outline("COUIWarning", "M12,3L22,21H2ZM12,9V14M12,17V18") }
    val unknown by lazy { outline("COUIUnknownRole", "M4,4H20V20H4ZM9,9A3,3 0 1,1 14,11L12,13V14M12,17V18") }
    val queue by lazy { outline("COUIQueue", "M3,5H21M3,10H21M3,15H12M3,20H12M16,14V21L22,17.5Z") }
    val chevronUp by lazy { outline("COUIChevronUp", "M6,15L12,9L18,15") }
    val expandCollapse by lazy { outline("COUIExpandCollapse", "M7,8L12,3L17,8M7,16L12,21L17,16") }
    val lyrics by lazy { outline("COUILyrics", "M3,4H21V17H9L4,21V17H3ZM7,8H17M7,12H14") }
    val quote by lazy { outline("COUIQuote", "M3,4H21V18H8L4,22V18H3ZM8,8H10V12H7V10L8,8M15,8H17V12H14V10L15,8") }
    val numberedList by lazy { outline("COUINumberedList", "M4,4H5V9M3,9H7M3,13H7L3,18H7M10,6H21M10,12H21M10,18H21") }
    val desktop by lazy { outline("COUIDesktopLyrics", "M3,4H21V17H3ZM12,17V21M7,21H17M7,10H17M9,13H15") }
    val airplay by lazy { outline("COUIAirplayAudio", "M7,17A8,8 0 1,1 17,17M9,13A4,4 0 1,1 15,13M12,15L6,22H18Z") }
    val importFile by lazy { outline("COUIImportFile", "M4,14V21H20V14M12,3V16M7,11L12,16L17,11") }
    val arrowUp by lazy { outline("COUIArrowUp", "M12,21V3M5,10L12,3L19,10") }
    val arrowDown by lazy { outline("COUIArrowDown", "M12,3V21M5,14L12,21L19,14") }
    val quietSpeaker by lazy { outline("COUIQuietSpeaker", "M3,9H7L13,4V20L7,15H3Z") }
    val equalizer by lazy { outline("COUIEqualizer", "M3,6H8M12,6H21M10,3V9M3,12H15M19,12H21M17,9V15M3,18H5M9,18H21M7,15V21") }
    val speedometer by lazy { outline("COUISpeedometer", "M3,19A10,10 0 1,1 21,19M5,13H7M12,5V7M17,9L19,7M12,16L17,10M5,19H19") }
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
