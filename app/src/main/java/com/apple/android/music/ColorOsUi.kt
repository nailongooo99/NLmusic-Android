// Copyright 2026, compose-coui-ui contributors
// SPDX-License-Identifier: Apache-2.0
// ColorOS components are hosted only while the user-selected ColorOS fluid style is active.
package com.apple.android.music

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioNavigationScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.ImageVector.Builder
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarDefaults
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.MarqueeText
import io.github.suqi8.coui.kmp.blur.TopAppBarGlowDefaults
import io.github.suqi8.coui.kmp.blur.BlurColors
import io.github.suqi8.coui.kmp.blur.progressiveTextureBlur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.neoruaa.glasmio.core.GlassColors
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.scaffold.GlasmioFloatingSearch
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.scaffold.GlasmioSearchTransition
import io.github.suqi8.coui.kmp.basic.CancelButton
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.ToolbarSearchState
import io.github.suqi8.coui.kmp.basic.ToolbarFloatingSearchBar
import io.github.suqi8.coui.kmp.basic.toolbarSearchEntry
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarAccessory
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Card as COUICard
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.InputField
import io.github.suqi8.coui.kmp.basic.NavigationRail
import io.github.suqi8.coui.kmp.basic.NavigationRailItem
import io.github.suqi8.coui.kmp.basic.NavigationRailDisplayMode
import io.github.suqi8.coui.kmp.basic.SearchBar
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.TopAppBarDefaults
import io.github.suqi8.coui.kmp.basic.ToolbarTextButton
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlendMode
import io.github.suqi8.coui.kmp.blur.MaterialBlurStyle
import io.github.suqi8.coui.kmp.blur.ViewBlurStyle
import io.github.suqi8.coui.kmp.blur.couiMaterialBlur
import io.github.suqi8.coui.kmp.blur.couiViewBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.effect.MaterialBackdropSpec
import io.github.suqi8.coui.kmp.effect.MaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurBlendMode as CouiMaterialBlurBlendMode
import io.github.suqi8.coui.kmp.effect.MaterialBlurProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurSpec
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.basic.Search
import io.github.suqi8.coui.kmp.icon.basic.Close
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.icon.extended.Contacts
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Music
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import com.itos.coui.theme.CouiTheme as KitTheme
import com.itos.coui.theme.CouiColorScheme
import com.itos.coui.effect.LocalCouiContourGlowEnabled
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.squircle.isSquircleEnabled
import io.github.suqi8.coui.kmp.squircle.LocalSquircleEnabled
import androidx.compose.ui.graphics.Shape
import io.github.suqi8.coui.kmp.theme.COUIThemeColors
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import io.github.suqi8.coui.kmp.basic.ScrollBehavior

internal val LocalColorOsFluidStyle = staticCompositionLocalOf { false }
internal val LocalCouiBlurEnabled = staticCompositionLocalOf { false }

private val EmptyColorOsNavIcon by lazy { Builder(
    name = "ColorOsNavTextOnly",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).build() }

