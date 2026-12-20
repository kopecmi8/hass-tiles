package io.github.kopecmi8.hasstiles.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IconCatalogTest {

    // The real icon set the app ships, so names and aliases are the ones users will search.
    private val dir = File("src/main/assets/mdi")
    private val names = File(dir, "codepoints.txt").readLines().map { it.substringBefore(' ') }
    private val aliases = File(dir, "aliases.txt").readLines().associate { line ->
        line.split(' ').let { it.first() to it.drop(1) }
    }
    private val catalog = IconCatalog(names, aliases)

    private fun top(query: String, n: Int = 5) = catalog.search(query).take(n)

    @Test
    fun `an exact name comes first`() {
        assertEquals("sofa", top("sofa").first())
        assertEquals("lightbulb", top("lightbulb").first())
    }

    @Test
    fun `the mdi prefix, case and spaces don't matter`() {
        assertEquals("ceiling-light", top("mdi:Ceiling Light").first())
        assertEquals("ceiling-light", top(" mdi:ceiling-light ").first())
        assertEquals("ceiling-light", top("  ceiling_light ").first())
    }

    @Test
    fun `aliases find icons by other names`() {
        assertTrue(top("couch").contains("sofa"))
    }

    @Test
    fun `Czech and English everyday words find icons, diacritics or not`() {
        assertTrue(top("světlo").contains("lightbulb"))
        assertTrue(top("svetlo").contains("lightbulb"))
        assertTrue(top("kuchyň").contains("stove"))
        assertTrue(top("žaluzie").contains("blinds"))
    }

    @Test
    fun `all words of a query must match, in any order`() {
        assertEquals("ceiling-light", top("light ceiling").first())
        assertTrue(top("lamp desk").contains("desk-lamp"))
    }

    @Test
    fun `a blank query finds nothing, an unknown word nothing either`() {
        assertEquals(emptyList<String>(), catalog.search("  "))
        assertEquals(emptyList<String>(), catalog.search("qqxqzz"))
        // Separators alone are no words, not a match for every hyphenated name.
        assertEquals(emptyList<String>(), catalog.search("-"))
        assertEquals(emptyList<String>(), catalog.search(" _ "))
    }

    @Test
    fun `every suggested icon is in the font`() {
        val missing = IconSuggestions.all - names.toSet()
        assertEquals(emptySet<String>(), missing)
    }

    @Test
    fun `groups get icons for their name first, then the usual ones`() {
        assertEquals("sofa-outline", IconSuggestions.forGroup("Obývací pokoj").first())
        assertEquals("bed-outline", IconSuggestions.forGroup("Ložnice").first())
        assertEquals("stove", IconSuggestions.forGroup("Kitchen").first())
        assertTrue(IconSuggestions.forGroup("Pracovna").take(3).contains("desk"))
        // A name we don't know still gets the usual room icons.
        assertEquals("sofa-outline", IconSuggestions.forGroup("Xyz").first())
        assertTrue(IconSuggestions.forGroup("Xyz").size > 10)
    }

    @Test
    fun `entities get icons for their kind`() {
        assertEquals("lightbulb", IconSuggestions.forEntity("light", null, null).first())
        assertEquals("garage", IconSuggestions.forEntity("cover", "garage", null).first())
        assertEquals("thermometer", IconSuggestions.forEntity("sensor", "temperature", null).let { it.first { n -> n == "thermometer" } })
        assertTrue(IconSuggestions.forEntity("switch", "outlet", null).first().startsWith("power-"))
        // Words in the name add their icons: a switch called "Kávovar" offers a coffee maker.
        assertTrue(IconSuggestions.forEntity("switch", null, "Kávovar").contains("coffee-maker-outline"))
    }

    @Test
    fun `normalize drops case and diacritics`() {
        assertEquals("zlutoucky kun", IconCatalog.normalize("Žluťoučký kůň"))
    }
}
