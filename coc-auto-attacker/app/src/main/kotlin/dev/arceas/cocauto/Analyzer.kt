package dev.arceas.cocauto

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class Screen { HOME, WAR_MAP, WAR_POPUP, CONFIRM, WAR_PREVIEW, ARMY_PANEL, SCOUT, BATTLE, UNKNOWN }

data class Pt(val x: Float, val y: Float)
data class Card(val group: Int, val cx: Float, val cy: Float)

/** A screenshot downscaled to 640 px wide, with HSV precomputed. All thresholds were calibrated on 1600x720 screenshots. */
class Frame(src: Bitmap) {
    val fullW = src.width
    val fullH = src.height
    val w = 640
    val h = max(1, (fullH * 640f / fullW).toInt())
    val scale = fullW / 640f
    val rgb = IntArray(w * h)
    private val hue = FloatArray(w * h)
    private val sat = FloatArray(w * h)
    private val vv = FloatArray(w * h)

    init {
        val s = Bitmap.createScaledBitmap(src, w, h, true)
        s.getPixels(rgb, 0, w, 0, 0, w, h)
        if (s !== src) s.recycle()
        val t = FloatArray(3)
        for (i in rgb.indices) {
            Color.colorToHSV(rgb[i], t)
            hue[i] = t[0]; sat[i] = t[1]; vv[i] = t[2]
        }
    }

    fun orange(i: Int) = hue[i] in 18f..55f && sat[i] > .62f && vv[i] > .80f
    fun green(i: Int) = hue[i] in 75f..130f && sat[i] > .50f && vv[i] > .60f
    fun sand(i: Int) = hue[i] in 25f..50f && sat[i] > .25f && sat[i] < .65f && vv[i] > .65f
    fun red(i: Int) = (hue[i] <= 10f || hue[i] >= 350f) && sat[i] > .65f && vv[i] > .55f
    fun isGrass(i: Int) = hue[i] in 65f..150f && sat[i] > .28f && vv[i] > .30f
    fun bright(i: Int) = vv[i] > .45f
    fun cardBlue(i: Int) = hue[i] in 190f..300f && sat[i] > .30f && vv[i] > .45f
    fun beige(i: Int) = hue[i] in 15f..50f && sat[i] > .08f && sat[i] < .45f && vv[i] > .55f && vv[i] < .90f

    fun frac(fx0: Float, fy0: Float, fx1: Float, fy1: Float, pred: (Int) -> Boolean): Float {
        val x0 = (fx0 * w).toInt().coerceIn(0, w - 1)
        val x1 = (fx1 * w).toInt().coerceIn(x0 + 1, w)
        val y0 = (fy0 * h).toInt().coerceIn(0, h - 1)
        val y1 = (fy1 * h).toInt().coerceIn(y0 + 1, h)
        var c = 0
        for (y in y0 until y1) for (x in x0 until x1) if (pred(y * w + x)) c++
        return c.toFloat() / ((x1 - x0) * (y1 - y0))
    }
}

/** Enemy base footprint, in full-resolution screen pixels. */
class Base(
    val f: Frame, val dens: Array<FloatArray>, val cell: Int,
    val l: Float, val t: Float, val r: Float, val b: Float,
    val cx: Float, val cy: Float, val mass: Float
) {
    fun densityAt(x: Float, y: Float): Float {
        val c = ((x / f.scale) / cell).toInt()
        val rr = ((y / f.scale) / cell).toInt()
        if (rr !in dens.indices || c !in dens[0].indices) return 0f
        return dens[rr][c]
    }

    fun meanDensity(x: Float, y: Float, radius: Float): Float {
        var sum = 0f
        var n = 0
        for (rr in dens.indices) for (c in dens[0].indices) {
            val px = (c + .5f) * cell * f.scale
            val py = (rr + .5f) * cell * f.scale
            val dx = px - x
            val dy = py - y
            if (dx * dx + dy * dy <= radius * radius) { sum += dens[rr][c]; n++ }
        }
        return if (n == 0) 1f else sum / n
    }

    /** A legal-looking drop spot: on grass, outside buildings, away from the HUD and the troop bar. */
    fun deployable(x: Float, y: Float): Boolean {
        val fx = x / f.fullW
        val fy = y / f.fullH
        if (fx < .05f || fx > .95f || fy < .15f || fy > .78f) return false
        if (Analyzer.masked(fx, fy)) return false
        val sx = (x / f.scale).toInt().coerceIn(0, f.w - 1)
        val sy = (y / f.scale).toInt().coerceIn(0, f.h - 1)
        if (!f.isGrass(sy * f.w + sx)) return false
        return densityAt(x, y) < .25f
    }
}

