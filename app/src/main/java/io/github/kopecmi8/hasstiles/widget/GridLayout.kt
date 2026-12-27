package io.github.kopecmi8.hasstiles.widget

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.data.TileContent

/** How the tiles are laid out for the current widget size and number of tiles. */
internal data class GridLayout(
    val columns: Int,
    val tileHeight: Dp,
    val look: TileLook,
    val fits: Boolean,
    /** Tiles narrower than [ROOMY_TILE_WIDTH] get less padding around the icon, so names keep their room. */
    val narrow: Boolean,
    val tileWidth: Dp,
    /**
     * Whether tiles show their state; sensors always do. In a widget one cell wide a line for the name
     * and one for the state in each tile would be too much text.
     */
    val states: Boolean = tileWidth >= MIN_ROW_WIDTH,
)

private fun isOneCellWide(columns: Int, tileWidth: Dp) = columns == 1 && tileWidth < MIN_ROW_WIDTH

/** What a tile shows and how, from the roomiest to the smallest. */
internal enum class TileLook {
    /** Mushroom's vertical card: a big icon, the name and the state below it. */
    TALL,

    /** The icon with the name and the state beside it. */
    ROW,

    /**
     * The icon with the name and the state below it in small text, for tiles too narrow for [ROW]. Without
     * states ([GridLayout.states]) there are up to two lines of the name instead.
     */
    STACKED,

    /**
     * The icon and one line of text: the name, or a sensor's reading. A widget one cell wide goes
     * straight to [ICON], unless it is set to show more: names there are mostly cut off, and the icons alone are larger.
     */
    LABELED,

    /** Just the icon on its circle, without a tile around it; a sensor's reading is on a badge over the circle. */
    ICON,

    /** The icon on its circle with the name below it, like an app: only when the widget is set to it ([TileContent.APP]). */
    APP,
}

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

/** Narrower tiles have no room for the largest look, or for a state. Only one-cell wide widgets have them, or shrunk tiles. */
private val MIN_ROW_WIDTH = 90.dp
private val MIN_LABEL_WIDTH = 60.dp
private val MIN_ICON_TILE = 40.dp

/** Icons in a single row may be this low: a phone on its side has rows of cells about 45dp high. */
private val MIN_ICON_ROW = 32.dp

private fun minIconHeight(rows: Int) = if (rows == 1) MIN_ICON_ROW else MIN_ICON_TILE

/**
 * The width of a longer state, such as "Zapnuto · 100 %", in the small text of [TileLook.STACKED] at the
 * default font size. Tiles without room for it show more of the name instead.
 */
private val SMALL_STATE_WIDTH = 78.dp

/** From here tiles too narrow for [TileLook.ROW] have two lines of text; larger text needs more. */
private fun minStackedHeight(fontScale: Float) = maxOf(72.dp, stackedHeight(fontScale))

/** What the text and an icon of 28dp take in a [TileLook.STACKED] tile. */
private fun stackedHeight(fontScale: Float) = SMALL_TILE_PADDING * 2 + 28.dp + (SMALL_NAME_LINE + SMALL_STATE_LINE) * fontScale

private fun labeledHeight(fontScale: Float) = SMALL_TILE_PADDING * 2 + 24.dp + SMALL_NAME_LINE * fontScale

private fun tallHeight(fontScale: Float) = maxOf(VERTICAL_FROM, ROW_TEXT * fontScale + 66.5.dp)

private fun rowHeight(fontScale: Float) = ROW_TEXT * fontScale + 12.dp

/** Padding of the [TileLook.STACKED] and [TileLook.LABELED] looks, on each side. */
internal val SMALL_TILE_PADDING = 4.dp

/** The heights of their lines of text (12sp and 11sp) at the default font size. */
internal val SMALL_NAME_LINE = 16.5.dp
internal val SMALL_STATE_LINE = 15.dp

/** The name and state of a [TileLook.ROW] (15sp and 13sp) at the default font size. */
internal val ROW_TEXT = 37.5.dp

/** A Glance Column holds at most 10 children; more rows, or lines of chips, than that always scroll. */
internal const val MAX_FIXED_ROWS = 10

/** A Glance Row holds at most 10 children too. */
private const val MAX_COLUMNS = 10

/** The layout of [count] tiles that show [content], see [shrunkLayout], [iconLayout] and [appLayout]. */
internal fun tileLayout(count: Int, width: Dp, height: Dp, content: TileContent, fontScale: Float): GridLayout =
    when (content) {
        TileContent.ICON -> iconLayout(count, width, height)
        TileContent.APP -> appLayout(count, width, height, fontScale)
        else -> shrunkLayout(count, width, height, fontScale, content)
    }.let {
        when (content) {
            TileContent.STATE -> it.copy(states = true)
            TileContent.NAME -> it.copy(states = false)
            else -> it
        }
    }

