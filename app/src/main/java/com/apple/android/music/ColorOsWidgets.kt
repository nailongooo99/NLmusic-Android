package com.apple.android.music

import androidx.compose.foundation.selection.toggleable

import androidx.compose.ui.unit.DpSize

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.glass.GlassSurfaceStyle
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.LocalGlassSurfaceStyle
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonLayout
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioAlertButton
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioCard
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioSectionTitle
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.preference.GlasmioSwitchPreference
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.DividerDefaults
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button as COUIButton
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.ButtonMaterial
import io.github.suqi8.coui.kmp.basic.Card as COUICard
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton as COUIIconButton
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.TextField as COUITextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.basic.TextFieldDefaults
import io.github.suqi8.coui.kmp.basic.SegmentButton
import io.github.suqi8.coui.kmp.basic.SegmentButtonDefaults
import io.github.suqi8.coui.kmp.basic.Slider as COUISlider
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Music
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.PreferenceCategoryTitleType
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogButtonBarDefaults
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D

private val LocalColorOsGroupedContent = staticCompositionLocalOf { false }

@Composable
internal fun AppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalBlurBackdrop.current,
    style: GlassSurfaceStyle = LocalGlassSurfaceStyle.current,
    navigationSurfaceColor: Color? = null,
    enabled: Boolean = true,
    emphasis: GlassEmphasis = GlassEmphasis.Regular,
    navigationSurfaceAlphaMultiplier: Float = 1.25f,
    sampleBackdrop: Boolean = true,
    detailAction: Boolean = false,
    size: GlasmioButtonSize? = null,
    destructive: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val tapClick = ModifierTapFeedback(onClick) ?: onClick
    val brushColors = LocalBrushControlColors.current
    if (!LocalColorOsFluidStyle.current) {
        if (brushColors == null) {
            GlasmioButton(tapClick, modifier, backdrop, style, navigationSurfaceColor, enabled,
                emphasis, navigationSurfaceAlphaMultiplier, sampleBackdrop, detailAction, size,
                destructive, content = content)
        } else {
            val colors = LocalGlassColors.current.copy(content = brushColors.content,
                container = brushColors.surface, prominentContainer = brushColors.surface)
            CompositionLocalProvider(LocalGlassColors provides colors,
                LocalGlassAppearance provides LocalGlassAppearance.current.copy(
                    liquidGlassEnabled = false, reduceTransparency = true)) {
                GlasmioButton(tapClick, modifier, backdrop, style, brushColors.surface, enabled,
                    GlassEmphasis.Regular, 1f, false, detailAction, size,
                    destructive, content = content)
            }
        }
        return
    }
    val primary = emphasis == GlassEmphasis.Prominent
    val colors = when {
        brushColors != null -> ButtonDefaults.buttonColors(
            color = brushColors.surface,
            disabledColor = brushColors.surface.copy(alpha = .72f),
            contentColor = brushColors.content,
            disabledContentColor = brushColors.content.copy(alpha = .6f))
        destructive -> ButtonDefaults.buttonColors(
            color = COUITheme.colorScheme.error.copy(alpha = .12f),
            disabledColor = COUITheme.colorScheme.dialogButton,
            contentColor = COUITheme.colorScheme.error,
            disabledContentColor = COUITheme.colorScheme.error.copy(alpha = .3f),
        )
        primary -> ButtonDefaults.buttonColorsPrimary()
        else -> ButtonDefaults.buttonColors()
    }
    val minHeight = when (size) {
        GlasmioButtonSize.Small -> 36.dp
        GlasmioButtonSize.Medium -> 40.dp
        GlasmioButtonSize.Large -> 48.dp
        null -> 44.dp
    }
    val foreground = if (enabled) colors.contentColor else colors.disabledContentColor
    if (LocalCouiKitControls.current) {
        val style = if (primary) com.itos.coui.button.CouiButtonStyle.Primary
            else com.itos.coui.button.CouiButtonStyle.Secondary
        val kitColors = if (brushColors != null) com.itos.coui.button.CouiButtonColors(
            surface = brushColors.surface, content = brushColors.content,
            disabledSurface = brushColors.surface.copy(alpha = .72f),
            disabledContent = brushColors.content.copy(alpha = .6f),
        ) else if (destructive) com.itos.coui.button.CouiButtonColors(
            surface = COUITheme.colorScheme.error.copy(alpha = .12f), content = COUITheme.colorScheme.error,
            disabledSurface = COUITheme.colorScheme.dialogButton,
            disabledContent = COUITheme.colorScheme.error.copy(alpha = .3f),
        ) else if (primary) com.itos.coui.button.CouiButtonDefaults.primaryColors()
        else com.itos.coui.button.CouiButtonDefaults.secondaryColors()
        val localContour = com.itos.coui.effect.LocalCouiContourGlowEnabled.current && sampleBackdrop && brushColors == null
        val localSpotlight = com.itos.coui.effect.LocalCouiSpotlightEnabled.current && sampleBackdrop && brushColors == null
        CompositionLocalProvider(
            com.itos.coui.effect.LocalCouiContourGlowEnabled provides localContour,
            com.itos.coui.effect.LocalCouiSpotlightEnabled provides localSpotlight,
        ) {
            com.itos.coui.button.Button(
                modifier = modifier.heightIn(min = minHeight), onClick = tapClick,
                enabled = enabled, style = style, colors = kitColors,
            ) {
                CompositionLocalProvider(LocalContentColor provides if (enabled) kitColors.content else kitColors.disabledContent) {
                    ProvideTextStyle(com.itos.coui.button.CouiButtonDefaults.textStyle(), content = { content() })
                }
            }
        }
        return
    }
    COUIButton(
        onClick = tapClick,
        enabled = enabled,
        // COUI Button draws its own material edge after applying touch motion.
        modifier = modifier,
        minHeight = minHeight,
        colors = colors,
        material = if (MusicRuntime.startupCompatibilityFallback || brushColors != null) ButtonMaterial.None else ButtonMaterial.Auto,
        materialBackdrop = false,
    ) {
        CompositionLocalProvider(LocalContentColor provides foreground) {
            ProvideTextStyle(COUITheme.textStyles.buttonL.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)) {
                content()
            }
        }
    }
}

