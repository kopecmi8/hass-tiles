package io.github.kopecmi8.hasstiles.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.color.ColorProvider as DayNightColorProvider
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.LazyListScope
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.wrapContentHeight
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ActionType
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemAction
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.TileContent
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ui.ConfigureActivity
import io.github.kopecmi8.hasstiles.ui.EntityControlActivity
import io.github.kopecmi8.hasstiles.ui.MainActivity
import io.github.kopecmi8.hasstiles.ui.GroupControlActivity
import io.github.kopecmi8.hasstiles.ui.Trigger
import kotlin.math.roundToInt

/**
 * One home-screen widget: an optional title, a row of chips and a grid of Mushroom-style tiles.
 * The tiles get smaller so that all of them fit; the grid scrolls when they can't, and the chips
 * scroll with it when they would leave no room for it.
 */
class HassTilesWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override val stateDefinition = WidgetStatesDefinition

    override fun onCompositionError(context: Context, glanceId: GlanceId, appWidgetId: Int, throwable: Throwable) {
        // It may have been composed and then failed to reach the screen: the next change tries again.
        WidgetUpdater.failed(appWidgetId)
        super.onCompositionError(context, glanceId, appWidgetId, throwable)
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val initialConfig = WidgetConfigStore.get(context, appWidgetId)
        val initialServer = Settings.server(context)
        MdiIcons.ensureLoaded(context)

        provideContent {
            val configFlow = remember { WidgetConfigStore.flow(context, appWidgetId) }
            val serverFlow = remember { Settings.serverFlow(context) }
            val config by configFlow.collectAsState(initialConfig)
            val server by serverFlow.collectAsState(initialServer)
            // Not collected: each change would then draw the widget once by itself and once more when
            // WidgetUpdater asks for it, and as often as an entity changes.
            val now = currentState<WidgetStates?>() ?: WidgetStates.current()
            val time = System.currentTimeMillis()
            SideEffect { WidgetUpdater.drawn(appWidgetId, now.looks(context, config, server.tokenRejected, time)) }

            GlanceTheme {
                CompositionLocalProvider(LocalWidgetStates provides now, LocalSize provides knownSize()) {
                    WidgetContent(appWidgetId, config, server, now.states, now.home, config.isNew(time))
                }
            }
        }
    }
}

/** The widget's default size, minWidth and minHeight in hass_tiles_widget_info.xml: keep them in step. */
private val DEFAULT_SIZE = DpSize(250.dp, 110.dp)

/**
 * The widget's size. Of a launcher that doesn't tell it, Glance takes the smallest one the widget can be
 * made, which would leave just icons in it; the default size is a better guess.
 */
@Composable
private fun knownSize(): DpSize = if (isSizeKnown()) LocalSize.current else DEFAULT_SIZE

@Composable
private fun isSizeKnown(): Boolean {
    val options = LocalAppWidgetOptions.current
    val listed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).isNullOrEmpty()
    return listed || listOf(
        AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
        AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
    ).all { options.getInt(it) != 0 }
}

/** What the widget is drawn from, see [WidgetStates]. */
private val LocalWidgetStates = compositionLocalOf<WidgetStates> { error("No widget states") }

/**
 * Whether the widget has no background of its own, so whatever is on it has to bring one: the wallpaper
 * behind can be any color.
 */
private val LocalTransparent = compositionLocalOf { false }

/** Whether the wallpaper shows through the tiles, chips and title too, see [Glass]. */
private val LocalGlass = compositionLocalOf { false }

/** The color of names. */
@Composable
private fun textColor(): ColorProvider = if (LocalGlass.current) Glass.text else GlanceTheme.colors.onSurface

/** The color of states and of the title's icons: less strong than the names, except on glass, where it couldn't be read. */
@Composable
private fun quietColor(): ColorProvider = if (LocalGlass.current) Glass.text else GlanceTheme.colors.onSurfaceVariant

@Composable
private fun shownItem(item: WidgetItem): Presentation = LocalWidgetStates.current.present(LocalContext.current, item)

