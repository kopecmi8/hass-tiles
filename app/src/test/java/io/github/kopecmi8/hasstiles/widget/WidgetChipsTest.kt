package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.graphics.Rect
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.kopecmi8.hasstiles.data.EntityState
import io.github.kopecmi8.hasstiles.data.GroupTile
import io.github.kopecmi8.hasstiles.data.ItemAction
import io.github.kopecmi8.hasstiles.data.ItemStyle
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.data.StateRepository
import io.github.kopecmi8.hasstiles.data.TileContent
import io.github.kopecmi8.hasstiles.data.WidgetConfig
import io.github.kopecmi8.hasstiles.data.WidgetConfigStore
import io.github.kopecmi8.hasstiles.data.WidgetItem
import io.github.kopecmi8.hasstiles.testing.FakeAndroidKeyStore
import io.github.kopecmi8.hasstiles.ui.ConfigureActivity
import io.github.kopecmi8.hasstiles.ui.EntityControlActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The widget as the launcher inflates it: every chip is in it and can be tapped, whatever the widget's size. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetChipsTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        FakeAndroidKeyStore.install()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        runBlocking { Settings.saveServer(app, ServerSettings("http://ha.invalid:8123", "", "made-up-token")) }
        StateRepository.upsertAll((CHIPS + TILES).mapIndexed { i, id -> EntityState(id, "${1001 + i} W") })
    }

    @Test
    fun `chips that leave no room for tiles scroll together with them`() {
        val widget = widget(CHIPS.take(12), TILES, HEIGHT_4X2)

        assertNotNull(widget.list())
        assertEquals(READINGS.take(12), widget.chips())
        assertEquals(TILES.size, widget.tiles())
    }

    @Test
    fun `chips that leave room for tiles stay above them`() {
        val widget = widget(CHIPS.take(3), TILES.take(2), HEIGHT_4X2)

        assertNull(widget.list())
        assertEquals(READINGS.take(3), widget.chips())
        assertEquals(2, widget.tiles())
    }

    @Test
    fun `a tall widget keeps more than three lines of chips in place`() {
        val widget = widget(CHIPS, TILES, height = 560)

        assertNull(widget.list())
        assertEquals(READINGS, widget.chips())
        assertEquals(TILES.size, widget.tiles())
    }

    @Test
    fun `chips alone in a low widget scroll`() {
        val widget = widget(CHIPS.take(12), emptyList(), height = 100)

        assertNotNull(widget.list())
        assertEquals(READINGS.take(12), widget.chips())
    }

    @Test
    fun `a title takes its room from the chips`() {
        // Three lines of chips and a row of tiles just fit in 4x2, but not below a title.
        assertNull(widget(CHIPS.take(9), TILES.take(2), HEIGHT_4X2).list())

        val titled = widget(CHIPS.take(9), TILES.take(2), HEIGHT_4X2, title = "Solar")

        assertNotNull(titled.list())
        assertEquals(listOf("Solar") + READINGS.take(9), titled.chips())
        assertEquals(2, titled.tiles())
    }

    @Test
    fun `chips and tiles that scroll open the controls of the entity tapped`() {
        val widget = widget(CHIPS.take(12), TILES, HEIGHT_4X2)

        assertEquals("hasstiles://entity/sensor.chip_0", widget.tap(READINGS[0]))
        assertEquals("hasstiles://entity/sensor.chip_11", widget.tap(READINGS[11]))
        assertEquals("hasstiles://entity/sensor.tile_3", widget.tap("sensor.tile_3"))
    }

    @Test
    fun `chips that stay in place open the controls of the entity tapped`() {
        val widget = widget(CHIPS, TILES, height = 560)

        assertEquals("hasstiles://entity/sensor.chip_19", widget.tap(READINGS[19]))
    }

    @Test
    fun `four short readings fit on one line of a widget as wide as the phone`() {
        val readings = listOf("52,3 %", "19,7 °C", "V doku", "5,6 °C")

        assertEquals(1, chipLines(readings))
    }

    @Test
    fun `chips with larger text go to another line instead of being cut off`() {
        RuntimeEnvironment.setFontScale(1.5f)

        assertEquals(2, chipLines(listOf("52,3 %", "19,7 °C", "V doku", "5,6 °C")))
    }

    @Test
    fun `a nearly full line of chips ends in line with the tiles, a shorter one does not`() {
        val readings = listOf("52,3 %", "19,7 °C", "V doku", "5,6 °C")
        StateRepository.upsertAll(CHIPS.zip(readings) { id, reading -> EntityState(id, reading) })
        val density = app.resources.displayMetrics.density
        fun freeAfterLast(count: Int): Float {
            val widget = widget(CHIPS.take(count), TILES.take(2), height = 400)
            val chip = generateSequence(checkNotNull(widget.find(readings[count - 1]))) { it.parent as? View }.first { it.hasOnClickListeners() }
            return WIDTH - 10 - Rect().also { chip.getGlobalVisibleRect(it) }.right / density
        }

        assertEquals(0f, freeAfterLast(4), 1f)
        assertTrue(freeAfterLast(2) > 100)
    }

    @Test
    fun `chips stay together when the launcher doesn't tell the widget's size`() = runBlocking {
        val readings = listOf("1234,5 kWh", "1234,6 kWh")
        StateRepository.upsertAll(CHIPS.zip(readings) { id, reading -> EntityState(id, reading) })
        WidgetConfigStore.save(app, ID, WidgetConfig(null, CHIPS.take(2).map { WidgetItem(it, style = ItemStyle.CHIP) }))
        val parent = AppWidgetHostView(app)
        parent.addView(HassTilesWidget().compose(app, AppWidgetId(ID), options = Bundle()).apply(app, parent))
        parent.layOut(HEIGHT_4X2, WIDTH)

        val (first, second) = readings.map { reading ->
            val chip = generateSequence(checkNotNull(parent.find(reading))) { it.parent as? View }.first { it.hasOnClickListeners() }
            Rect().also { chip.getGlobalVisibleRect(it) }
        }
        assertEquals(6f, (second.left - first.right) / app.resources.displayMetrics.density, 1f)
    }

    /** The number of lines the chips with [readings] take, none of them cut off. */
    private fun chipLines(readings: List<String>, icon: String? = null): Int {
        val ids = CHIPS.take(readings.size)
        StateRepository.upsertAll(ids.zip(readings) { id, reading -> EntityState(id, reading) })
        val views = widget(ids, TILES.take(2), height = 400, icon = icon).let { w -> readings.map { w.find(it) as TextView } }

        views.forEach { assertEquals("${it.text} is cut off", 0, it.layout.getEllipsisCount(0)) }
        return views.map { v -> Rect().also { v.getGlobalVisibleRect(it) }.top }.distinct().size
    }

    @Test
    fun `a chip set to show an attribute shows it instead of the name`() {
        val light = EntityState("light.lamp", "on", buildJsonObject { put("friendly_name", JsonPrimitive("Lamp")); put("brightness", JsonPrimitive(200)) })
        StateRepository.upsertAll(listOf(light))
        val chip = WidgetItem("light.lamp", style = ItemStyle.CHIP)

        assertEquals(listOf("Lamp"), show(listOf(chip)).texts())
        assertEquals(listOf("78 %"), show(listOf(chip.copy(stateContent = listOf("brightness")))).texts())
        val tile = WidgetItem("light.lamp", stateContent = listOf("brightness"))
        assertEquals(listOf("Lamp", "78 %"), show(listOf(tile)).texts())
    }

    @Test
    fun `a chip has the name the user gave it in front of its reading`() {
        val solar = EntityState("sensor.solar", "3.2", buildJsonObject { put("friendly_name", JsonPrimitive("Inverter power")); put("unit_of_measurement", JsonPrimitive("kW")) })
        StateRepository.upsertAll(listOf(solar, EntityState("light.l_0", "on")))
        val chip = WidgetItem("sensor.solar", style = ItemStyle.CHIP)

        val reading = show(listOf(chip)).texts().single()
        assertEquals("Solar · $reading", show(listOf(chip.copy(name = "Solar"))).texts().single())
        // Not twice where the chip is its name anyway, and not where only the name would fit.
        assertEquals(listOf("Lamp"), show(listOf(WidgetItem("light.l_0", name = "Lamp", style = ItemStyle.CHIP))).texts())
        assertEquals(listOf(reading), show(listOf(chip.copy(name = "Solar panels")), width = 85).texts())
    }

    @Test
    fun `a chip's name is left out when a larger font leaves no room for its reading`() {
        val solar = EntityState("sensor.solar", "3.2", buildJsonObject { put("unit_of_measurement", JsonPrimitive("kW")) })
        StateRepository.upsertAll(listOf(solar))
        val chip = WidgetItem("sensor.solar", name = "Solar panels", style = ItemStyle.CHIP)
        fun text() = show(listOf(chip), width = 225).texts().single()

        assertTrue(text(), text().startsWith("Solar panels · "))
        RuntimeEnvironment.setFontScale(1.5f)
        assertFalse(text(), text().startsWith("Solar"))
    }

    @Test
    fun `a chip set to have no icon is just its text, and narrower`() {
        StateRepository.upsertAll(listOf(EntityState("sensor.room", "21.5")))
        val chip = WidgetItem("sensor.room", name = "Room", style = ItemStyle.CHIP)
        fun chipOf(item: WidgetItem): View {
            val text = checkNotNull(show(listOf(item)).find("Room · 21.5"))
            return generateSequence(text) { it.parent as? View }.first { it.hasOnClickListeners() }
        }
        val with = chipOf(chip)
        val without = chipOf(chip.copy(icon = WidgetItem.NO_ICON))

        // The chip's fill is an image too.
        assertEquals(1, with.images() - without.images())
        // The icon with its gap, 22dp, and the text's own padding of 10dp for the icon's of 8dp.
        assertEquals(20f, (with.width - without.width) / app.resources.displayMetrics.density, 1f)
    }

    @Test
    fun `more chips fit on a line without their icons`() {
        val readings = listOf("52,3 %", "19,7 °C", "V doku", "5,6 °C", "48 %")

        assertEquals(2, chipLines(readings))
        assertEquals(1, chipLines(readings, icon = WidgetItem.NO_ICON))
    }

    @Test
    fun `a chip without an icon has one when its entity is missing or it has nothing to say`() {
        StateRepository.remove("sensor.gone")
        StateRepository.upsertAll(listOf(EntityState("sensor.empty", "")))
        fun images(id: String, icon: String?) = show(listOf(WidgetItem(id, icon = icon, style = ItemStyle.CHIP))).images()

        for (id in listOf("sensor.gone", "sensor.empty")) assertEquals(id, images(id, icon = null), images(id, WidgetItem.NO_ICON))
    }

    @Test
    fun `a lock's chip without an icon says its state, which its color doesn't`() {
        fun named(id: String, state: String, name: String) = EntityState(id, state, buildJsonObject { put("friendly_name", JsonPrimitive(name)) })
        StateRepository.upsertAll(listOf(named("lock.door", "locked", "Door"), named("light.lamp", "on", "Lamp"), named("scene.film", "2026-12-20T10:00:00+00:00", "Film")))
        fun text(item: WidgetItem, width: Int = WIDTH) = show(listOf(item), width = width).texts().single()
        val lock = WidgetItem("lock.door", style = ItemStyle.CHIP)

        assertEquals("Door", text(lock))
        val bare = lock.copy(icon = WidgetItem.NO_ICON)
        assertEquals("Door · Locked", text(bare))
        assertEquals("Front · Locked", text(bare.copy(name = "Front")))
        assertEquals("Locked", text(bare.copy(name = "Front door of the house"), width = 120))
        // The group stands for the lock.
        val group = WidgetItem.group("Hall", WidgetItem.NO_ICON, listOf("lock.door")).copy(style = ItemStyle.CHIP, groupTile = GroupTile().withMain("lock.door"))
        assertEquals("Hall · Locked", text(group))
        // What is on is tinted, and a scene has no state to tell.
        for ((id, name) in listOf("light.lamp" to "Lamp", "scene.film" to "Film")) assertEquals(name, text(bare.copy(entityId = id)))
    }

    @Test
    fun `a missing entity's chip says its name once`() {
        StateRepository.remove("sensor.gone")
        val chip = WidgetItem("sensor.gone", name = "Solar  roof", style = ItemStyle.CHIP)
        assertEquals(1, Regex("roof").findAll(show(listOf(chip)).texts().single()).count())
    }

    @Test
    fun `three tiles in a low widget all show without scrolling`() {
        val tiles = List(3) { "sensor.tile_$it" }
        val shrunk = widget(emptyList(), tiles, height = 102)

        assertNull(shrunk.list())
        assertEquals(3, shrunk.tiles())
    }

    @Test
    fun `a widget as low as a cell of a phone on its side fits icons`() {
        val widget = widget(emptyList(), listOf("light.l_0", "light.l_1"), height = 51, width = 127)

        assertNull(widget.list())
        assertEquals(2, widget.described("light.l_"))
    }

    @Test
    fun `a widget whose launcher doesn't tell its size is laid out for the default one`() = runBlocking {
        val items = List(2) { WidgetItem("light.l_$it") }
        WidgetConfigStore.save(app, ID, WidgetConfig(null, items))
        val views = HassTilesWidget().compose(app, AppWidgetId(ID), options = Bundle())

        assertEquals(listOf("light.l_0", "light.l_1"), views.apply(app, AppWidgetHostView(app)).texts().filter { it.startsWith("light.") })
    }

    @Test
    fun `a sensor with no room for its icon still says its name to a screen reader`() {
        // Larger text leaves the icon no room above the reading.
        RuntimeEnvironment.setFontScale(1.3f)
        StateRepository.upsertAll(listOf(EntityState("sensor.tile_0", "21")))
        val widget = widget(emptyList(), List(3) { "sensor.tile_$it" }, height = 40, width = 266)

        assertEquals(1, widget.described("sensor.tile_0, 21"))
    }

    @Test
    fun `a sensor's icon is as large as the others and in line with them, with its reading`() {
        StateRepository.upsertAll(listOf(EntityState("sensor.tile_0", "21"), EntityState("light.l_0", "on")))
        val widget = widget(emptyList(), listOf("light.l_0", "sensor.tile_0"), height = 100, content = TileContent.ICON)

        fun bounds(id: String) = Rect().also { checkNotNull(widget.describedView(id)).getGlobalVisibleRect(it) }
        val (light, sensor) = bounds("light.l_0") to bounds("sensor.tile_0")
        assertEquals(light.top to light.bottom, sensor.top to sensor.bottom)
        assertEquals(light.width(), sensor.width())
        assertEquals(listOf("21"), widget.texts())
    }

    @Test
    fun `ten shrunk tiles in a row are all there`() {
        val wide = List(10) { "light.l_$it" }
        val widget = widget(emptyList(), wide, height = 60, width = 600)

        assertNull(widget.list())
        assertEquals(wide.size, widget.described("light.l_"))
    }

    @Test
    fun `a tile shrunk to its icon does what the icon does wherever it is tapped`() {
        StateRepository.upsertAll(listOf(EntityState("light.l_0", "on")))
        val widget = widget(emptyList(), listOf("light.l_0", "light.l_1", "light.l_2"), height = 48 * 3 + 24, width = 57) {
            // The other way round than by default, so the tap asks nothing of Home Assistant.
            WidgetItem(it, tapAction = ItemAction.QUICK_ACTION, iconAction = ItemAction.MORE_INFO)
        }

        val icon = checkNotNull(widget.describedView("light.l_0"))
        assertEquals(1, generateSequence(icon) { it.parent as? View }.count { it.hasOnClickListeners() })
        generateSequence(icon) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("hasstiles://entity/light.l_0", shadowOf(app).nextStartedActivity?.dataString)
    }

    @Test
    fun `the empty place in the last row of a new widget opens its settings`() {
        val widget = widget(emptyList(), TILES.take(3), height = 200, createdAt = System.currentTimeMillis())

        assertNull(widget.list())
        assertEquals(1, widget.described(EMPTY_PLACE))
        widget.tapEmptyPlace()
    }

    @Test
    fun `the empty place opens the settings of a new widget that scrolls too`() {
        val widget = widget(CHIPS.take(12), TILES.take(3), HEIGHT_4X2, createdAt = System.currentTimeMillis())
        val list = checkNotNull(widget.list())
        list.setSelection(list.adapter.count - 1)
        widget.layOut(HEIGHT_4X2, WIDTH)

        widget.tapEmptyPlace()
    }

    @Test
    fun `only the first empty place offers to add a tile, and full rows have none`() {
        fun places(tiles: Int, width: Int) =
            widget(emptyList(), TILES.take(tiles), height = 200, width = width, createdAt = System.currentTimeMillis()).described(EMPTY_PLACE)

        assertEquals(0, places(tiles = 2, WIDTH))
        assertEquals(0, places(tiles = 4, WIDTH))
        assertEquals(1, places(tiles = 4, width = 440))
    }

    @Test
    fun `the empty place does nothing a day after the widget was added, or when that isn't known`() {
        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L

        assertEquals(0, widget(emptyList(), TILES.take(3), height = 200, createdAt = dayAgo).described(EMPTY_PLACE))
        assertEquals(0, widget(emptyList(), TILES.take(3), height = 200).described(EMPTY_PLACE))
    }

    @Test
    fun `a widget is new from its first save, and later ones keep when that was`() = runBlocking {
        WidgetConfigStore.delete(app, intArrayOf(ID))
        val start = System.currentTimeMillis()
        val first = WidgetConfig(items = TILES.take(1).map { WidgetItem(it) })
        WidgetConfigStore.saveEdits(app, ID, WidgetConfig(), first)
        val saved = WidgetConfigStore.get(app, ID)
        assertTrue(checkNotNull(saved.createdAt) in start..System.currentTimeMillis())

        WidgetConfigStore.saveEdits(app, ID, saved, saved.copy(title = "A"))
        assertEquals(saved.copy(title = "A"), WidgetConfigStore.get(app, ID))
        // One saved before widgets kept it isn't new.
        WidgetConfigStore.save(app, ID, first)
        WidgetConfigStore.saveEdits(app, ID, first, first.copy(title = "A"))
        assertNull(WidgetConfigStore.get(app, ID).createdAt)
    }

    @Test
    fun `a new widget is redrawn when its day is over, an older one isn't`() = runBlocking {
        fun scheduled() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(NoLongerNewWorker.name(ID)).get()
        val config = WidgetConfig(items = TILES.take(3).map { WidgetItem(it) })
        WidgetConfigStore.save(app, ID, config)
        NoLongerNewWorker.schedule(app, ID)
        assertEquals(0, scheduled().size)

        WidgetConfigStore.save(app, ID, config.copy(createdAt = System.currentTimeMillis()))
        // Saved twice, scheduled once.
        repeat(2) { NoLongerNewWorker.schedule(app, ID) }
        val work = scheduled().single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertTrue(work.initialDelayMillis in 23 * 60 * 60 * 1000L..24 * 60 * 60 * 1000L)
        assertEquals(NetworkType.NOT_REQUIRED, work.constraints.requiredNetworkType)

        checkNotNull(WorkManagerTestInitHelper.getTestDriver(app)).setInitialDelayMet(work.id)
        // It runs on a thread of its own, so it may still be drawing here.
        val done = withTimeoutOrNull(10_000) {
            WorkManager.getInstance(app).getWorkInfoByIdFlow(work.id).first { it?.state?.isFinished == true }
        }
        assertEquals(WorkInfo.State.SUCCEEDED, done?.state)
    }

    private fun View.tapEmptyPlace() {
        val place = checkNotNull(describedView(EMPTY_PLACE)) { "no empty place on screen" }
        generateSequence(place) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val started = checkNotNull(shadowOf(app).nextStartedActivity) { "tapping the empty place opened nothing" }
        assertEquals(ConfigureActivity::class.java.name, started.component?.className)
        assertEquals(ID, started.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0))
    }

    @Test
    fun `a widget one cell wide has the names without the states, but for sensors`() {
        StateRepository.upsertAll(listOf(EntityState("light.l_0", "on")))
        val widget = widget(emptyList(), listOf("light.l_0", "sensor.tile_0"), height = 300, width = 85)

        val texts = widget.texts()
        assertEquals("light.l_0", texts[0])
        assertEquals("sensor.tile_0", texts[1])
        assertEquals(3, texts.size)
    }

    @Test
    fun `a widget one cell wide set to show states has them`() {
        StateRepository.upsertAll(listOf(EntityState("light.l_0", "on")))
        val widget = widget(emptyList(), listOf("light.l_0"), height = 100, width = 85, content = TileContent.STATE)

        assertEquals(2, widget.texts().size)
    }

    @Test
    fun `a widget set to show names leaves the states out, but not a sensor's`() {
        StateRepository.upsertAll(listOf(EntityState("light.l_0", "on")))
        val widget = widget(emptyList(), listOf("light.l_0", "sensor.tile_0"), HEIGHT_4X2, content = TileContent.NAME)

        val texts = widget.texts()
        assertEquals(listOf("light.l_0", "sensor.tile_0"), texts.take(2))
        assertEquals(3, texts.size)
    }

    @Test
    fun `icons that don't fit scroll with chips that leave no room`() {
        val lights = List(12) { "light.l_$it" }
        val widget = widget(CHIPS.take(12), lights, HEIGHT_4X2, content = TileContent.ICON)

        assertNotNull(widget.list())
        assertEquals(READINGS.take(12), widget.texts())
    }

    private fun View.describedView(prefix: String): View? =
        takeIf { contentDescription?.startsWith(prefix) == true } ?: children().firstNotNullOfOrNull { it.describedView(prefix) }

    private fun View.described(prefix: String): Int =
        (if (contentDescription?.startsWith(prefix) == true) 1 else 0) + children().sumOf { it.described(prefix) }

    private fun widget(
        chips: List<String>, tiles: List<String>, height: Int, title: String? = null, width: Int = WIDTH,
        content: TileContent = TileContent.AUTO, createdAt: Long? = null, icon: String? = null, tile: (String) -> WidgetItem = { WidgetItem(it) },
    ): View = show(chips.map { WidgetItem(it, icon = icon, style = ItemStyle.CHIP) } + tiles.map(tile), height, title, width, content, createdAt)

    private fun show(
        items: List<WidgetItem>, height: Int = HEIGHT_4X2, title: String? = null, width: Int = WIDTH, content: TileContent = TileContent.AUTO,
        createdAt: Long? = null,
    ): View = runBlocking {
        WidgetConfigStore.save(app, ID, WidgetConfig(title, items, content, createdAt = createdAt))
        val views = HassTilesWidget().compose(app, AppWidgetId(ID), size = DpSize(width.dp, height.dp))
        // Android fills a widget's list only inside the launcher's host view.
        val parent = AppWidgetHostView(app)
        parent.addView(views.apply(app, parent))
        parent.layOut(height, width)
        parent
    }

    private fun View.layOut(height: Int, width: Int) {
        val density = app.resources.displayMetrics.density
        val (w, h) = (width * density).toInt() to (height * density).toInt()
        measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        layout(0, 0, w, h)
    }

    /** Scrolls to the chip or tile showing [text] and taps it; returns the address of the controls it opened. */
    private fun View.tap(text: String): String? {
        list()?.let { list ->
            list.setSelection((0 until list.adapter.count).first { text in list.adapter.getView(it, null, list).texts() })
            val density = app.resources.displayMetrics.density
            layOut((height / density).toInt(), (width / density).toInt())
        }
        val label = checkNotNull(find(text)) { "$text is not on screen" }
        generateSequence(label) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val started = checkNotNull(shadowOf(app).nextStartedActivity) { "tapping $text opened nothing" }
        assertEquals(EntityControlActivity::class.java.name, started.component?.className)
        return started.dataString
    }

    /** The view showing [text], among those on screen. */
    private fun View.find(text: String): View? =
        takeIf { it is TextView && it.text.toString() == text } ?: children().firstNotNullOfOrNull { it.find(text) }

    private fun View.children(): List<View> = (this as? ViewGroup)?.let { g -> List(g.childCount) { g.getChildAt(it) } }.orEmpty()

    private fun View.images(): Int = (if (this is ImageView) 1 else 0) + children().sumOf { it.images() }

    private fun View.list(): ListView? = this as? ListView ?: children().firstNotNullOfOrNull { it.list() }

    /** All texts in the order they are shown, a list's from all its rows, on screen or not. */
    private fun View.texts(): List<String> = when (this) {
        is TextView -> listOf(text.toString())
        is ListView -> (0 until adapter.count).flatMap { adapter.getView(it, null, this).texts() }
        else -> children().flatMap { it.texts() }
    }

    /** A sensor's chip shows just its reading, a tile its name (here the entity's id) and the reading. */
    private fun View.chips() = texts().takeWhile { !it.startsWith("sensor.") }
    private fun View.tiles() = texts().count { it.startsWith("sensor.") }

    private companion object {
        const val EMPTY_PLACE = "Edit widget"
        // Below -1: an id of no widget on the home screen, which Glance composes without a launcher.
        const val ID = -7

        // 4x2 on a 411dp phone, where two rows of tiles or three lines of chips and a row fit.
        const val WIDTH = 373
        const val HEIGHT_4X2 = 200

        val CHIPS = List(20) { "sensor.chip_$it" }
        val TILES = List(4) { "sensor.tile_$it" }
        val READINGS = List(20) { "${1001 + it} W" }
    }
}