@Composable
internal fun AppIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalBlurBackdrop.current,
    style: GlassSurfaceStyle = LocalGlassSurfaceStyle.current,
    navigationSurfaceColor: Color? = null,
    navigationSurfaceAlphaMultiplier: Float = 1.25f,
    enabled: Boolean = true,
    emphasis: GlassEmphasis = GlassEmphasis.Regular,
    sampleBackdrop: Boolean = true,
    morphProgress: androidx.compose.runtime.State<Float>? = null,
    morphCaptureWidth: Dp? = null,
    nativeNavigationFlex: Boolean = false,
    groupSurfaceSeparation: (() -> Float)? = null,
    onLongClick: (() -> Unit)? = null,
    detailAction: Boolean = false,
    size: Dp? = null,
    cornerRadius: Dp? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val tapClick = ModifierTapFeedback(onClick) ?: onClick
    val brushColors = LocalBrushControlColors.current
    if (!LocalColorOsFluidStyle.current) {
        if (brushColors == null) {
            GlasmioIconButton(onClick = tapClick, modifier = modifier, backdrop = backdrop,
                style = style, navigationSurfaceColor = navigationSurfaceColor,
                navigationSurfaceAlphaMultiplier = navigationSurfaceAlphaMultiplier,
                enabled = enabled, emphasis = emphasis, sampleBackdrop = sampleBackdrop,
                morphProgress = morphProgress, morphCaptureWidth = morphCaptureWidth,
                nativeNavigationFlex = nativeNavigationFlex, groupSurfaceSeparation = groupSurfaceSeparation,
                onLongClick = onLongClick, detailAction = detailAction, size = size,
                shape = cornerRadius?.let { androidx.compose.foundation.shape.RoundedCornerShape(it) }
                    ?: androidx.compose.foundation.shape.CircleShape, content = content)
        } else {
            val colors = LocalGlassColors.current.copy(content = brushColors.content,
                container = brushColors.surface, prominentContainer = brushColors.surface)
            CompositionLocalProvider(LocalGlassColors provides colors,
                LocalGlassAppearance provides LocalGlassAppearance.current.copy(
                    liquidGlassEnabled = false, reduceTransparency = true)) {
                GlasmioIconButton(onClick = tapClick, modifier = modifier, backdrop = backdrop,
                    style = style, navigationSurfaceColor = brushColors.surface,
                    enabled = enabled, sampleBackdrop = false, size = size, onLongClick = onLongClick,
                    shape = cornerRadius?.let { androidx.compose.foundation.shape.RoundedCornerShape(it) }
                        ?: androidx.compose.foundation.shape.CircleShape, content = content)
            }
        }
        return
    }
    val diameter = size ?: 40.dp
    if (LocalCouiKitControls.current && (cornerRadius == null || cornerRadius == diameter / 2) &&
        onLongClick == null && !nativeNavigationFlex) {
        val ink = brushColors?.content ?: COUITheme.colorScheme.labelPrimary
        val kitColors = brushColors?.let {
            com.itos.coui.button.CouiButtonColors(it.surface, it.content,
                it.surface.copy(alpha = .72f), it.content.copy(alpha = .6f))
        } ?: com.itos.coui.button.CouiButtonDefaults.secondaryColors()
        val localContour = com.itos.coui.effect.LocalCouiContourGlowEnabled.current && sampleBackdrop && brushColors == null
        val localSpotlight = com.itos.coui.effect.LocalCouiSpotlightEnabled.current && sampleBackdrop && brushColors == null
        CompositionLocalProvider(
            com.itos.coui.effect.LocalCouiContourGlowEnabled provides localContour,
            com.itos.coui.effect.LocalCouiSpotlightEnabled provides localSpotlight,
        ) {
            com.itos.coui.button.Button(
                modifier = modifier.size(diameter), onClick = tapClick, enabled = enabled,
                colors = kitColors, contentPadding = PaddingValues(0.dp),
            ) {
                CompositionLocalProvider(LocalContentColor provides if (enabled) ink else kitColors.disabledContent) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)
                }
            }
        }
        return
    }
    COUIIconButton(
        onClick = tapClick,
        enabled = enabled,
        modifier = modifier.size(diameter),
        cornerRadius = cornerRadius ?: diameter / 2,
        material = brushColors == null && LocalCouiBlurEnabled.current && sampleBackdrop,
        backgroundColor = brushColors?.surface ?: Color.Unspecified,
        minWidth = diameter,
        minHeight = diameter,
        content = {
            val foreground = brushColors?.content ?: LocalContentColor.current
            CompositionLocalProvider(LocalContentColor provides foreground) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)
            }
        },
    )
}