@Composable
private fun WidgetContent(
    appWidgetId: Int,
    config: WidgetConfig,
    server: ServerSettings,
    states: Map<String, EntityState>,
    home: Boolean?,
    isNew: Boolean,
) {
    val context = LocalContext.current
    // Items whose visibility conditions don't hold now are left out, and the rest take their room.
    val shown = config.items.filter { it.isShown(states, home) }
    val configure = actionStartActivity(
        Intent(context, ConfigureActivity::class.java)
            .setData("hasstiles://configure/$appWidgetId".toUri())
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    // The title row says that the widget is offline. Without one a badge over the corner does:
    // a row of its own would push the tiles around each time the phone leaves home.
    val badge = LocalWidgetStates.current.offline && config.shownTitle == null &&
        server.isConfigured && !server.tokenRejected && config.items.isNotEmpty()
    // A widget with just a message (not connected, nothing to show) keeps its background, to be read and found.
    val transparent = config.transparentBackground && server.isConfigured && !server.tokenRejected && shown.isNotEmpty()
    val background = if (transparent) {
        // From Android 12 on, launchers round the corners of every widget that doesn't say it does so itself,
        // which cuts into the names and tiles there. A marked background with corners of its own says so.
        GlanceModifier.appWidgetBackground().cornerRadius(0.dp)
    } else {
        GlanceModifier.roundedBackground(GlanceTheme.colors.widgetBackground, R.dimen.widget_radius, R.drawable.widget_shape_r24)
    }
    CompositionLocalProvider(LocalTransparent provides transparent, LocalGlass provides (transparent && config.seeThroughTiles)) {
        Box(
            modifier = GlanceModifier.fillMaxSize().then(background),
            // At the bottom the badge would be over the last icon's name.
            contentAlignment = if (config.tileContent == TileContent.APP) Alignment.TopEnd else Alignment.BottomEnd,
        ) {
            WidgetBody(config, shown, server, states, configure, isNew)
            if (badge) OfflineBadge(small = config.tileContent == TileContent.APP)
        }
    }
}

@Composable
private fun WidgetBody(config: WidgetConfig, shown: List<WidgetItem>, server: ServerSettings, states: Map<String, EntityState>, configure: Action, isNew: Boolean) {
    val context = LocalContext.current
    Column(modifier = GlanceModifier.fillMaxSize().padding(sidePadding(), topPadding(config), sidePadding(), bottomPadding(config))) {
        when {
            !server.isConfigured -> Message(context.getString(R.string.widget_not_connected), configure)
            server.tokenRejected -> TokenRejectedMessage()
            config.items.isEmpty() -> Message(context.getString(R.string.widget_empty), configure)
            else -> {
                val chips = shown.filter { it.style == ItemStyle.CHIP }
                val tiles = shown.filter { it.style == ItemStyle.TILE }

                config.shownTitle?.let { Header(it, configure) }
                if (shown.isEmpty()) Message(context.getString(R.string.widget_all_hidden), configure)
                val width = LocalSize.current.width - sidePadding() * 2
                val chipViews = chips.map { item ->
                    val p = shownItem(item)
                    val missing = LocalWidgetStates.current.missing
                    // Without a reading to show, a missing sensor's chip says which one it is.
                    val named = item.entityId in missing
                    val text = if (named) p.name else chipText(p, item)
                    // A name too long for the widget would leave no room for the reading behind it.
                    val withName = if (named) text else withOwnName(text, item.name)
                    // The icon is what marks a missing entity, and all there is to a chip with nothing to say.
                    val icon = !item.hidesIcon || named || item.tile.main in missing || text.isBlank()
                    ChipView(item, p, withName.takeIf { chipWidth(context, it, icon) <= width } ?: text, icon)
                }
                val chipLines = wrapChips(context, chipViews, width)
                // Widget height minus padding and title row.
                val height = LocalSize.current.height - topPadding(config) - bottomPadding(config) -
                    (if (config.shownTitle != null) HEADER_HEIGHT else 0.dp)
                val chipsHeight = if (chipLines.isEmpty()) 0.dp else chipLinesHeight(chipLines.size) + TILE_GAP
                fun layoutIn(room: Dp) = tileLayout(
                    tiles.size, width, room, config.tileContent, context.resources.configuration.fontScale,
                )
                val layout = layoutIn(height - chipsHeight)
                val add = configure.takeIf { isNew }
                val fixedChips = if (layout.fits && tiles.isNotEmpty()) {
                    chipLines.size <= MAX_FIXED_ROWS
                } else {
                    chipsStayInPlace(chipLines.size, tiles.size, height, layout.tileHeight)
                }
                if (fixedChips) {
                    if (chipLines.isNotEmpty()) {
                        ChipLines(chipLines, states)
                        Spacer(GlanceModifier.height(TILE_GAP))
                    }
                    if (tiles.isNotEmpty()) TileGrid(tiles, states, layout, add)
                } else {
                    // No height to share between the rows, so they get the height of scrolling tiles.
                    ScrollingChipsAndTiles(chipLines, tiles, states, layoutIn(0.dp), add)
                }
            }
        }
    }
}

@Composable
private fun isOneCellWide() = LocalSize.current.width < 100.dp

/** A one-cell wide widget has little room to spare, and so has a low one: a phone on its side has cells about 51dp high. */
@Composable
private fun sidePadding(): Dp = if (isOneCellWide()) 4.dp else 10.dp

// Without a background around them, icons like apps' get its room, to be as large as the apps' in one cell.
// The Pixel Launcher's sit a little below the middle of the cell.
@Composable
private fun topPadding(config: WidgetConfig): Dp = if (bareAppIcons(config)) 5.5.dp else verticalPadding()

@Composable
private fun bottomPadding(config: WidgetConfig): Dp = if (bareAppIcons(config)) 2.dp else verticalPadding()

@Composable
private fun verticalPadding(): Dp = if (LocalSize.current.height < 70.dp) 4.dp else 10.dp

@Composable
private fun bareAppIcons(config: WidgetConfig) = LocalTransparent.current && config.tileContent == TileContent.APP

@Composable
private fun Header(title: String, configure: Action) {
    if (LocalTransparent.current) {
        // The same height, on a strip of its own.
        Box(modifier = GlanceModifier.fillMaxWidth().height(HEADER_HEIGHT).padding(bottom = 4.dp)) {
            HeaderRow(
                title, configure,
                GlanceModifier.fillMaxSize()
                    .let {
                        if (LocalGlass.current) {
                            it.glassBackground(null, R.dimen.widget_chip_radius, R.drawable.widget_glass_r17)
                        } else {
                            it.roundedBackground(GlanceTheme.colors.widgetBackground, R.dimen.widget_chip_radius, R.drawable.widget_shape_r17)
                        }
                    }
                    .let { if (isOneCellWide()) it.padding(start = 6.dp, end = 3.dp) else it.padding(start = 12.dp, end = 6.dp) },
            )
        }
    } else {
        HeaderRow(title, configure, GlanceModifier.fillMaxWidth().height(HEADER_HEIGHT).padding(start = 4.dp, end = 2.dp, bottom = 6.dp))
    }
}

@Composable
private fun HeaderRow(title: String, configure: Action, modifier: GlanceModifier) {
    val context = LocalContext.current
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight().clickable(configure),
            style = TextStyle(color = textColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium),
        )
        val offline = LocalWidgetStates.current.offline
        if (offline && isOneCellWide()) {
            // One cell has room for a single icon beside the title: this one tries again too, like the badge.
            HeaderIcon("cloud-off-outline", context.getString(R.string.widget_offline_retry))
            return@Row
        }
        if (offline) {
            OfflineIcon(contentDescription = null)
            Text(
                text = context.getString(R.string.widget_offline),
                maxLines = 1,
                modifier = GlanceModifier.padding(start = 4.dp, end = 10.dp),
                style = TextStyle(color = quietColor(), fontSize = 13.sp),
            )
        }
        HeaderIcon("refresh", context.getString(R.string.refresh))
    }
}

