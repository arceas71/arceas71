package dev.arceas.cocauto

class Slot(val id: String, var cx: Float, var cy: Float)

/**
 * Maps the cards on the troop bar to roles. Bar layout (seen in your screenshot):
 * troops | Clan Castle | heroes | spells | CC spells. Cards disappear when exhausted, which
 * shifts the rest, so [reconcile] is called after every batch of drops.
 */
class CardMap private constructor(private val slots: MutableList<Slot>) {
    var lost = false
        private set

    fun get(id: String): Slot? = slots.firstOrNull { it.id == id }
    fun ids(prefix: String): List<String> = slots.filter { it.id.startsWith(prefix) }.map { it.id }

    fun reconcile(cards: List<Card>, exhausted: String?) {
        if (lost) return
        if (cards.size == slots.size) { sync(cards); return }
        if (exhausted != null && cards.size == slots.size - 1 && slots.any { it.id == exhausted }) {
            slots.removeAll { it.id == exhausted }
            sync(cards)
            return
        }
        lost = true
    }

    private fun sync(cards: List<Card>) {
        for (i in slots.indices) { slots[i].cx = cards[i].cx; slots[i].cy = cards[i].cy }
    }

    companion object {
        fun build(cards: List<Card>, recipe: Recipe): CardMap? {
            val groups = cards.groupBy { it.group }.toSortedMap().values.toList()
            if (groups.size < 2) return null
            val troops = groups[0]
            val hasCc = groups.size >= 3 && groups[1].size == 1
            val rest = groups.drop(if (hasCc) 2 else 1)
            val heroes = rest.getOrNull(0) ?: return null
            val spells = rest.getOrNull(1)
            val ccSpells = rest.getOrNull(2)

            val slots = ArrayList<Slot>()
            val roles = recipe.troops.map { it.first }
            troops.forEachIndexed { i, c ->
                val ri = i - (troops.size - roles.size)
                slots.add(Slot(if (ri >= 0) roles[ri] else "EXTRA$i", c.cx, c.cy))
            }
            if (hasCc) slots.add(Slot("CC", groups[1][0].cx, groups[1][0].cy))
            heroes.forEachIndexed { i, c -> slots.add(Slot("HERO${i + 1}", c.cx, c.cy)) }
            spells?.forEachIndexed { i, c -> slots.add(Slot(if (i == 0) "SPELL" else "SPELLX$i", c.cx, c.cy)) }
            ccSpells?.forEachIndexed { i, c -> slots.add(Slot("CCSPELL${i + 1}", c.cx, c.cy)) }
            return CardMap(slots)
        }
    }
}
