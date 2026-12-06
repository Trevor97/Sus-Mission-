package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.ThemeCatalog
import com.example.model.AppearanceMode
import com.example.model.GameThemeId

data class SusDesignTokens(
    val outerBackdrop: Color,
    val phoneFrame: Color,
    val panel: Color,
    val panelElevated: Color,
    val panelBorder: Color,
    val accent: Color,
    val accentDarkEdge: Color,
    val onAccent: Color,
    val creamCard: Color,
    val onCreamCard: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val isDark: Boolean
)

val LocalSusTokens = staticCompositionLocalOf {
    SusDesignTokens(
        outerBackdrop = CreamCanvas,
        phoneFrame = FrameBlack,
        panel = PanelDark,
        panelElevated = PanelDarkElevated,
        panelBorder = PanelBorder,
        accent = DefaultLime,
        accentDarkEdge = DefaultLimeDark,
        onAccent = FrameBlack,
        creamCard = CreamCard,
        onCreamCard = TextOnCream,
        textPrimary = TextOnDark,
        textSecondary = TextMutedOnDark,
        isDark = false
    )
}

private val SusShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(40.dp)
)

@Composable
fun SusMissionTheme(
    themeId: GameThemeId = GameThemeId.PARTY_NIGHT,
    appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDarkBackdrop = when (appearanceMode) {
        AppearanceMode.SYSTEM -> systemDark
        AppearanceMode.CREAM -> false
        AppearanceMode.DARK -> true
    }

    val gameTheme = ThemeCatalog.themeById(themeId)
    val accent = Color(gameTheme.accentColorValue)
    val accentEdge = Color(gameTheme.accentDarkColorValue)

    val tokens = SusDesignTokens(
        outerBackdrop = if (useDarkBackdrop) Color(0xFF08060C) else CreamCanvas,
        phoneFrame = FrameBlack,
        panel = PanelDark,
        panelElevated = PanelDarkElevated,
        panelBorder = PanelBorder,
        accent = accent,
        accentDarkEdge = accentEdge,
        onAccent = FrameBlack,
        creamCard = CreamCard,
        onCreamCard = TextOnCream,
        textPrimary = TextOnDark,
        textSecondary = TextMutedOnDark,
        isDark = useDarkBackdrop
    )

    val m3Scheme = if (useDarkBackdrop) {
        darkColorScheme(
            primary = accent,
            onPrimary = FrameBlack,
            background = FrameBlack,
            onBackground = TextOnDark,
            surface = PanelDark,
            onSurface = TextOnDark,
            surfaceVariant = PanelDarkElevated,
            onSurfaceVariant = TextMutedOnDark,
            outline = PanelBorder,
            error = DangerRed
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = FrameBlack,
            background = CreamCanvas,
            onBackground = TextOnCream,
            surface = PanelDark,
            onSurface = TextOnDark,
            surfaceVariant = PanelDarkElevated,
            onSurfaceVariant = TextMutedOnDark,
            outline = PanelBorder,
            error = DangerRed
        )
    }

    CompositionLocalProvider(LocalSusTokens provides tokens) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = SusTypography,
            shapes = SusShapes,
            content = content
        )
    }
}