@Composable
internal fun AppDoneDialogHeader(title: String, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f), style = AppTypography.headline)
        AppButton(onClick = onDone, size = GlasmioButtonSize.Small,
            sampleBackdrop = false) { Text("完成") }
    }
}

@Composable
internal fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    title: String,
    message: String? = null,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalBlurBackdrop.current,
    buttonLayout: GlasmioAlertButtonLayout = GlasmioAlertButtonLayout.SideBySide,
    buttons: List<GlasmioAlertButtonSpec> = emptyList(),
    properties: DialogProperties = DialogProperties(
        dismissOnBackPress = true, dismissOnClickOutside = true, usePlatformDefaultWidth = false,
    ),
    titleContent: (@Composable () -> Unit)? = null,
    visible: Boolean = true,
    headerContent: (@Composable () -> Unit)? = null,
    fixedHeader: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val feedback = rememberTapFeedback()
    val tapButtons = buttons.map { spec -> spec.copy(onClick = { feedback(); spec.onClick() }) }
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val windowWidth = with(density) { window.width.toDp() }
    val windowHeight = with(density) { window.height.toDp() }
    val fold = LocalNLFold.current?.takeIf { it.separating }
    // Prefer the larger usable pane, never center a modal over a physical hinge.
    val pane = if (fold == null || window.width <= 0 || window.height <= 0) null else {
        val bounds = fold.bounds
        DialogPanePolicy.select(window.width, window.height, fold.vertical,
            bounds.left, bounds.top, bounds.right, bounds.bottom,
            if (fold.occluding) 0 else with(density) { FoldMargin.roundToPx() })
    }
    val paneWidth = pane?.let { with(density) { it.width().toDp() } } ?: windowWidth
    val paneHeight = pane?.let { with(density) { it.height().toDp() } } ?: windowHeight
    val wideDialog = paneWidth >= 600.dp || (windowWidth > windowHeight && paneWidth >= 480.dp)
    val maxPanel = if (wideDialog) 560.dp else (paneWidth * .92f).coerceIn(1.dp, 420.dp)
    val measure = rememberTextMeasurer()
    val actionStyle = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.buttonL
        else io.github.neoruaa.glasmio.core.IosTypography.headline
    val widestAction = tapButtons.maxOfOrNull {
        measure.measure(AnnotatedString(it.label), style = actionStyle, softWrap = false, maxLines = 1).size.width
    } ?: 0
    val availableActionWidth = ((paneWidth - 32.dp).coerceIn(1.dp, maxPanel) - 44.dp).coerceAtLeast(0.dp)
    val stackActions = tapButtons.size > 1 && !AdaptiveButtonLayout.fits(
        with(density) { availableActionWidth.roundToPx() }, tapButtons.size,
        with(density) { 8.dp.roundToPx() }, with(density) { 32.dp.roundToPx() }, widestAction)
    if (!LocalColorOsFluidStyle.current) {
        val rate = LocalAppFrameRate.current
        val layout = if (stackActions) GlasmioAlertButtonLayout.Stacked else buttonLayout
        GlasmioAlertDialog(onDismissRequest, title, message, modifier.appFrameRate(rate), backdrop, layout,
            tapButtons, properties, headerContent ?: titleContent, visible, fixedHeader = fixedHeader) {
            ApplyDialogRefreshRate()
            content()
        }
        return
    }
    val header = headerContent ?: titleContent
    // COUI DialogContentLayout gives customContent a bounded, weighted viewport.
    // Use the current scaled density rather than Configuration.screenWidthDp.
    val margin = if (paneWidth < 320.dp || paneHeight < 400.dp) 10.dp else 16.dp
    val panelWidth = (paneWidth - margin * 2).coerceIn(1.dp, maxPanel)
    val panelHeight = (paneHeight - margin * 2 - 32.dp).coerceAtLeast(1.dp)
    val innerMargin = if (panelWidth < 280.dp) 12.dp else 20.dp
    val centered = wideDialog || fold != null || windowWidth > windowHeight
    val shiftX = pane?.let { with(density) { (it.centerX() - window.width / 2f).toDp() } } ?: 0.dp
    val shiftY = pane?.let { with(density) { (it.centerY() - window.height / 2f).toDp() } } ?: 0.dp
    val sideActions = wideDialog && panelWidth >= 440.dp && tapButtons.isNotEmpty()
    val body: @Composable () -> Unit = {
        if (sideActions) {
            // On sufficiently wide landscape windows, retain the COUI action styles
            // but put them beside the scrolling content rather than below it.
            Row(Modifier.fillMaxWidth().heightIn(max = panelHeight)
                .padding(horizontal = innerMargin, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (header != null) header.invoke()
                    else Text(title, style = COUITheme.textStyles.headlineS, color = COUITheme.colorScheme.labelPrimary)
                    if (!message.isNullOrBlank()) Text(message, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                    content()
                }
                Column(Modifier.width((panelWidth * .32f).coerceIn(120.dp, 180.dp))
                    .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (spec in tapButtons)
                        AppAlertButton(spec.label, spec.onClick, Modifier.fillMaxWidth(), spec.role, spec.enabled)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()
                .then(if (fixedHeader) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal = innerMargin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                header?.invoke()
                if (fixedHeader) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                } else content()
            }
        }
    }
    // An opaque COUI panel must use the upstream non-material dialog button
    // palette. The translucent material palette is for a genuinely blurred panel.
    OverlayDialog(
        show = visible,
        modifier = modifier.absoluteOffset(x = shiftX, y = shiftY)
            .widthIn(max = panelWidth).heightIn(max = panelHeight).fillMaxWidth().appFrameRate(LocalAppFrameRate.current),
        title = if (header != null || sideActions) null else title,
        titleColor = COUITheme.colorScheme.labelPrimary,
        summary = if (sideActions) null else message,
        summaryColor = COUITheme.colorScheme.labelSecondary,
        outsideMargin = DpSize(margin, margin),
        insideMargin = DpSize(innerMargin, 20.dp),
        maxWidth = panelWidth,
        largeScreen = centered,
        backgroundColor = DialogDefaults.backgroundColor(),
        // COUI's custom panel is the slot that participates in its vertical spacing.
        // Prefer the newer header slot; previously it was silently dropped in ColorOS mode.
        customContent = body,
        onDismissRequest = if (properties.dismissOnBackPress || properties.dismissOnClickOutside) onDismissRequest else null,
        materialStroke = false,
        renderInRootScaffold = true,
    ) {
        if (!sideActions && tapButtons.isNotEmpty()) {
            // Native COUI DialogButtonBar owns its own horizontal/vertical padding.
            // Stack narrow or multi-action dialogs so every action stays reachable.
            if (buttonLayout == GlasmioAlertButtonLayout.Stacked ||
                panelWidth < 270.dp || tapButtons.size > 3 ||
                stackActions || density.fontScale >= 1.2f ||
                tapButtons.map { it.role }.distinct().size != tapButtons.size) {
                Column(Modifier.fillMaxWidth().padding(horizontal = innerMargin, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tapButtons.forEach { spec ->
                        AppAlertButton(spec.label, spec.onClick, Modifier.fillMaxWidth(), spec.role, spec.enabled)
                    }
                }
            } else DialogButtonBar(
                negative = tapButtons.firstOrNull { it.role == GlasmioAlertButtonRole.Cancel }?.let {
                    DialogButtonBarAction(it.label, it.enabled, onClick = it.onClick)
                },
                positive = tapButtons.firstOrNull { it.role == GlasmioAlertButtonRole.Default }?.let {
                    DialogButtonBarAction(it.label, it.enabled, recommended = true, onClick = it.onClick)
                },
                neutral = tapButtons.firstOrNull { it.role == GlasmioAlertButtonRole.Destructive }?.let {
                    DialogButtonBarAction(it.label, it.enabled, onClick = it.onClick)
                },
                material = false,
                colors = DialogButtonBarDefaults.buttonColors(),
                neutralColors = DialogButtonBarDefaults.neutralButtonColors(),
                recommendedColors = DialogButtonBarDefaults.recommendedButtonColors(),
            )
        }
    }
}

@Composable
internal fun AppAlertButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: GlasmioAlertButtonRole = GlasmioAlertButtonRole.Default,
    enabled: Boolean = true,
    content: (@Composable RowScope.() -> Unit)? = null,
) {
    val tapClick = ModifierTapFeedback(onClick) ?: onClick
    if (!LocalColorOsFluidStyle.current) {
        if (content == null) GlasmioAlertButton(text, tapClick, modifier, role, enabled)
        else GlasmioAlertButton(text, tapClick, modifier, role, enabled, content)
        return
    }
    val destructive = role == GlasmioAlertButtonRole.Destructive
    val primary = role == GlasmioAlertButtonRole.Default
    val colors = when {
        primary -> ButtonDefaults.buttonColorsPrimary()
        destructive -> ButtonDefaults.buttonColors(
            color = COUITheme.colorScheme.dialogButton,
            disabledColor = COUITheme.colorScheme.dialogButton,
            contentColor = COUITheme.colorScheme.error,
            disabledContentColor = COUITheme.colorScheme.error.copy(alpha = .3f),
        )
        else -> ButtonDefaults.buttonColors(
            color = COUITheme.colorScheme.dialogButton,
            disabledColor = COUITheme.colorScheme.dialogButton,
            disabledContentColor = COUITheme.colorScheme.disabledNeutral,
        )
    }
    val textColor = if (enabled) colors.contentColor else colors.disabledContentColor
    val buttonContent: @Composable RowScope.() -> Unit = content ?: {
        Text(text, modifier = Modifier.weight(1f, fill = false), style = COUITheme.textStyles.buttonL,
            color = textColor, textAlign = TextAlign.Center, softWrap = true, maxLines = Int.MAX_VALUE)
    }
    if (LocalCouiKitControls.current) {
        val kitColors = when {
            primary -> com.itos.coui.button.CouiButtonDefaults.primaryColors()
            destructive -> com.itos.coui.button.CouiButtonColors(
                COUITheme.colorScheme.dialogButton, COUITheme.colorScheme.error,
                COUITheme.colorScheme.dialogButton, COUITheme.colorScheme.error.copy(alpha = .3f))
            else -> com.itos.coui.button.CouiButtonDefaults.secondaryColors()
        }
        val ink = if (enabled) kitColors.content else kitColors.disabledContent
        com.itos.coui.button.Button(
            modifier = modifier.heightIn(min = 44.dp), onClick = tapClick,
            enabled = enabled, colors = kitColors,
            style = if (primary) com.itos.coui.button.CouiButtonStyle.Primary else com.itos.coui.button.CouiButtonStyle.Secondary,
        ) {
            CompositionLocalProvider(LocalContentColor provides ink) {
                if (content != null) content()
                else Text(text, style = com.itos.coui.button.CouiButtonDefaults.textStyle(),
                    color = ink, textAlign = TextAlign.Center)
            }
        }
        return
    }
    COUIButton(
        onClick = tapClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 44.dp),
        minHeight = 44.dp,
        colors = colors,
        material = ButtonMaterial.None,
        materialBackdrop = false,
    ) {
        CompositionLocalProvider(LocalContentColor provides textColor) { buttonContent() }
    }
}