/** An icon at the end of the title row; a tap loads the states again. */
@Composable
private fun HeaderIcon(icon: String, description: String) {
    val context = LocalContext.current
    Image(
        provider = ImageProvider(MdiIcons.render(context, icon, AndroidColor.WHITE, dpToPx(context, 20), null)),
        contentDescription = description,
        colorFilter = ColorFilter.tint(quietColor()),
        modifier = GlanceModifier.size(20.dp).clickable(actionRunCallback<RefreshAction>()),
    )
}

private val HEADER_HEIGHT = 30.dp

@Composable
private fun OfflineIcon(contentDescription: String?, size: Int = 16) {
    val context = LocalContext.current
    Image(
        provider = ImageProvider(MdiIcons.render(context, "cloud-off-outline", AndroidColor.WHITE, dpToPx(context, size), null)),
        contentDescription = contentDescription,
        colorFilter = ColorFilter.tint(quietColor()),
        modifier = GlanceModifier.size(size.dp),
    )
}

/**
 * In the corner of a widget without a title; a tap tries again, like the title row's refresh icon. A [small]
 * one leaves the icon of a tile like an app in view, as the dot of a notification does.
 */
@Composable
private fun OfflineBadge(small: Boolean) {
    val context = LocalContext.current
    Box(modifier = GlanceModifier.padding(if (small) 2.dp else 4.dp)) {
        Box(
            modifier = GlanceModifier
                .size(if (small) 20.dp else 28.dp)
                .roundedBackground(GlanceTheme.colors.widgetBackground, R.dimen.widget_chip_radius, R.drawable.widget_shape_r17)
                .clickable(actionRunCallback<RefreshAction>(), roundedRipple(R.drawable.widget_ripple_r17)),
            contentAlignment = Alignment.Center,
        ) {
            OfflineIcon(contentDescription = context.getString(R.string.widget_offline_retry), size = if (small) 14 else 16)
        }
    }
}

private data class ChipView(val item: WidgetItem, val p: Presentation, val text: String, val icon: Boolean)

/** Domains whose state ("On · 65 %") says little without a name; their chips show the name. */
internal val NAMED_CHIP_DOMAINS = setOf(
    "light", "switch", "fan", "input_boolean", "cover", "lock", "climate", "media_player", "scene",
    "script", "button", "input_button", "automation", "vacuum", "lawn_mower", "humidifier", "siren", "valve",
)

/**
 * The name for things you switch (the tint says if they're on) and groups, the reading for sensors.
 * One set to show something for its state shows just that: a chip has no room for both.
 */
internal fun chipText(p: Presentation, item: WidgetItem): String =
    (if (item.isGroup || (item.shownContent == null && item.entityId.substringBefore('.') in NAMED_CHIP_DOMAINS)) p.name else p.stateText)
        .replace(Regex("\\s+"), " ")

/**
 * What a chip says with the name the user gave it, [ownName], in front: "Solar · 3.2 kW". Only that one, as
 * it is there to tell chips apart: names from Home Assistant are often long, and the icon says enough.
 */
internal fun withOwnName(text: String, ownName: String?): String {
    val name = ownName.orEmpty().trim().replace(Regex("\\s+"), " ")
    return if (text == name) text else listOf(name, text).filter { it.isNotBlank() }.joinToString(" · ")
}

// The icon's symbol has some room of its own around it, so its side has less padding than the text's.
private val CHIP_START = 8.dp
private val CHIP_ICON = 18.dp
private val CHIP_ICON_GAP = 4.dp

/** How much larger than a bare icon its circle on glass is. */
private val CHIP_CIRCLE_EXTRA = 4.dp
private val CHIP_END = 10.dp
private const val CHIP_TEXT_SP = 13f

/** The most a chip is widened by, for a line to fill the widget's width. */
private val MAX_CHIP_STRETCH = 28.dp

/** How much heavier the phone draws all text, set as bold text in its settings (Android 12 and later). */
internal val Configuration.boldText: Int
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        fontWeightAdjustment.takeIf { it != Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED } ?: 0
    } else {
        0
    }

/**
 * The width of a chip, with its text measured at the phone's font size. The launcher draws the text
 * and may do so in a slightly wider font, so there is a little to spare: a chip that doesn't fit
 * its line would be cut off.
 */
private fun chipWidth(context: Context, text: String, icon: Boolean): Dp {
    val metrics = context.resources.displayMetrics
    val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val bold = context.resources.configuration.boldText
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (bold != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Typeface.create(medium, (medium.weight + bold).coerceIn(1, 1000), false)
        } else {
            medium
        }
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, CHIP_TEXT_SP, metrics)
    }
    // Without an icon the text has the same padding on both sides.
    val start = if (icon) CHIP_START + CHIP_ICON + CHIP_ICON_GAP else CHIP_END
    return start + CHIP_END + (paint.measureText(text) * 1.04f / metrics.density).dp
}

/**
 * Wraps chips into lines that fit [width] instead of squeezing them into one. Widgets allow at
 * most 10 children per row, so a line holds up to 5 chips with their gaps.
 */
private fun wrapChips(context: Context, chips: List<ChipView>, width: Dp): List<List<ChipView>> {
    val lines = mutableListOf<MutableList<ChipView>>()
    var used = 0.dp
    for (chip in chips) {
        val w = minOf(chipWidth(context, chip.text, chip.icon), width)
        val line = lines.lastOrNull()
        if (line == null || line.size == 5 || used + CHIP_GAP + w > width) {
            lines += mutableListOf(chip)
            used = w
        } else {
            line += chip
            used += CHIP_GAP + w
        }
    }
    return lines
}

@Composable
private fun ChipLines(lines: List<List<ChipView>>, states: Map<String, EntityState>) {
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        lines.forEachIndexed { index, line ->
            // The gap is padding: a spacer would count towards the 10 children a Column can have.
            ChipLine(line, states, GlanceModifier.padding(top = if (index > 0) CHIP_GAP else 0.dp))
        }
    }
}

private fun chipLineWidth(context: Context, line: List<ChipView>): Dp =
    line.fold(CHIP_GAP * (line.size - 1)) { width, chip -> width + chipWidth(context, chip.text, chip.icon) }

