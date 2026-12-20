package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The widget editor left open while a room's sheet saves the widget (issue #12). */
class FollowsSavedTest {

    private val opened = WidgetConfig(items = listOf(WidgetItem.room("Kitchen", null, listOf("light.kitchen"))))
    private val savedFromSheet = opened.withItem(opened.items[0].copy(members = listOf("light.kitchen", "light.strip")))

    @Test
    fun `an editor without edits shows what the sheet saved`() {
        assertTrue(followsSaved(savedFromSheet, base = opened, edited = opened, busy = false))
    }

    @Test
    fun `an editor with edits keeps them`() {
        val edited = opened.copy(title = "Home")
        assertFalse(followsSaved(savedFromSheet, base = opened, edited = edited, busy = false))
    }

    @Test
    fun `nothing changes under an open room or item`() {
        assertFalse(followsSaved(savedFromSheet, base = opened, edited = opened, busy = true))
    }

    @Test
    fun `nothing saved elsewhere, nothing to follow`() {
        assertFalse(followsSaved(opened, base = opened, edited = opened, busy = false))
    }
}
