package io.github.kopecmi8.hasstiles.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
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
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TapMode
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ui.ConfigureActivity
import io.github.kopecmi8.hasstiles.ui.EntityControlActivity
import io.github.kopecmi8.hasstiles.ui.MainActivity
import kotlin.math.roundToInt

/**
 * One home-screen widget: an optional title, a row of chips and a grid of Mushroom-style tiles.
 * The grid scrolls when there are more tiles than fit.
 */
class HassTilesWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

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
            val states by StateRepository.states.collectAsState()

            GlanceTheme {
                WidgetContent(appWidgetId, config, server, states)
            }
        }
    }
}

@Composable
private fun WidgetContent(
    appWidgetId: Int,
    config: WidgetConfig,
    server: ServerSettings,
    states: Map<String, EntityState>,
) {
    val context = LocalContext.current
    val configure = actionStartActivity(
        Intent(context, ConfigureActivity::class.java)
            .setData("hasstiles://configure/$appWidgetId".toUri())
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .roundedBackground(GlanceTheme.colors.widgetBackground, R.dimen.widget_radius, R.drawable.widget_shape_r24)
            .padding(10.dp),
    ) {
        when {
            !server.isConfigured -> Message(context.getString(R.string.widget_not_connected), configure)
            server.tokenRejected -> TokenRejectedMessage()
            config.items.isEmpty() -> Message(context.getString(R.string.widget_empty), configure)
            else -> {
                val chips = config.items.filter { it.style == ItemStyle.CHIP }
                val tiles = config.items.filter { it.style == ItemStyle.TILE }

                if (!config.title.isNullOrBlank()) Header(config.title, configure)
                val chipViews = chips.map { item ->
                    val p = EntityPresenter.present(context, item, states[item.entityId])
                    ChipView(item, p, chipText(p, item.entityId))
                }
                val chipLines = wrapChips(chipViews, LocalSize.current.width - 20.dp)
                if (chipLines.isNotEmpty()) {
                    ChipLines(chipLines)
                    Spacer(GlanceModifier.height(8.dp))
                }
                // Widget height minus padding, title row and chip rows.
                val chipsHeight = if (chipLines.isEmpty()) 0.dp else
                    CHIP_HEIGHT * chipLines.size + CHIP_GAP * (chipLines.size - 1) + 8.dp
                val gridHeight = LocalSize.current.height - 20.dp -
                    (if (!config.title.isNullOrBlank()) HEADER_HEIGHT else 0.dp) - chipsHeight
                if (tiles.isNotEmpty()) TileGrid(tiles, states, gridHeight)
            }
        }
    }
}

@Composable
private fun Header(title: String, configure: Action) {
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(HEADER_HEIGHT).padding(start = 4.dp, end = 2.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight().clickable(configure),
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium),
        )
        Image(
            provider = ImageProvider(MdiIcons.render(context, "refresh", AndroidColor.WHITE, dpToPx(context, 20), null)),
            contentDescription = context.getString(R.string.refresh),
            colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
            modifier = GlanceModifier.size(20.dp).clickable(actionRunCallback<RefreshAction>()),
        )
    }
}

private val HEADER_HEIGHT = 30.dp

private data class ChipView(val item: WidgetItem, val p: Presentation, val text: String)

private val CHIP_GAP = 6.dp
// R.dimen.widget_chip_radius is half of CHIP_HEIGHT: keep them in step.
private val CHIP_HEIGHT = 34.dp
private const val MAX_CHIP_LINES = 3

/** Domains whose state ("On · 65 %") says little without a name; their chips show the name. */
private val NAMED_CHIP_DOMAINS = setOf(
    "light", "switch", "fan", "input_boolean", "cover", "lock", "climate", "media_player", "scene",
    "script", "button", "input_button", "automation", "vacuum", "humidifier", "siren", "valve",
)

/** The name for things you switch (the tint says if they're on), the reading for sensors. */
private fun chipText(p: Presentation, entityId: String): String =
    (if (entityId.substringBefore('.') in NAMED_CHIP_DOMAINS) p.name else p.stateText)
        .replace(Regex("\\s+"), " ")

/** Rough width of a chip: padding, icon, gap, and about 6.7dp per character at 13sp. */
private fun chipWidth(text: String): Dp = (12 + 18 + 5 + 12).dp + (text.length * 6.7f).dp