@Composable
internal fun ColorOsFluidTheme(preferences: Preferences, blurEnabled: Boolean, content: @Composable () -> Unit) {
    val controller = ThemeColors.controller(preferences)
    COUITheme(controller = controller) {
        val colors = COUITheme.colorScheme
        val glassColors = GlassColors(
            isDark = colors.isDark,
            accent = colors.primary,
            content = colors.labelPrimary,
            secondaryContent = colors.labelSecondary,
            container = colors.card,
            prominentContainer = colors.containerTheme,
            subtleStroke = colors.divider,
            groupedBackground = colors.backgroundWithCard,
            elevatedBackground = colors.cardBackground,
            separator = colors.divider,
            tertiaryContent = colors.labelTertiary,
            destructive = colors.red,
        )
        // Shared screen wrappers have Glasmio default arguments. The ColorOS host must
        // supply harmless locals for those arguments without starting a Glass capture or
        // enabling refraction in the COUI tree.
        val inertBackdrop = emptyBackdrop()
        CompositionLocalProvider(
            LocalColorOsFluidStyle provides true,
            androidx.compose.foundation.LocalOverscrollFactory provides com.apple.android.music.coui23.COUIOverscrollFactory,
            LocalGlassColors provides glassColors,
            LocalGlassAppearance provides GlassAppearance(
                liquidGlassEnabled = false,
                reduceTransparency = true,
            ),
            LocalGlassBackdrop provides inertBackdrop,
            LocalBlurBackdrop provides inertBackdrop,
            LocalCOUIMaterialEffectEnabled provides blurEnabled,
            LocalCouiBlurEnabled provides blurEnabled,
            LocalCouiContourGlowEnabled provides blurEnabled,
            LocalSquircleEnabled provides !MusicRuntime.startupCompatibilityFallback,
        ) {
            // Material3 Text is used by shared business screens; bridge only its text and
            // color locals, not its widgets or design. No Glasmio theme or font is installed.
            val base = if (colors.isDark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = base.copy(
                primary = colors.primary, onPrimary = colors.onPrimary,
                secondary = colors.labelSecondary, onSecondary = colors.onPrimary,
                background = colors.backgroundWithCard, onBackground = colors.labelPrimary,
                surface = colors.card, onSurface = colors.labelPrimary,
                surfaceVariant = colors.cardBackground, onSurfaceVariant = colors.labelSecondary,
                outline = colors.divider, error = colors.error,
            )) {
                CompositionLocalProvider(LocalContentColor provides colors.labelPrimary) {
                    KitTheme(
                        darkTheme = colors.isDark,
                        colorScheme = remember(colors) {
                            CouiColorScheme(
                                accent = colors.primary,
                                onAccent = colors.onPrimary,
                                surface = colors.card,
                                container = colors.cardBackground,
                                onSurface = colors.labelPrimary,
                                onSurfaceVariant = colors.labelSecondary,
                                outlineVariant = colors.divider,
                                background = colors.backgroundWithCard,
                                card = colors.card,
                            )
                        },
                    ) {
                        ProvideTextStyle(COUITheme.textStyles.bodyXL, content = content)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ColorOsRootScaffold(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    io.github.suqi8.coui.kmp.basic.Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = COUITheme.colorScheme.backgroundWithCard,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { content() }
}

@Composable
internal fun ColorOsChoice(title: String, value: String, choices: List<String>,
                           showTopSeparator: Boolean = true, onSelect: (String) -> Unit) {
    val feedback = rememberTapFeedback()
    ColorOsRowDivider(showTopSeparator)
    OverlayDropdownPreference(
        items = choices.map { localizedLabel(it) },
        selectedIndex = choices.indexOf(value).coerceAtLeast(0),
        title = localizedLabel(title),
        onSelectedIndexChange = { index -> choices.getOrNull(index)?.let { feedback(); onSelect(it) } },
    )
}

/** Same outline selection as COUI BasicCard and FloatingNavigationBar. */
@Composable
internal fun colorOsSurfaceShape(radius: Dp, weight: Float): Shape {
    val squircle = isSquircleEnabled() && !MusicRuntime.startupCompatibilityFallback
    return remember(radius, weight, squircle) {
        if (squircle) SquircleShape(radius, weight) else RoundedCornerShape(radius)
    }
}

@Composable
internal fun rememberColorOsViewBackdrop(backdrop: LayerBackdrop?): MaterialBackdropProvider? {
    val active = backdrop != null && LocalCouiBlurEnabled.current
    return remember(backdrop, active) {
        if (backdrop == null || !active) null
        else MaterialBackdropProvider { spec, shape ->
            Modifier.couiViewBlur(backdrop, spec.toViewBlurStyle(), shape)
        }
    }
}

@Composable
internal fun rememberColorOsPopupBlur(backdrop: LayerBackdrop?): MaterialBlurProvider? {
    val active = backdrop != null && LocalCouiBlurEnabled.current
    return remember(backdrop, active) {
        if (backdrop == null || !active) null
        else MaterialBlurProvider { spec, shape ->
            Modifier.couiMaterialBlur(backdrop, spec.toMaterialBlurStyle(), shape)
        }
    }
}

private fun MaterialBackdropSpec.toViewBlurStyle() = ViewBlurStyle(
    blurRadiusPx = blurRadiusPx,
    layer1 = layer1,
    mode1 = mode1,
    layer2 = layer2,
    mode2 = mode2,
)

private fun MaterialBlurSpec.toMaterialBlurStyle() = MaterialBlurStyle(
    blurRadiusPx = blurRadiusPx,
    mixColor = mixColor,
    blendColor = blendColor,
    blendMode = when (blendMode) {
        CouiMaterialBlurBlendMode.Overlay -> MaterialBlendMode.Overlay
        CouiMaterialBlurBlendMode.ColorDodge -> MaterialBlendMode.ColorDodge
        CouiMaterialBlurBlendMode.GlowOverlay -> MaterialBlendMode.GlowOverlay
        CouiMaterialBlurBlendMode.GlowColorDodge -> MaterialBlendMode.GlowColorDodge
    },
)

@Composable
internal fun ColorOsPinnedPage(
    title: String,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 24.dp,
    onNavigateBack: (() -> Unit)? = null,
    onLargeTitleBoundsChanged: ((Rect) -> Unit)? = null,
    largeTitleAlpha: () -> Float = { 1f },
    actions: @Composable RowScope.() -> Unit = {},
    sharedBackdrop: LayerBackdrop? = null,
    captureBackdrop: Boolean = true,
    content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    val blurEnabled = captureBackdrop && LocalCouiBlurEnabled.current && isRuntimeShaderSupported()
    // Both top and bottom chrome sample only the page body, once, as sibling
    // consumers. Do not re-record the full scaffold including its blurred top bar.
    val backdrop = if (blurEnabled) sharedBackdrop ?:
        androidx.compose.runtime.key(COUITheme.colorScheme.isDark) { rememberLayerBackdrop() } else null
    val scroll = COUIScrollBehavior(followScroll = false)
    val correctedScroll = remember(scroll) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f) return Offset.Zero
                val before = scroll.state.heightOffset
                scroll.state.heightOffset = CouiScrollPolicy.heightAfter(before, scroll.state.heightOffsetLimit, available.y)
                return Offset(0f, scroll.state.heightOffset - before)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                scroll.state.contentOffset += consumed.y
                if (available.y <= 0f) return Offset.Zero
                val before = scroll.state.heightOffset
                scroll.state.heightOffset = CouiScrollPolicy.heightAfter(before, scroll.state.heightOffsetLimit, available.y)
                return Offset(0f, scroll.state.heightOffset - before)
            }
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity,
                available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                val result = scroll.nestedScrollConnection.onPostFling(consumed, available)
                return androidx.compose.ui.unit.Velocity(0f, result.y.coerceIn(minOf(available.y, 0f), maxOf(available.y, 0f)))
            }
        }
    }
    val viewBackdrop = rememberColorOsViewBackdrop(backdrop)
    val popupBlur = rememberColorOsPopupBlur(backdrop)
    val surface = COUITheme.colorScheme.backgroundWithCard.copy(alpha = 1f)
    val configuration = LocalConfiguration.current
    val titlePadding = TopAppBarDefaults.horizontalPadding(
        configuration.screenWidthDp.dp,
        configuration.screenHeightDp.dp,
    )
    val statusBarInset = WindowInsets.statusBars.getTop(LocalDensity.current)
    val titleGlyphBounds = remember(title) { mutableStateOf<Rect?>(null) }
    val titleCoordinates = remember(title) { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    fun publishTitleBounds() {
        val coordinates = titleCoordinates.value ?: return
        val bounds = titleGlyphBounds.value ?: return
        if (coordinates.isAttached) onLargeTitleBoundsChanged?.invoke(Rect(
            coordinates.localToRoot(bounds.topLeft), coordinates.localToRoot(bounds.bottomRight)))
    }
    val material = blurEnabled && backdrop != null
    val titleColor = COUITheme.colorScheme.labelPrimary
    io.github.suqi8.coui.kmp.basic.Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Box {
                TopAppBar(
                    title = title,
                    modifier = Modifier.fillMaxWidth(),
                    color = if (material) Color.Transparent else surface,
                    titleColor = titleColor.copy(alpha = titleColor.alpha * largeTitleAlpha().coerceIn(0f, 1f)),
                    largeTitleColor = titleColor.copy(alpha = titleColor.alpha * largeTitleAlpha().coerceIn(0f, 1f)),
                    titlePadding = titlePadding,
                    dividerColor = COUITheme.colorScheme.divider,
                    navigationIcon = {
                        if (onNavigateBack != null) {
                            Box {
                                IconButton(onClick = onNavigateBack, material = material) {
                                    Icon(COUIIcons.Back, localizedLabel("返回"))
                                }
                            }
                        }
                    },
                    actions = {
                        Row(
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(TopAppBarDefaults.ActionItemSpacing),
                            verticalAlignment = Alignment.CenterVertically, content = actions)
                    },
                    scrollBehavior = scroll,
                    glow = if (material && backdrop != null) {{
                        // Use COUI TopAppBarGlow's neutral, no-blend blur and exact alpha stops.
                        // Explicitly separate the sampled RGB from the theme tint; avoid dark
                        // colour transforms and shader dithering on the progressive layer.
                        ColorOsNeutralTopGlow(backdrop, scroll, surface, COUITheme.colorScheme.isDark)
                    }} else null,
                )
                if (onLargeTitleBoundsChanged != null) {
                    io.github.suqi8.coui.kmp.basic.Text(
                        text = title,
                        modifier = Modifier
                            .offset(
                                x = titlePadding,
                                y = with(LocalDensity.current) { statusBarInset.toDp() } + TopAppBarDefaults.LargeTitleTopPadding,
                            )
                            .onGloballyPositioned { coordinates ->
                                titleCoordinates.value = coordinates
                                publishTitleBounds()
                            }
                            .clearAndSetSemantics { }
                            .graphicsLayer { alpha = 0f },
                        onTextLayout = { titleGlyphBounds.value = it.glyphBounds(title); publishTitleBounds() },
                        fontSize = TopAppBarDefaults.largeTitleFontSize(),
                        fontWeight = FontWeight.SemiBold,
                        color = COUITheme.colorScheme.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )
                }
            }
        },
    ) { innerPadding ->
        val pagePadding = remember(innerPadding, bottomPadding) {
            object : PaddingValues {
                override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 16.dp
                override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 16.dp
                override fun calculateTopPadding() = innerPadding.calculateTopPadding() + 8.dp
                override fun calculateBottomPadding() = innerPadding.calculateBottomPadding() + bottomPadding + 16.dp
            }
        }
        CompositionLocalProvider(
            // The content is the recorded source. Only sibling chrome / external popups
            // may sample it; recording a segment that samples itself creates a layer cycle.
            LocalMaterialBackdrop provides null,
            LocalPopupMaterialBlur provides popupBlur,
        ) {
            Box(
                Modifier.fillMaxSize()
                    .nestedScroll(correctedScroll)
                    .then(if (viewBackdrop != null && backdrop != null) Modifier.couiRecordedContent(backdrop) else Modifier)
                    .background(surface),
            ) {
                content(pagePadding)
            }
        }
    }
}

