package io.github.kopecmi8.hasstiles.widget

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GridLayoutTest {

    /** The grid's room in a widget of [widgetWidth]: HassTilesWidget pads the widget by 10dp on each side. */
    private fun columns(widgetWidth: Dp, count: Int = 4, gridHeight: Dp = 170.dp) =
        gridLayout(count, widgetWidth - 20.dp, gridHeight).columns

    @Test
    fun `full-width widget on a 360dp phone gets two columns`() {
        // Huawei P30 lite (Android 10, EMUI): four of four cells, about 300-330dp after padding.
        assertEquals(2, columns(300.dp))
        assertEquals(2, columns(327.dp))
    }

    @Test
    fun `four cells of a 411dp phone keep two columns`() {
        // Android 17 emulator, Pixel launcher with four columns: 4x2 reports 373dp.
        assertEquals(2, columns(373.dp))
    }

    @Test
    fun `four cells of a five-column grid stay one column`() {
        // Pixel launcher with five columns: 261dp on Android 13, 276dp on Android 11.
        assertEquals(1, columns(261.dp))
        assertEquals(1, columns(276.dp))
    }

    @Test
    fun `two columns start where both tiles are at least MIN_TILE_WIDTH`() {
        val threshold = MIN_TILE_WIDTH * 2 + TILE_GAP + 20.dp
        assertEquals(1, columns(threshold - 1.dp))
        // Half a dp over, so float rounding of the division can't hide the boundary.
        assertEquals(2, columns(threshold + 0.5.dp))
    }

    @Test
    fun `wide widgets get at most four columns and never more than tiles`() {
        assertEquals(4, columns(900.dp, count = 8))
        assertEquals(3, columns(900.dp, count = 3))
        assertEquals(1, columns(900.dp, count = 1))
    }

    @Test
    fun `tiles between MIN_TILE_WIDTH and ROOMY_TILE_WIDTH are narrow`() {
        assertTrue(gridLayout(4, 290.dp, 170.dp).narrow) // two 141dp tiles
        assertFalse(gridLayout(4, 353.dp, 170.dp).narrow) // two 172dp tiles
        assertTrue(gridLayout(4, 120.dp, 170.dp).narrow) // one column in a tiny widget
        assertFalse(gridLayout(4, 250.dp, 170.dp).narrow) // one wide column
    }

    @Test
    fun `rows share the height when they fit and scroll when they don't`() {
        val fits = gridLayout(4, 300.dp, 170.dp)
        assertTrue(fits.fits)
        assertEquals(81.dp, fits.tileHeight)
        assertFalse(fits.vertical)

        val scrolls = gridLayout(12, 300.dp, 170.dp)
        assertFalse(scrolls.fits)
        assertEquals(56.dp, scrolls.tileHeight)

        val tall = gridLayout(2, 300.dp, 170.dp)
        assertTrue(tall.vertical)
    }

    @Test
    fun `chips stay in place while a row of tiles fits below them`() {
        // Three lines take 114dp, the gap 8dp and a row of tiles 56dp.
        assertTrue(chipsStayInPlace(lines = 3, tiles = 4, height = 178.dp))
        assertFalse(chipsStayInPlace(lines = 3, tiles = 4, height = 177.dp))
        assertFalse(chipsStayInPlace(lines = 4, tiles = 4, height = 178.dp))
        // A taller widget has room for more than three lines.
        assertTrue(chipsStayInPlace(lines = 5, tiles = 4, height = 380.dp))
    }

    @Test
    fun `chips without tiles scroll only when they don't fit`() {
        assertTrue(chipsStayInPlace(lines = 4, tiles = 0, height = 154.dp))
        assertFalse(chipsStayInPlace(lines = 5, tiles = 0, height = 154.dp))
    }

    @Test
    fun `more lines than a Glance column can hold always scroll`() {
        assertTrue(chipsStayInPlace(lines = 10, tiles = 0, height = 1000.dp))
        assertFalse(chipsStayInPlace(lines = 11, tiles = 0, height = 1000.dp))
    }

    @Test
    fun `tiles without chips are laid out by the grid alone`() {
        assertTrue(chipsStayInPlace(lines = 0, tiles = 4, height = 20.dp))
    }

    @Test
    fun `tiles that scroll with the chips keep a comfortable height`() {
        val layout = gridLayout(1, 300.dp, 0.dp)
        assertFalse(layout.fits)
        assertEquals(56.dp, layout.tileHeight)
    }
}
