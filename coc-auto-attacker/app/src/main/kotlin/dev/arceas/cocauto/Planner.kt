package dev.arceas.cocauto

import kotlin.math.abs
import kotlin.math.hypot

class Plan(val entry: Pt, val line: List<Pt>, val core: Pt, val label: String)

/** Picks the entry side with the thinnest building density and lays out a drop line along the base edge. */
object Planner {
    private class Cand(val name: String, val ux: Float, val uy: Float, val p: Pt, val dens: Float)

    fun lerp(a: Pt, b: Pt, t: Float) = Pt(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    fun plan(b: Base, prefer: List<String> = emptyList()): Plan? {
        val cx = (b.l + b.r) / 2
        val cy = (b.t + b.b) / 2
        val hw = (b.r - b.l) / 2
        val hh = (b.b - b.t) / 2
        val dirs = listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f, 1f to 1f, 1f to -1f, -1f to 1f, -1f to -1f)
        val cands = ArrayList<Cand>()
        for ((ux, uy) in dirs) {
            val s = abs(ux) + abs(uy)
            var m = 1.14f
            var p: Pt? = null
            while (m >= 1.02f) {
                val q = Pt(cx + ux * (m / s) * hw, cy + uy * (m / s) * hh)
                if (b.deployable(q.x, q.y)) { p = q; break }
                m -= 0.04f
            }
            if (p == null) continue
            val inner = Pt(cx + ux * (0.65f / s) * hw, cy + uy * (0.65f / s) * hh)
            val d = b.meanDensity(inner.x, inner.y, 0.14f * b.f.fullW)
            val name = (if (uy < 0) "N" else if (uy > 0) "S" else "") + (if (ux > 0) "E" else if (ux < 0) "W" else "")
            cands.add(Cand(name, ux, uy, p, d))
        }
        if (cands.isEmpty()) return null
        cands.sortBy { it.dens }
        val best = prefer.firstNotNullOfOrNull { n -> cands.firstOrNull { it.name == n } } ?: cands[0]

        // Tangent along the isometric edge (diamond edge for sides, axis-perpendicular for tips).
        val (tx0, ty0) = when {
            best.ux != 0f && best.uy != 0f -> (best.ux * hw) to (-best.uy * hh)
            best.ux != 0f -> 0f to 1f
            else -> 1f to 0f
        }
        val len = hypot(tx0, ty0).coerceAtLeast(1f)
        val tx = tx0 / len
        val ty = ty0 / len
        val spacing = 0.022f * b.f.fullW
        val line = ArrayList<Pt>()
        for (k in listOf(0, 1, -1, 2, -2, 3, -3)) {
            val q = Pt(best.p.x + tx * k * spacing, best.p.y + ty * k * spacing)
            if (b.deployable(q.x, q.y)) line.add(q)
        }
        if (line.isEmpty()) line.add(best.p)
        return Plan(best.p, line, Pt(b.cx, b.cy), "${best.name} side (density ${"%.2f".format(best.dens)})")
    }
}
