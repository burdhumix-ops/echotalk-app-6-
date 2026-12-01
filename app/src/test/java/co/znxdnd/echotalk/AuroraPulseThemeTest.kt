package co.znxdnd.echotalk

import androidx.compose.ui.graphics.Color
import co.znxdnd.echotalk.data.repository.AppTheme
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseBgFallback
import co.znxdnd.echotalk.ui.theme.AuroraPulseCyan
import co.znxdnd.echotalk.ui.theme.AuroraPulseDialogGlass
import co.znxdnd.echotalk.ui.theme.AuroraPulseElectricBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary
import co.znxdnd.echotalk.ui.theme.AuroraPulseMagenta
import co.znxdnd.echotalk.ui.theme.AuroraPulsePink
import co.znxdnd.echotalk.ui.theme.AuroraPulsePurple
import co.znxdnd.echotalk.ui.theme.AuroraPulseRoyalBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseSurfaceBlueGlass
import co.znxdnd.echotalk.ui.theme.AuroraPulseSurfaceCyanGlass
import co.znxdnd.echotalk.ui.theme.AuroraPulseSurfacePinkGlass
import co.znxdnd.echotalk.ui.theme.AuroraPulseSurfaceVioletGlass
import co.znxdnd.echotalk.ui.theme.AuroraPulseTurquoise
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.auroraGlassBrush
import co.znxdnd.echotalk.ui.theme.getColorSchemeForTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuroraPulseThemeTest {

    private fun linearize(channel: Float): Float {
        return if (channel <= 0.03928f) {
            channel / 12.92f
        } else {
            ((channel + 0.055f) / 1.055f).pow(2.4f)
        }
    }

    private fun relativeLuminance(color: Color): Float {
        val r = linearize(color.red)
        val g = linearize(color.green)
        val b = linearize(color.blue)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    private fun compositeOver(foreground: Color, background: Color): Color {
        val alpha = foreground.alpha
        val invAlpha = 1f - alpha
        return Color(
            red = foreground.red * alpha + background.red * invAlpha,
            green = foreground.green * alpha + background.green * invAlpha,
            blue = foreground.blue * alpha + background.blue * invAlpha,
            alpha = 1f
        )
    }

    private fun contrastRatio(foreground: Color, background: Color): Float {
        val opaqueBg = if (background.alpha < 1f) {
            compositeOver(background, AuroraPulseBgFallback)
        } else {
            background
        }
        val opaqueFg = if (foreground.alpha < 1f) {
            compositeOver(foreground, opaqueBg)
        } else {
            foreground
        }
        val l1 = relativeLuminance(opaqueFg)
        val l2 = relativeLuminance(opaqueBg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test
    fun auroraPulseThemeExistsAndPreservesAllPriorThemes() {
        val allThemes = AppTheme.entries
        assertTrue("Expected at least 10 themes including AURORA_PULSE", allThemes.size >= 10)
        assertTrue(allThemes.contains(AppTheme.AURORA_PULSE))
        assertTrue(allThemes.contains(AppTheme.CLASSIC))
        assertTrue(allThemes.contains(AppTheme.IOS_GLASS))
        assertTrue(allThemes.contains(AppTheme.WARM_SAND))
        assertTrue(allThemes.contains(AppTheme.MIDNIGHT_EMERALD))
        assertTrue(allThemes.contains(AppTheme.OBSIDIAN))
        assertTrue(allThemes.contains(AppTheme.VELVET_ROSE_GOLD))
        assertTrue(allThemes.contains(AppTheme.MIDNIGHT_SLATE))
        assertTrue(allThemes.contains(AppTheme.PINK_BLUSH))
        assertTrue(allThemes.contains(AppTheme.AURORA_BLOOM))
    }

    @Test
    fun auroraPulseIsLuminousNonDarkTheme() {
        assertFalse(ThemeManager.isDark(AppTheme.AURORA_PULSE))

        val customColors = ThemeManager.getCustomColors(AppTheme.AURORA_PULSE)
        assertTrue(customColors.isAuroraPulse)
        assertFalse(customColors.isDark)
        assertEquals(AppTheme.AURORA_PULSE, customColors.theme)
        assertNotNull(customColors.bgGradient)
        assertEquals(AuroraPulseElectricBlue, customColors.primaryAccent)
        assertEquals(AuroraPulseViolet, customColors.secondaryAccent)
    }

    @Test
    fun auroraPulseColorSchemeHasBrightSurfacesAndNoBlackOrDarkGrey() {
        val scheme = getColorSchemeForTheme(AppTheme.AURORA_PULSE)

        val bgLum = relativeLuminance(compositeOver(scheme.background, AuroraPulseBgFallback))
        val surfaceLum = relativeLuminance(compositeOver(scheme.surface, AuroraPulseBgFallback))
        val surfaceVariantLum = relativeLuminance(compositeOver(scheme.surfaceVariant, AuroraPulseBgFallback))

        assertTrue("Background must remain bright/luminous, got $bgLum", bgLum > 0.7f)
        assertTrue("Surface must remain bright/luminous, got $surfaceLum", surfaceLum > 0.7f)
        assertTrue("SurfaceVariant must remain bright/luminous, got $surfaceVariantLum", surfaceVariantLum > 0.7f)

        val bgContrast = contrastRatio(scheme.onBackground, scheme.background)
        val surfaceContrast = contrastRatio(scheme.onSurface, scheme.surface)
        val primaryButtonContrast = contrastRatio(scheme.onPrimary, scheme.primary)

        assertTrue("onBackground contrast ratio must be >= 4.5, got $bgContrast", bgContrast >= 4.5f)
        assertTrue("onSurface contrast ratio must be >= 4.5, got $surfaceContrast", surfaceContrast >= 4.5f)
        assertTrue("onPrimary contrast ratio must be >= 4.5, got $primaryButtonContrast", primaryButtonContrast >= 4.5f)
    }

    @Test
    fun allAuroraGlassSurfacesMaintainAccessibleInkContrastOverLivingBackdrop() {
        val glassSurfaces = listOf(
            AuroraPulseSurfaceCyanGlass,
            AuroraPulseSurfaceBlueGlass,
            AuroraPulseSurfaceVioletGlass,
            AuroraPulseSurfacePinkGlass,
            AuroraPulseDialogGlass
        )
        val backdropSamples = listOf(
            AuroraPulseBgFallback,
            AuroraPulseTurquoise,
            AuroraPulseCyan,
            AuroraPulseElectricBlue,
            AuroraPulseViolet,
            AuroraPulsePurple,
            AuroraPulseMagenta,
            AuroraPulsePink
        )

        for (glass in glassSurfaces) {
            for (backdrop in backdropSamples) {
                val effectiveSurface = compositeOver(glass, backdrop)
                val primaryContrast = contrastRatio(AuroraPulseInkPrimary, effectiveSurface)
                val secondaryContrast = contrastRatio(AuroraPulseInkSecondary, effectiveSurface)
                assertTrue(
                    "Primary ink contrast on $glass over $backdrop should be >= 4.5, got $primaryContrast",
                    primaryContrast >= 4.5f
                )
                assertTrue(
                    "Secondary ink contrast on $glass over $backdrop should be >= 3.5, got $secondaryContrast",
                    secondaryContrast >= 3.5f
                )
            }
        }
    }

    @Test
    fun auroraGlassHelpersSupportAllTints() {
        for (tint in AuroraGlassTint.entries) {
            assertNotNull(auroraGlassBrush(tint))
            assertNotNull(auroraGlassBorder(1f, tint))
        }
    }

    @Test
    fun auroraPulseSemanticTokensAndPaletteVerify() {
        val tokens = ThemeManager.getSemanticTokens(AppTheme.AURORA_PULSE)
        assertEquals(AuroraPulseRoyalBlue, tokens.primary)
        assertEquals(Color.White, tokens.onPrimary)
        assertEquals(AuroraPulseViolet, tokens.selected)
        assertEquals(AuroraPulseCyan, tokens.info)

        val semanticColors = ThemeManager.getSemanticColors(AppTheme.AURORA_PULSE)
        assertEquals(AuroraPulseElectricBlue, semanticColors.blueConfirm)
        assertEquals(Color.White, semanticColors.onBlueConfirm)
        assertEquals(AuroraPulseInkPrimary, semanticColors.onNeutralInactive)
    }
}
