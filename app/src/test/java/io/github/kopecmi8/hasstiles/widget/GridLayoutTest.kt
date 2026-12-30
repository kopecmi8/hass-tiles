package io.github.kopecmi8.hasstiles.widget

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.data.TileContent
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
        assertEquals(TileLook.ROW, fits.look)

        val scrolls = gridLayout(12, 300.dp, 170.dp)
        assertFalse(scrolls.fits)
        assertEquals(56.dp, scrolls.tileHeight)

        val tall = gridLayout(2, 300.dp, 170.dp)
        assertEquals(TileLook.TALL, tall.look)
    }

    /** Grids of widgets on a 411dp phone (373dp) and a Pixel 4 (276 x 102dp). */
    private fun shrunk(count: Int, width: Dp = 353.dp, height: Dp = 82.dp, fontScale: Float = 1f) =
        shrunkLayout(count, width, height, fontScale)

    @Test
    fun `three tiles shrink to fit one row of cells, with their states where they fit`() {
        listOf(353.dp to true, 256.dp to false).forEach { (width, states) ->
            val layout = shrunk(3, width)
            assertTrue(layout.fits)
            assertEquals(3, layout.columns)
            assertEquals(TileLook.STACKED, layout.look)
            assertEquals(states, layout.states)
        }
    }

    @Test
    fun `tiles too narrow for a state show just the name, unless set to show the state`() {
        // Four in a row on a Pixel 11: "Zapnuto · 100 %" was cut off.
        val four = shown(TileContent.AUTO, 4)
        assertEquals(4, four.columns)
        assertEquals(TileLook.STACKED, four.look)
        assertFalse(four.states)
        assertTrue(shown(TileContent.STATE, 4).states)
        // Twelve have the states in wider tiles, but those set to show names are as large as fits.
        assertEquals(3, shown(TileContent.AUTO, 12, height = 300.dp).columns)
        assertEquals(4, shown(TileContent.NAME, 12, height = 300.dp).columns)
        // Larger text needs wider tiles.
        assertTrue(shrunk(3, fontScale = 1.3f).states)
        assertFalse(shrunk(3, fontScale = 1.4f).states)
    }

    @Test
    fun `three tiles shrink to fit one column of cells`() {
        assertEquals(TileLook.STACKED, shrunk(3, width = 77.dp, height = 412.dp).look)
        // Lower tiles go straight to icons: six on a Pixel 11, in 411dp and 517dp.
        assertEquals(TileLook.ICON, shrunk(6, width = 74.dp, height = 403.dp).look)
        assertEquals(TileLook.STACKED, shrunk(6, width = 74.dp, height = 509.dp).look)
        // 57dp on a Pixel 4.
        assertEquals(TileLook.ICON, shrunk(3, width = 49.dp, height = 447.dp).look)
    }

    @Test
    fun `tiles that fit anyway keep their usual layout`() {
        assertEquals(gridLayout(2, 353.dp, 82.dp), shrunk(2))
        assertEquals(gridLayout(4, 353.dp, 180.dp), shrunk(4, height = 180.dp))
    }

    @Test
    fun `the more tiles, the less each shows, and too many scroll`() {
        assertEquals(TileLook.ROW, shrunk(6, height = 180.dp).look)
        assertEquals(TileLook.STACKED, shrunk(9, height = 180.dp).look)
        assertEquals(TileLook.LABELED, shrunk(12, height = 180.dp).look)
        assertEquals(TileLook.ICON, shrunk(18, height = 180.dp).look)
        val scrolls = shrunk(40, height = 180.dp)
        assertFalse(scrolls.fits)
        assertEquals(gridLayout(40, 353.dp, 180.dp), scrolls)
    }

    @Test
    fun `tiles like apps have icons as large as apps' in the fewest columns, and scroll when their names don't fit`() {
        val cell = shown(TileContent.APP, 1, width = 77.dp, height = 87.dp)
        assertEquals(TileLook.APP, cell.look)
        assertTrue(cell.tileHeight - appLabelHeight(1f) >= APP_ICON)
        assertEquals(4, shown(TileContent.APP, 4).columns)
        assertEquals(2, shown(TileContent.APP, 4, height = 180.dp).columns)
        assertEquals(1, shown(TileContent.APP, 3, width = 49.dp, height = 300.dp).columns)
        assertFalse(shown(TileContent.APP, 12).fits)
        // One cell of a phone on its side keeps the name below a small icon.
        assertTrue(shown(TileContent.APP, 1, width = 107.dp, height = 43.dp).fits)
    }

    @Test
    fun `chips scroll with tiles like apps that wouldn't fit below them whole`() {
        val tiles = shown(TileContent.APP, 8, height = 40.dp)
        assertFalse(tiles.fits)
        assertFalse(chipsStayInPlace(3, 8, 162.dp, tiles.tileHeight))
        assertTrue(chipsStayInPlace(1, 8, 180.dp, tiles.tileHeight))
    }

    @Test
    fun `tiles like apps that scroll are low enough to be seen whole`() {
        for (fontScale in listOf(1f, 1.3f, 1.6f)) {
            val tiles = tileLayout(4, 111.dp, 72.dp, TileContent.APP, fontScale)
            assertFalse(tiles.fits)
            assertTrue("${tiles.tileHeight} at $fontScale", tiles.tileHeight <= 72.dp && tiles.tileHeight >= 24.dp + appLabelHeight(fontScale))
        }
        assertEquals(APP_ICON + appLabelHeight(1f), shown(TileContent.APP, 12, height = 0.dp).tileHeight)
    }

    @Test
    fun `a tile around an icon like an app's takes its padding from the icon, down to the smallest one`() {
        assertEquals(APP_ICON, appIconSize(90.dp, 100.dp, 1f, bare = false, grows = true))
        assertEquals(APP_ICON, appIconSize(77.dp, 87.dp, 1f, bare = true, grows = false))
        assertTrue(appIconSize(77.dp, 82.dp, 1f, bare = false, grows = true) < APP_ICON)
        // One cell of a phone on its side has no height to spare.
        assertEquals(0.dp, appTilePadding(43.dp, 1f))
        assertTrue(appIconSize(107.dp, 43.dp, 1f, bare = false, grows = true) >= appIconSize(107.dp, 43.dp, 1f, bare = true, grows = false))
        // The tiles make none scroll that wouldn't without them.
        for (count in 1..12) for (height in listOf(43.dp, 82.dp, 180.dp, 290.dp)) {
            val bare = tileLayout(count, 353.dp, height, TileContent.APP, 1f, bareApps = true)
            if (bare.fits) assertTrue("$count in $height", tileLayout(count, 353.dp, height, TileContent.APP, 1f, bareApps = false).fits)
        }
        val scrolls = tileLayout(12, 353.dp, 0.dp, TileContent.APP, 1f, bareApps = false)
        assertEquals(APP_ICON, appIconSize(scrolls.tileWidth, scrolls.tileHeight, 1f, bare = false, grows = true))
    }

    @Test
    fun `an icon like an app's grows with its tile, but not among apps`() {
        // A widget of 2x2 with a single one.
        val large = appIconSize(167.dp, 188.dp, 1f, bare = true, grows = true)
        assertTrue("$large", large > 78.dp && large < 90.dp)
        // Its name grows too, but less.
        assertEquals(2, appNameGrowth(large))
        assertEquals(0, appNameGrowth(APP_ICON))
        assertEquals(0, appNameGrowth(30.dp))
        assertEquals(APP_ICON, appIconSize(167.dp, 188.dp, 1f, bare = true, grows = false))
        assertEquals(MAX_GROWN_ICON, appIconSize(400.dp, 400.dp, 1f, bare = true, grows = true))
        // The columns are those that make the icons the largest.
        assertEquals(2, tileLayout(3, 353.dp, 350.dp, TileContent.APP, 1f).columns)
        assertEquals(1, tileLayout(3, 353.dp, 350.dp, TileContent.APP, 1f, bareApps = true).columns)
        // Two rows of two rather than four high tiles with an icon larger by half a dp.
        assertEquals(2, tileLayout(4, 353.dp, 180.dp, TileContent.APP, 1f).columns)
    }

    @Test
    fun `just an icon grows with its tile too, but not on the wallpaper`() {
        assertEquals(40.dp, loneIconSize(167.dp, 40.dp, grows = true))
        assertEquals(LONE_ICON, loneIconSize(80.dp, 100.dp, grows = true))
        assertEquals(83.5.dp, loneIconSize(167.dp, 188.dp, grows = true))
        assertEquals(LONE_ICON, loneIconSize(167.dp, 188.dp, grows = false))
        assertEquals(MAX_GROWN_ICON, loneIconSize(400.dp, 400.dp, grows = true))
    }

    @Test
    fun `text near the bottom of a tile stays out of its rounded corners`() {
        assertEquals(0.dp, cornerInset(100.dp, below = 20.dp, 1f))
        assertTrue(cornerInset(100.dp, below = 0.dp, 1f) > cornerInset(100.dp, below = 4.dp, 1f))
        assertTrue(cornerInset(100.dp, below = 0.dp, 1f) < 20.dp)
    }

    /** Tiles like apps are those without a tile around them, as on a transparent widget. */
    private fun shown(content: TileContent, count: Int, width: Dp = 353.dp, height: Dp = 82.dp) =
        tileLayout(count, width, height, content, fontScale = 1f, bareApps = true)

    @Test
    fun `a widget set to show names has no states and keeps the usual grid`() {
        assertEquals(gridLayout(4, 353.dp, 180.dp).copy(states = false), shown(TileContent.NAME, 4, height = 180.dp))
        // One cell wide too, where it would go straight to icons by itself.
        assertEquals(TileLook.LABELED, shown(TileContent.NAME, 6, width = 74.dp, height = 403.dp).look)
        assertEquals(TileLook.LABELED, shown(TileContent.NAME, 12, width = 74.dp, height = 403.dp).look)
        assertEquals(TileLook.ICON, shown(TileContent.AUTO, 6, width = 74.dp, height = 403.dp).look)
    }

    @Test
    fun `a widget set to show states has them one cell wide too`() {
        val tall = shown(TileContent.STATE, 6, width = 74.dp, height = 509.dp)
        assertEquals(TileLook.STACKED, tall.look)
        assertTrue(tall.states)
        assertFalse(shown(TileContent.AUTO, 6, width = 74.dp, height = 509.dp).states)
        // Lower tiles scroll with the state rather than lose it.
        val scrolls = shown(TileContent.STATE, 6, width = 74.dp, height = 403.dp)
        assertFalse(scrolls.fits)
        assertEquals(TileLook.STACKED, scrolls.look)
        // Wider ones have them anyway.
        assertEquals(gridLayout(4, 353.dp, 180.dp), shown(TileContent.STATE, 4, height = 180.dp))
    }

    @Test
    fun `what a widget is set to show stays, and more tiles than fit with it scroll`() {
        assertTrue(shown(TileContent.STATE, 9, height = 180.dp).fits)
        assertEquals(TileLook.LABELED, shown(TileContent.AUTO, 12, height = 180.dp).look)
        assertEquals(gridLayout(12, 353.dp, 180.dp), shown(TileContent.STATE, 12, height = 180.dp))
        assertEquals(TileLook.LABELED, shown(TileContent.NAME, 12, height = 180.dp).look)
        assertEquals(TileLook.ICON, shown(TileContent.AUTO, 18, height = 180.dp).look)
        assertFalse(shown(TileContent.NAME, 18, height = 180.dp).fits)
    }

    @Test
    fun `a widget set to show icons makes them as large as fits`() {
        assertEquals(6, shown(TileContent.ICON, 6).columns)
        assertEquals(2, shown(TileContent.ICON, 4, height = 180.dp).columns)
        assertEquals(1, shown(TileContent.ICON, 6, width = 74.dp, height = 403.dp).columns)
        // One row may be lower than the rows of a grid.
        assertTrue(shown(TileContent.ICON, 4, height = 37.dp).fits)
        assertTrue(shown(TileContent.AUTO, 4, height = 37.dp).fits)
        assertTrue(shown(TileContent.ICON, 7).fits)
        // Eight would be 37dp wide in a row, so they scroll at a comfortable size.
        val scrolls = shown(TileContent.ICON, 8)
        assertFalse(scrolls.fits)
        assertEquals(TileLook.ICON, scrolls.look)
        assertEquals(56.dp, scrolls.tileHeight)
        assertEquals(5, scrolls.columns)
    }

    @Test
    fun `the narrowest widget shows what it is set to too`() {
        // 57dp on a Pixel 4.
        fun narrow(content: TileContent, count: Int) = shown(content, count, width = 49.dp, height = 447.dp)
        assertEquals(TileLook.STACKED, narrow(TileContent.STATE, 3).look)
        assertTrue(narrow(TileContent.STATE, 3).fits)
        assertEquals(TileLook.STACKED, narrow(TileContent.STATE, 9).look)
        assertFalse(narrow(TileContent.STATE, 9).fits)
        assertEquals(TileLook.LABELED, narrow(TileContent.NAME, 9).look)
        assertEquals(TileLook.ICON, narrow(TileContent.AUTO, 3).look)
    }

    @Test
    fun `tiles that scroll are taller for larger text`() {
        val row = tileLayout(4, 353.dp, 82.dp, TileContent.STATE, fontScale = 1.5f)
        assertFalse(row.fits)
        assertEquals(TileLook.ROW, row.look)
        assertTrue(row.tileHeight >= 68.dp)
        val stacked = tileLayout(6, 74.dp, 403.dp, TileContent.STATE, fontScale = 1.6f)
        assertEquals(TileLook.STACKED, stacked.look)
        assertTrue(stacked.tileHeight >= 86.dp)
    }

    @Test
    fun `larger text leaves the state out rather than cutting it off`() {
        assertEquals(TileLook.STACKED, shrunk(3, fontScale = 1.3f).look)
        assertEquals(TileLook.LABELED, shrunk(3, fontScale = 1.6f).look)
        assertEquals(TileLook.ICON, shrunk(3, height = 60.dp, fontScale = 2f).look)
    }

    @Test
    fun `a one-cell wide widget that scrolls has the text below the icon, or just icons`() {
        assertEquals(TileLook.ICON, gridLayout(12, 77.dp, 412.dp).look)
        assertEquals(TileLook.STACKED, gridLayout(3, 77.dp, 412.dp).look)
        // A little wider ones have the state too; text beside the icon would be a few letters.
        assertEquals(TileLook.STACKED, gridLayout(12, 95.dp, 412.dp).look)
        assertEquals(TileLook.STACKED, shrunk(4, width = 95.dp, height = 420.dp).look)
        assertTrue(shrunk(4, width = 95.dp, height = 420.dp).states)
        assertEquals(TileLook.TALL, gridLayout(2, 95.dp, 412.dp).look)
        assertEquals(TileLook.ROW, gridLayout(12, 130.dp, 412.dp).look)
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
