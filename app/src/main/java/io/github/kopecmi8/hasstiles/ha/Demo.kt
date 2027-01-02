package io.github.kopecmi8.hasstiles.ha

import android.content.Context
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.widget.WidgetDrawer

/**
 * Trying the app without a Home Assistant: its settings then point to [DemoHome] instead of a server. A
 * widget added meanwhile comes with something on it, to be tried or changed.
 */
object Demo {
    /** Starts the demo, and returns the settings it goes by. Widgets added before, still empty, show its home too. */
    suspend fun start(context: Context): ServerSettings {
        DemoHome.reset()
        StateRepository.clear()
        val server = ServerSettings(homeUrl = DemoHome.URL, token = "demo")
        Settings.saveServer(context, server)
        HaEndpoint.settingsSaved()
        fill(context, WidgetConfigStore.placedWidgetIds(context), emptied = true)
        return server
    }

    /** In the demo, puts its home on those of [appWidgetIds] that weren't set up yet. */
    suspend fun fillNew(context: Context, appWidgetIds: Collection<Int>) {
        if (Settings.server(context).isDemo) fill(context, appWidgetIds, emptied = false)
    }

    private suspend fun fill(context: Context, appWidgetIds: Collection<Int>, emptied: Boolean) {
        if (!WidgetConfigStore.fill(context, appWidgetIds, sampleItems(context), emptied)) return
        // The states first, so the widget never shows names without them.
        RefreshWorker.refresh(context)
        WidgetDrawer.drawAllSoon(context)
        // A widget added straight from the app's button may never open its settings, which would start them.
        LiveUpdateService.start(context)
    }

    /**
     * Takes the demo's home off the widgets it was put on, as the server to be saved knows nothing about it.
     * To be called before that is saved: cut short in between, it is still the demo, and can be left again.
     */
    suspend fun clearWidgets(context: Context) = WidgetConfigStore.clearFilled(context)

    /** The demo is over, as another server was just saved. */
    fun end(context: Context) {
        StateRepository.clear()
        DemoHome.reset()
        WidgetDrawer.drawAllSoon(context)
    }

    /** What a new widget shows: a bit of everything, on the 4x2 cells it takes at first. */
    internal fun sampleItems(context: Context): List<WidgetItem> {
        val livingRoom = DemoHome.scenario(context).areas.first { it.id == "living_room" }
        val group = WidgetItem.group(
            livingRoom.name, livingRoom.icon,
            listOf("light.living_room", "light.reading_lamp", "climate.living_room", "cover.living_room_blind", "media_player.living_room_tv"),
        )
        fun chip(entityId: String) = WidgetItem(entityId, style = ItemStyle.CHIP)
        return listOf(
            chip("sensor.outdoor_temperature"), chip("sensor.power_usage"), chip("switch.garden_lights"),
            group,
            WidgetItem("light.kitchen"), WidgetItem("climate.living_room"),
            WidgetItem("lock.front_door"), WidgetItem("cover.garage_door"), WidgetItem("vacuum.robot"),
        )
    }
}