/** A nearly full line of chips ends in line with the tiles: its chips are a little wider. Shorter ones stay as they are. */
@Composable
private fun ChipLine(line: List<ChipView>, states: Map<String, EntityState>, modifier: GlanceModifier) {
    val context = LocalContext.current
    val room = LocalSize.current.width - sidePadding() * 2
    val spare = (room - chipLineWidth(context, line)) / line.size
    // In a widget wider than it was taken for, the gaps would grow wide.
    val stretched = isSizeKnown() && line.size > 1 && spare <= MAX_CHIP_STRETCH
    // On each side of the chip. A chip wider than the widget has no room to spare.
    val stretch = if (stretched) maxOf(spare, 0.dp) / 2 else 0.dp
    Row(modifier = modifier.fillMaxWidth()) {
        line.forEachIndexed { index, chip ->
            // Chips may come out a little narrower than counted with; the gaps take the rest, so the line ends exactly at the edge.
            if (index > 0) Spacer(if (stretched) GlanceModifier.defaultWeight() else GlanceModifier.width(CHIP_GAP))
            Backed(chip.p, R.dimen.widget_chip_radius) { Chip(chip, states, stretch) }
        }
    }
}

@Composable
private fun Chip(chip: ChipView, states: Map<String, EntityState>, stretch: Dp) {
    val context = LocalContext.current
    val (item, p, text, icon) = chip
    val start = when {
        !icon -> CHIP_END
        LocalGlass.current -> CHIP_START - CHIP_CIRCLE_EXTRA
        else -> CHIP_START
    }
    val action = itemAction(context, item, p, states, item.effectiveTapAction)
    Row(
        modifier = GlanceModifier
            .height(CHIP_HEIGHT)
            .fill(p, R.dimen.widget_chip_radius, R.drawable.widget_shape_r17, if (p.highlight) R.drawable.widget_glass_on_r17 else R.drawable.widget_glass_r17)
            .padding(start = start + stretch, end = CHIP_END + stretch)
            .let { if (action != null) it.clickable(action, roundedRipple(R.drawable.widget_ripple_r17)) else it },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon && LocalGlass.current) {
            // A bare icon gets lost on glass. Its circle takes some of the padding's room, so the chip is as wide.
            TileIcon(p, (CHIP_ICON + CHIP_CIRCLE_EXTRA).value.toInt(), null, null)
        } else if (icon) {
            Image(
                provider = ImageProvider(MdiIcons.render(context, p.icon, p.color, dpToPx(context, CHIP_ICON.value.toInt()), null)),
                contentDescription = null,
                modifier = GlanceModifier.size(CHIP_ICON),
            )
        }
        if (icon) Spacer(GlanceModifier.width(CHIP_ICON_GAP))
        Text(
            text = text,
            maxLines = 1,
            style = TextStyle(color = textColor(), fontSize = CHIP_TEXT_SP.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
private fun TileGrid(tiles: List<WidgetItem>, states: Map<String, EntityState>, layout: GridLayout, add: Action?) {
    val rows = tiles.chunked(layout.columns)

    if (layout.fits) {
        // Rows share the height by weight, so they fill the widget whatever size the launcher gives.
        Column(modifier = GlanceModifier.fillMaxSize()) {
            rows.forEachIndexed { index, row ->
                TileRow(
                    row, states, layout, add, GlanceModifier.fillMaxWidth().defaultWeight(),
                    above = gapBefore(index, rows.size, layout.rowGap), below = gapAfter(index, rows.size, layout.rowGap),
                )
            }
        }
    } else {
        LazyColumn(modifier = GlanceModifier.fillMaxSize()) { tileRows(rows, states, layout, add) }
    }
}

/** Chips that would leave no room for the tiles below them: everything under the title scrolls as one list. */
@Composable
private fun ScrollingChipsAndTiles(
    chipLines: List<List<ChipView>>,
    tiles: List<WidgetItem>,
    states: Map<String, EntityState>,
    layout: GridLayout,
    add: Action?,
) {
    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
        itemsIndexed(chipLines) { index, line ->
            val gap = if (index < chipLines.lastIndex) CHIP_GAP else if (tiles.isNotEmpty()) TILE_GAP else 0.dp
            ChipLine(line, states, GlanceModifier.padding(bottom = gap))
        }
        tileRows(tiles.chunked(layout.columns), states, layout, add)
    }
}

private fun LazyListScope.tileRows(rows: List<List<WidgetItem>>, states: Map<String, EntityState>, layout: GridLayout, add: Action?) {
    itemsIndexed(rows) { index, row ->
        val gap = if (index < rows.lastIndex) layout.rowGap else 0.dp
        TileRow(
            row, states, layout, add, GlanceModifier.fillMaxWidth().height(layout.tileHeight + gap),
            above = 0.dp, below = gap,
        )
    }
}

/**
 * The gap between tiles as padding of the [index]th of [count] rows or columns that share the room by
 * weight: spacers would count towards the 10 children a Column or Row can have. Each gets the same
 * share of the gaps, so the tiles are all as large.
 */
private fun gapBefore(index: Int, count: Int, gap: Dp = TILE_GAP): Dp = gap * index / count
private fun gapAfter(index: Int, count: Int, gap: Dp = TILE_GAP): Dp = gap * (count - 1 - index) / count

/** A row of tiles with the gaps [above] and [below] it. */
@Composable
private fun TileRow(
    row: List<WidgetItem>,
    states: Map<String, EntityState>,
    layout: GridLayout,
    add: Action?,
    modifier: GlanceModifier,
    above: Dp,
    below: Dp,
) {
    val tiles = @Composable { rowModifier: GlanceModifier ->
        Row(modifier = rowModifier) {
            for (column in 0 until layout.columns) {
                Box(
                    modifier = GlanceModifier.defaultWeight().fillMaxHeight().padding(
                        start = gapBefore(column, layout.columns), top = above, end = gapAfter(column, layout.columns), bottom = below,
                    )
                ) {
                    val item = row.getOrNull(column)
                    if (item == null) {
                        if (add != null && column == row.size) AddPlace(add, layout)
                    } else {
                        val p = shownItem(item)
                        if (layout.look >= TileLook.ICON) {
                            Tile(item, p, states, layout)
                        } else {
                            Backed(p, R.dimen.widget_tile_radius) { Tile(item, p, states, layout) }
                        }
                    }
                }
            }
        }
    }
    // Lines are a part of the widget's background: without it there are none.
    if (layout.look >= TileLook.ICON && !LocalTransparent.current) {
        // The gap to the next row is split between the two, and the one whose share has the middle draws the line.
        val middle = layout.rowGap / 2
        val onTop = above > middle
        Box(modifier = modifier, contentAlignment = if (onTop) Alignment.TopStart else Alignment.BottomStart) {
            if (layout.columns > 1) {
                Lines(layout, between = true, GlanceModifier.fillMaxSize().padding(top = above + LINE_INSET, bottom = below + LINE_INSET))
            }
            if (onTop) {
                val inset = wholePixels(above - middle - 0.5.dp)
                Lines(layout, between = false, GlanceModifier.fillMaxWidth().height(inset + wholePixels(1.dp)).padding(top = inset))
            } else if (below >= middle) {
                val inset = wholePixels((below - middle - 0.5.dp).coerceAtLeast(0.dp))
                Lines(layout, between = false, GlanceModifier.fillMaxWidth().height(inset + wholePixels(1.dp)).padding(bottom = inset))
            }
            tiles(GlanceModifier.fillMaxSize())
        }
    } else {
        tiles(modifier)
    }
}

/**
 * The thin lines of a whole row of icons without tiles: those [between] its places, or the ones along them. Also at
 * the empty places of the last row: a whole grid looks calmer than one with lines missing.
 *
 * All are one picture, a pixel high and stretched, because a widget can have only so many views (Glance throws from
 * 500), which views for each icon's lines used up in a widget with 40 or 50 icons.
 */
@Composable
private fun Lines(layout: GridLayout, between: Boolean, modifier: GlanceModifier) {
    val density = LocalContext.current.resources.displayMetrics.density
    val picture = remember(layout.columns, layout.tileWidth, between, density) {
        val place = layout.tileWidth + TILE_GAP
        createBitmap(((place * layout.columns - TILE_GAP).value * density).roundToInt().coerceAtLeast(1), 1).apply {
            fun line(from: Dp, to: Dp) {
                val start = (from.value * density).roundToInt()
                for (x in start until start + ((to - from).value * density).roundToInt().coerceAtLeast(1)) {
                    if (x in 0 until width) setPixel(x, 0, LINE_ALPHA shl 24)
                }
            }
            for (column in 0 until layout.columns) {
                val start = place * column
                if (!between) {
                    line(start + LINE_INSET, start + layout.tileWidth - LINE_INSET)
                } else if (column > 0) {
                    line(start - TILE_GAP / 2 - 0.5.dp, start - TILE_GAP / 2 + 0.5.dp)
                }
            }
        }
    }
    Image(
        provider = ImageProvider(picture),
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.FillBounds,
        colorFilter = ColorFilter.tint(LINE_COLOR),
    )
}

/** [size] in whole pixels, and a bit so that it doesn't get rounded down: the lines are all as thick. */
@Composable
private fun wholePixels(size: Dp): Dp {
    val density = LocalContext.current.resources.displayMetrics.density
    return (((size.value * density).roundToInt() + 0.1f) / density).dp
}

/** How much shorter than the icon's place a line is at each end. */
private val LINE_INSET = 8.dp

/** The picture is see-through, not its tint: before Android 12 a see-through tint wouldn't make it so. */
private const val LINE_ALPHA = 46
private val LINE_COLOR = DayNightColorProvider(day = Color.Black, night = Color.White)

/**
 * The first empty place in the last row of a widget added lately: a plus that opens its settings, to add
 * another tile there. Without one, as later ([WidgetConfig.isNew]), the place does nothing.
 */
@Composable
private fun AddPlace(add: Action, layout: GridLayout) {
    val context = LocalContext.current
    val size = minOf(layout.tileHeight, layout.tileWidth, 40.dp).value.toInt()
    Box(
        modifier = GlanceModifier.fillMaxSize().clickable(add, roundedRipple(R.drawable.widget_ripple_r20)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(
                MdiIcons.render(
                    context, "plus", EntityPresenter.GRAY, dpToPx(context, size), MdiIcons.softBackground(EntityPresenter.GRAY, false),
                )
            ),
            contentDescription = context.getString(R.string.settings_widget_edit),
            modifier = GlanceModifier.size(size.dp).let {
                // The circle is see-through.
                if (LocalTransparent.current) it.circleBacking() else it
            },
        )
    }
}

@Composable
private fun Tile(item: WidgetItem, p: Presentation, states: Map<String, EntityState>, layout: GridLayout) {
    val context = LocalContext.current
    // The tile opens the entity's controls; its icon does the quick action (toggle, run, press),
    // like Mushroom cards. Things without a quick action (sensors), locks and robots open the controls too.
    // The user can make the whole tile do the quick action instead. A group's tile opens the group,
    // its icon switches the group's lights.
    // Either can be set to something else, e.g. a garage door's sensor whose tap presses the button
    // that opens it.
    val body = itemAction(context, item, p, states, item.effectiveTapAction)
    // An icon without an action of its own does what the tile does.
    val quick = itemAction(context, item, p, states, item.effectiveIconAction) ?: body
    // HA joins device and entity names with a double space now and then ("Kitchen  Table light").
    // A space at the end would push a centered name aside.
    val name = p.name.replace(Regex("\\s+"), " ").trim()
    if (layout.look == TileLook.ICON) {
        IconTile(item, p, name, quick, layout)
        return
    }
    if (layout.look == TileLook.APP) {
        AppIconTile(item, p, name, quick, layout)
        return
    }
    val modifier = GlanceModifier
        .fillMaxSize()
        .fill(p, R.dimen.widget_tile_radius, R.drawable.widget_shape_r20, if (p.highlight) R.drawable.widget_glass_on_r20 else R.drawable.widget_glass_r20)
        .let { if (body != null) it.clickable(body, roundedRipple(R.drawable.widget_ripple_r20)) else it }
    val nameStyle = TextStyle(color = textColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
    val stateStyle = TextStyle(color = quietColor(), fontSize = 13.sp)

    // A group whose summary is turned off has none.
    val state = p.stateText.takeIf { it.isNotEmpty() && (layout.states || showsReading(item)) }

    if (layout.look > TileLook.ROW) {
        SmallTile(item, p, name, quick, layout, modifier)
    } else if (layout.look == TileLook.TALL) {
        // Mushroom's vertical card: big icon on top, centered name and state below.
        // It gives way to larger text: the padding, the gap and the text come first.
        val room = layout.tileHeight - 28.dp - ROW_TEXT * context.resources.configuration.fontScale
        val iconSize = minOf(if (layout.tileHeight >= 130.dp) 56 else 48, room.value.toInt())
        Column(
            modifier = modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TileIcon(p, iconSize, p.stateText.takeIf { state == null && it.isNotEmpty() }, quick)
            Spacer(GlanceModifier.height(8.dp))
            Text(text = name, maxLines = 1, style = nameStyle.copy(textAlign = TextAlign.Center))
            if (state != null) Text(text = state, maxLines = 1, style = stateStyle.copy(textAlign = TextAlign.Center))
        }
    } else {
        // Low tiles (a title above, two rows in a 4x2 widget) get a smaller icon and a one-line
        // name, so the state below it is never cut off. Narrow tiles (two columns on a 360dp
        // phone) get a smaller icon and less padding, so the name keeps about 70dp.
        // Larger text gets the room of the padding too, so it is never cut off.
        val fontScale = context.resources.configuration.fontScale
        val compact = layout.tileHeight < maxOf(80.dp, 57.5.dp * fontScale + 20.dp)
        val iconSize = if (compact || layout.narrow) 36 else 42
        Row(
            modifier = modifier.padding(horizontal = if (layout.narrow) 8.dp else 12.dp, vertical = if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TileIcon(p, iconSize, p.stateText.takeIf { state == null && it.isNotEmpty() }, quick)
            Spacer(GlanceModifier.width(if (layout.narrow) 8.dp else if (compact) 10.dp else 12.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                // Two lines of name plus the state need about 70dp with the compact padding, and more
                // with larger text. Without the state its room is the name's.
                val twoLines = (if (state != null) 57.5.dp else 40.dp) * fontScale + if (compact) 12.dp else 20.dp
                val lines = if (layout.tileHeight >= twoLines) 2 else 1
                Text(text = name, maxLines = lines, style = nameStyle)
                if (state != null) Text(text = state, maxLines = 1, style = stateStyle)
            }
        }
    }
}

/** The icon of [p] on its circle, on a tile or a glass chip; a tap on it does [quick]. */
@Composable
private fun TileIcon(p: Presentation, size: Int, description: String?, quick: Action?) {
    val context = LocalContext.current
    val glass = LocalGlass.current
    // On glass a circle in the full color says that the entity is on: the color of the glass gives way to the text.
    val solid = glass && p.highlight
    val off = glass && !p.highlight && !p.active
    val circle = when {
        solid -> p.color or (0xFF shl 24)
        off -> AndroidColor.TRANSPARENT
        else -> MdiIcons.softBackground(p.color, p.active)
    }
    Image(
        provider = ImageProvider(
            MdiIcons.render(context, p.icon, if (solid) Glass.iconOn(p.color) else p.color, dpToPx(context, size), circle)
        ),
        contentDescription = description,
        colorFilter = if (off) ColorFilter.tint(quietColor()) else null,
        modifier = GlanceModifier.size(size.dp)
            .let { if (glass && !solid) it.circleBacking() else it }
            .let { if (quick != null) it.clickable(quick) else it },
    )
}

/** Behind a see-through circle where the wallpaper would show through it. */
@Composable
private fun GlanceModifier.circleBacking(): GlanceModifier =
    background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(GlanceTheme.colors.widgetBackground))

/** A tile too narrow for the name and state beside the icon, see [TileLook.STACKED] and [TileLook.LABELED]. */
@Composable
private fun SmallTile(item: WidgetItem, p: Presentation, name: String, quick: Action?, layout: GridLayout, modifier: GlanceModifier) {
    val context = LocalContext.current
    val stacked = layout.look == TileLook.STACKED
    val reading = showsReading(item)
    val title = if (!stacked && reading) p.stateText else name
    val nameOnly = stacked && !layout.states && !reading
    val state = p.stateText.takeIf { stacked && !nameOnly && it.isNotEmpty() }
    // The room for a second line is kept for short names too, so the icons are all as large.
    val secondLine = if (nameOnly) SMALL_NAME_LINE else if (state != null) SMALL_STATE_LINE else 0.dp
    val textHeight = (SMALL_NAME_LINE + secondLine) * context.resources.configuration.fontScale
    val iconSize = minOf((minOf(layout.tileHeight - textHeight, layout.tileWidth) - SMALL_TILE_PADDING * 2).value, 48f).toInt()
    Column(
        modifier = modifier.padding(SMALL_TILE_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Below that, the text alone is easier to read.
        if (iconSize >= MIN_ICON) {
            TileIcon(p, iconSize, hiddenText(p, name, title, state), quick)
        }
        SmallTitle(title, maxLines = if (nameOnly) 2 else 1)
        if (state != null) {
            Text(
                text = state,
                maxLines = 1,
                style = TextStyle(color = quietColor(), fontSize = 11.sp, textAlign = TextAlign.Center),
            )
        }
    }
}

/**
 * [TileLook.ICON]: just the icon on its circle, see [loneIconSize], with no tile around it. A sensor's has
 * its reading on a badge over the bottom of the circle, so all circles are as large and in one line.
 * With nothing else to tap, all of its room does what the icon does.
 */
@Composable
private fun IconTile(item: WidgetItem, p: Presentation, name: String, quick: Action?, layout: GridLayout) {
    val reading = if (showsReading(item)) p.stateText else null
    val iconSize = loneIconSize(layout.tileWidth, layout.tileHeight).value.toInt()
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            // It rounds the ripple. With a reading at the bottom it would cut the corners off the text.
            .let { if (reading == null) it.cornerRadius(R.dimen.widget_tile_radius) else it }
            .let { if (quick != null) it.clickable(quick, roundedRipple(R.drawable.widget_ripple_r20)) else it },
        contentAlignment = Alignment.Center,
    ) {
        // Without the icon, which says the name to a screen reader, the reading says it.
        IconWithReading(p, iconSize, reading, layout, hiddenText(p, name, reading, null), alone = "$name, $reading", (layout.tileHeight - iconSize.dp) / 2)
    }
}

/**
 * [TileLook.APP]: like the launcher's app icons, the icon's circle with the name below it and no
 * tile around it. The circle's color says that it is on, and all of it does what the icon does.
 */
@Composable
private fun AppIconTile(item: WidgetItem, p: Presentation, name: String, quick: Action?, layout: GridLayout) {
    val context = LocalContext.current
    val reading = if (showsReading(item)) p.stateText else null
    val fontScale = context.resources.configuration.fontScale
    val labelHeight = appLabelHeight(fontScale)
    val iconSize = appIconSize(layout.tileWidth, layout.tileHeight, fontScale).value.toInt()
    val growth = appNameGrowth(iconSize.dp)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .let { if (quick != null) it.clickable(quick, roundedRipple(R.drawable.widget_ripple_r20)) else it },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconWithReading(p, iconSize, reading, layout, hiddenText(p, name, name, reading), alone = null, overhang = 0.dp)
        val gap = minOf(APP_GAP, layout.tileHeight - labelHeight - iconSize.dp + 2.dp)
        if (LocalTransparent.current) {
            // Glance's Text has no shadow, which keeps white readable over a light wallpaper.
            AndroidRemoteViews(
                RemoteViews(context.packageName, R.layout.widget_app_label).apply {
                    setTextViewText(R.id.widget_app_label, name)
                    setTextViewTextSize(R.id.widget_app_label, TypedValue.COMPLEX_UNIT_SP, APP_NAME_SIZE + growth)
                    setViewPadding(R.id.widget_app_label, dpToPx(context, 2), dpToPx(context, gap.value.toInt()), dpToPx(context, 2), 0)
                },
                GlanceModifier.fillMaxWidth().wrapContentHeight(),
            )
        } else {
            // Close to the bottom of a small widget its rounded corners would cut a long name off.
            val below = (layout.tileHeight - iconSize.dp - gap - (labelHeight - 2.dp)) / 2 + verticalPadding()
            val inset = maxOf(cornerInset(LocalSize.current.height, below, fontScale) - sidePadding(), 0.dp)
            Text(
                text = name,
                maxLines = 1,
                modifier = GlanceModifier.padding(start = inset, top = gap, end = inset),
                style = TextStyle(color = textColor(), fontSize = (APP_NAME_SIZE + growth).sp, textAlign = TextAlign.Center),
            )
        }
    }
}

/**
 * The icon of [p] on its circle, a sensor's with its [reading] on a badge over the circle's bottom. The
 * badge hangs up to half out of the circle, if there is [overhang] room below it. With no room for an icon
 * above the badge it is just the badge, which says [alone] to a screen reader.
 */
@Composable
private fun IconWithReading(
    p: Presentation, size: Int, reading: String?, layout: GridLayout, description: String?, alone: String?, overhang: Dp,
) {
    val app = layout.look == TileLook.APP
    if (reading == null) {
        IconCircle(p, size, 0.dp, description, app)
        return
    }
    val badgeHeight = SMALL_STATE_LINE * LocalContext.current.resources.configuration.fontScale
    val out = minOf(overhang, badgeHeight / 2)
    val covered = badgeHeight - out
    if (size.dp - covered < MIN_ICON.dp) {
        Badge(reading, layout.tileWidth, description = alone)
        return
    }
    Box(modifier = GlanceModifier.fillMaxWidth().height(size.dp + out * 2), contentAlignment = Alignment.Center) {
        IconCircle(p, size, covered, description, app)
        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Badge(reading, layout.tileWidth)
        }
    }
}

/** The icon of [p] on its circle, in the part of it above the bottom [covered] by a badge. */
@Composable
private fun IconCircle(p: Presentation, size: Int, covered: Dp, description: String?, app: Boolean) {
    val context = LocalContext.current
    // The circle says that the entity is on, as the whole tile does in the larger looks. Among apps, whose
    // circles are mostly white, a gray one would look disabled: there one that is off is just its backing,
    // with a darker icon.
    val plain = app && LocalTransparent.current && !p.active && !p.highlight
    val circle = when {
        p.highlight -> MdiIcons.tileTint(p.color)
        plain -> AndroidColor.TRANSPARENT
        else -> MdiIcons.softBackground(p.color, p.active)
    }
    Image(
        provider = ImageProvider(
            MdiIcons.render(
                context, p.icon, p.color, dpToPx(context, size), circle, dpToPx(context, covered.value.roundToInt()),
                even = true,
            )
        ),
        contentDescription = description,
        colorFilter = if (plain) ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant) else null,
        modifier = GlanceModifier.size(size.dp).let {
            // The circle is see-through.
            if (LocalTransparent.current) it.circleBacking() else it
        },
    )
}

/** A sensor's reading over its icon's circle. On a narrow tile the room is the text's. */
@Composable
private fun Badge(text: String, tileWidth: Dp, description: String? = null) {
    Box(
        modifier = GlanceModifier
            .roundedBackground(GlanceTheme.colors.surfaceVariant, R.dimen.widget_badge_radius, R.drawable.widget_shape_r8)
            .padding(horizontal = if (tileWidth < 56.dp) 2.dp else 4.dp),
    ) {
        Text(
            text = text,
            maxLines = 1,
            modifier = if (description != null) GlanceModifier.semantics { contentDescription = description } else GlanceModifier,
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 11.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun SmallTitle(text: String, maxLines: Int = 1) {
    Text(
        text = text,
        maxLines = maxLines,
        style = TextStyle(color = textColor(), fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
    )
}

/** What a small tile has no room to show of the name and state, for screen readers. */
private fun hiddenText(p: Presentation, name: String, title: String?, state: String?): String? =
    listOf(name, p.stateText).filter { it.isNotEmpty() && it != title && it != state }.joinToString().ifEmpty { null }

/** A sensor is there for its reading. A missing one's name says more, as on a chip. */
@Composable
private fun showsReading(item: WidgetItem): Boolean =
    item.entityId.substringBefore('.') in READING_DOMAINS && item.entityId !in LocalWidgetStates.current.missing

/** In dp: a smaller icon is left out when there is text to show instead. */
private const val MIN_ICON = 16

/** Domains whose small tiles show the state rather than the name. */
private val READING_DOMAINS = setOf("sensor", "number", "input_number")

@Composable
private fun Message(text: String, action: Action) {
    Box(
        modifier = GlanceModifier.fillMaxSize().clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, textAlign = TextAlign.Center),
        )
    }
}

/**
 * Home Assistant rejected the token: unlike a network outage, this doesn't pass by itself, so the
 * widget says so instead of showing stale tiles, and a tap opens the server settings.
 */
@Composable
private fun TokenRejectedMessage() {
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(MainActivity.editServerIntent(context))),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(MdiIcons.render(context, "key-alert-outline", AndroidColor.WHITE, dpToPx(context, 28), null)),
            contentDescription = null,
            colorFilter = ColorFilter.tint(GlanceTheme.colors.error),
            modifier = GlanceModifier.size(28.dp),
        )
        Spacer(GlanceModifier.height(6.dp))
        Text(
            text = context.getString(R.string.widget_token_rejected),
            maxLines = 2,
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
        )
        Text(
            text = context.getString(R.string.widget_token_rejected_action),
            maxLines = 2,
            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center),
        )
    }
}