object Analyzer {

    fun classify(f: Frame): Screen {
        // war navigation screens (calibrated on 1600x720 screenshots)
        if (f.frac(.53f, .60f, .64f, .70f, f::green) > .30f && f.frac(.35f, .60f, .46f, .70f, f::orange) > .08f) return Screen.CONFIRM
        if (f.frac(.57f, .74f, .645f, .78f, f::orange) > .30f && f.frac(.575f, .85f, .64f, .89f, f::green) > .12f &&
            f.frac(.05f, .20f, .95f, .80f, f::sand) > .35f
        ) return Screen.WAR_POPUP
        if (f.frac(.87f, .055f, .897f, .113f, f::red) > .25f && f.frac(.76f, .88f, .87f, .93f, f::green) > .15f) return Screen.ARMY_PANEL
        val next = f.frac(.84f, .64f, .965f, .77f, f::orange)
        val endRed = f.frac(.045f, .71f, .13f, .775f, f::red)
        val bar = f.frac(.10f, .85f, .90f, .96f, f::cardBlue)
        if (next > .25f && endRed > .20f) return Screen.SCOUT
        if (endRed > .20f && bar > .15f) return Screen.BATTLE
        if (f.frac(.45f, .855f, .55f, .92f, f::orange) > .30f) return Screen.WAR_PREVIEW
        if (f.frac(.87f, .055f, .897f, .113f, f::red) > .25f &&
            f.frac(.745f, .885f, .795f, .93f, f::beige) > .35f
        ) return Screen.ARMY_PANEL
        if (f.frac(.045f, .82f, .115f, .96f, f::orange) > .35f) return Screen.HOME
        if (f.frac(.05f, .20f, .95f, .80f, f::sand) > .45f) return Screen.WAR_MAP
        return Screen.UNKNOWN
    }

    /** Cards are bright blocks separated by dark gaps; groups are separated by wider gaps. Cards in a group are evenly spaced. */
    fun detectCards(f: Frame): List<Card> {
        val y0 = (f.h * .85f).toInt()
        val y1 = (f.h * .96f).toInt()
        val low = BooleanArray(f.w) { x ->
            var c = 0
            for (y in y0 until y1) if (f.bright(y * f.w + x)) c++
            c.toFloat() / (y1 - y0) < .2f
        }
        val segs = ArrayList<IntArray>()
        var x = 0
        while (x < f.w) {
            if (low[x]) { x++; continue }
            val start = x
            var last = x
            var gapRun = 0
            while (x < f.w) {
                if (low[x]) { gapRun++; if (gapRun >= 5) break } else { gapRun = 0; last = x }
                x++
            }
            segs.add(intArrayOf(start, last))
            x = last + 1
        }
        val pitch = .0615f * f.w
        val gap = .005f * f.w
        val out = ArrayList<Card>()
        var g = 0
        for (s in segs) {
            val wd = (s[1] - s[0] + 1).toFloat()
            if (wd < .04f * f.w) continue
            val n = max(1, ((wd + gap) / pitch).roundToInt())
            val step = (wd + gap) / n
            for (i in 0 until n) {
                val cx = s[0] + i * step + (step - gap) / 2f
                out.add(Card(g, cx * f.scale, .90f * f.fullH))
            }
            g++
        }
        return out
    }

    /** Fractions that are covered by the HUD / buttons in scout and battle screens. */
    fun masked(fx: Float, fy: Float): Boolean =
        fy < .12f || fy > .80f ||
            (fx < .17f && fy < .32f) || (fx > .78f && fy < .26f) ||
            (fx > .83f && fy > .62f) || (fx < .14f && fy > .69f)

