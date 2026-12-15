package io.github.kopecmi8.hasstiles.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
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
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.ui.ConfigureActivity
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

private val HA_PACKAGES = listOf("io.homeassistant.companion.android", "io.homeassistant.companion.android.minimal")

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
    val openHa = remember {
        HA_PACKAGES.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }
            ?.let { actionStartActivity(it) }
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(24.dp)
            .padding(10.dp),
    ) {
        when {
            !server.isConfigured -> Message(context.getString(R.string.widget_not_connected), configure)
            config.items.isEmpty() -> Message(context.getString(R.string.widget_empty), configure)
            else -> {
                val chips = config.items.filter { it.style == ItemStyle.CHIP }
                val tiles = config.items.filter { it.style == ItemStyle.TILE }

                if (!config.title.isNullOrBlank()) Header(config.title, configure)
                if (chips.isNotEmpty()) {
                    ChipRow(chips, states, openHa)
                    Spacer(GlanceModifier.height(8.dp))
                }
                if (tiles.isNotEmpty()) TileGrid(tiles, states, openHa ?: configure)
            }
        }
    }
}

@Composable
private fun Header(title: String, configure: Action) {
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight().clickable(configure),
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium),
        )
        Image(
            provider = ImageProvider(MdiIcons.render(context, "refresh", Color.WHITE, dpToPx(context, 20), null)),
            contentDescription = context.getString(R.string.refresh),
            colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
            modifier = GlanceModifier.size(20.dp).clickable(actionRunCallback<RefreshAction>()),
        )
    }
}

@Composable
private fun ChipRow(chips: List<WidgetItem>, states: Map<String, EntityState>, openHa: Action?) {
    val context = LocalContext.current
    // Widgets allow at most 10 children per row: 5 chips + 4 spacers.
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        chips.take(5).forEachIndexed { index, item ->
            if (index > 0) Spacer(GlanceModifier.width(6.dp))
            val p = EntityPresenter.present(context, item, states[item.entityId])
            val action = p.tap.toGlanceAction(item.entityId) ?: openHa
            Row(
                modifier = GlanceModifier
                    .background(GlanceTheme.colors.surfaceVariant)
                    .cornerRadius(18.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .let { if (action != null) it.clickable(action) else it },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    provider = ImageProvider(MdiIcons.render(context, p.icon, p.color, dpToPx(context, 16), null)),
                    contentDescription = null,
                    modifier = GlanceModifier.size(16.dp),
                )
                Spacer(GlanceModifier.width(5.dp))
                Text(
                    text = p.stateText,
                    maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                )
            }
        }
    }
}

@Composable
private fun TileGrid(tiles: List<WidgetItem>, states: Map<String, EntityState>, fallback: Action) {
    val width = LocalSize.current.width
    val columns = when {
        width < 190.dp -> 1
        width < 330.dp -> 2
        else -> 3
    }
    val rows = tiles.chunked(columns)

    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
        items(rows) { row ->
            Row(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
                for (column in 0 until columns) {
                    if (column > 0) Spacer(GlanceModifier.width(6.dp))
                    Box(modifier = GlanceModifier.defaultWeight()) {
                        row.getOrNull(column)?.let { Tile(it, states[it.entityId], fallback) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tile(item: WidgetItem, state: EntityState?, fallback: Action) {
    val context = LocalContext.current
    val p = EntityPresenter.present(context, item, state)
    val action = p.tap.toGlanceAction(item.entityId) ?: fallback

    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(GlanceTheme.colors.surfaceVariant)
            .cornerRadius(16.dp)
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .clickable(action),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(
                MdiIcons.render(context, p.icon, p.color, dpToPx(context, 36), MdiIcons.softBackground(p.color, p.active))
            ),
            contentDescription = null,
            modifier = GlanceModifier.size(36.dp),
        )
        Spacer(GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = p.name,
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            )
            Text(
                text = p.stateText,
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
            )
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