private fun detailsAction(context: Context, item: WidgetItem): Action =
    actionStartActivity(
        if (item.isGroup) GroupControlActivity.intent(context, item) else EntityControlActivity.intent(context, item)
    )

/**
 * What tapping [item] (shown as [p]) does as [action] says: open its controls, do its quick action
 * (or open its controls if it has none), run another entity's quick action (or open the controls if
 * that one can't be run now), or nothing (null).
 */
private fun itemAction(
    context: Context,
    item: WidgetItem,
    p: Presentation,
    states: Map<String, EntityState>,
    action: ItemAction,
): Action? {
    val details = detailsAction(context, item)
    return when (action.action) {
        ActionType.MORE_INFO -> details
        ActionType.QUICK_ACTION -> p.tap.toGlanceAction(context, item, GroupPresenter.iconEntityName(item, states) ?: p.name) ?: details
        ActionType.RUN_ENTITY -> action.target?.let { target ->
            val state = states[target]
            EntityPresenter.quickActionOf(target, state)?.toGlanceAction(context, item, state?.friendlyName ?: target)
        } ?: details
        ActionType.NONE -> null
    }
}

/**
 * What the quick action of [item] does when tapped: calls the service, or first opens a dialog that
 * asks, if [item] is set to ask ([WidgetItem.confirmFor]); [name] is what the dialog asks about.
 */
