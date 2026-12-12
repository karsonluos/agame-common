package com.robining.games.sportcore

/** A stable action ID and its separator after filtering unavailable actions. */
public data class SportMenuSlot(public val id: String, public val dividerBefore: Boolean)

/** A menu owns order and grouping only. Hosts keep resources, guards and navigation. */
public class SportMenu(groups: List<List<String>>) {
    private val sections = groups.map { it.toList() }

    init {
        require(sections.isNotEmpty() && sections.none { it.isEmpty() }) { "Empty menu or section" }
        val ids = sections.flatten()
        require(ids.all { it.isNotBlank() && it.trim() == it } && ids.toSet().size == ids.size) {
            "Invalid or duplicate menu action"
        }
    }

    /** Null means all registered actions. An empty collection means no available actions. */
    public fun resolve(available: Collection<String>? = null): List<SportMenuSlot> = buildList {
        for (section in sections) {
            var first = true
            for (id in section) {
                if (available != null && id !in available) continue
                add(SportMenuSlot(id, first && isNotEmpty()))
                first = false
            }
        }
    }
}