/**
 * The usual layout, for tiles that fit at a comfortable size, and for those that scroll.
 * Columns are at least [MIN_TILE_WIDTH] wide, so names don't get cut off. When all rows fit, they
 * share the widget's height exactly; tall tiles switch to Mushroom's vertical layout with a big
 * icon. When there are more tiles than fit, they keep a comfortable height and scroll.
 *
 * [width] and [height] are the room for the grid, without the widget's padding, title and chips.
 * [fontScale] is the phone's font size: larger text needs taller tiles, or it would be cut off.
 */
internal fun gridLayout(
    count: Int, width: Dp, height: Dp, content: TileContent = TileContent.AUTO, fontScale: Float = 1f,
): GridLayout {
    val maxColumns = ((width + TILE_GAP) / (MIN_TILE_WIDTH + TILE_GAP)).toInt().coerceIn(1, 4)
    val columns = minOf(maxColumns, count).coerceAtLeast(1)
    val rows = (count + columns - 1) / columns
    val tileWidth = (width - TILE_GAP * (columns - 1)) / columns
    val minHeight = maxOf(
        MIN_TILE_HEIGHT,
        when {
            tileWidth >= MIN_TILE_WIDTH -> rowHeight(fontScale)
            // Narrower tiles have the text below the icon and need more height for a state.
            content == TileContent.NAME -> labeledHeight(fontScale)
            content == TileContent.STATE || tileWidth >= MIN_ROW_WIDTH -> minStackedHeight(fontScale)
            else -> MIN_ICON_TILE
        },
    )
    val fitted = (height - TILE_GAP * (rows - 1)) / rows
    val fits = fitted >= minHeight && rows <= MAX_FIXED_ROWS
    val tileHeight = if (fits) fitted else minHeight
    return GridLayout(
        columns = columns,
        tileHeight = tileHeight,
        look = when {
            // What the widget is set to show stays even on tiles this narrow.
            tileWidth < MIN_LABEL_WIDTH && content == TileContent.AUTO -> TileLook.ICON
            tileWidth >= MIN_ROW_WIDTH && tileHeight >= tallHeight(fontScale) -> TileLook.TALL
            // So narrow only in a widget with a single column. Text beside the icon would be a few letters.
            tileWidth < MIN_TILE_WIDTH -> when {
                tileHeight >= minStackedHeight(fontScale) -> TileLook.STACKED
                content == TileContent.NAME -> TileLook.LABELED
                else -> TileLook.ICON
            }
            else -> TileLook.ROW
        },
        fits = fits,
        narrow = tileWidth < ROOMY_TILE_WIDTH,
        tileWidth = tileWidth,
    )
}

/**
 * The layout that shows all tiles at once: the usual one while the tiles fit in it, otherwise the one
 * that leaves out the least, and of those the one with the largest tiles. It leaves out only what
 * [content] allows; tiles that wouldn't fit with it, or even as icons, scroll at their usual size.
 */
internal fun shrunkLayout(
    count: Int, width: Dp, height: Dp, fontScale: Float, content: TileContent = TileContent.AUTO,
): GridLayout {
    val usual = gridLayout(count, width, height, content, fontScale)
    if (usual.fits && (usual.look <= TileLook.ROW || usual.tileWidth < MIN_LABEL_WIDTH && content != TileContent.AUTO)) return usual
    val smallest = when (content) {
        TileContent.STATE -> TileLook.STACKED
        TileContent.NAME -> TileLook.LABELED
        else -> TileLook.ICON
    }
    return (1..minOf(count, MAX_COLUMNS)).mapNotNull { columns ->
        val rows = (count + columns - 1) / columns
        val tileWidth = (width - TILE_GAP * (columns - 1)) / columns
        val tileHeight = (height - TILE_GAP * (rows - 1)) / rows
        val look = largestLook(tileWidth, tileHeight, fontScale, minIconHeight(rows))
            .let { if (it == TileLook.LABELED && content == TileContent.AUTO && isOneCellWide(columns, tileWidth)) TileLook.ICON else it }
        if (look == null || look > smallest || rows > MAX_FIXED_ROWS) return@mapNotNull null
        val states = tileWidth >= maxOf(MIN_ROW_WIDTH, SMALL_STATE_WIDTH * fontScale + SMALL_TILE_PADDING * 2) || look <= TileLook.ROW
        GridLayout(columns, tileHeight, look, fits = true, narrow = tileWidth < ROOMY_TILE_WIDTH, tileWidth, states)
    }.minWithOrNull(compareBy({ it.look }, { content != TileContent.NAME && !it.states }, { -minOf(it.tileWidth, it.tileHeight).value })) ?: usual
}

/**
 * The layout of a widget set to show just icons: in as many columns as make them the largest. More
 * icons than fit scroll.
 */