@Composable
internal fun AppCard(
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalBlurBackdrop.current,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val tapClick = ModifierTapFeedback(onClick)
    if (!LocalColorOsFluidStyle.current) {
        GlasmioCard(modifier, backdrop, tapClick, content)
        return
    }
    val outlineShape = colorOsSurfaceShape(CardDefaults.CornerRadius, COUIRoundCorner.Normal.Weight)
    val outlineColor = COUITheme.colorScheme.divider
    val cardContent: @Composable ColumnScope.() -> Unit = {
        // Inside BasicCard's press/tilt layer, using the same actual COUI outline.
        Box(Modifier.fillMaxWidth().border(1.dp, outlineColor, outlineShape), content = content)
    }
    if (onClick == null) {
        COUICard(modifier = modifier, insideMargin = PaddingValues(0.dp), content = cardContent)
    } else {
        COUICard(modifier = modifier, insideMargin = PaddingValues(0.dp), onClick = tapClick ?: onClick, content = cardContent)
    }
}

@Composable
internal fun AppGroupedList(
    modifier: Modifier = Modifier,
    framed: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!LocalColorOsFluidStyle.current) {
        GlasmioGroupedList(modifier, framed, content)
        return
    }
    if (framed) {
        AppCard(modifier.fillMaxWidth()) {
            CompositionLocalProvider(LocalColorOsGroupedContent provides true) {
                Column(Modifier.fillMaxWidth(), content = content)
            }
        }
    } else {
        CompositionLocalProvider(LocalColorOsGroupedContent provides true) {
            Column(modifier.fillMaxWidth(), content = content)
        }
    }
}