@Composable
internal fun AppPinnedPage(
    title: String,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 24.dp,
    topBarBlurProgressProvider: (() -> Float)? = null,
    collapseProgressProvider: (() -> Float)? = null,
    onNavigateBack: (() -> Unit)? = null,
    onLargeTitleBoundsChanged: ((Rect) -> Unit)? = null,
    largeTitleAlpha: () -> Float = { 1f },
    sharedCouiBackdrop: LayerBackdrop? = null,
    captureCouiBackdrop: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    if (LocalColorOsFluidStyle.current) {
        ColorOsPinnedPage(
            title = title,
            modifier = modifier.appFrameRate(LocalAppFrameRate.current),
            bottomPadding = bottomPadding,
            onNavigateBack = onNavigateBack,
            onLargeTitleBoundsChanged = onLargeTitleBoundsChanged,
            largeTitleAlpha = largeTitleAlpha,
            actions = actions,
            content = content,
            sharedBackdrop = sharedCouiBackdrop,
            captureBackdrop = captureCouiBackdrop,
        )
    } else {
        io.github.neoruaa.glasmio.scaffold.GlasmioPinnedPage(
            title = title,
            modifier = modifier.appFrameRate(LocalAppFrameRate.current),
            bottomPadding = bottomPadding,
            topBarBlurProgressProvider = topBarBlurProgressProvider,
            collapseProgressProvider = collapseProgressProvider,
            onNavigateBack = onNavigateBack,
            actions = actions,
            content = content,
        )
    }
}

