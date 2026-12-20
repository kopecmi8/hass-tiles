package io.github.kopecmi8.hasstiles.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class VacuumControlTest {

    @Test
    fun `clean_area gets the areas in the order they were picked`() {
        assertEquals(
            """{"cleaning_area_id":["living","kitchen","bedroom"]}""",
            cleanAreaData(listOf("living", "kitchen", "bedroom")).toString(),
        )
    }
}