private fun TapAction.toGlanceAction(context: Context, item: WidgetItem, name: String): Action? = when (this) {
    is TapAction.Service -> {
        val trigger = Trigger(name, entityIds ?: listOf(item.entityId), domain, service, optimisticState = optimisticState)
        if (trigger.needsConfirmation(item)) {
            actionStartActivity(trigger.confirmIntent(context))
        } else {
            actionRunCallback<ServiceAction>(
                actionParametersOf(
                    *listOfNotNull(
                        ActionKeys.entity to item.entityId,
                        ActionKeys.domain to domain,
                        ActionKeys.service to service,
                        optimisticState?.let { ActionKeys.optimistic to it },
                        entityIds?.let { ActionKeys.entities to it.joinToString(",") },
                    ).toTypedArray()
                )
            )
        }
    }
    TapAction.OpenApp -> null
}

private fun dpToPx(context: Context, dp: Int): Int = (dp * context.resources.displayMetrics.density).roundToInt()

/**
 * [content], the chip or tile of [p], on the widget's color when the widget has no background: the fill
 * of one that is on is see-through ([background]) from Android 12 on.
 */
@Composable
private fun Backed(p: Presentation, @DimenRes radius: Int, content: @Composable () -> Unit) {
    if (LocalTransparent.current && !LocalGlass.current && p.highlight && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Box(modifier = GlanceModifier.background(GlanceTheme.colors.widgetBackground).cornerRadius(radius)) { content() }
    } else {
        content()
    }
}

