package com.hejitech.kiln.core.look

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Origami's colours as Android's system palette (decision #49): the five tonal ramps
 * (`system_accent1_0` … `system_neutral2_1000`) and Android 14's light/dark tokens
 * (`system_primary_light` …), so SystemUI and Settings draw in the same paper, ink and coral as
 * Origami. A tone is CIELAB lightness (0 black … 100 white), close enough to Material's HCT tone
 * that the ramps keep Material's contrast. Pure: the app registers the result as an overlay.
 */
object SystemPalette {
    /** A hue (CIELAB degrees) and how colourful the ramp is. */
    data class Ramp(val hue: Double, val chroma: Double)

    /** Origami's contemporary architectural palette: signal vermilion (#FF4526) and neutral zinc-slate (#52525B). */
    val CORAL = Ramp(hueOf(0xFF4526), 62.0)
    val BLUE = Ramp(hueOf(0x52525B), 6.0)

    val ramps: Map<String, Ramp> = mapOf(
        "accent1" to CORAL,                         // primary: switches, sliders, active tiles
        "accent2" to CORAL.copy(chroma = 16.0),     // secondary: quieter signal accent
        "accent3" to Ramp(hueOf(0x2563EB), 42.0),   // tertiary: cobalt accent
        "neutral1" to BLUE.copy(chroma = 2.0),      // studio alabaster & obsidian carbon
        "neutral2" to BLUE.copy(chroma = 4.0),      // hairlines, folds, outlines
    )

    /** Android's ramp steps and the tone each is. */
    val STEPS = listOf(0 to 100.0, 10 to 99.0, 50 to 95.0, 100 to 90.0, 200 to 80.0, 300 to 70.0, 400 to 60.0,
        500 to 50.0, 600 to 40.0, 700 to 30.0, 800 to 20.0, 900 to 10.0, 1000 to 0.0)

    /** Material 3's tokens: name → (ramp, light tone, dark tone). Android names them `system_<name>_light|dark`. */
    val TOKENS: Map<String, Triple<String, Double, Double>> = mapOf(
        "primary" to Triple("accent1", 40.0, 80.0), "on_primary" to Triple("accent1", 100.0, 20.0),
        "primary_container" to Triple("accent1", 90.0, 30.0), "on_primary_container" to Triple("accent1", 10.0, 90.0),
        "secondary" to Triple("accent2", 40.0, 80.0), "on_secondary" to Triple("accent2", 100.0, 20.0),
        "secondary_container" to Triple("accent2", 90.0, 30.0), "on_secondary_container" to Triple("accent2", 10.0, 90.0),
        "tertiary" to Triple("accent3", 40.0, 80.0), "on_tertiary" to Triple("accent3", 100.0, 20.0),
        "tertiary_container" to Triple("accent3", 90.0, 30.0), "on_tertiary_container" to Triple("accent3", 10.0, 90.0),
        "background" to Triple("neutral1", 96.0, 10.0), "on_background" to Triple("neutral1", 12.0, 92.0),
        "surface" to Triple("neutral1", 96.0, 10.0), "on_surface" to Triple("neutral1", 12.0, 92.0),
        "surface_variant" to Triple("neutral2", 90.0, 30.0), "on_surface_variant" to Triple("neutral2", 35.0, 75.0),
        "surface_container_lowest" to Triple("neutral1", 100.0, 6.0), "surface_container_low" to Triple("neutral1", 97.0, 13.0),
        "surface_container" to Triple("neutral1", 94.0, 15.0), "surface_container_high" to Triple("neutral1", 92.0, 19.0),
        "surface_container_highest" to Triple("neutral1", 89.0, 23.0), "surface_bright" to Triple("neutral1", 98.0, 25.0),
        "surface_dim" to Triple("neutral1", 87.0, 8.0), "inverse_surface" to Triple("neutral1", 20.0, 90.0),
        "inverse_on_surface" to Triple("neutral1", 95.0, 20.0), "inverse_primary" to Triple("accent1", 80.0, 40.0),
        "outline" to Triple("neutral2", 50.0, 60.0), "outline_variant" to Triple("neutral2", 82.0, 30.0),
        "surface_tint" to Triple("accent1", 40.0, 80.0),
    )

    /** Every colour to overlay: resource name (in package `android`) → ARGB. */
    fun colors(): Map<String, Int> = buildMap {
        ramps.forEach { (name, r) -> STEPS.forEach { (step, tone) -> put("system_${name}_$step", color(r, tone)) } }
        TOKENS.forEach { (name, t) ->
            val r = ramps.getValue(t.first)
            put("system_${name}_light", color(r, t.second))
            put("system_${name}_dark", color(r, t.third))
        }
    }

    /** The most colourful in-gamut sRGB colour with this hue and lightness, up to the ramp's chroma. */
    fun color(r: Ramp, tone: Double): Int {
        if (tone >= 100.0) return 0xFFFFFFFF.toInt()
        if (tone <= 0.0) return 0xFF000000.toInt()
        var lo = 0.0; var hi = r.chroma
        var best = lchToRgb(tone, 0.0, r.hue)!!
        lchToRgb(tone, hi, r.hue)?.let { return argb(it) }
        repeat(20) {
            val mid = (lo + hi) / 2
            val c = lchToRgb(tone, mid, r.hue)
            if (c != null) { best = c; lo = mid } else hi = mid
        }
        return argb(best)
    }

    /** CIELAB lightness of a colour, for tests. */
    fun toneOf(rgb: Int): Double = labOf(rgb)[0]

    fun hueOf(rgb: Int): Double { val (_, a, b) = labOf(rgb); return (Math.toDegrees(atan2(b, a)) + 360) % 360 }
    fun chromaOf(rgb: Int): Double { val (_, a, b) = labOf(rgb); return sqrt(a * a + b * b) }

    // --- CIELAB (D65) <-> sRGB ---

    private fun argb(c: DoubleArray) = (0xFF shl 24) or (ch(c[0]) shl 16) or (ch(c[1]) shl 8) or ch(c[2])
    private fun ch(v: Double) = (v * 255).roundToInt().coerceIn(0, 255)

    private fun lchToRgb(l: Double, c: Double, h: Double): DoubleArray? {
        val a = c * cos(Math.toRadians(h)); val b = c * sin(Math.toRadians(h))
        val fy = (l + 16) / 116; val fx = fy + a / 500; val fz = fy - b / 200
        fun inv(t: Double) = if (t > 6.0 / 29) t * t * t else 3 * (6.0 / 29).pow(2) * (t - 4.0 / 29)
        val x = 0.95047 * inv(fx); val y = inv(fy); val z = 1.08883 * inv(fz)
        val lin = doubleArrayOf(
            3.2404542 * x - 1.5371385 * y - 0.4985314 * z,
            -0.9692660 * x + 1.8760108 * y + 0.0415560 * z,
            0.0556434 * x - 0.2040259 * y + 1.0572252 * z,
        )
        if (lin.any { it < -1e-4 || it > 1 + 1e-4 }) return null
        return DoubleArray(3) { val v = lin[it].coerceIn(0.0, 1.0); if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055 }
    }

    private fun labOf(rgb: Int): DoubleArray {
        fun lin(v: Int): Double { val s = v / 255.0; return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        val r = lin(rgb shr 16 and 255); val g = lin(rgb shr 8 and 255); val b = lin(rgb and 255)
        val x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047
        val y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b
        val z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883
        fun f(t: Double) = if (t > (6.0 / 29).pow(3)) cbrt(t) else t / (3 * (6.0 / 29).pow(2)) + 4.0 / 29
        return doubleArrayOf(116 * f(y) - 16, 500 * (f(x) - f(y)), 200 * (f(y) - f(z)))
    }
}
