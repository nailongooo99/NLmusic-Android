package io.github.neoruaa.glasmio.icons

import android.graphics.Typeface
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Resolves semantic system names without requiring a bundled font or a resource ID. */
fun interface GlasmioIconResolver {
    fun resolve(systemName: String): ImageVector?
}

/** Optional host-owned symbol font. The library never ships or loads an Apple font. */
val LocalGlasmioSymbolTypeface = staticCompositionLocalOf<Typeface?> { null }
val LocalGlasmioIconResolver = staticCompositionLocalOf<GlasmioIconResolver> { MaterialGlasmioIconResolver }
/** Evaluated at each icon call site so nested theme and row locals remain visible. */
val LocalGlasmioIconTint = staticCompositionLocalOf<@Composable () -> Color> {
    { LocalContentColor.current }
}

/** An Apache-2.0 Material icon fallback for the controls included in Glasmio. */
object MaterialGlasmioIconResolver : GlasmioIconResolver {
    private val progressIndicator by lazy {
        ImageVector.Builder("ProgressIndicator", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.5f, strokeLineCap = StrokeCap.Round) {
                repeat(8) { spoke ->
                    val angle = spoke * PI / 4.0
                    val dx = cos(angle).toFloat()
                    val dy = sin(angle).toFloat()
                    moveTo(12f + 5.5f * dx, 12f + 5.5f * dy)
                    lineTo(12f + 9.25f * dx, 12f + 9.25f * dy)
                }
            }
        }.build()
    }

    override fun resolve(systemName: String): ImageVector = when {
        // App-specific semantic audit. Use Glasmio's existing Apache-2.0 icon backend;
        // exact SF names preserve meaning when no licensed host symbol font is present.
        systemName == "heart" -> Icons.Outlined.FavoriteBorder
        systemName == "heart.fill" -> Icons.Default.Favorite
        systemName == "heart.slash" -> Icons.Outlined.HeartBroken
        systemName == "star" -> Icons.Outlined.StarBorder
        systemName == "star.fill" -> Icons.Default.Star
        systemName == "house" -> Icons.Outlined.Home
        systemName == "house.fill" -> Icons.Default.Home
        systemName == "person" -> Icons.Outlined.Person
        systemName == "person.fill" -> Icons.Default.Person
        systemName == "gearshape" || systemName == "gear" -> Icons.Outlined.Settings
        systemName == "magnifyingglass" -> Icons.Outlined.Search
        systemName == "arrow.down.circle" -> Icons.Outlined.ArrowCircleDown
        systemName == "arrow.down.circle.fill" -> Icons.Default.ArrowCircleDown
        systemName == "arrow.up.circle" -> Icons.Outlined.ArrowCircleUp
        systemName == "square.and.arrow.down" -> Icons.Outlined.MoveToInbox
        systemName == "square.and.arrow.up" -> Icons.Outlined.IosShare
        systemName == "text.badge.plus" -> Icons.Outlined.PlaylistAdd
        systemName == "music.note.list" -> Icons.Outlined.QueueMusic
        systemName == "music.note.square.stack.fill" -> Icons.Default.LibraryMusic
        systemName == "music.note" -> Icons.Outlined.MusicNote
        systemName == "waveform" -> Icons.Outlined.GraphicEq
        systemName == "waveform.badge.magnifyingglass" -> Icons.Outlined.Hearing
        systemName == "music.note.tv" -> Icons.Outlined.MusicVideo
        systemName == "folder" -> Icons.Outlined.Folder
        systemName == "tray.and.arrow.down" -> Icons.Outlined.FileOpen
        systemName == "square.and.arrow.down.on.square" -> Icons.Outlined.PlaylistPlay
        systemName == "externaldrive.badge.icloud" -> Icons.Outlined.Backup
        systemName == "chart.bar.doc.horizontal" -> Icons.Outlined.DataUsage
        systemName == "speedometer" -> Icons.Outlined.Speed
        systemName == "slider.horizontal.3" -> Icons.Outlined.Tune
        systemName == "timer" -> Icons.Outlined.Timer
        systemName == "play.circle" -> Icons.Outlined.PlayCircleOutline
        systemName == "speaker.fill" -> Icons.Default.VolumeMute
        systemName == "list.bullet" -> Icons.Outlined.FormatListBulleted
        systemName == "list.number" -> Icons.Outlined.FormatListNumbered
        systemName == "square.grid.2x2" -> Icons.Outlined.GridView
        systemName == "chart.bar.xaxis" -> Icons.Outlined.BarChart
        systemName == "square.3.layers.3d" -> Icons.Outlined.Layers
        systemName == "shuffle" -> Icons.Outlined.Shuffle
        systemName == "repeat" -> Icons.Outlined.Repeat
        systemName == "repeat.1" -> Icons.Outlined.RepeatOne
        systemName == "backward.end.fill" || systemName == "backward.fill" -> Icons.Default.SkipPrevious
        systemName == "forward.end.fill" || systemName == "forward.fill" -> Icons.Default.SkipNext
        systemName == "speaker.wave.2.fill" -> Icons.Default.VolumeUp
        systemName == "speaker.slash.fill" -> Icons.Default.VolumeOff
        systemName == "airplay.audio" -> Icons.Outlined.SpeakerGroup
        systemName == "desktopcomputer" -> Icons.Outlined.DesktopWindows
        systemName == "text.alignleft" -> Icons.Outlined.FormatAlignLeft
        systemName == "text.bubble" -> Icons.Outlined.Subtitles
        systemName == "bubble.left" -> Icons.Outlined.ChatBubbleOutline
        systemName == "quote.bubble" -> Icons.Outlined.Forum
        systemName == "megaphone" -> Icons.Outlined.Campaign
        systemName == "externaldrive" -> Icons.Outlined.Storage
        systemName == "curlybraces" -> Icons.Outlined.Code
        systemName == "antenna.radiowaves.left.and.right" -> Icons.Outlined.WifiTethering
        systemName == "dot.radiowaves.left.and.right" || systemName == "radio.fill" -> Icons.Outlined.Radio
        systemName == "icloud" -> Icons.Outlined.CloudQueue
        systemName == "icloud.fill" -> Icons.Default.Cloud
        systemName == "clock" -> Icons.Outlined.Schedule
        systemName == "clock.fill" -> Icons.Default.AccessTimeFilled
        systemName == "info.circle" -> Icons.Outlined.Info
        systemName == "trash" -> Icons.Outlined.DeleteOutline
        systemName == "chevron.up.chevron.down" -> Icons.Outlined.UnfoldMore
        systemName == "xmark.circle" -> Icons.Outlined.Cancel
        systemName == "xmark.circle.fill" -> Icons.Default.Cancel
        systemName == "arrow.clockwise" -> Icons.Outlined.Refresh
        systemName == "arrow.up.arrow.down" -> Icons.Outlined.SwapVert
        systemName == "link" -> Icons.Outlined.Link
        systemName == "face.smiling" -> Icons.Outlined.SentimentSatisfiedAlt
        systemName == "sidebar.left" -> Icons.Outlined.ViewSidebar
        systemName == "xmark" || systemName.startsWith("xmark.circle") -> Icons.Default.Close
        systemName.startsWith("checkmark") -> Icons.Default.Check
        systemName.startsWith("plus.square.on.square") -> Icons.Default.AddToPhotos
        systemName == "plus" || systemName.startsWith("plus.") -> Icons.Default.Add
        systemName == "minus" || systemName.startsWith("minus.") -> Icons.Default.Remove
        systemName.startsWith("chevron.backward") || systemName.startsWith("arrow.backward") -> Icons.AutoMirrored.Filled.ArrowBack
        systemName.startsWith("chevron.forward") || systemName.startsWith("arrow.forward") -> Icons.AutoMirrored.Filled.ArrowForward
        systemName.startsWith("arrow.uturn.backward") -> Icons.AutoMirrored.Filled.Undo
        systemName.startsWith("rectangle.portrait.and.arrow") -> Icons.AutoMirrored.Filled.ExitToApp
        systemName.startsWith("chevron.left") -> Icons.Default.ChevronLeft
        systemName.startsWith("chevron.right") -> Icons.Default.ChevronRight
        systemName.startsWith("chevron.up") -> Icons.Default.KeyboardArrowUp
        systemName.startsWith("chevron.down") -> Icons.Default.KeyboardArrowDown
        systemName.startsWith("arrow.left") -> Icons.Default.ArrowBack
        systemName.startsWith("arrow.right") -> Icons.Default.ArrowForward
        systemName.startsWith("arrow.up.arrow.down") -> Icons.Default.SwapVert
        systemName.startsWith("arrow.up") -> Icons.Default.ArrowUpward
        systemName.startsWith("arrow.down") -> Icons.Default.ArrowDownward
        systemName == "progress.indicator" -> progressIndicator
        systemName.startsWith("arrow.clockwise") || systemName.startsWith("arrow.triangle") -> Icons.Default.Refresh
        systemName.startsWith("arrow.counterclockwise") -> Icons.Default.Replay
        systemName.startsWith("magnifyingglass") -> Icons.Default.Search
        systemName.startsWith("house") -> Icons.Default.Home
        systemName.startsWith("gear") -> Icons.Default.Settings
        systemName.startsWith("heart") -> Icons.Default.Favorite
        systemName.startsWith("star") -> Icons.Default.Star
        systemName.startsWith("person") -> Icons.Default.Person
        systemName.startsWith("play") -> Icons.Default.PlayArrow
        systemName.startsWith("pause") -> Icons.Default.Pause
        systemName.startsWith("backward") -> Icons.Default.SkipPrevious
        systemName.startsWith("forward") -> Icons.Default.SkipNext
        systemName.startsWith("music.note.list") -> Icons.Default.QueueMusic
        systemName.startsWith("music.note") || systemName == "waveform" -> Icons.Default.MusicNote
        systemName.startsWith("mic") -> Icons.Default.Mic
        systemName.startsWith("radio") || systemName.startsWith("dot.radiowaves") -> Icons.Default.Radio
        systemName.startsWith("safari") -> Icons.Default.Explore
        systemName.startsWith("icloud") || systemName.startsWith("cloud") -> Icons.Default.Cloud
        systemName.startsWith("clock") -> Icons.Default.Schedule
        systemName.startsWith("exclamationmark") -> Icons.Default.Warning
        systemName.startsWith("ellipsis") -> Icons.Default.MoreHoriz
        systemName.startsWith("line.3.horizontal") || systemName.startsWith("list.") -> Icons.Default.Menu
        systemName.startsWith("trash") -> Icons.Default.Delete
        systemName.startsWith("pencil") -> Icons.Default.Edit
        systemName.startsWith("square.and.arrow.up") -> Icons.Default.Share
        systemName.startsWith("doc.on.doc") -> Icons.Default.ContentCopy
        systemName.startsWith("calendar") -> Icons.Default.DateRange
        systemName.startsWith("photo") -> Icons.Default.Image
        systemName.startsWith("camera") -> Icons.Default.CameraAlt
        systemName.startsWith("lock") -> Icons.Default.Lock
        systemName.startsWith("eye") -> Icons.Default.Visibility
        systemName.startsWith("bell") -> Icons.Default.Notifications
        systemName.startsWith("info") -> Icons.Default.Info
        systemName.startsWith("questionmark") -> Icons.Default.HelpOutline
        systemName.startsWith("slider") -> Icons.Default.Tune
        systemName.startsWith("speaker") -> Icons.Default.VolumeUp
        systemName.startsWith("wifi") -> Icons.Default.Wifi
        systemName.startsWith("paintpalette") -> Icons.Default.Palette
        systemName.startsWith("eyedropper") -> Icons.Default.Colorize
        systemName.startsWith("sun") -> Icons.Default.Brightness7
        systemName.startsWith("moon") -> Icons.Default.Brightness2
        systemName.startsWith("square.stack") -> Icons.Default.Layers
        systemName.startsWith("rectangle.3.group") -> Icons.Default.ViewCarousel
        systemName.startsWith("rectangle.bottomthird") || systemName.startsWith("inset.filled.bottomthird.rectangle") -> Icons.Default.VerticalAlignBottom
        systemName.startsWith("rectangle") || systemName.startsWith("square") -> Icons.Default.CropSquare
        systemName.startsWith("circle") -> Icons.Default.RadioButtonUnchecked
        systemName.startsWith("text") || systemName == "character" -> Icons.Default.TextFields
        systemName.startsWith("book") -> Icons.Default.Book
        systemName.startsWith("folder") -> Icons.Default.Folder
        systemName.startsWith("globe") -> Icons.Default.Language
        systemName.startsWith("sparkles") -> Icons.Default.AutoAwesome
        else -> Icons.Default.Widgets
    }
}

