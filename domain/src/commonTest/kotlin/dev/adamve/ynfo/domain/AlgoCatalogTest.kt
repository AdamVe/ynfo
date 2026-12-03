package dev.adamve.ynfo.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlgoCatalogTest {
    private fun option(name: String): AlgoOption = AlgoCatalog.options.first { it.name == name }

    @Test
    fun togglingOnAddsCanonicalName() {
        val rules = WeaknessRules(weakCurves = emptyList())
        val toggled = rules.toggleAlgo(option("ED25519"))
        assertEquals(listOf("ED25519"), toggled.weakCurves)
        assertTrue(toggled.isCurveWeak("ED25519"))
        assertTrue(toggled.isAlgoSelected(option("ED25519")))
    }

    @Test
    fun togglingOffRemovesCanonicalNameAndAliases() {
        val p256 = option("P-256")
        val rules = WeaknessRules() // defaults carry P-256 plus its aliases
        assertTrue(rules.isAlgoSelected(p256))
        val toggled = rules.toggleAlgo(p256)
        assertFalse(toggled.isAlgoSelected(p256))
        assertFalse(toggled.isCurveWeak("P-256"))
        assertFalse(toggled.isCurveWeak("SECP256R1"))
        assertFalse(toggled.isCurveWeak("PRIME256V1"))
        // untouched defaults stay weak
        assertTrue(toggled.isCurveWeak("SECP256K1"))
    }

    @Test
    fun selectionIsCaseInsensitive() {
        assertTrue(WeaknessRules(weakCurves = listOf("ed25519")).isAlgoSelected(option("ED25519")))
    }

    @Test
    fun pickerSurfacesUnknownWeakCurvesAsExtraOptions() {
        val rules = WeaknessRules(weakCurves = listOf("P-256", "P386"))
        val options = rules.pickerOptions()
        val extra = options.filter { it.group == AlgoCatalog.OTHER_GROUP }
        assertEquals(listOf("P386"), extra.map { it.name })
        val removed = rules.toggleAlgo(extra[0])
        assertFalse(removed.isAlgoSelected(extra[0]))
        assertEquals(listOf("P-256"), removed.weakCurves)
    }

    @Test
    fun catalogNamesAreUniqueAcrossEntriesAndAliases() {
        val names = AlgoCatalog.options.flatMap { it.allNames.map { n -> n.lowercase() } }
        assertEquals(names.size, names.distinct().size)
    }
}
