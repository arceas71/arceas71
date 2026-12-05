package dev.arceas.cocauto

/** Account data read from the screenshots you sent. Edit here if your army changes. */
object Profile {
    const val CAPACITY = 320          // "320/320" on the My Army screen
    const val OWN_SPELLS = 11         // "11/11": one spell card with 11 spells
    const val MAX_BATTLE_SECONDS = 200f

    // War target: "8. Mochachos" (war map, fractions of the 1600x720 screen). Town Hall sits on the south tip.
    const val WAR_SWORDS_X = .072f; const val WAR_SWORDS_Y = .64f      // home screen, crossed-swords button
    const val TARGET_X = .778f; const val TARGET_Y = .52f              // Mochachos on the war map
    const val POPUP_ATTACK_X = .6075f; const val POPUP_ATTACK_Y = .757f
    const val CONFIRM_OK_X = .586f; const val CONFIRM_OK_Y = .642f
    const val ARMY_ATTACK_X = .816f; const val ARMY_ATTACK_Y = .90f
    val ENTRY_PREFERENCE = listOf("S", "SW", "SE")                     // enter at the Town Hall tip, then its flanks

    /** Housing space per troop (read from the Elixir Troops grid). */
    val housing = mapOf(
        "BARBARIAN" to 1, "ARCHER" to 1, "GIANT" to 5, "GOBLIN" to 1, "WALL_BREAKER" to 2,
        "BALLOON" to 5, "WIZARD" to 4, "HEALER" to 14, "DRAGON" to 20, "PEKKA" to 25,
        "BABY_DRAGON" to 10, "MINER" to 6, "ELECTRO_DRAGON" to 30
    )

    /** Troop levels read from the profile screen (the last three are the least certain). */
    val levels = mapOf(
        "BARBARIAN" to 10, "ARCHER" to 11, "GIANT" to 10, "GOBLIN" to 8, "WALL_BREAKER" to 9,
        "BALLOON" to 8, "WIZARD" to 10, "HEALER" to 8, "DRAGON" to 10, "PEKKA" to 8,
        "BABY_DRAGON" to 5, "MINER" to 6, "ELECTRO_DRAGON" to 5
    )
}

/** troops are listed in the order they appear on the troop bar (left to right). */
data class Recipe(val name: String, val troops: List<Pair<String, Int>>)

object ArmySelector {
    private val recipes = listOf(
        Recipe("Dragon + Healer", listOf("HEALER" to 4, "DRAGON" to 13, "WIZARD" to 1)),
        Recipe("Electro Dragon + Healer", listOf("HEALER" to 1, "ELECTRO_DRAGON" to 10, "WIZARD" to 1)),
        Recipe("Baby Dragon mass", listOf("WIZARD" to 2, "BABY_DRAGON" to 31))
    )

    val mainRoles = setOf("DRAGON", "ELECTRO_DRAGON", "BABY_DRAGON")

    private fun housing(r: Recipe) = r.troops.sumOf { (Profile.housing[it.first] ?: 9999) * it.second }

    /** score = housing-weighted average troop level, scaled by how full the camps are. */
    private fun score(r: Recipe): Double? {
        val hs = housing(r)
        if (hs > Profile.CAPACITY) return null
        var weighted = 0.0
        for ((t, n) in r.troops) {
            val lvl = Profile.levels[t] ?: return null      // troop not unlocked
            weighted += lvl * (Profile.housing[t] ?: 0) * n
        }
        return (weighted / hs) * hs / Profile.CAPACITY
    }

    fun select(): Recipe =
        recipes.mapNotNull { r -> score(r)?.let { r to it } }.maxByOrNull { it.second }?.first ?: recipes[0]
}
