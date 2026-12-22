package io.github.kopecmi8.hasstiles.widget

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How the tiles are laid out for the current widget size and number of tiles. */
internal data class GridLayout(
    val columns: Int,
    val tileHeight: Dp,
    val vertical: Boolean,
    val fits: Boolean,
    /** Tiles narrower than [ROOMY_TILE_WIDTH] get less padding around the icon, so names keep their room. */
    val narrow: Boolean,
)

internal val TILE_GAP = 8.dp

// R.dimen.widget_chip_radius is half of CHIP_HEIGHT: keep them in step.
internal val CHIP_HEIGHT = 34.dp
internal val CHIP_GAP = 6.dp

/**
 * Two columns start at 2 × 130 + 8 = 268dp for the grid (288dp for the widget). A full-width
 * widget on a 360dp phone, such as a Huawei P30 lite, is about 300–330dp wide, which is too
 * narrow for 150dp tiles; four cells of a five-column grid (about 260–280dp) stay one column.
 */
internal val MIN_TILE_WIDTH = 130.dp
internal val ROOMY_TILE_WIDTH = 150.dp
private val MIN_TILE_HEIGHT = 56.dp
private val VERTICAL_FROM = 104.dp

/** A Glance Column holds at most 10 children; more rows, or lines of chips, than that always scroll. */
private const val MAX_FIXED_ROWS = 10

/**
 * Columns are at least [MIN_TILE_WIDTH] wide, so names don't get cut off. When all rows fit, they
 * share the widget's height exactly; tall tiles switch to Mushroom's vertical layout with a big
 * icon. When there are more tiles than fit, they keep a comfortable height and scroll.
 *
 * [width] and [height] are the room for the grid, without the widget's padding, title and chips.
 */
internal fun gridLayout(count: Int, width: Dp, height: Dp): GridLayout {
    val maxColumns = ((width + TILE_GAP) / (MIN_TILE_WIDTH + TILE_GAP)).toInt().coerceIn(1, 4)
    val columns = minOf(maxColumns, count).coerceAtLeast(1)
    val rows = (count + columns - 1) / columns
    val fitted = (height - TILE_GAP * (rows - 1)) / rows
    val fits = fitted >= MIN_TILE_HEIGHT && rows <= MAX_FIXED_ROWS
    val tileHeight = if (fits) fitted else MIN_TILE_HEIGHT
    val tileWidth = (width - TILE_GAP * (columns - 1)) / columns
    return GridLayout(
        columns = columns,
        tileHeight = tileHeight,
        vertical = tileHeight >= VERTICAL_FROM,
        fits = fits,
        narrow = tileWidth < ROOMY_TILE_WIDTH,
    )
}

/** The height of [lines] lines of chips with the gaps between them. */
internal fun chipLinesHeight(lines: Int): Dp =
    if (lines == 0) 0.dp else CHIP_HEIGHT * lines + CHIP_GAP * (lines - 1)

/**
 * Whether [lines] lines of chips stay in place above [tiles] tiles: they do while at least one row
 * of tiles fits below them. Otherwise the chips scroll together with the tiles, so that none is
 * left out and they don't push the tiles out of the widget.
 *
 * [height] is the room for chips and tiles, without the widget's padding and title.
 */
internal fun chipsStayInPlace(lines: Int, tiles: Int, height: Dp): Boolean {
    if (lines == 0) return true
    val below = if (tiles > 0) TILE_GAP + MIN_TILE_HEIGHT else 0.dp
    return lines <= MAX_FIXED_ROWS && chipLinesHeight(lines) + below <= height
}
