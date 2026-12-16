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
import com.music.spotui.ui.immersive.shell.backdrop.internal.RoundedRectChromeShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.RoundedRectRefractionWithDispersionShaderString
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

    @Test fun adaptationDoesNotAddAnotherTextureSampleToTheExistingLens() {
        val sample = Regex("content\\.eval\\(")
        val baselineCount = sample.findAll(RoundedRectRefractionWithDispersionShaderString).count()
        val candidateCount = sample.findAll(RoundedRectChromeShaderString).count()
        assertEquals(8, baselineCount)
        assertEquals(baselineCount, candidateCount)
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
        val shader = RuntimeShader(RoundedRectChromeShaderString).apply {
            setInputShader("content", LinearGradient(0f, 0f, 1f, 0f, source, source, Shader.TileMode.CLAMP))
            setFloatUniform("size", 128f, 44f)
            setFloatUniform("offset", 0f, 0f)
            setFloatUniform("cornerRadii", 22f, 22f, 22f, 22f)
            setFloatUniform("refractionHeight", 16f)
            setFloatUniform("refractionAmount", -25f)
            setFloatUniform("depthEffect", 1f)
            setFloatUniform("chromaticAberration", .58f)
            setColorUniform("chromeTint", tint.copy(alpha = optics.baseAlpha).toArgb())
            setFloatUniform("chromeOptics", if (light) 1f else 0f, optics.groundLuma, 2.4f)
        }
        // Compose also supplies a recording canvas for this material. Android forbids drawing
        // RuntimeShader to a plain bitmap's software canvas, even when the shader itself is valid.
        val node = RenderNode("Chrome glass proof").apply { setPosition(0, 0, 128, 44) }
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
            return try { bitmap.getPixel(64, y) } finally { bitmap.recycle() }
        } finally { frame.recycle() }
    }
}