internal fun iconLayout(count: Int, width: Dp, height: Dp): GridLayout {
    fun layout(columns: Int, tileHeight: Dp, fits: Boolean): GridLayout {
        val tileWidth = (width - TILE_GAP * (columns - 1)) / columns
        return GridLayout(columns, tileHeight, TileLook.ICON, fits, narrow = tileWidth < ROOMY_TILE_WIDTH, tileWidth)
    }
    return (1..count.coerceIn(1, MAX_COLUMNS)).mapNotNull { columns ->
        val rows = (count + columns - 1) / columns
        layout(columns, (height - TILE_GAP * (rows - 1)) / rows, fits = true)
            .takeIf { rows <= MAX_FIXED_ROWS && it.tileWidth >= MIN_ICON_TILE && it.tileHeight >= minIconHeight(rows) }
    }.maxByOrNull { minOf(it.tileWidth, it.tileHeight).value } ?: layout(
        columns = ((width + TILE_GAP) / (MIN_TILE_HEIGHT + TILE_GAP)).toInt().coerceIn(1, minOf(maxOf(count, 1), MAX_COLUMNS)),
        tileHeight = MIN_TILE_HEIGHT,
        fits = false,
    )
}

/** The largest icon of the [TileLook.APP] look: about as large as the Pixel Launcher's. */
internal val APP_ICON = 60.dp
private val MIN_APP_ICON = 24.dp

/** In a single row the icon may be this small to keep the name: a phone on its side has cells about 51dp high. */
private val MIN_APP_ICON_ROW = 15.dp

/** The gap between them and the name is the Pixel Launcher's too, and gets smaller before the icon does. */
internal val APP_GAP = 8.dp
private val MIN_APP_GAP = 2.dp

/** The size of the name below the icon in sp, also in widget_app_label.xml, and the height of its line. */
internal const val APP_NAME_SIZE = 14f
private val APP_NAME_LINE = 19.3.dp

/** What the name of a [TileLook.APP] tile takes from the icon's room at least. */
internal fun appLabelHeight(fontScale: Float) = APP_NAME_LINE * fontScale + MIN_APP_GAP

/**
 * The layout of a widget whose tiles look like app icons: in as few columns as make the icons the
 * largest, up to [APP_ICON]. More of them than fit scroll.
 */
internal fun appLayout(count: Int, width: Dp, height: Dp, fontScale: Float): GridLayout {
    val label = appLabelHeight(fontScale)
    fun layout(columns: Int, tileHeight: Dp, fits: Boolean): GridLayout {
        val tileWidth = (width - TILE_GAP * (columns - 1)) / columns
        return GridLayout(columns, tileHeight, TileLook.APP, fits, narrow = tileWidth < ROOMY_TILE_WIDTH, tileWidth, states = false)
    }
    // Names have room for a few letters at least, unless the widget itself is narrower.
    val minWidth = minOf(MIN_LABEL_WIDTH, width)
    return (1..count.coerceIn(1, MAX_COLUMNS)).mapNotNull { columns ->
        val rows = (count + columns - 1) / columns
        layout(columns, (height - TILE_GAP * (rows - 1)) / rows, fits = true)
            .takeIf { rows <= MAX_FIXED_ROWS && it.tileWidth >= minWidth && it.tileHeight >= (if (rows == 1) MIN_APP_ICON_ROW else MIN_APP_ICON) + label }
    }.maxByOrNull { minOf(it.tileWidth, it.tileHeight - label, APP_ICON).value } ?: layout(
        columns = ((width + TILE_GAP) / (APP_ICON + 16.dp + TILE_GAP)).toInt().coerceIn(1, minOf(maxOf(count, 1), MAX_COLUMNS)),
        // Low enough to see a whole tile at once, name included.
        tileHeight = if (height >= MIN_APP_ICON + label) minOf(APP_ICON + label, height) else APP_ICON + label,
        fits = false,
    )
}

/** The look that shows the most in a tile of this size with none of its text cut off; null if not even an icon fits. */
private fun largestLook(width: Dp, height: Dp, fontScale: Float, minIconHeight: Dp): TileLook? = when {
    width >= MIN_ROW_WIDTH && height >= ROW_TEXT * fontScale + 76.dp -> TileLook.TALL
    width >= MIN_TILE_WIDTH && height >= rowHeight(fontScale) -> TileLook.ROW
    width >= MIN_LABEL_WIDTH && height >= stackedHeight(fontScale) -> TileLook.STACKED
    width >= MIN_LABEL_WIDTH && height >= labeledHeight(fontScale) -> TileLook.LABELED
    width >= MIN_ICON_TILE && height >= minIconHeight -> TileLook.ICON
    else -> null
}

/** The height of [lines] lines of chips with the gaps between them. */
internal fun chipLinesHeight(lines: Int): Dp =
    if (lines == 0) 0.dp else CHIP_HEIGHT * lines + CHIP_GAP * (lines - 1)

/**
 * Whether [lines] lines of chips stay in place above [tiles] tiles: they do while at least one row
 * of tiles fits below them. Otherwise the chips scroll together with the tiles, so that none is
 * left out and they don't push the tiles out of the widget.
 *
 * [height] is the room for chips and tiles, without the widget's padding and title, and [tileHeight] the
 * height of a tile that scrolls.
 */
internal fun chipsStayInPlace(lines: Int, tiles: Int, height: Dp, tileHeight: Dp = MIN_TILE_HEIGHT): Boolean {
    if (lines == 0) return true
    val below = if (tiles > 0) TILE_GAP + tileHeight else 0.dp
    return lines <= MAX_FIXED_ROWS && chipLinesHeight(lines) + below <= height
}