@Composable
fun GlasmioIconProvider(
    resolver: GlasmioIconResolver = MaterialGlasmioIconResolver,
    symbolTypeface: Typeface? = null,
    defaultTint: @Composable () -> Color = { LocalContentColor.current },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalGlasmioIconResolver provides resolver,
        LocalGlasmioSymbolTypeface provides symbolTypeface,
        LocalGlasmioIconTint provides defaultTint,
        content = content,
    )
}

@Composable
internal fun GlasmioResolvedIcon(
    vector: ImageVector,
    contentDescription: String?,
    modifier: Modifier,
    tint: Color,
    size: Dp,
    mirrored: Boolean,
    alignInkToStart: Boolean,
) {
    val ink = if (alignInkToStart) remember(vector) {
        // The fallback checkmark is a single filled path with padding in its viewport.
        val path = vector.root.singleOrNull() as? VectorPath
        path?.let { PathParser().addPathNodes(it.pathData).toPath().getBounds() }
    } else null
    val inkAlignment = if (ink != null) Modifier.drawWithContent {
        val aspect = vector.defaultWidth.value / vector.defaultHeight.value
        val drawnWidth = minOf(this.size.width, this.size.height * aspect)
        val scale = drawnWidth / vector.viewportWidth
        val inkCenter = center.x + (ink.center.x - vector.viewportWidth / 2f) * scale
        translate(left = symbolInkCenterX(ink.width * scale, alignInkToStart) - inkCenter) {
            this@drawWithContent.drawContent()
        }
    } else Modifier
    Icon(vector, contentDescription,
        modifier.size(size).then(inkAlignment)
            .then(if (mirrored && !vector.autoMirror) Modifier.scale(-1f, 1f) else Modifier), tint)
}

@Composable
fun GlasmioIcon(
    systemName: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalGlasmioIconTint.current(),
    size: Dp = 24.dp,
) = SfIcon(systemName, contentDescription, modifier, tint, size)