/** The fill of the chip or tile of [p]: glass ([glassShape] before Android 12), or a color ([shape]). */
@Composable
private fun GlanceModifier.fill(
    p: Presentation, @DimenRes radius: Int, @DrawableRes shape: Int, @DrawableRes glassShape: Int,
): GlanceModifier =
    if (LocalGlass.current) glassBackground(p.color.takeIf { p.highlight }, radius, glassShape) else roundedBackground(p.background(), radius, shape)

/** A chip's or tile's fill without glass: the entity's color when it is on, otherwise the neutral surface. */
@Composable
private fun Presentation.background(): ColorProvider {
    if (!highlight) return GlanceTheme.colors.surfaceVariant
    val tint = MdiIcons.tileTint(color)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return ColorProvider(Color(tint))
    // Before Android 12 the fill is a tinted shape (see roundedBackground), and a tint can't be
    // see-through: it is mixed with the white shape. So mix it with the widget background here,
    // for light and dark mode both. Like every color before Android 12 it is fixed when the widget
    // is drawn; HassTilesApp redraws the widgets when the night mode changes.
    val context = LocalContext.current
    val background = GlanceTheme.colors.widgetBackground
    return remember(tint, background) { mixedDayNight(context, tint, background) }
}

private fun mixedDayNight(context: Context, tint: Int, background: ColorProvider): ColorProvider {
    fun over(night: Boolean): Color {
        val config = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        val base = background.getColor(context.createConfigurationContext(config)).toArgb()
        return Color(ColorUtils.compositeColors(tint, base))
    }
    return DayNightColorProvider(day = over(night = false), night = over(night = true))
}