@Composable
internal fun AppToolbarIconButton(onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val tap = ModifierTapFeedback(onClick) ?: onClick
    if (LocalColorOsFluidStyle.current) {
        IconButton(onClick = tap, material = LocalCouiBlurEnabled.current, minWidth = 40.dp, minHeight = 40.dp) {
            Box(content = content)
        }
    } else {
        GlasmioIconButton(onClick = tap, content = content)
    }
}

@Composable
internal fun ColorOsToolbarTextButton(text: String, onClick: () -> Unit) {
    ToolbarTextButton(text = text, onClick = ModifierTapFeedback(onClick) ?: onClick, material = LocalCouiBlurEnabled.current)
}

@Composable
internal fun ColorOsFloatingNavigationBar(
    selectedKey: String,
    onSelected: (String) -> Unit,
    onSearch: () -> Unit,
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    labelMode: String = "图标+文本",
    searchState: ToolbarSearchState? = null,
    onSearchBoundsChanged: ((Rect) -> Unit)? = null,
) {
    val provider = rememberColorOsViewBackdrop(backdrop)
    val material = LocalCouiBlurEnabled.current && provider != null
    val surfaceColor = FloatingNavigationBarDefaults.color()
    CompositionLocalProvider(LocalMaterialBackdrop provides provider) {
        BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
            // COUI 17 native capsule and accessory use the same TYPE_FRAMEWORK_BOTTOM_BAR
            // material. Keep the always-visible search slot out of AccessorySlot's alpha layer.
            Row(Modifier.width(maxWidth.coerceAtMost(
                FloatingNavigationBarDefaults.ItemMaxWidth * 4 +
                    FloatingNavigationBarDefaults.ItemSpacing * 3 +
                    FloatingNavigationBarDefaults.HorizontalPadding * 2 +
                    FloatingNavigationBarDefaults.ExpansionSlotSize +
                    FloatingNavigationBarDefaults.ExpansionSpacing)),
                verticalAlignment = Alignment.CenterVertically) {
                FloatingNavigationBar(
                    modifier = Modifier.weight(1f), materialEffect = material,
                    color = surfaceColor, defaultWindowInsetsPadding = false,
                    horizontalOutSidePadding = 0.dp,
                ) {
                    ColorOsNavigationItem("home", stringResource(R.string.nav_home), COUIIcons.Home, selectedKey, onSelected, labelMode)
                    ColorOsNavigationItem("brush", stringResource(R.string.nav_brush), colorOsIcon("music.note.tv"), selectedKey, onSelected, labelMode)
                    ColorOsNavigationItem("mine", stringResource(R.string.nav_mine), COUIIcons.Contacts, selectedKey, onSelected, labelMode)
                    ColorOsNavigationItem("settings", stringResource(R.string.nav_settings), COUIIcons.Settings, selectedKey, onSelected, labelMode)
                }
                Spacer(Modifier.width(FloatingNavigationBarDefaults.ExpansionSpacing))
                Box(Modifier.size(FloatingNavigationBarDefaults.ExpansionSlotSize)
                    .onGloballyPositioned { onSearchBoundsChanged?.invoke(it.boundsInRoot()) }) {
                    // ToolbarSearchState's anchor is internal. The upstream entry modifier is
                    // attached to an empty measured sibling, never the material/icon itself.
                    if (searchState != null) Box(Modifier.matchParentSize().toolbarSearchEntry(searchState))
                    FloatingNavigationBarAccessory(
                        onClick = onSearch, icon = COUIIcons.Basic.Search,
                        contentDescription = "搜索", materialEffect = material, color = surfaceColor,
                    )
                }
            }
        }
    }
}

/**
 * UI-neutral scroll contract. In ColorOS mode use the upstream COUI accessory spring;
 * do not create a Glasmio navigation motion state or a Glasmio material host.
 */
internal class AppNavigationScroll(
    val compactProgress: State<Float>,
    val scrollHintProgress: State<Float>,
    val nestedScrollConnection: NestedScrollConnection,
    private val expandAction: () -> Unit,
) {
    fun expand() = expandAction()
}

