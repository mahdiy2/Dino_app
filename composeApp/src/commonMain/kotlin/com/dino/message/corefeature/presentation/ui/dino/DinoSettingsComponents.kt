package com.dino.message.corefeature.presentation.ui.dino

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.DialogPanel
import com.composeunstyled.Scrim
import com.composeunstyled.UnstyledButton
import com.composeunstyled.UnstyledDialog
import com.composeunstyled.UnstyledProgress
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.shabnam
import com.dino.message.composeapp.generated.resources.shabnam_bold
import com.dino.message.corefeature.domain.model.AppLanguage
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.theme.ErrorDark
import com.dino.message.corefeature.presentation.ui.theme.ErrorLight
import com.dino.message.corefeature.presentation.ui.theme.OnPrimaryDark
import com.dino.message.corefeature.presentation.ui.theme.OnPrimaryLight
import com.dino.message.corefeature.presentation.ui.theme.PrimaryDark
import com.dino.message.corefeature.presentation.ui.theme.PrimaryLight
import org.jetbrains.compose.resources.Font

internal data class DinoSettingsTokens(
    val background: Color,
    val surface: Color,
    val text: Color,
    val secondary: Color,
    val divider: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val onDanger: Color,
    val fontFamily: FontFamily,
)

internal val LocalDinoSettings = staticCompositionLocalOf<DinoSettingsTokens?> { null }
internal val dinoSettings: DinoSettingsTokens
    @Composable get() = checkNotNull(LocalDinoSettings.current)

@Composable
fun ProvideDinoSettings(
    dark: Boolean,
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(dinoSettingsValue(dark, language), content = content)
}

@Composable
internal fun dinoSettingsValue(
    dark: Boolean,
    language: AppLanguage,
    enabled: Boolean = true,
): ProvidedValue<DinoSettingsTokens?> {
    val font = if (enabled && language == AppLanguage.Farsi) {
        FontFamily(
            Font(Res.font.shabnam, FontWeight.Normal),
            Font(Res.font.shabnam_bold, FontWeight.Bold),
        )
    } else FontFamily.Default
    val tokens = remember(dark, font, enabled) {
        when {
            !enabled -> null
            dark -> DinoSettingsTokens(
                background = Color(0xFF131515), surface = Color(0xFF202322),
                text = Color(0xFFF3F5F4), secondary = Color(0xFFADB8B3),
                divider = Color(0xFF3B4440), accent = PrimaryDark, onAccent = OnPrimaryDark,
                danger = ErrorDark, onDanger = Color(0xFF4F0C0D), fontFamily = font,
            )
            else -> DinoSettingsTokens(
                background = Color(0xFFF4F6F5), surface = Color.White,
                text = Color(0xFF19211D), secondary = Color(0xFF52625A),
                divider = Color(0xFFDCE4DF), accent = PrimaryLight, onAccent = OnPrimaryLight,
                danger = ErrorLight, onDanger = Color.White, fontFamily = font,
            )
        }
    }
    return LocalDinoSettings provides tokens
}

internal enum class DinoTextStyle(val size: Int, val lineHeight: Int, val weight: FontWeight) {
    Title(20, 28, FontWeight.Bold),
    Label(16, 23, FontWeight.Bold),
    Body(16, 24, FontWeight.Normal),
    Detail(14, 21, FontWeight.Normal),
}

internal val DinoGroupShape = RoundedCornerShape(14.dp)

@Composable
internal fun dinoTextStyle(style: DinoTextStyle = DinoTextStyle.Body): TextStyle = TextStyle(
    fontFamily = dinoSettings.fontFamily,
    fontSize = style.size.sp,
    fontWeight = style.weight,
    lineHeight = style.lineHeight.sp,
)

@Composable
internal fun DinoText(
    text: String,
    modifier: Modifier = Modifier,
    style: DinoTextStyle = DinoTextStyle.Body,
    color: Color = dinoSettings.text,
) {
    BasicText(text = text, modifier = modifier, style = dinoTextStyle(style).copy(color = color))
}

@Composable
internal fun DinoIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = dinoSettings.secondary,
) {
    Image(
        painter = rememberVectorPainter(icon),
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = modifier.size(20.dp),
    )
}

@Composable
internal fun DinoSectionTitle(title: String) {
    DinoText(
        title,
        Modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() },
        DinoTextStyle.Detail,
        dinoSettings.secondary,
    )
}