    fun analyzeBase(f: Frame): Base? {
        val cell = 16
        val rows = f.h / cell
        val cols = f.w / cell
        val dens = Array(rows) { FloatArray(cols) }
        for (r in 0 until rows) for (c in 0 until cols) {
            var n = 0
            var non = 0
            for (y in r * cell until (r + 1) * cell) for (x in c * cell until (c + 1) * cell) {
                if (masked(x / f.w.toFloat(), y / f.h.toFloat())) continue
                n++
                if (!f.isGrass(y * f.w + x)) non++
            }
            dens[r][c] = if (n < cell * cell / 2) 0f else non.toFloat() / n
        }
        val seen = Array(rows) { BooleanArray(cols) }
        var best: List<IntArray>? = null
        var bestMass = 0f
        for (r in 0 until rows) for (c in 0 until cols) {
            if (dens[r][c] < .42f || seen[r][c]) continue
            val comp = ArrayList<IntArray>()
            val stack = ArrayDeque<IntArray>()
            stack.addLast(intArrayOf(r, c)); seen[r][c] = true
            while (stack.isNotEmpty()) {
                val p = stack.removeLast()
                comp.add(p)
                for (dr in -1..1) for (dc in -1..1) {
                    val nr = p[0] + dr
                    val nc = p[1] + dc
                    if (nr in 0 until rows && nc in 0 until cols && !seen[nr][nc] && dens[nr][nc] >= .42f) {
                        seen[nr][nc] = true
                        stack.addLast(intArrayOf(nr, nc))
                    }
                }
            }
            val mass = comp.sumOf { dens[it[0]][it[1]].toDouble() }.toFloat()
            if (mass > bestMass) { bestMass = mass; best = comp }
        }
        val comp = best ?: return null
        if (bestMass < 40f) return null
        val sc = f.scale
        val minC = comp.minOf { it[1] }
        val maxC = comp.maxOf { it[1] }
        val minR = comp.minOf { it[0] }
        val maxR = comp.maxOf { it[0] }
        var sx = 0.0
        var sy = 0.0
        for (p in comp) {
            val d = dens[p[0]][p[1]]
            sx += d * (p[1] + .5) * cell * sc
            sy += d * (p[0] + .5) * cell * sc
        }
        return Base(
            f, dens, cell,
            minC * cell * sc, minR * cell * sc, (maxC + 1) * cell * sc, (maxR + 1) * cell * sc,
            (sx / bestMass).toFloat(), (sy / bestMass).toFloat(), bestMass
        )
    }

    /** Fraction of sampled pixels inside the base box that changed noticeably between two frames. */
    fun motion(a: Frame, b: Frame, base: Base): Float {
        if (a.w != b.w || a.h != b.h) return 1f
        val x0 = (base.l / b.scale).toInt().coerceIn(0, b.w - 1)
        val x1 = (base.r / b.scale).toInt().coerceIn(x0 + 1, b.w)
        val y0 = (base.t / b.scale).toInt().coerceIn(0, b.h - 1)
        val y1 = (base.b / b.scale).toInt().coerceIn(y0 + 1, b.h)
        var n = 0
        var ch = 0
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val p = a.rgb[y * a.w + x]
                val q = b.rgb[y * b.w + x]
                val d = abs(Color.red(p) - Color.red(q)) + abs(Color.green(p) - Color.green(q)) + abs(Color.blue(p) - Color.blue(q))
                n++
                if (d > 90) ch++
                x += 3
            }
            y += 3
        }
        return if (n == 0) 0f else ch.toFloat() / n
    }

    /** Centre (full-res px) of a large orange button inside the given fractional box, or null. */
    fun findOrangeBlob(f: Frame, fx0: Float, fy0: Float, fx1: Float, fy1: Float): Pt? {
        val x0 = (fx0 * f.w).toInt()
        val x1 = (fx1 * f.w).toInt().coerceAtMost(f.w)
        val y0 = (fy0 * f.h).toInt()
        val y1 = (fy1 * f.h).toInt().coerceAtMost(f.h)
        var n = 0
        var sx = 0L
        var sy = 0L
        for (y in y0 until y1) for (x in x0 until x1) if (f.orange(y * f.w + x)) { n++; sx += x; sy += y }
        val area = (x1 - x0) * (y1 - y0)
        if (area <= 0 || n.toFloat() / area < .06f) return null
        return Pt(sx.toFloat() / n * f.scale, sy.toFloat() / n * f.scale)
    }
}