/** COUI 17 Divider.kt: layout-reserved line with a whole-pixel stroke, rather than
 * a drawBehind stroke centered on a clipped row boundary. Respect the first-row flag. */
@Composable
internal fun ColorOsRowDivider(show: Boolean) {
    if (show && LocalColorOsGroupedContent.current) {
        if (LocalCouiKitControls.current) {
            com.itos.coui.layout.Divider()
            return
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = DividerDefaults.CardInset),
            thickness = androidx.compose.ui.platform.LocalDensity.current.run { maxOf(1, DividerDefaults.Thickness.roundToPx()).toDp() })
    }
}

@Composable
internal fun AppListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    detail: String? = null,
    systemName: String? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    showTopSeparator: Boolean = true,
    enabled: Boolean = true,
    showDisclosure: Boolean = onClick != null && trailing == null,
    titleColor: Color = Color.Unspecified,
    titleAlignment: TextAlign = TextAlign.Start,
) {
    val tapClick = ModifierTapFeedback(onClick)
    val anchored = modifier.settingSearchAnchor(title)
    if (!LocalColorOsFluidStyle.current) {
        GlasmioListRow(title, anchored, subtitle, detail, systemName, leading, tapClick, trailing,
            showTopSeparator, enabled, showDisclosure, titleColor, titleAlignment)
        return
    }
    val rowModifier = anchored.fillMaxWidth()
    val content: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            ProvideTextStyle(COUITheme.textStyles.headlineXS) {
                Text(title, modifier = Modifier.fillMaxWidth().appTextMarquee(), color = titleColor.takeIf { it != Color.Unspecified }
                    ?: COUITheme.colorScheme.labelPrimary, textAlign = titleAlignment, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Clip)
            }
            subtitle?.let { Text(it, modifier = Modifier.fillMaxWidth().appTextMarquee(), style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip) }
        }
    }
    val startAction: (@Composable () -> Unit)? = leading ?: systemName?.let {
        @Composable { Icon(colorOsIcon(it), contentDescription = null, tint = COUITheme.colorScheme.primary) }
    }
    val endActions: (@Composable RowScope.() -> Unit)? = if (detail == null && trailing == null && !showDisclosure) null else {
        @Composable {
            detail?.let { Text(it, style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            trailing?.invoke()
            if (showDisclosure) Icon(COUIIcons.ChevronForward, contentDescription = null,
                tint = COUITheme.colorScheme.labelTertiary, modifier = Modifier.size(18.dp))
        }
    }
    val row: @Composable () -> Unit = {
        if (LocalCouiKitControls.current && leading == null) {
            val nativeSummary: (@Composable () -> Unit)? = if (subtitle == null) null else {
                {
                    Text(subtitle, modifier = Modifier.fillMaxWidth().appTextMarquee(),
                        style = com.itos.coui.text.rememberCouiTextStyle(com.itos.coui.text.CouiTextKind.ItemSummary),
                        color = COUITheme.colorScheme.labelSecondary, maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Clip)
                }
            }
            com.itos.coui.layout.Item(
                modifier = rowModifier, icon = startAction, enabled = enabled, onClick = tapClick,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (subtitle == null) 10.dp else 8.dp),
                title = {
                    Text(title, modifier = Modifier.fillMaxWidth().appTextMarquee(),
                        style = com.itos.coui.text.rememberCouiTextStyle(com.itos.coui.text.CouiTextKind.ItemTitle),
                        color = titleColor.takeIf { it != Color.Unspecified } ?: COUITheme.colorScheme.labelPrimary,
                        textAlign = titleAlignment, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                },
                summary = nativeSummary,
                trailing = {
                    if (endActions != null) Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp), content = endActions)
                },
            )
        } else BasicComponent(
            modifier = rowModifier,
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = if (subtitle == null) 10.dp else 8.dp),
            startAction = startAction,
            endActions = endActions,
            onClick = tapClick,
            role = if (onClick != null) Role.Button else null,
            enabled = enabled,
            content = content,
        )
    }
    if (LocalColorOsGroupedContent.current) {
        ColorOsRowDivider(showTopSeparator)
        row()
    } else AppCard(Modifier.fillMaxWidth(), onClick = null) { row() }
}