@Composable
internal fun rememberAppNavigationScrollState(
    listState: LazyListState, enabled: Boolean, colorOsStyle: Boolean,
): AppNavigationScroll {
    if (!colorOsStyle) {
        val legacy = rememberGlasmioNavigationScrollState(listState, enabled = enabled)
        return AppNavigationScroll(legacy.compactProgress, legacy.scrollHintProgress,
            legacy.nestedScrollConnection, legacy::expand)
    }
    val compact = remember(listState) { mutableStateOf(false) }
    val enabledNow = rememberUpdatedState(enabled)
    val thresholdPx = with(LocalDensity.current) { 24.dp.toPx() }
    val connection = remember(listState, thresholdPx) {
        object : NestedScrollConnection {
            private var distance = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!enabledNow.value) { distance = 0f; return Offset.Zero }
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val delta = -consumed.y
                if (delta == 0f) return Offset.Zero
                if ((delta > 0f) != (distance > 0f)) distance = 0f
                distance += delta
                if (distance >= thresholdPx && listState.canScrollBackward) {
                    compact.value = true
                    distance = 0f
                } else if (distance <= -thresholdPx || !listState.canScrollBackward) {
                    compact.value = false
                    distance = 0f
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(listState, enabled) {
        snapshotFlow { listState.canScrollBackward }.collect { canScrollBackward ->
            if (!canScrollBackward || !enabled) compact.value = false
        }
    }
    val progress = animateFloatAsState(
        targetValue = if (compact.value) 1f else 0f,
        // COUI COUITouchMotion.kt: omega = 2π / response; dampingRatio = 1 - bounce.
        // TouchMotion is internal to COUI, so use its equivalent public Compose spring.
        animationSpec = spring(
            dampingRatio = (1f - .35f).coerceAtLeast(0f),
            stiffness = (2f * kotlin.math.PI.toFloat() / .55f).let { it * it },
            visibilityThreshold = .001f,
        ),
        label = "COUIAccessorySpring",
    )
    val noHint = remember { mutableStateOf(0f) }
    return AppNavigationScroll(progress, noHint, connection) { compact.value = false }
}

/**
 * COUI FloatingAccessoryNavigationBar metrics: a 56dp accessory, 12dp gap and
 * 16dp outer vertical spacing. The mini-player first contracts into the start
 * slot, then descends; this ensures its bounds never intersect the tab/search row.
 * The navigation itself remains the upstream FloatingNavigationBar.
 */
@Composable
internal fun ColorOsBottomChrome(
    selectedKey: String, onSelected: (String) -> Unit, onSearch: () -> Unit,
    backdrop: LayerBackdrop?, player: AudioPlayer, collapseProgress: State<Float>,
    labelMode: String, onExpand: () -> Unit, onNext: () -> Unit, onPrevious: () -> Unit,
    onArtworkBoundsChanged: (Rect?) -> Unit, hideArtwork: Boolean, modifier: Modifier = Modifier,
    searchState: ToolbarSearchState? = null,
    onSearchBoundsChanged: ((Rect) -> Unit)? = null,
    onTapExpand: () -> Unit = onExpand,
) {
    BoxWithConstraints(modifier.height(168.dp).appFrameRate(LocalAppFrameRate.current),
        contentAlignment = Alignment.BottomCenter) {
        val width = maxWidth.coerceAtMost(396.dp)
        val slot = FloatingNavigationBarDefaults.ExpansionSlotSize
        val gap = FloatingNavigationBarDefaults.ExpansionSpacing
        // On extremely narrow / heavily scaled layouts, keep the audio bar above
        // rather than leave the four navigation items without readable hit targets.
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val minNavigationWidth = (48.dp * 5 * fontScale + slot + gap)
        val canCompact = width >= minNavigationWidth
        val shrink = remember(width, collapseProgress, canCompact) { derivedStateOf {
            if (canCompact) (collapseProgress.value * 2f).coerceIn(0f, 1f) else 0f
        } }
        val compact by remember(shrink) { derivedStateOf { shrink.value >= .75f } }
        // offset is relative to layout direction; the start accessory follows RTL as well.
        ColorOsFloatingNavigationBar(
            selectedKey = selectedKey, onSelected = onSelected, onSearch = onSearch,
            backdrop = backdrop, labelMode = labelMode,
            searchState = searchState, onSearchBoundsChanged = onSearchBoundsChanged,
            modifier = Modifier.chromeAnimatedSize(
                width = { width - (slot + gap) * shrink.value }, height = null,
            ).offset { IntOffset(((slot + gap) * shrink.value / 2).roundToPx(), 0) },
        )
        ColorOsMiniPlayer(
            player = player, compact = compact, collapseProgress = shrink,
            onExpand = onExpand, onPrevious = onPrevious, onNext = onNext, onTapExpand = onTapExpand,
            onArtworkBoundsChanged = onArtworkBoundsChanged, hideArtwork = hideArtwork,
            modifier = Modifier.chromeAnimatedSize(
                width = { width + (slot - width) * shrink.value },
                height = { 72.dp + (slot - 72.dp) * shrink.value },
            ).offset {
                val p = if (canCompact) collapseProgress.value.coerceIn(0f, 1f) else 0f
                val descent = (p * 2f - 1f).coerceIn(0f, 1f)
                val bottom = 88.dp - (88.dp - FloatingNavigationBarDefaults.VerticalOutSidePadding) * descent
                IntOffset((-(width - slot) * shrink.value / 2).roundToPx(), -bottom.roundToPx())
            },
            accessoryOnly = compact,
            colorOsBackdrop = backdrop,
        )
    }
}

/** Keep the parent/navigation composition stable during the actual dimension morph. */
private fun Modifier.chromeAnimatedSize(width: () -> Dp, height: (() -> Dp)?): Modifier =
    layout { measurable, constraints ->
        val w = width().roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
        val h = height?.invoke()?.roundToPx()?.coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w,
            minHeight = h ?: constraints.minHeight, maxHeight = h ?: constraints.maxHeight))
        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }

@Composable
internal fun ColorOsNavigationRail(
    selectedKey: String,
    onSelected: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    labelMode: String = "图标+文本",
    searchState: ToolbarSearchState? = null,
    onSearchBoundsChanged: ((Rect) -> Unit)? = null,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onSearch, material = LocalCouiBlurEnabled.current,
            modifier = Modifier.then(if (searchState != null) Modifier.toolbarSearchEntry(searchState) else Modifier)
                .onGloballyPositioned { onSearchBoundsChanged?.invoke(it.boundsInRoot()) }) {
            if (labelMode == "仅文本") Text(androidx.compose.ui.res.stringResource(R.string.nav_search)) else Icon(COUIIcons.Basic.Search, "搜索")
        }
        NavigationRail(
            modifier = Modifier.weight(1f),
            defaultWindowInsetsPadding = false,
            mode = if (labelMode == "仅文本") NavigationRailDisplayMode.TextOnly
                else NavigationRailDisplayMode.IconAndText,
        ) {
            ColorOsRailItem("home", "首页", COUIIcons.Home, selectedKey, onSelected, labelMode)
            ColorOsRailItem("brush", "刷歌", colorOsIcon("music.note.tv"), selectedKey, onSelected, labelMode)
            ColorOsRailItem("mine", "我的", COUIIcons.Contacts, selectedKey, onSelected, labelMode)
            ColorOsRailItem("settings", "设置", COUIIcons.Settings, selectedKey, onSelected, labelMode)
        }
    }
}

@Composable
private fun ColorOsRailItem(
    key: String,
    label: String,
    icon: ImageVector,
    selectedKey: String,
    onSelected: (String) -> Unit,
    labelMode: String,
) {
    NavigationRailItem(
        selected = key == selectedKey,
        onClick = { onSelected(key) },
        icon = if (labelMode == "仅文本") EmptyColorOsNavIcon else icon,
        label = if (labelMode == "仅图标") "" else localizedLabel(label),
    )
}

@Composable
private fun ColorOsNavigationItem(
    key: String,
    label: String,
    icon: ImageVector,
    selectedKey: String,
    onSelected: (String) -> Unit,
    labelMode: String,
) {
    // COUI 17 exposes a vertical icon+label item. Retain its measured hit area,
    // selection spring and semantics while centering the remaining visible content.
    val displayLabel = localizedLabel(label)
    androidx.compose.runtime.key(labelMode) {
        FloatingNavigationBarItem(
            selected = key == selectedKey,
            onClick = { onSelected(key) },
            icon = if (labelMode == "仅文本") EmptyColorOsNavIcon else icon,
            label = if (labelMode == "仅图标") "" else localizedLabel(label),
            modifier = Modifier.semantics { contentDescription = displayLabel }.drawWithContent {
                val offset = when (labelMode) {
                    "仅图标" -> 8.dp.toPx()
                    "仅文本" -> -12.dp.toPx()
                    else -> 0f
                }
                translate(top = offset) { this@drawWithContent.drawContent() }
            },
        )
    }
}

