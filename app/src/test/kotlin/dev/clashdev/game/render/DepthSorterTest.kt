package dev.clashdev.game.render

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DepthSorterTest {
    @Test
    fun `buildings use front corner key and break ties cleanly by category rank then entity_id`() {
        // Building 4x4 at (10, 10) -> front corner = (10+3)+(10+3) = 26
        val bKey = DepthSorter.buildingDepthKey(10f, 10f, 4, 4)
        assertEquals(26f, bKey, 0.001f)

        val items = mutableListOf(
            DepthSorter.Item(99, DepthSorter.RANK_MOBILE, 26f, "unit_99"),
            DepthSorter.Item(50, DepthSorter.RANK_CIVILIAN, 26f, "civ_50"),
            DepthSorter.Item(12, DepthSorter.RANK_BUILDING, 26f, "bld_12"),
            DepthSorter.Item(5, DepthSorter.RANK_MOBILE, 26f, "unit_5"),
            DepthSorter.Item(1, DepthSorter.RANK_MOBILE, 18.5f, "front_unit"),
        )
        DepthSorter.sortInPlace(items)

        assertEquals(listOf("front_unit", "bld_12", "civ_50", "unit_5", "unit_99"), items.map { it.payload })
    }
}