@Composable
internal fun AppPreferenceGroupTitle(title: String, modifier: Modifier = Modifier) {
    if (!LocalColorOsFluidStyle.current) {
        GlasmioSectionTitle(title, modifier.settingSearchAnchor(title))
    } else if (LocalCouiKitControls.current) {
        com.itos.coui.text.Text(
            modifier = modifier.settingSearchAnchor(title).padding(horizontal = 16.dp, vertical = 8.dp),
            text = title, kind = com.itos.coui.text.CouiTextKind.GroupTitle,
            color = COUITheme.colorScheme.labelSecondary,
            textAlign = TextAlign.Start,
        )
    } else {
        PreferenceCategory(title, modifier = modifier.settingSearchAnchor(title), titleType = PreferenceCategoryTitleType.Large)
    }
}

@Composable
internal fun AppSwitchPreference(
    modifier: Modifier = Modifier,
    title: @Composable () -> Unit,
    description: String? = null,
    icon: (@Composable () -> Unit)? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    isEnabled: Boolean = true,
    showTopSeparator: Boolean = true,
    searchTitle: String? = null,
) {
    val feedback = rememberTapFeedback()
    val anchored = if (searchTitle == null) modifier else modifier.settingSearchAnchor(searchTitle)
    if (!LocalColorOsFluidStyle.current) {
        GlasmioSwitchPreference(anchored, title, description, icon, checked, { value -> feedback(); onCheckedChange(value) },
            isEnabled, showTopSeparator)
        return
    }
    val rowModifier = anchored.fillMaxWidth()
    ColorOsRowDivider(showTopSeparator)
    if (LocalCouiKitControls.current) {
        // One toggle semantic and click owner; the thumb may still commit a horizontal drag.
        val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val summary: (@Composable () -> Unit)? = if (description == null) null else {
            { com.itos.coui.text.Text(text = description, kind = com.itos.coui.text.CouiTextKind.ItemSummary) }
        }
        com.itos.coui.layout.Item(
            modifier = rowModifier.toggleable(value = checked, enabled = isEnabled, role = Role.Switch,
                interactionSource = source, indication = null,
                onValueChange = { feedback(); onCheckedChange(it) }),
            icon = icon,
            enabled = isEnabled,
            title = {
                CompositionLocalProvider(LocalContentColor provides COUITheme.colorScheme.labelPrimary) {
                    ProvideTextStyle(com.itos.coui.text.rememberCouiTextStyle(com.itos.coui.text.CouiTextKind.ItemTitle),
                        content = title)
                }
            },
            summary = summary,
            trailing = {
                com.itos.coui.switch.Switch(checked = checked, onCheckedChange = null,
                    onDragCheckedChange = onCheckedChange, enabled = isEnabled,
                    interactionSource = source, hapticFeedbackEnabled = LocalTapHaptics.current)
            },
        )
        return
    }
    BasicComponent(
        modifier = rowModifier,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        startAction = icon,
        endActions = { Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = isEnabled) },
        onClick = { if (isEnabled) { feedback(); onCheckedChange(!checked) } },
        role = Role.Switch,
        enabled = isEnabled,
        content = {
            Column {
                CompositionLocalProvider(LocalContentColor provides COUITheme.colorScheme.labelPrimary) {
                    ProvideTextStyle(COUITheme.textStyles.headlineXS, content = title)
                }
                description?.let { Text(it, style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary) }
            }
        },
    )
}