@Composable
internal fun ColorOsSearchHost(
    active: Boolean,
    handleBack: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onDismiss: () -> Unit,
    placeholder: String,
    cancelLabel: String,
    backdrop: LayerBackdrop?,
    searchState: ToolbarSearchState,
    progress: State<Float>,
    sourceBoundsInRoot: Rect?,
    extraBottomSpacing: Dp,
    content: @Composable BoxScope.() -> Unit,
    results: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    val imeVisible = imeBottom > 0
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var clearOnClose by remember { mutableStateOf(false) }
    val dismissSearch = {
        focus.clearFocus()
        keyboard?.hide()
        clearOnClose = true
        onDismiss()
    }
    LaunchedEffect(active, searchState) {
        if (active) searchState.expand() else searchState.collapse()
    }
    var gestureProgress by remember { mutableFloatStateOf(0f) }
    val searchVisible by remember(progress) { derivedStateOf { progress.value > .001f } }
    LaunchedEffect(active) { if (active) { gestureProgress = 0f; clearOnClose = false } }
    LaunchedEffect(active, searchVisible) {
        if (!active && !searchVisible) {
            gestureProgress = 0f
            if (clearOnClose) { clearOnClose = false; onQueryChange("") }
        }
    }
    BackHandler(enabled = handleBack && !active && searchVisible) { /* retain search ownership until closed */ }
    NLBackHandler(enabled = active && handleBack && !imeVisible, resetOnCommit = false,
        onProgress = { gestureProgress = it }, onBack = dismissSearch)
    val viewBackdrop = rememberColorOsViewBackdrop(backdrop)
    // COUI ToolbarSearch.kt supplies the horizontal circle-to-capsule spring,
    // metaball/cancel animation, and non-material fallback. The bottom-entry
    // variant only adds a measured vertical translation using COUI's same spring.
    var hostTop by remember { mutableStateOf(0f) }
    val statusTop = WindowInsets.statusBars.getTop(density)
    val sourceCenter = sourceBoundsInRoot?.center
    val endCenterY = hostTop + statusTop + with(density) { 28.dp.toPx() }
    Box(Modifier.fillMaxSize().onGloballyPositioned { hostTop = it.positionInRoot().y }) {
        Box(Modifier.fillMaxSize().then(if (active) Modifier.clearAndSetSemantics {} else Modifier), content = content)
        if (active || searchVisible) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                alpha = progress.value.coerceIn(0f, 1f) * (1f - gestureProgress * .65f)
                scaleX = 1f - gestureProgress * .05f
                scaleY = scaleX
            }
                .background(COUITheme.colorScheme.backgroundWithCard))
            CompositionLocalProvider(LocalMaterialBackdrop provides viewBackdrop) {
                ToolbarFloatingSearchBar(
                    state = searchState,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer {
                            translationY = ((sourceCenter?.y ?: endCenterY) - endCenterY) *
                                (1f - progress.value.coerceIn(0f, 1f)) + size.height * gestureProgress * .25f
                            alpha = 1f - gestureProgress * .35f
                            scaleX = 1f - gestureProgress * .10f
                            scaleY = scaleX
                        },
                ) {
                    SearchBar(
                        inputField = {
                            InputField(
                                query = query,
                                onQueryChange = onQueryChange,
                                onSearch = { focus.clearFocus(); keyboard?.hide(); onSearch(it) },
                                expanded = active,
                                onExpandedChange = { if (!it) dismissSearch() },
                                label = placeholder,
                            )
                        },
                        onExpandedChange = { if (!it) dismissSearch() },
                        modifier = Modifier.fillMaxSize().statusBarsPadding(),
                        expanded = active,
                        outsideEndAction = { CancelButton(onClick = dismissSearch, text = cancelLabel) },
                    ) {
                        CompositionLocalProvider(LocalMaterialBackdrop provides null) {
                            Box(Modifier.fillMaxSize()
                                .then(if (viewBackdrop != null && backdrop != null) Modifier.couiRecordedContent(backdrop) else Modifier)
                                .background(COUITheme.colorScheme.backgroundWithCard)) {
                                // The search result recording never contains player/navigation overlays.
                                val bottom = with(density) { maxOf(imeBottom, navBottom).toDp() } +
                                    extraBottomSpacing + 88.dp
                                results(PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = bottom))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppFloatingSearch(
    active: Boolean,
    query: androidx.compose.ui.text.input.TextFieldValue,
    onQueryChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    onSearch: (String) -> Unit,
    onDismiss: () -> Unit,
    placeholder: String,
    cancelLabel: String,
    extraBottomSpacing: Dp,
    handleBack: Boolean,
    transition: GlasmioSearchTransition?,
    sourceBoundsInWindow: androidx.compose.ui.geometry.Rect?,
    backdrop: Backdrop,
    colorOsBackdrop: LayerBackdrop?,
    colorOsSearchState: ToolbarSearchState?,
    colorOsSearchProgress: State<Float>,
    colorOsSourceBounds: Rect?,
    results: @Composable BoxScope.(PaddingValues) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    if (LocalColorOsFluidStyle.current) {
        ColorOsSearchHost(
            active = active,
            handleBack = handleBack,
            query = query.text,
            onQueryChange = { onQueryChange(androidx.compose.ui.text.input.TextFieldValue(it)) },
            onSearch = onSearch,
            onDismiss = onDismiss,
            placeholder = placeholder,
            cancelLabel = cancelLabel,
            backdrop = colorOsBackdrop,
            searchState = checkNotNull(colorOsSearchState),
            progress = colorOsSearchProgress,
            sourceBoundsInRoot = colorOsSourceBounds,
            extraBottomSpacing = extraBottomSpacing,
            content = content,
            results = results,
        )
    } else {
        val density = LocalDensity.current
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        var gestureProgress by remember { mutableFloatStateOf(0f) }
        val scope = rememberCoroutineScope()
        val isActive by rememberUpdatedState(active)
        val searchVisible by remember(transition) { derivedStateOf { (transition?.progress ?: 0f) > .001f } }
        var clearOnClose by remember { mutableStateOf(false) }
        val dismiss = {
            focus.clearFocus(); keyboard?.hide()
            clearOnClose = true
            onDismiss()
        }
        LaunchedEffect(active, searchVisible) {
            if (active) clearOnClose = false
            if (!active && !searchVisible) {
                gestureProgress = 0f
                if (clearOnClose) { clearOnClose = false; onQueryChange(androidx.compose.ui.text.input.TextFieldValue("")) }
            }
        }
        BackHandler(enabled = handleBack && !active && searchVisible) { /* retain search ownership until closed */ }
        NLBackHandler(enabled = active && handleBack && !imeVisible, resetOnCommit = false,
            onProgress = { gestureProgress = it },
            onEvent = { event -> transition?.seekTo(1f - event.progress.coerceIn(0f, 1f)) },
            onGestureEnd = { committed ->
                if (!committed && isActive) scope.launch { transition?.restoreOpen() }
            }) {
            dismiss()
        }
        GlasmioFloatingSearch(
            active = active,
            query = query,
            onQueryChange = onQueryChange,
            onSearch = onSearch,
            onDismiss = dismiss,
            placeholder = placeholder,
            cancelLabel = cancelLabel,
            extraBottomSpacing = extraBottomSpacing,
            resultsBottomSpacing = 72.dp,
            handleBack = false,
            transition = transition,
            sourceBoundsInWindow = sourceBoundsInWindow,
            backdrop = backdrop,
            showEmptyResults = true,
            preferTopAlignment = true,
            predictiveResults = true,
            results = { padding ->
                Box(Modifier.fillMaxSize().graphicsLayer {
                    scaleX = 1f - gestureProgress * .05f
                    scaleY = scaleX
                    translationY = size.height * gestureProgress * .04f
                }) { results(padding) }
            },
            content = content,
        )
    }
}

private fun TextLayoutResult.glyphBounds(value: String): Rect? {
    if (value.isEmpty()) return null
    var left = Float.POSITIVE_INFINITY
    var top = Float.POSITIVE_INFINITY
    var right = Float.NEGATIVE_INFINITY
    var bottom = Float.NEGATIVE_INFINITY
    for (index in value.indices) {
        val glyph = getBoundingBox(index)
        left = minOf(left, glyph.left)
        top = minOf(top, glyph.top)
        right = maxOf(right, glyph.right)
        bottom = maxOf(bottom, glyph.bottom)
    }
    return Rect(left, top, right, bottom)
}

@Composable
internal fun ColorOsStatusBanner(
    message: String,
    resolving: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: LayerBackdrop? = null,
) {
    val provider = rememberColorOsViewBackdrop(backdrop)
    val shape = colorOsSurfaceShape(24.dp, COUIRoundCorner.Normal.Weight)
    val spec = FloatingNavigationBarDefaults.backdropSpec(COUITheme.colorScheme.isDark)
    val blur = remember(provider, spec, shape) { provider?.materialBackdrop(spec, shape) ?: Modifier }
    COUICard(
        modifier = modifier.clip(shape).then(blur).border(1.dp, COUITheme.colorScheme.divider, shape),
        cornerRadius = 24.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        colors = CardDefaults.defaultColors(color = if (provider != null) Color.Transparent else COUITheme.colorScheme.card),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(22.dp).clip(CircleShape)
                .border(1.dp, COUITheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center) {
                if (resolving) Icon(COUIIcons.Music, null, tint = COUITheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp))
                else Text("i", style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.primary)
            }
            Spacer(Modifier.width(9.dp))
            if (message.contains('\n') || isAccountSyncFailure(message)) {
                AccountSyncLines(message, Modifier.weight(1f).heightIn(max = 180.dp)
                    .verticalScroll(key(message) { rememberScrollState() }, flingBehavior = appScrollFlingBehavior()),
                    normalColor = COUITheme.colorScheme.labelPrimary)
            } else Text(message, modifier = Modifier.weight(1f).heightIn(max = 180.dp)
                .verticalScroll(key(message) { rememberScrollState() }, flingBehavior = appScrollFlingBehavior()), style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelPrimary)
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)
                .border(1.dp, COUITheme.colorScheme.divider, CircleShape), material = false,
                minWidth = 48.dp, minHeight = 48.dp) {
                Icon(COUIIcons.Basic.Close, "关闭提示", tint = COUITheme.colorScheme.labelSecondary,
                    modifier = Modifier.size(16.dp))
            }
        }
    }
}