@Composable
internal fun DinoGroup(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column {
        if (title != null) DinoSectionTitle(title)
        Column(Modifier.fillMaxWidth().clip(DinoGroupShape).background(dinoSettings.surface), content = content)
    }
}

@Composable
internal fun DinoGroupedItem(first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    val top = if (first) 14.dp else 0.dp
    val bottom = if (last) 14.dp else 0.dp
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(dinoSettings.surface),
    ) {
        content()
        if (!last) DinoDivider(Modifier.padding(start = 16.dp))
    }
}

@Composable
internal fun DinoDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(dinoSettings.divider))
}

@Composable
internal fun DinoRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    destructive: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    showsChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val rowContent: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DinoText(title, color = if (destructive) dinoSettings.danger else dinoSettings.text)
                if (subtitle != null) DinoText(subtitle, style = DinoTextStyle.Detail, color = dinoSettings.secondary)
            }
            if (value != null) {
                DinoText(value, Modifier.widthIn(max = 112.dp), DinoTextStyle.Detail, dinoSettings.secondary)
            }
            when {
                busy -> DinoProgress(Modifier.size(18.dp))
                trailing != null -> trailing()
                onClick != null && showsChevron -> {
                    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    DinoIcon(AppIcons.ArrowBackIosNew, Modifier.graphicsLayer { scaleX = if (rtl) 1f else -1f })
                }
            }
        }
    }
    if (onClick == null) {
        Box(modifier.alpha(if (enabled) 1f else 0.62f)) { rowContent() }
    } else {
        val interactions = remember { MutableInteractionSource() }
        val pressed by interactions.collectIsPressedAsState()
        val focused by interactions.collectIsFocusedAsState()
        val tint by animateColorAsState(
            if (pressed || focused) dinoSettings.divider else Color.Transparent,
            animationSpec = tween(110),
            label = "settings row tint",
        )
        UnstyledButton(
            onClick = onClick,
            enabled = enabled && !busy,
            modifier = modifier.fillMaxWidth()
                .alpha(if (enabled || busy) 1f else 0.62f)
                .background(tint),
            interactionSource = interactions,
            indication = null,
            content = rowContent,
        )
    }
}

@Composable
internal fun DinoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
    destructive: Boolean = false,
    busy: Boolean = false,
) {
    val colors = dinoSettings
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val actionColor = if (destructive) colors.danger else colors.accent
    val foreground = when {
        !filled -> actionColor
        destructive -> colors.onDanger
        else -> colors.onAccent
    }
    val background = when {
        filled -> actionColor
        pressed || focused -> colors.divider
        else -> Color.Transparent
    }
    UnstyledButton(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .alpha(if ((!enabled && !busy) || (filled && pressed)) 0.65f else 1f)
            .background(background)
            .then(if (filled && focused) Modifier.border(2.dp, foreground, RoundedCornerShape(10.dp)) else Modifier),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        interactionSource = interactions,
        indication = null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) DinoProgress(Modifier.size(16.dp), foreground)
            DinoText(text, style = DinoTextStyle.Label, color = foreground)
        }
    }
}

@Composable
internal fun DinoProgress(modifier: Modifier = Modifier.size(24.dp), color: Color = dinoSettings.accent) {
    val transition = rememberInfiniteTransition(label = "progress")
    val rotation by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing)), label = "rotation",
    )
    UnstyledProgress(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            drawArc(color.copy(alpha = 0.20f), 0f, 360f, false, style = stroke)
            drawArc(color, rotation, 95f, false, style = stroke)
        }
    }
}

@Composable
internal fun DinoStatus(message: String, error: Boolean = false) {
    DinoText(
        message,
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        DinoTextStyle.Detail,
        if (error) dinoSettings.danger else dinoSettings.secondary,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DinoDialog(
    title: String,
    onDismiss: () -> Unit,
    busy: Boolean = false,
    scrollBody: Boolean = true,
    actions: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val colors = dinoSettings
    UnstyledDialog(
        visible = true,
        onDismissRequest = { if (!busy) onDismiss() },
        overlay = { Scrim(scrimColor = Color.Black.copy(alpha = 0.36f)) },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp),
            contentAlignment = Alignment.Center) {
            DialogPanel(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(max = maxHeight)
                    .clip(RoundedCornerShape(18.dp)).background(colors.surface),
                enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.98f),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DinoText(title, Modifier.semantics { heading() }, DinoTextStyle.Title)
                    Column(
                        Modifier.weight(1f, fill = false)
                            .then(if (scrollBody) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = body,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) { actions() }
                }
            }
        }
    }
}
