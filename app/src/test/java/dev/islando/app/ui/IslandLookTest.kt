package dev.islando.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dev.islando.app.R
import dev.islando.app.core.IslandSettings
import dev.islando.app.ui.family.FamilyDark
import dev.islando.app.ui.settings.Tint
import dev.islando.app.ui.theme.IslandLook
import dev.islando.app.ui.theme.IslandTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandLookTest {
    private val icons = R.drawable::class.java.fields.filter { it.name.startsWith("ic_ui_") }

    @Test fun `the plain look is the default`() {
        assertFalse(IslandSettings().usesAppLook)
        assertSame(IslandLook.Plain, IslandTheme.look)
        for (icon in icons) assertEquals(icon.name, icon.getInt(null), IslandLook.Plain.icon(icon.getInt(null)))
    }

    @Test fun `every icon of the island has a line version`() {
        for (icon in icons) assertNotEquals(icon.name, icon.getInt(null), IslandLook.App.icon(icon.getInt(null)))
    }

    @Test fun `the island is black in dark mode and white in light mode`() {
        assertSame(IslandLook.Plain, IslandLook.of(usesAppLook = false, isDark = true))
        assertSame(IslandLook.App, IslandLook.of(usesAppLook = true, isDark = true))
        for (app in listOf(false, true)) {
            val light = IslandLook.of(app, isDark = false)
            assertEquals(Color.White, light.fill)
            assertNotNull(light.rim)
            assertEquals(light, IslandLook.of(app, isDark = true, color = Color.White))
            assertEquals(IslandLook.of(app, isDark = true), IslandLook.of(app, isDark = false, color = Color.Black))
        }
    }

    @Test fun `everything can be seen on every colour`() {
        val shares = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val chosen = (0 until 360 step 20).flatMap { hue ->
            shares.flatMap { s -> shares.map { v -> Color.hsv(hue.toFloat(), s, v) } }
        } + FamilyDark.choices
        for (app in listOf(false, true)) for (dark in listOf(false, true)) for (color in chosen + null) {
            val look = IslandLook.of(app, dark, color)
            val name = "$app $dark $color"
            fun sees(least: Float, colors: List<Color>) = colors.forEachIndexed { i, it ->
                val seen = IslandLook.contrast(it, look.fill)
                assertTrue("$name $i: $seen", seen >= least)
            }
            sees(4.5f, listOf(look.primary))
            sees(2.7f, listOf(look.secondary, look.progress, look.message))
            sees(2.9f, listOf(look.green, look.red, look.time, look.doNotDisturb, look.accent))
            sees(2.9f, listOf(look.soundBars(Color(0xFFFFF3B0)), look.soundBars(null)))
            sees(1.15f, listOf(look.track, look.raised, look.greenFill, look.redFill, look.send))
            for (button in listOf(look.greenFill, look.redFill, look.send)) {
                assertTrue("$name on $button", IslandLook.contrast(look.onFill, button) >= 1.8f)
            }
        }
    }

    @Test fun `the sliders keep a colour as it was`() {
        for (color in FamilyDark.choices + Color.White + Color.Black) {
            assertEquals(color.toArgb(), Tint.of(color.toArgb()).color.toArgb())
        }
        val white = Tint.of(Color.White.toArgb())
        assertNotEquals(white.color, white.withHue(200f).color)
        assertEquals(200f, white.withHue(200f).hue, 0f)
        val black = Tint.of(Color.Black.toArgb())
        assertNotEquals(black.color, black.withStrength(0.7f).color)
    }
}