@Composable
internal fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    if (!LocalColorOsFluidStyle.current) {
        GlasmioTextField(value, onValueChange, modifier, placeholder, enabled, trailing,
            visualTransformation, keyboardOptions, keyboardActions)
        return
    }
    var owned by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(TextFieldValue(value)) }
    var lastText by androidx.compose.runtime.remember(value) { androidx.compose.runtime.mutableStateOf(value) }
    val current = owned.copy(text = value)
    androidx.compose.runtime.SideEffect {
        if (owned.selection != current.selection || owned.composition != current.composition) owned = current
    }
    AppTextField(
        value = current,
        onValueChange = { next ->
            owned = next
            if (next.text != lastText) {
                lastText = next.text
                onValueChange(next.text)
            }
        },
        modifier = modifier,
        placeholder = placeholder,
        enabled = enabled,
        trailing = trailing,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
    )
}

@Composable
internal fun AppTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    if (!LocalColorOsFluidStyle.current) {
        GlasmioTextField(value, onValueChange, modifier, placeholder, enabled, trailing,
            visualTransformation, keyboardOptions, keyboardActions)
        return
    }
    COUITextField(
        value = value,
        onValueChange = onValueChange,
        // TextFieldChrome already draws the focus/error outline at the actual field bounds.
        modifier = modifier.fillMaxWidth(),
        backgroundMode = TextFieldMode.Rectangle,
        cornerRadius = 16.dp,
        minHeight = 52.dp,
        label = placeholder,
        enabled = enabled,
        trailingIcon = trailing,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = true,
        colors = TextFieldDefaults.textFieldColors(),
    )
}

/**
 * Use the same Glasmio/COUI buttons for choices that cannot safely fit one fixed-height
 * segment. Two columns are permitted only when both measured labels fit.
 */