// COUI LayerBackdrop draws the visible content and records it for consumers.
// Put a retained display list between those passes, as in Glasmio's reusable capture.
private fun Modifier.couiRecordedContent(backdrop: LayerBackdrop): Modifier =
    layerBackdrop(backdrop).graphicsLayer()

/** COUI TopAppBarGlow.kt: 30 raw px, cubic ramp, neutral colour controls and native alpha stops. */
@Composable
private fun BoxScope.ColorOsNeutralTopGlow(backdrop: LayerBackdrop, scroll: ScrollBehavior, surface: Color, dark: Boolean) {
    val density = LocalDensity.current
    val thresholdPx = with(density) { TopAppBarGlowDefaults.AlphaScrollThreshold.toPx() }
    val readAlpha = remember(scroll, thresholdPx) {
        {
            val heightOffset = scroll.state.displayedHeightOffset
            val offset = if (heightOffset != 0f) -heightOffset else -scroll.state.contentOffset
            (offset / thresholdPx).coerceIn(0f, 1f)
        }
    }
    val visible by remember(readAlpha) { derivedStateOf { readAlpha() > 0f } }
    if (!visible) return
    val gradient = remember(surface, dark) {
        if (dark) Brush.verticalGradient(0f to surface.copy(alpha = .4f), 1f to surface.copy(alpha = 0f))
        else Brush.verticalGradient(0f to surface, .6f to surface.copy(alpha = .7f), 1f to surface.copy(alpha = 0f))
    }
    Box(Modifier.matchParentSize().graphicsLayer { alpha = readAlpha() }
        .appFrameRate(LocalAppFrameRate.current)
        .progressiveTextureBlur(backdrop, RectangleShape,
            blurRadius = TopAppBarGlowDefaults.BlurRadiusPx / density.density,
            gradient = TopAppBarGlowDefaults.Gradient, noiseCoefficient = 0f,
            colors = BlurColors(brightness = 0f, contrast = 1f, saturation = 1f))
        .drawBehind { drawRect(gradient) })
}
