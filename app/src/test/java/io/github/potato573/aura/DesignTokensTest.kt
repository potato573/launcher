package io.github.potato573.aura

import io.github.potato573.aura.ui.DesignTokens
import io.github.potato573.aura.ui.Radius
import io.github.potato573.aura.ui.Spacing
import io.github.potato573.aura.ui.TypeScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignTokensTest {
    // These guard the "identical value" migration: the tokens must keep the literals they replaced.
    @Test fun colourTokensKeepTheirOriginalValues() {
        assertEquals(0xFF15161A.toInt(), DesignTokens.ON_WALLPAPER_DARK)
        assertEquals(0xFFFFFFFF.toInt(), DesignTokens.ON_WALLPAPER_LIGHT)
        assertEquals(0xFFE5484D.toInt(), DesignTokens.DANGER)
        assertEquals(0xFF5468FF.toInt(), DesignTokens.ACCENT_DEFAULT)
        assertEquals(listOf(0xFF2563EB.toInt(), 0xFF60A5FA.toInt(), 0xFF3B4FD8.toInt()), DesignTokens.pickerGradient().toList())
    }

    @Test fun pickerGradientIsAFreshArrayEachTime() {
        val a = DesignTokens.pickerGradient()
        a[0] = 0
        assertTrue(DesignTokens.pickerGradient()[0] != 0)
    }

    @Test fun scalesAreStrictlyIncreasing() {
        val spacing = listOf(Spacing.XXS, Spacing.XS, Spacing.SM, Spacing.MD, Spacing.LG, Spacing.XL, Spacing.XXL, Spacing.XXXL, Spacing.HUGE)
        assertEquals(spacing.sorted().distinct(), spacing)
        val type = listOf(TypeScale.CAPTION, TypeScale.LABEL, TypeScale.BODY, TypeScale.BODY_STRONG, TypeScale.TITLE, TypeScale.HEADLINE, TypeScale.DISPLAY)
        assertEquals(type.sorted().distinct(), type)
        assertTrue(Radius.CONTROL < Radius.CARD && Radius.CARD < Radius.SHEET)
    }

    @Test fun floatRadiiMatchTheIntRadii() {
        assertEquals(Radius.CONTROL.toFloat(), Radius.CONTROL_F, 0f)
        assertEquals(Radius.CARD.toFloat(), Radius.CARD_F, 0f)
        assertEquals(Radius.SHEET.toFloat(), Radius.SHEET_F, 0f)
    }
}