@Composable
internal fun <T> AppWrappingChoices(
    items: List<Pair<T, String>>,
    selected: T?,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (items.isEmpty()) return
    val density = LocalDensity.current
    val measure = rememberTextMeasurer()
    val labelStyle = if (LocalColorOsFluidStyle.current)
        COUITheme.textStyles.buttonL.copy(fontSize = 14.sp)
    else io.github.neoruaa.glasmio.core.IosTypography.headline.copy(fontSize = 15.sp)
    val maxLabel = items.maxOf { (_, label) ->
        measure.measure(AnnotatedString(label), style = labelStyle, softWrap = false, maxLines = 1).size.width
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = if (items.size > 1 && maxWidth != Dp.Infinity && maxWidth >= 220.dp &&
            AdaptiveButtonLayout.fits(with(density) { maxWidth.roundToPx() }, 2,
                with(density) { 6.dp.roundToPx() }, with(density) { 32.dp.roundToPx() }, maxLabel)) 2 else 1
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { (value, label) ->
                        AppButton(onClick = { onSelected(value) }, modifier = Modifier.weight(1f),
                            enabled = enabled, size = GlasmioButtonSize.Small,
                            emphasis = if (value == selected) GlassEmphasis.Prominent else GlassEmphasis.Regular) {
                            Text(label, modifier = Modifier.weight(1f, fill = false), textAlign = TextAlign.Center,
                                softWrap = true, maxLines = Int.MAX_VALUE, overflow = TextOverflow.Clip)
                        }
                    }
                    if (columns == 2 && group.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

internal data class PlaybackSegmentPalette(val surface: Color, val selectedSurface: Color,
    val selectedInk: Color, val unselectedInk: Color)
internal val LocalPlaybackSegmentColors = androidx.compose.runtime.staticCompositionLocalOf<PlaybackSegmentPalette?> { null }

@Composable
internal fun <T> AppSegmentedControl(
    items: List<Pair<T, String>>,
    selected: T?,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalBlurBackdrop.current,
    positionAnimation: Animatable<Float, AnimationVector1D>? = null,
    height: Dp = 32.dp,
    enabled: Boolean = true,
    deferSelection: Boolean = false,
    itemContent: (@Composable BoxScope.(value: T, selected: Boolean) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val feedback = rememberTapFeedback()
    val select: (T) -> Unit = { value -> if (selected != value) feedback(); onSelected(value) }
    val labelStyle = if (LocalColorOsFluidStyle.current) COUITheme.textStyles.buttonM else
        io.github.neoruaa.glasmio.core.IosTypography.caption.copy(fontSize = 13.sp)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val segmentWidthPx = with(density) { ((maxWidth - 12.dp).coerceAtLeast(0.dp) / items.size - 24.dp).coerceAtLeast(0.dp).toPx() }
        val usableHeightPx = with(density) { (height - 8.dp).coerceAtLeast(0.dp).toPx() }
        val wrap = itemContent == null && positionAnimation == null && !deferSelection &&
            maxWidth != Dp.Infinity && items.any { (_, label) ->
                val measured = measurer.measure(AnnotatedString(label), style = labelStyle, softWrap = false, maxLines = 1).size
                measured.width > segmentWidthPx || measured.height > usableHeightPx
            }
        if (wrap) {
            AppWrappingChoices(items, selected, select, Modifier.fillMaxWidth(), enabled)
        } else {
            NativeAppSegmentedControl(items, selected, select, Modifier.fillMaxWidth(), backdrop,
                positionAnimation, height, enabled, deferSelection, itemContent)
        }
    }
}

@Composable
private fun <T> NativeAppSegmentedControl(
    items: List<Pair<T, String>>, selected: T?, select: (T) -> Unit,
    modifier: Modifier, backdrop: Backdrop,
    positionAnimation: Animatable<Float, AnimationVector1D>?, height: Dp,
    enabled: Boolean, deferSelection: Boolean,
    itemContent: (@Composable BoxScope.(value: T, selected: Boolean) -> Unit)?,
) {
    if (!LocalColorOsFluidStyle.current) {
        GlasmioSegmentedControl(items, selected, select, modifier, backdrop, positionAnimation,
            height, enabled, deferSelection, itemContent)
        return
    }
    if (items.isEmpty()) return
    val selectedIndex = items.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val playbackColors = LocalPlaybackSegmentColors.current
    // COUI's native non-shader segment retains the indicator/drag springs. Keep its
    // state scoped to the actual set of options, e.g. when a playlist platform changes.
    // Do not request intrinsic responsive sizing or a sampled shader in a LazyColumn.
    if (LocalCouiKitControls.current && playbackColors == null && itemContent == null && positionAnimation == null) {
        androidx.compose.runtime.key(items.map { it.first }) {
            com.itos.coui.segmentbutton.SegmentedControl(
                modifier = modifier.height(height),
                labels = items.map { it.second }, selectedIndex = selectedIndex,
                onSelected = { index -> items.getOrNull(index)?.first?.let(select) },
                enabled = enabled, commitOnRelease = deferSelection,
                small = height <= 32.dp,
            )
        }
        return
    }
    androidx.compose.runtime.key(items.map { it.first }) {
        SegmentButton(
            items = items.map { it.second },
            selectedIndex = selectedIndex,
            onSelectedIndexChange = { index -> items.getOrNull(index)?.first?.let(select) },
            modifier = modifier,
            enabled = enabled,
            materialEffect = false,
            responsiveWidthEnabled = false,
            height = height.coerceAtLeast(SegmentButtonDefaults.MinHeight),
            colors = if (playbackColors != null) SegmentButtonDefaults.segmentButtonColors(
                backgroundColor = playbackColors.surface, indicatorColor = playbackColors.selectedSurface,
                selectedTextColor = playbackColors.selectedInk, unselectedTextColor = playbackColors.unselectedInk)
                else SegmentButtonDefaults.segmentButtonColors(),
            textStyle = COUITheme.textStyles.buttonM,
        )
    }
}

@Composable
internal fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
    backdrop: Backdrop = LocalBlurBackdrop.current,
    onValueChangeFinished: (() -> Unit)? = null,
    onValueChangeCancelled: (() -> Unit)? = null,
) {
    if (!LocalColorOsFluidStyle.current) {
        GlasmioSlider(value, onValueChange, modifier, valueRange, enabled, backdrop,
            onValueChangeFinished, onValueChangeCancelled)
    } else if (LocalCouiKitControls.current && valueRange.start.isFinite() &&
        valueRange.endInclusive.isFinite() && valueRange.endInclusive >= valueRange.start &&
        (valueRange.endInclusive - valueRange.start).isFinite()) {
        com.itos.coui.slider.Slider(
            value = value.takeIf { it.isFinite() }?.coerceIn(valueRange) ?: valueRange.start,
            onValueChange = onValueChange, modifier = modifier, valueRange = valueRange,
            enabled = enabled, hapticEnabled = LocalTapHaptics.current,
            onValueChangeFinished = onValueChangeFinished ?: {},
            onValueChangeCancelled = onValueChangeCancelled,
        )
    } else {
        COUISlider(value = value, onValueChange = onValueChange, modifier = modifier,
            valueRange = valueRange, enabled = enabled, onValueChangeFinished = onValueChangeFinished,
            height = 4.dp, material = LocalCouiBlurEnabled.current)
    }
}