/**
 * Wraps chips into lines that fit [width] instead of squeezing them into one. Widgets allow at
 * most 10 children per row, so a line holds up to 5 chips with their gaps.
 */
private fun wrapChips(chips: List<ChipView>, width: Dp): List<List<ChipView>> {
    val lines = mutableListOf<MutableList<ChipView>>()
    var used = 0.dp
    for (chip in chips) {
        val w = minOf(chipWidth(chip.text), width)
        val line = lines.lastOrNull()
        if (line == null || line.size == 5 || used + CHIP_GAP + w > width) {
            if (lines.size == MAX_CHIP_LINES) break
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
private fun ChipLines(lines: List<List<ChipView>>) {
    val context = LocalContext.current
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        lines.forEachIndexed { lineIndex, line ->
            if (lineIndex > 0) Spacer(GlanceModifier.height(CHIP_GAP))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                line.forEachIndexed { index, (item, p, text) ->
                    if (index > 0) Spacer(GlanceModifier.width(CHIP_GAP))
                    val details = detailsAction(context, item)
                    val action = if (item.tapMode == TapMode.QUICK) p.tap.toGlanceAction(item.entityId) ?: details else details
                    Row(
                        modifier = GlanceModifier
                            .height(CHIP_HEIGHT)
                            .roundedBackground(p.background(), R.dimen.widget_chip_radius, R.drawable.widget_shape_r17)
                            .padding(horizontal = 12.dp)
                            .let { if (action != null) it.clickable(action, roundedRipple(R.drawable.widget_ripple_r17)) else it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            provider = ImageProvider(MdiIcons.render(context, p.icon, p.color, dpToPx(context, 18), null)),
                            contentDescription = null,
                            modifier = GlanceModifier.size(18.dp),
                        )
                        Spacer(GlanceModifier.width(5.dp))
                        Text(
                            text = text,
                            maxLines = 1,
                            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                }
            }
        }
    }
}

/** How the tiles are laid out for the current widget size and number of tiles. */
private data class GridLayout(val columns: Int, val tileHeight: Dp, val vertical: Boolean, val fits: Boolean)

private val GAP = 8.dp
private val MIN_TILE_WIDTH = 150.dp
private val MIN_TILE_HEIGHT = 56.dp
private val VERTICAL_FROM = 104.dp

/** A Glance Column holds at most 10 children; more rows than that always scroll. */
private const val MAX_FIXED_ROWS = 10

/**
 * Columns are at least [MIN_TILE_WIDTH] wide, so names don't get cut off. When all rows fit, they
 * share the widget's height exactly; tall tiles switch to Mushroom's vertical layout with a big
 * icon. When there are more tiles than fit, they keep a comfortable height and scroll.
 */
private fun gridLayout(count: Int, width: Dp, height: Dp): GridLayout {
    val maxColumns = ((width + GAP) / (MIN_TILE_WIDTH + GAP)).toInt().coerceIn(1, 4)
    val columns = minOf(maxColumns, count).coerceAtLeast(1)
    val rows = (count + columns - 1) / columns
    val fitted = (height - GAP * (rows - 1)) / rows
    val fits = fitted >= MIN_TILE_HEIGHT && rows <= MAX_FIXED_ROWS
    val tileHeight = if (fits) fitted else MIN_TILE_HEIGHT
    return GridLayout(columns, tileHeight, vertical = tileHeight >= VERTICAL_FROM, fits = fits)
}

@Composable
private fun TileGrid(tiles: List<WidgetItem>, states: Map<String, EntityState>, availableHeight: Dp) {
    val width = LocalSize.current.width - 20.dp
    val layout = gridLayout(tiles.size, width, availableHeight)
    val rows = tiles.chunked(layout.columns)

    @Composable
    fun TileRow(row: List<WidgetItem>, modifier: GlanceModifier) {
        Row(modifier = modifier) {
            for (column in 0 until layout.columns) {
                if (column > 0) Spacer(GlanceModifier.width(GAP))
                Box(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                    row.getOrNull(column)?.let { Tile(it, states[it.entityId], layout) }
                }
            }
        }
    }

    if (layout.fits) {
        // Rows share the height by weight, so they fill the widget whatever size the launcher gives.
        Column(modifier = GlanceModifier.fillMaxSize()) {
            rows.forEachIndexed { index, row ->
                TileRow(
                    row,
                    GlanceModifier.fillMaxWidth().defaultWeight().padding(top = if (index > 0) GAP else 0.dp),
                )
            }
        }
    } else {
        LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
            itemsIndexed(rows) { index, row ->
                TileRow(
                    row,
                    GlanceModifier.fillMaxWidth().height(layout.tileHeight + if (index < rows.lastIndex) GAP else 0.dp)
                        .padding(bottom = if (index < rows.lastIndex) GAP else 0.dp),
                )
            }
        }
    }
}

@Composable
private fun Tile(item: WidgetItem, state: EntityState?, layout: GridLayout) {
    val context = LocalContext.current
    val p = EntityPresenter.present(context, item, state)
    // The tile opens the entity's controls; its icon does the quick action (toggle, run, press),
    // like Mushroom cards. Things without a quick action (sensors, locks) open the controls too.
    // The user can make the whole tile do the quick action instead.
    val details = detailsAction(context, item)
    val quick = p.tap.toGlanceAction(item.entityId) ?: details
    val body = if (item.tapMode == TapMode.QUICK) quick else details
    // HA joins device and entity names with a double space now and then ("Kitchen  Table light").
    val name = p.name.replace(Regex("\\s+"), " ")
    val modifier = GlanceModifier
        .fillMaxSize()
        .roundedBackground(p.background(), R.dimen.widget_tile_radius, R.drawable.widget_shape_r20)
        .clickable(body, roundedRipple(R.drawable.widget_ripple_r20))
    val nameStyle = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    val stateStyle = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp)

    if (layout.vertical) {
        // Mushroom's vertical card: big icon on top, centered name and state below.
        val iconSize = if (layout.tileHeight >= 130.dp) 56 else 48
        Column(
            modifier = modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(
                    MdiIcons.render(context, p.icon, p.color, dpToPx(context, iconSize), MdiIcons.softBackground(p.color, p.active))
                ),
                contentDescription = null,
                modifier = GlanceModifier.size(iconSize.dp).clickable(quick),
            )
            Spacer(GlanceModifier.height(8.dp))
            Text(text = name, maxLines = 1, style = nameStyle.copy(textAlign = TextAlign.Center))
            Text(text = p.stateText, maxLines = 1, style = stateStyle.copy(textAlign = TextAlign.Center))
        }
    } else {
        // Low tiles (a title above, two rows in a 4x2 widget) get a smaller icon and a one-line
        // name, so the state below it is never cut off.
        val compact = layout.tileHeight < 80.dp
        val iconSize = if (compact) 36 else 42
        Row(
            modifier = modifier.padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(
                    MdiIcons.render(context, p.icon, p.color, dpToPx(context, iconSize), MdiIcons.softBackground(p.color, p.active))
                ),
                contentDescription = null,
                modifier = GlanceModifier.size(iconSize.dp).clickable(quick),
            )
            Spacer(GlanceModifier.width(if (compact) 10.dp else 12.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                // Two lines of name plus the state need about 70dp with the compact padding.
                Text(text = name, maxLines = if (layout.tileHeight >= 70.dp) 2 else 1, style = nameStyle)
                Text(text = p.stateText, maxLines = 1, style = stateStyle)
            }
        }
    }
}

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
    actionStartActivity(EntityControlActivity.intent(context, item))

private fun TapAction.toGlanceAction(entityId: String): Action? = when (this) {
    is TapAction.Service -> actionRunCallback<ServiceAction>(
        if (optimisticState != null) {
            actionParametersOf(
                ActionKeys.entity to entityId,
                ActionKeys.domain to domain,
                ActionKeys.service to service,
                ActionKeys.optimistic to optimisticState,
            )
        } else {
            actionParametersOf(
                ActionKeys.entity to entityId,
                ActionKeys.domain to domain,
                ActionKeys.service to service,
            )
        }
    )
    TapAction.OpenApp -> null
}

private fun dpToPx(context: Context, dp: Int): Int = (dp * context.resources.displayMetrics.density).roundToInt()

/** A chip's or tile's fill: the entity's color when it is on, otherwise the neutral surface. */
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
