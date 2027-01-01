/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.app.Application
import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.RenderNode
import android.graphics.Color as NativeColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.music.spotui.data.preferences.GlassIntensity
import com.music.spotui.ui.immersive.shell.backdrop.internal.MergedLiquidShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.RoundedRectLiquidShaderString
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ChromeGlassOpticsShaderTest {
    @Test fun brightDarkAndLightExtremesKeepTheirSecondaryLabelsLegible() {
        // Native shader pixels, before text: emulate the app's 60%-alpha default secondary ink.
        val brightBehindDark = sample(NativeColor.WHITE, light = false)
        val blackBehindLight = sample(NativeColor.BLACK, light = true)
        assertTrue("dark contrast=${contrast(brightBehindDark, false)}", contrast(brightBehindDark, false) >= 4.5)
        assertTrue("light contrast=${contrast(blackBehindLight, true)}", contrast(blackBehindLight, true) >= 4.5)
    }

    @Test fun glassKeepsVibrantColorAndUsesItAtTheRim() {
        val pink = NativeColor.rgb(240, 33, 113)
        val teal = NativeColor.rgb(6, 194, 234)
        val p = sample(pink, light = false)
        val t = sample(teal, light = false)
        assertTrue(NativeColor.red(p) > NativeColor.blue(p))
        assertTrue(NativeColor.blue(t) > NativeColor.red(t))
        val pr = sample(pink, light = false, y = 1)
        val tr = sample(teal, light = false, y = 1)
        assertNotEquals(p, pr)
        assertNotEquals(t, tr)
        assertTrue(NativeColor.red(pr) > NativeColor.red(tr))
        assertTrue(NativeColor.blue(tr) > NativeColor.blue(pr))
    }

    @Test fun glassIntensityPreservesItsMaterialOrder() {
        for (light in listOf(false, true)) {
            val source = if (light) NativeColor.BLACK else NativeColor.WHITE
            val levels = GlassIntensity.entries.map { sample(source, light, intensity = it) }
            val tones = levels.map { NativeColor.luminance(it) }
            for ((low, high) in tones.zipWithNext()) {
                if (light) assertTrue(high > low) else assertTrue(high < low)
            }
        }
    }

    @Test fun theMaterialReadsThePageOnceWhicheverItIs() {
        val sample = Regex("content\\.eval\\(")
        // One read for the chrome's glass and one for a panel's; no colour fringes.
        assertEquals(2, sample.findAll(RoundedRectLiquidShaderString).count())
        assertEquals(2, sample.findAll(MergedLiquidShaderString).count())
    }

    @Test fun theChromeGlassFollowsTheMeasuredCurve() {
        // The tone of a flat page, in levels, as measured on iOS 27.
        fun tone(level: Int, pale: Boolean): Int = NativeColor.red(chrome(NativeColor.rgb(level, level, level), pale))
        assertEquals(185.0, tone(255, pale = false).toDouble(), 2.0)
        assertEquals(134.0, tone(128, pale = false).toDouble(), 2.0)
        assertEquals(32.0, tone(0, pale = false).toDouble(), 2.0)
        assertEquals(132.0, tone(0, pale = true).toDouble(), 2.0)
        // White is held a little under white, so the glass's bright edge still shows on it.
        assertEquals(249.0, tone(255, pale = true).toDouble(), 2.0)
    }

    @Test fun theSelectedAccentStaysReadableOnColouredGlass() {
        val accent = androidx.compose.ui.graphics.Color(0xFFFF375F)
        for (pale in listOf(false, true)) for (step in 0..10) {
            val behind = step / 10f
            // Only the pages this glass stays this way over.
            if (pale && behind < 0.3f || !pale && behind > 0.55f) continue
            val page = androidx.compose.ui.graphics.Color(behind, behind, behind)
            val shade = (glassColour(pale, page).red * 255f).roundToInt()
            val ink = readableOnGlass(accent, pale, page)
            val argb = NativeColor.rgb((ink.red * 255f).roundToInt(), (ink.green * 255f).roundToInt(), (ink.blue * 255f).roundToInt())
            val reach = solidContrast(NativeColor.rgb(shade, shade, shade), argb)
            // 3 to 1 on pale glass and on dark glass over dim pages; over mid ones it stops a little
            // past half way to white, so the accent still reads as the accent.
            assertTrue("pale=$pale behind=$behind contrast=$reach", reach >= if (pale || behind <= 0.3f) 2.95 else 2.2)
            assertTrue("pale=$pale behind=$behind green=${ink.green}", ink.green < 0.8f)
        }
        // Over a coloured page the glass takes the colour, and the accent is judged against that.
        for (page in listOf(androidx.compose.ui.graphics.Color(0.45f, 0.15f, 0.85f), androidx.compose.ui.graphics.Color(0.9f, 0.3f, 0.3f))) {
            val glass = glassColour(false, page)
            val ink = readableOnGlass(accent, false, page)
            fun argb(c: androidx.compose.ui.graphics.Color) =
                NativeColor.rgb((c.red * 255f).roundToInt(), (c.green * 255f).roundToInt(), (c.blue * 255f).roundToInt())
            val before = solidContrast(argb(glass), argb(accent))
            val reach = solidContrast(argb(glass), argb(ink))
            assertTrue("page=$page before=$before after=$reach", reach >= minOf(2.2, before + 0.5))
        }
    }

    @Test fun theChromeGlassKeepsItsWordsReadableBecauseItTurns() {
        // The brightest page dark glass stays dark over, and the darkest page pale glass meets.
        val brightestUnderDark = chrome(NativeColor.rgb(140, 140, 140), pale = false)
        val blackUnderPale = chrome(NativeColor.BLACK, pale = true)
        assertFalse(chromeShouldBePale(pale = false, luma = 140 / 255f, light = false))
        assertTrue("dark=${solidContrast(brightestUnderDark, NativeColor.WHITE)}", solidContrast(brightestUnderDark, NativeColor.WHITE) >= 3.0)
        assertTrue("pale=${solidContrast(blackUnderPale, NativeColor.rgb(11, 11, 12))}", solidContrast(blackUnderPale, NativeColor.rgb(11, 11, 12)) >= 4.5)
    }

    @Test fun theChromeTurnsWithWhatIsBehindItAndDoesNotFlicker() {
        // Dark theme: pale only over a bright page, and back only once it has dimmed well.
        assertFalse(chromeShouldBePale(pale = false, luma = 0.50f, light = false))
        assertTrue(chromeShouldBePale(pale = false, luma = 0.60f, light = false))
        assertTrue(chromeShouldBePale(pale = true, luma = 0.50f, light = false))
        assertFalse(chromeShouldBePale(pale = true, luma = 0.40f, light = false))
        // Light theme: dim only over a dark page.
        assertTrue(chromeShouldBePale(pale = true, luma = 0.35f, light = true))
        assertFalse(chromeShouldBePale(pale = true, luma = 0.20f, light = true))
        assertFalse(chromeShouldBePale(pale = false, luma = 0.35f, light = true))
        assertTrue(chromeShouldBePale(pale = false, luma = 0.50f, light = true))
    }

    @Test fun theChromeGlassLightsItsTopEdge() {
        val rim = chrome(NativeColor.BLACK, pale = false, y = 0, light = 1f)
        val middle = chrome(NativeColor.BLACK, pale = false, light = 1f)
        assertTrue("rim=${NativeColor.red(rim)} middle=${NativeColor.red(middle)}", NativeColor.red(rim) - NativeColor.red(middle) > 30)
    }

    @Test fun thePartingDockDrawsGlassInsideItsShapesAndOnlyShadowOutside() {
        val shader = RuntimeShader(MergedLiquidShaderString).apply {
            setInputShader("content", LinearGradient(0f, 0f, 1f, 0f, NativeColor.RED, NativeColor.RED, Shader.TileMode.CLAMP))
            setFloatUniform("offset", 0f, 0f)
            setFloatUniform("box0", 64f, 22f, 30f, 18f)
            setFloatUniform("box1", 14f, 22f, 12f, 12f)
            setFloatUniform("box2", 114f, 22f, 12f, 12f)
            setFloatUniform("radii", 18f, 12f, 12f)
            setFloatUniform("fuse", 6f)
            setFloatUniform("shadow", 4f, 0.2f)
            material(Color(0xFF1C1C22).copy(alpha = 0.17f), light = false, groundLuma = 0.268f)
        }
        val body = render(shader, 64, 22)
        val disc = render(shader, 14, 22)
        val gap = render(shader, 64, 1)
        assertEquals(255, NativeColor.alpha(body))
        assertEquals(255, NativeColor.alpha(disc))
        assertTrue(NativeColor.red(body) > NativeColor.blue(body))
        assertTrue("shadow alpha=${NativeColor.alpha(gap)}", NativeColor.alpha(gap) < 80)
    }

    /** The chrome's glass over a page of one colour, sampled down its middle. */
    private fun chrome(source: Int, pale: Boolean, y: Int = 22, light: Float = 0f): Int {
        val shader = RuntimeShader(RoundedRectLiquidShaderString).apply {
            setInputShader("content", LinearGradient(0f, 0f, 1f, 0f, source, source, Shader.TileMode.CLAMP))
            setFloatUniform("offset", 0f, 0f)
            setFloatUniform("size", 128f, 44f)
            setFloatUniform("cornerRadii", 22f, 22f, 22f, 22f)
            setColorUniform("bodyTint", NativeColor.GRAY)
            setFloatUniform("tone", if (pale) 1f else 0f, 0f, 0f, 1f)
            setFloatUniform("mood", 0f, 0f)
            setFloatUniform("unit", 1f)
            setFloatUniform("light", 0f, -1f, light)
            setFloatUniform("touch", 64f, 22f, 0f)
        }
        return render(shader, 64, y)
    }

    private fun solidContrast(glass: Int, ink: Int): Double {
        val a = NativeColor.luminance(glass).toDouble()
        val b = NativeColor.luminance(ink).toDouble()
        return (maxOf(a, b) + .05) / (minOf(a, b) + .05)
    }

    private fun contrast(pixel: Int, light: Boolean): Double {
        val target = if (light) 11 else 255
        fun over(channel: Int) = (target * .60f + channel * .40f).roundToInt()
        val body = NativeColor.luminance(pixel).toDouble()
        val label = NativeColor.luminance(NativeColor.rgb(
            over(NativeColor.red(pixel)), over(NativeColor.green(pixel)), over(NativeColor.blue(pixel)),
        )).toDouble()
        return (maxOf(body, label) + .05) / (minOf(body, label) + .05)
    }

    private fun sample(source: Int, light: Boolean, y: Int = 22, intensity: GlassIntensity = GlassIntensity.BALANCED): Int {
        val tint = if (light) Color.White.copy(alpha = .67f) else Color(0xFF1C1C22).copy(alpha = .54f)
        val optics = ChromeGlassOptics.forChrome(tint, intensity, light)
        val shader = RuntimeShader(RoundedRectLiquidShaderString).apply {
            setInputShader("content", LinearGradient(0f, 0f, 1f, 0f, source, source, Shader.TileMode.CLAMP))
            setFloatUniform("offset", 0f, 0f)
            setFloatUniform("size", 128f, 44f)
            setFloatUniform("cornerRadii", 22f, 22f, 22f, 22f)
            setFloatUniform("zoom", 0.05f)
            material(tint.copy(alpha = optics.veil), light, optics.groundLuma)
        }
        return render(shader, 64, y)
    }

    private fun RuntimeShader.material(body: Color, light: Boolean, groundLuma: Float) {
        setFloatUniform("bezel", 16f)
        setFloatUniform("bend", 30f)
        setColorUniform("bodyTint", body.toArgb())
        setFloatUniform("tone", if (light) 1f else 0f, groundLuma, 0.05f, 0f)
        setFloatUniform("mood", 0f, 0f)
        setFloatUniform("unit", 1f)
        setFloatUniform("light", -0.5f, -0.866f, if (light) 0.8f else 1f)
        setFloatUniform("touch", 64f, 22f, 0f)
    }

    private fun render(shader: RuntimeShader, x: Int, y: Int): Int {
        // Compose also supplies a recording canvas for this material. Android forbids drawing
        // RuntimeShader to a plain bitmap's software canvas, even when the shader itself is valid.
        val node = RenderNode("Liquid glass proof").apply { setPosition(0, 0, 128, 44) }
        val canvas = node.beginRecording()
        canvas.drawRect(0f, 0f, 128f, 44f, Paint().apply { this.shader = shader })
        node.endRecording()
        // Test-only: Robolectric runs the Android native hardware bitmap path against the node.
        val frame = ReflectionHelpers.callStaticMethod<Bitmap>(
            HardwareRenderer::class.java, "createHardwareBitmap",
            ReflectionHelpers.ClassParameter.from(RenderNode::class.java, node),
            ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType!!, 128),
            ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType!!, 44),
        )
        try {
            val bitmap = frame.copy(Bitmap.Config.ARGB_8888, false)
            return try { bitmap.getPixel(x, y) } finally { bitmap.recycle() }
        } finally { frame.recycle() }
    }

    @Test fun theBarLooksBehindItselfLessOftenWhenNothingChangesOrALookIsSlow() {
        assertEquals(200L, sampleDelayMillis(unchanged = 0, costNanos = 1_000_000))
        assertEquals(600L, sampleDelayMillis(unchanged = 5, costNanos = 1_000_000))
        assertEquals(400L, sampleDelayMillis(unchanged = 0, costNanos = 10_000_000))
        assertEquals(600L, sampleDelayMillis(unchanged = 0, costNanos = 300_000_000))
    }
}
