package dev.arceas.cocauto

import android.os.SystemClock
import kotlin.math.min
import kotlin.math.roundToInt

private class StopSignal : RuntimeException()
private class Abort(msg: String) : RuntimeException(msg)

/**
 * One attack per Start press: war preview / army panel / scout screen -> deploy -> monitor -> Return Home.
 * Runs on its own thread; every wait checks the stop flag so STOP is near-instant.
 */
class BotEngine(private val svc: BotService) : Thread("coc-bot") {

    @Volatile private var stop = false
    fun requestStop() { stop = true }

    private val recipe = ArmySelector.select()
    private var offApp = 0

    override fun run() {
        try {
            mainLoop()
        } catch (_: StopSignal) {
            Bus.log("Stopped.")
        } catch (a: Abort) {
            Bus.log("Aborted: ${a.message}")
        } catch (t: Throwable) {
            Bus.log("Error: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            svc.onEngineFinished()
        }
    }

    // ---- helpers ----

    private fun check() { if (stop) throw StopSignal() }

    private fun pause(ms: Long) {
        var left = ms
        while (left > 0) { check(); val s = min(left, 50L); SystemClock.sleep(s); left -= s }
        check()
    }

    private fun tap(x: Float, y: Float) {
        check()
        if (!svc.tap(x, y)) {
            pause(300)
            if (!svc.tap(x, y)) throw Abort("tap rejected (is Clash of Clans in the foreground?)")
        }
    }

    private fun tap(p: Pt) = tap(p.x, p.y)

    private fun grab(): Frame? {
        check()
        val bmp = svc.capture()
        if (bmp == null) {
            offApp++
            if (offApp > 40) throw Abort("Clash of Clans is not in the foreground / screenshots failing")
            pause(350)
            return null
        }
        offApp = 0
        val f = Frame(bmp)
        bmp.recycle()
        return f
    }

    // ---- top-level flow ----

    private fun mainLoop() {
        Bus.log("Army recipe: ${recipe.name}")
        var unknownSince = 0L
        var warTaps = 0
        var armyTaps = 0
        while (true) {
            val f = grab() ?: continue
            val s = Analyzer.classify(f)
            if (s != Screen.UNKNOWN) unknownSince = 0L
            when (s) {
                Screen.WAR_PREVIEW -> {
                    if (++warTaps > 3) throw Abort("Attack! did not open the army screen")
                    Bus.log("War base -> Attack!")
                    tap(.50f * f.fullW, .885f * f.fullH)
                    pause(2000)
                }
                Screen.ARMY_PANEL -> {
                    if (++armyTaps > 3) throw Abort("Battle button did not start the attack")
                    Bus.log("Army screen -> Battle")
                    tap(.82f * f.fullW, .905f * f.fullH)
                    pause(3000)
                }
                Screen.SCOUT, Screen.BATTLE -> {
                    attack(f)
                    afterBattle()
                    Bus.log("Done.")
                    return
                }
                Screen.HOME -> throw Abort(
                    "Home screen. Open a base first (war map -> Attack!, or a scouted base). " +
                        "Home -> matchmaking navigation is not implemented."
                )
                Screen.UNKNOWN -> {
                    val now = SystemClock.elapsedRealtime()
                    if (unknownSince == 0L) unknownSince = now
                    if (now - unknownSince > 15_000) throw Abort("unrecognised screen for 15 s (I never tap unknown screens)")
                    pause(500)
                }
            }
        }
    }

    // ---- the attack ----

    private fun pick(map: CardMap, id: String): Boolean {
        val s = map.get(id) ?: return false
        tap(s.cx, s.cy)
        pause(140)
        return true
    }

    private fun refresh(map: CardMap, exhausted: String?) {
        repeat(3) {
            val f = grab() ?: return@repeat
            val s = Analyzer.classify(f)
            if (s == Screen.BATTLE || s == Screen.SCOUT) {
                map.reconcile(Analyzer.detectCards(f), exhausted)
                return
            }
        }
    }

    /** Drops [count] units of card [id] in batches of 3, re-reading the bar between batches. */
    private fun deploy(map: CardMap, id: String, count: Int, pts: List<Pt>) {
        var left = count
        var i = 0
        while (left > 0 && !map.lost && map.get(id) != null) {
            if (!pick(map, id)) return
            val n = min(3, left)
            repeat(n) {
                tap(pts[i % pts.size])
                i++
                pause(110)
            }
            left -= n
            refresh(map, id)
        }
        if (map.lost) Bus.log("Troop-bar mapping lost; deployment halted.")
    }

    private fun attack(first: Frame) {
        val base = Analyzer.analyzeBase(first) ?: throw Abort("could not find the enemy base on screen")
        val cards = Analyzer.detectCards(first)
        val map = CardMap.build(cards, recipe) ?: throw Abort("unsupported troop-bar layout (${cards.size} cards)")
        val plan = Planner.plan(base) ?: throw Abort("no valid deployment spot found")
        Bus.log("Base box ${base.l.toInt()},${base.t.toInt()}-${base.r.toInt()},${base.b.toInt()}; entry ${plan.label}; ${cards.size} cards")

        val t0 = SystemClock.elapsedRealtime()
        fun elapsed() = (SystemClock.elapsedRealtime() - t0) / 1000f

        // 1. Clan Castle + heroes at the entry
        Bus.log("Deploying Clan Castle + heroes")
        if (map.get("CC") != null && pick(map, "CC")) { tap(plan.line[0]); refresh(map, "CC") }
        map.ids("HERO").forEachIndexed { i, id ->
            if (pick(map, id)) { tap(plan.line[i % plan.line.size]); pause(200) }
        }

        // 2. Main troops (dragons) in two waves, then healers, then the rest
        val main = recipe.troops.filter { it.first in ArmySelector.mainRoles }
        val support = recipe.troops.filter { it.first == "HEALER" }
        val rest = recipe.troops.filter { it.first !in ArmySelector.mainRoles && it.first != "HEALER" }
        Bus.log("Deploying troops")
        for ((id, n) in main) {
            val a = (n * 0.55f).roundToInt().coerceIn(1, n)
            deploy(map, id, a, plan.line)
            pause(2500)
            deploy(map, id, n - a, plan.line)
        }
        pause(1500)
        for ((id, n) in support) deploy(map, id, n, plan.line)
        for ((id, n) in rest) deploy(map, id, n, plan.line)

        // 3. Monitor: hero abilities, spell walk-in, stall handling
        Bus.log("Monitoring battle")
        var prev = first
        var still = 0
        var spells = 0
        var lastSpell = 0f
        var abilities = false
        var ccDone = false
        var notBattle = 0
        var core = plan.core
        while (true) {
            pause(900)
            val f = grab() ?: continue
            if (Analyzer.classify(f) != Screen.BATTLE) {
                if (++notBattle >= 3) break
                continue
            }
            notBattle = 0
            val e = elapsed()
            if (e > Profile.MAX_BATTLE_SECONDS) { Bus.log("Time limit reached."); break }

            Analyzer.analyzeBase(f)?.let { core = Pt(it.cx, it.cy) }       // follow the remaining mass
            val m = Analyzer.motion(prev, f, base)
            prev = f
            still = if (m < 0.012f) still + 1 else 0

            if (!abilities && e >= 8f && !map.lost) {
                abilities = true
                Bus.log("Hero abilities")
                for (id in map.ids("HERO")) pick(map, id)
            }

            if (!map.lost && spells < Profile.OWN_SPELLS && map.get("SPELL") != null && e >= 11f && e - lastSpell >= 1.2f) {
                val t = min(0.30f + 0.08f * spells, 1f)
                val p = Planner.lerp(plan.entry, core, t)
                if (pick(map, "SPELL")) {
                    tap(p)
                    spells++
                    lastSpell = e
                    if (spells % 2 == 0 || spells >= Profile.OWN_SPELLS) refresh(map, "SPELL")
                }
            }

            if (!ccDone && !map.lost && (still >= 3 || e >= 40f)) {
                ccDone = true
                Bus.log("Clan Castle spells")
                for (id in map.ids("CCSPELL")) {
                    if (pick(map, id)) { tap(core); pause(250) }
                }
            }
        }
        Bus.log("Battle ended (spells dropped: $spells).")
    }

    private fun afterBattle() {
        Bus.log("Waiting for result screen")
        val deadline = SystemClock.elapsedRealtime() + 40_000
        var hits = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            val f = grab() ?: continue
            val s = Analyzer.classify(f)
            if (s == Screen.BATTLE || s == Screen.SCOUT) { pause(800); continue }
            val b = Analyzer.findOrangeBlob(f, .30f, .76f, .70f, .97f)
            if (b != null && ++hits >= 2) {
                Bus.log("Return Home")
                tap(b)
                pause(2500)
                return
            }
            pause(700)
        }
        Bus.log("Could not find Return Home; tap it yourself.")
    }
}
