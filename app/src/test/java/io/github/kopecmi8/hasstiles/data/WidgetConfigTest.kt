package io.github.kopecmi8.hasstiles.data

import io.github.kopecmi8.hasstiles.ha.Area
import io.github.kopecmi8.hasstiles.widget.GroupPresenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetConfigTest {

    private val decode = WidgetConfigStore::decode

    @Test
    fun `what tiles show is saved only when set, an unknown value is automatic, and an edit elsewhere keeps it`() {
        val plain = WidgetConfig(items = listOf(WidgetItem("light.x")))
        assertEquals(false, "tileContent" in WidgetConfigStore.encode(plain))
        val icons = plain.copy(tileContent = TileContent.ICON)
        assertEquals(icons, decode(WidgetConfigStore.encode(icons)))
        assertEquals(plain, decode(WidgetConfigStore.encode(icons).replace("ICON", "HOLOGRAM")))
        assertEquals(icons, plain.withEdits(plain, icons))
        assertEquals(icons.copy(title = "A"), icons.withEdits(plain, plain.copy(title = "A")))
    }

    @Test
    fun `a transparent background is saved only when set, and an edit elsewhere keeps it`() {
        val plain = WidgetConfig(items = listOf(WidgetItem("light.x")))
        assertEquals(false, "transparentBackground" in WidgetConfigStore.encode(plain))
        val transparent = plain.copy(transparentBackground = true)
        assertEquals(transparent, decode(WidgetConfigStore.encode(transparent)))
        assertEquals(transparent, plain.withEdits(plain, transparent))
        assertEquals(transparent.copy(title = "A"), transparent.withEdits(plain, plain.copy(title = "A")))
        assertEquals(plain, transparent.withEdits(transparent, plain))
    }

    @Test
    fun `a hidden name is saved only when set, isn't shown, and an edit elsewhere keeps it`() {
        val named = WidgetConfig("Solar", listOf(WidgetItem("light.x")))
        assertEquals("Solar", named.shownTitle)
        assertEquals(false, "titleHidden" in WidgetConfigStore.encode(named))
        val hidden = named.copy(titleHidden = true)
        assertEquals(null, hidden.shownTitle)
        assertEquals(hidden, decode(WidgetConfigStore.encode(hidden)))
        assertEquals(hidden, named.withEdits(named, hidden))
        assertEquals(hidden.copy(title = "A"), hidden.withEdits(named, named.copy(title = "A")))
        assertEquals(named, hidden.withEdits(hidden, named))
    }

    @Test
    fun `a widget is new for a day, which edits don't change`() {
        val old = WidgetConfig(items = listOf(WidgetItem("light.x")))
        assertEquals(false, "createdAt" in WidgetConfigStore.encode(old))
        assertEquals(false, old.isNew(5_000))
        val new = old.copy(createdAt = 5_000)
        assertEquals(new, decode(WidgetConfigStore.encode(new)))
        assertEquals(new.copy(title = "A"), new.withEdits(old, old.copy(title = "A")))
        val day = 24 * 60 * 60 * 1000L
        assertEquals(listOf(false, true, true, false), listOf(4_999, 5_000, 4_999 + day, 5_000 + day).map(new::isNew))
        assertEquals(listOf(null, day, 1L, null), listOf(4_999, 5_000, 4_999 + day, 5_000 + day).map(new::newForMs))
    }

    @Test
    fun `see-through tiles are saved beside the transparent background, which older versions know`() {
        val background = WidgetConfig(items = listOf(WidgetItem("light.x")), transparentBackground = true)
        assertEquals(Transparency.WIDGET, background.transparency)
        assertEquals(false, "transparentTiles" in WidgetConfigStore.encode(background))
        val tiles = background.withTransparency(Transparency.TILES)
        assertEquals(true, tiles.transparentBackground)
        assertEquals(tiles, decode(WidgetConfigStore.encode(tiles)))
        assertEquals(tiles, background.withEdits(background, tiles))
        assertEquals(tiles.copy(title = "A"), tiles.withEdits(background, background.copy(title = "A")))
        assertEquals(WidgetConfig(items = tiles.items), tiles.withTransparency(Transparency.NONE))
        // Icons without tiles have none to be see-through; the choice stays saved.
        assertEquals(listOf(true, true, true, false, false), TileContent.entries.map { tiles.copy(tileContent = it).seeThroughTiles })
        assertEquals(Transparency.TILES, tiles.copy(tileContent = TileContent.ICON).transparency)
    }

    @Test
    fun `a widget saved by 0_1 reads back`() {
        // HaJson writes defaults, so 0.1 saved every field it had; tap came in 0.2.
        val saved = """{"title":"Living room","items":[""" +
            """{"entityId":"light.lamp","style":"TILE","name":null,"icon":null},""" +
            """{"entityId":"sensor.t","style":"CHIP","name":"Temp","icon":"mdi:thermometer"}]}"""
        assertEquals(
            WidgetConfig(
                title = "Living room",
                items = listOf(
                    WidgetItem("light.lamp"),
                    WidgetItem("sensor.t", ItemStyle.CHIP, name = "Temp", icon = "mdi:thermometer"),
                ),
            ),
            decode(saved),
        )
    }

    @Test
    fun `a widget saved by 0_2 reads back`() {
        val saved = """{"title":null,"items":[{"entityId":"cover.blinds","style":"TILE","name":null,"icon":null,"tap":"QUICK"}]}"""
        assertEquals(WidgetConfig(items = listOf(WidgetItem("cover.blinds", tap = TapMode.QUICK))), decode(saved))
    }

    @Test
    fun `what is saved is what reads back`() {
        val config = WidgetConfig(
            title = "Hall",
            items = listOf(
                WidgetItem("light.x", ItemStyle.CHIP, name = "Lamp", icon = "mdi:lamp", tap = TapMode.CONTROLS),
                WidgetItem("switch.y"),
            ),
        )
        assertEquals(config, decode(WidgetConfigStore.encode(config)))
    }

    @Test
    fun `fields this version doesn't know are skipped`() {
        val saved = """{"title":"A","columns":3,"items":[{"entityId":"light.x","color":"red"}]}"""
        assertEquals(WidgetConfig("A", listOf(WidgetItem("light.x"))), decode(saved))
    }

    @Test
    fun `a style or tap mode this version doesn't know falls back instead of losing the widget`() {
        val saved = """{"title":"A","items":[""" +
            """{"entityId":"light.x","style":"BUTTON","tap":"LONG_PRESS"},{"entityId":"switch.y","style":"CHIP"}]}"""
        assertEquals(
            WidgetConfig("A", listOf(WidgetItem("light.x"), WidgetItem("switch.y", ItemStyle.CHIP))),
            decode(saved),
        )
    }

    @Test
    fun `nothing saved or a damaged value gives an empty widget, not a crash`() {
        listOf(null, "", "{", "[]", """{"items":"light.x"}""").forEach { assertEquals(it, WidgetConfig(), decode(it)) }
    }

    @Test
    fun `the tap mode is stored only when it differs from the style's default`() {
        val tile = WidgetItem("light.x")
        assertEquals(null, tile.withTap(TapMode.CONTROLS, hasQuickAction = true).tap)
        assertEquals(TapMode.QUICK, tile.withTap(TapMode.QUICK, hasQuickAction = true).tap)
        val chip = WidgetItem("light.x", ItemStyle.CHIP, tap = TapMode.CONTROLS)
        assertEquals(null, chip.withTap(TapMode.QUICK, hasQuickAction = true).tap)
        // Without a quick action there is nothing to choose: it keeps following the style.
        assertEquals(null, WidgetItem("sensor.t").withTap(TapMode.QUICK, hasQuickAction = false).tap)
    }

    @Test
    fun `a group reads back with its members, and widgets saved before groups have none`() {
        val group = WidgetItem.group("Kitchen", "mdi:fridge", listOf("light.a", "sensor.t"))
        val config = WidgetConfig(items = listOf(group, WidgetItem("light.b")))
        assertEquals(config, decode(WidgetConfigStore.encode(config)))
        assertEquals(emptyList<String>(), decode("""{"items":[{"entityId":"light.x"}]}""").items.single().members)
    }

    @Test
    fun `a group's members keep their own name, icon and tap, and groups saved by 0_3 read back`() {
        val group = WidgetItem.group("Kitchen", null, emptyList()).withMembers(
            listOf("light.a", "sensor.t"),
            mapOf(
                "light.a" to MemberSettings("Ceiling", "mdi:ceiling-light", TapMode.QUICK),
                "sensor.t" to MemberSettings(),
                // Settings of an entity no longer in the group go with it.
                "light.gone" to MemberSettings(name = "Gone"),
            ),
        )
        assertEquals(listOf("light.a", "sensor.t"), group.members)
        // Only members with settings of their own are kept there.
        assertEquals(setOf("light.a"), group.memberSettings.keys)
        assertEquals(WidgetItem("light.a", name = "Ceiling", icon = "mdi:ceiling-light", tap = TapMode.QUICK), group.member("light.a"))
        assertEquals(WidgetItem("sensor.t"), group.member("sensor.t"))
        val config = WidgetConfig(items = listOf(group))
        assertEquals(config, decode(WidgetConfigStore.encode(config)))

        val saved = """{"items":[{"entityId":"hasstiles_room.ab12cd34","name":"Kitchen","members":["light.a"]}]}"""
        val old = decode(saved).items.single()
        assertEquals(emptyMap<String, MemberSettings>(), old.memberSettings)
        assertEquals(WidgetItem("light.a"), old.member("light.a"))
    }

    @Test
    fun `the group's switch takes its lights and the switches set to be in it, and nothing else`() {
        val group = WidgetItem.group("Kitchen", null, emptyList()).withMembers(
            listOf("light.main", "light.lamp", "switch.plug", "switch.fridge", "fan.f", "sensor.t"),
            mapOf(
                "light.lamp" to MemberSettings(groupSwitch = false),
                "switch.plug" to MemberSettings(groupSwitch = true),
                // Can't be in it, whatever is saved.
                "sensor.t" to MemberSettings(groupSwitch = true),
            ),
        )
        assertEquals(
            listOf("light.main", "switch.plug"),
            group.members.filter(group::inGroupSwitch),
        )
        val config = WidgetConfig(items = listOf(group))
        assertEquals(config, decode(WidgetConfigStore.encode(config)))
        // Saved only where set.
        val json = WidgetConfigStore.encode(config)
        assertEquals(setOf("light.lamp", "switch.plug", "sensor.t"), group.memberSettings.keys)
        assertTrue(json, "\"roomSwitch\":false" in json)

        // Members saved before this could be set keep their lights in the switch.
        val saved = """{"items":[{"entityId":"hasstiles_room.ab12cd34","members":["light.a","switch.s"],"memberSettings":{"light.a":{"name":"A"}}}]}"""
        val old = decode(saved).items.single()
        assertEquals(listOf("light.a"), old.members.filter(old::inGroupSwitch))
    }

    @Test
    fun `a group is told apart by its id and shows its members`() {
        val group = WidgetItem.group("Kitchen", null, listOf("light.a", "sensor.t"))
        assertEquals(true, group.isGroup)
        assertEquals(listOf("light.a", "sensor.t"), group.entityIds)
        assertEquals(false, WidgetItem("light.a").isGroup)
        assertEquals(listOf("light.a"), WidgetItem("light.a").entityIds)
        // Every group gets its own id: the widget's list and tap intents go by it.
        assertEquals(false, group.entityId == WidgetItem.group("Kitchen", null, emptyList()).entityId)
    }

    @Test
    fun `a group opens when tapped, as a chip too`() {
        val group = WidgetItem.group("Kitchen", null, listOf("light.a"))
        assertEquals(TapMode.CONTROLS, group.tapMode)
        assertEquals(TapMode.CONTROLS, group.copy(style = ItemStyle.CHIP).tapMode)
    }

    @Test
    fun `a group's tile settings read back, keep their saved names, and groups saved before them get the default`() {
        val tile = GroupTile(temperature = "sensor.t", humidity = GroupTile.HIDDEN, showLights = false, iconAction = GroupIconAction.SCENE, scene = "scene.evening")
        val group = WidgetItem.group("Kitchen", null, listOf("light.a")).copy(groupTile = tile)
        val config = WidgetConfig(items = listOf(group))
        assertEquals(config, decode(WidgetConfigStore.encode(config)))

        val saved = """{"items":[{"entityId":"hasstiles_room.ab12cd34","members":["light.a"],"roomTile":
            {"temperature":"sensor.t","humidity":"none","showLights":false,"iconAction":"SCENE","scene":"scene.evening"}}]}"""
        assertEquals(tile, decode(saved).items.single().tile)
        val old = decode("""{"items":[{"entityId":"hasstiles_room.ab12cd34","members":["light.a"]}]}""").items.single()
        assertEquals(null, old.groupTile)
        assertEquals(GroupTile(), old.tile)
        // An icon action from a newer version falls back to the lights.
        val newer = """{"items":[{"entityId":"hasstiles_room.ab12cd34","roomTile":{"iconAction":"DANCE","temperature":"sensor.t"}}]}"""
        assertEquals(GroupTile(temperature = "sensor.t"), decode(newer).items.single().tile)
    }

    @Test
    fun `a group follows the sensors and scene its tile shows besides its members`() {
        val group = WidgetItem.group("Kitchen", null, listOf("light.a", "sensor.t"))
        assertEquals(listOf("light.a", "sensor.t"), group.copy(groupTile = GroupTile(temperature = GroupTile.HIDDEN)).entityIds)
        assertEquals(
            listOf("light.a", "sensor.t", "sensor.h", "scene.evening"),
            group.copy(
                groupTile = GroupTile(temperature = "sensor.t", humidity = "sensor.h", iconAction = GroupIconAction.SCENE, scene = "scene.evening"),
            ).entityIds,
        )
        // A scene left from before the icon was set to do something else isn't followed.
        assertEquals(listOf("light.a", "sensor.t"), group.copy(groupTile = GroupTile(scene = "scene.evening")).entityIds)
    }

    @Test
    fun `a group keeps its area, follows the area's icon, and saves that icon for versions that don't know areas`() {
        val group = WidgetItem.group("Kitchen", "mdi:countertop", listOf("light.a"))
            .copy(areaId = "kitchen", areaIcon = "mdi:countertop", iconFromArea = true)
        assertTrue(group.followsArea)
        assertNull(group.ownIcon)
        val config = WidgetConfig(items = listOf(group, WidgetItem("light.x")))
        assertEquals(config, decode(WidgetConfigStore.encode(config)))
        assertEquals(null, decode("""{"items":[{"entityId":"hasstiles_room.1","members":["light.a"]}]}""").items.single().areaId)

        val kitchen = Area("kitchen", "Kitchen", "mdi:stove")
        val bedroom = Area("bedroom", "Bedroom", "mdi:bed")
        val updated = config.withAreas(listOf(kitchen, bedroom))
        assertEquals(group.copy(icon = "mdi:stove", areaIcon = "mdi:stove"), updated.items[0])
        assertEquals(config.items[1], updated.items[1])
        // An area HA no longer lists keeps the icon it had; one without an icon loses it.
        assertEquals(config, config.withAreas(listOf(bedroom)))
        val noIcon = config.withAreas(listOf(kitchen.copy(icon = null))).items[0]
        assertNull(noIcon.icon)
        assertNull(noIcon.areaIcon)
        // A group with its own icon keeps it; only what it knows of its area changes.
        val own = group.copy(icon = "mdi:fridge", iconFromArea = false)
        assertFalse(own.followsArea)
        assertEquals(own.copy(areaIcon = "mdi:stove"), own.withAreas(listOf(kitchen)))
        // So does one whose own icon is the area's: picked for the group, it stays when the area's changes.
        val same = group.copy(iconFromArea = false)
        assertFalse(same.followsArea)
        assertEquals("mdi:countertop", same.ownIcon)
        assertEquals(same.copy(areaIcon = "mdi:stove"), same.withAreas(listOf(kitchen)))

        // A version that doesn't know areas, saving the group, drops its area but keeps the area's
        // icon as the group's; this one then links the group to its area again.
        val older = updated.items[0].copy(areaId = null, areaIcon = null, iconFromArea = false)
        assertEquals("stove", GroupPresenter.icon(older))
        assertEquals(updated.items[0], older.withAreas(listOf(kitchen)))
    }

    @Test
    fun `a group's area and its icon are merged together`() {
        val base = WidgetItem.group("Living room", "mdi:sofa", listOf("light.a")).copy(areaId = "a", areaIcon = "mdi:sofa", iconFromArea = true)
        // Area a's icon refreshed from HA meanwhile.
        val saved = base.copy(icon = "mdi:stove", areaIcon = "mdi:stove")
        // Filled in from area b here, whose icon happens to be the same: area b's icon.
        assertEquals(base.copy(areaId = "b"), saved.withEdits(base, base.copy(areaId = "b")))
        // The area left as it was: its icon as refreshed meanwhile.
        assertEquals(saved.copy(name = "Lounge"), saved.withEdits(base, base.copy(name = "Lounge")))
        // Its own icon picked here stays its own.
        val pickedOwn = base.copy(icon = "mdi:fridge", iconFromArea = false)
        assertEquals(saved.copy(icon = "mdi:fridge", iconFromArea = false), saved.withEdits(base, pickedOwn))
        // Even when it is the area's icon as the editor had it.
        val pickedSame = base.copy(iconFromArea = false)
        assertEquals(saved.copy(icon = "mdi:sofa", iconFromArea = false), saved.withEdits(base, pickedSame))

        // Back to the area's icon here from its own: the area's icon as refreshed meanwhile.
        val ownSaved = pickedOwn.copy(areaIcon = "mdi:stove")
        assertEquals(saved, ownSaved.withEdits(pickedOwn, pickedOwn.copy(icon = "mdi:sofa", iconFromArea = true)))

        // Saved by a build that didn't keep the area's icon as the group's: no change of icon.
        val unsaved = base.copy(icon = null, iconFromArea = false)
        assertEquals(saved.copy(name = "Lounge"), saved.withEdits(unsaved, base.copy(name = "Lounge")))
    }

    @Test
    fun `a group saved before groups kept their area is linked to the area of its name, unless it has its own icon`() {
        val kitchen = Area("kitchen", "Kitchen", "mdi:countertop")
        val copied = WidgetItem.group("Kitchen", "mdi:countertop", listOf("light.a"))
        val linked = copied.copy(areaId = "kitchen", areaIcon = "mdi:countertop", iconFromArea = true)
        assertEquals(linked, copied.withAreas(listOf(kitchen)))
        assertNull(linked.ownIcon)
        // No icon, as one filled in from an area that had none then: linked too, with the area's icon now.
        assertEquals(linked, copied.copy(icon = null).withAreas(listOf(kitchen)))
        // An area without an icon: linked, still without one.
        assertEquals(
            copied.copy(icon = null, areaId = "kitchen", iconFromArea = true),
            copied.copy(icon = null).withAreas(listOf(kitchen.copy(icon = null))),
        )
        // Its own icon, or another name: no sign it came from the area.
        listOf(copied.copy(icon = "mdi:fridge"), copied.copy(name = "Kuchyň"))
            .forEach { assertEquals(it, it.withAreas(listOf(kitchen))) }
        // Not a group: untouched.
        val entity = WidgetItem("light.kitchen", name = "Kitchen", icon = "mdi:countertop")
        assertEquals(entity, entity.withAreas(listOf(kitchen)))
    }

    @Test
    fun `saved names don't change, or an update would lose the settings`() {
        assertEquals("widgets", WIDGET_STORE)
        assertEquals("widget_42", WidgetConfigStore.key(42).name)
        assertEquals("settings", SETTINGS_STORE)
        assertEquals(
            listOf("base_url", "remote_url", "home_uuid", "token_encrypted", "live_updates"),
            listOf(Settings.KEY_URL, Settings.KEY_REMOTE_URL, Settings.KEY_HOME_UUID, Settings.KEY_TOKEN, Settings.KEY_LIVE)
                .map { it.name },
        )
        // Saved in every group's id: a new prefix would make the saved ones plain entities.
        assertEquals("hasstiles_room.", WidgetItem.GROUP_PREFIX)
    }

    @Test
    fun `a widget with a group saved by 0_4 reads back and saves byte for byte the same`() {
        // As 0.4.0 saved it: HaJson writes defaults and nulls, so every field is there, in this order.
        val saved = """{"title":"Home","items":[""" +
            """{"entityId":"cover.garage","style":"TILE","name":null,"icon":null,"tap":"QUICK","confirm":"DIALOG",""" +
            """"members":[],"memberSettings":{},"roomTile":null,"areaId":null,"areaIcon":null,"iconFromArea":false},""" +
            """{"entityId":"hasstiles_room.ab12cd34","style":"CHIP","name":"Kitchen","icon":"mdi:countertop","tap":null,""" +
            """"confirm":"NONE","members":["light.kitchen","switch.kettle","cover.blind"],"memberSettings":{""" +
            """"switch.kettle":{"name":"Kettle","icon":null,"tap":"QUICK","roomSwitch":true,"confirm":"DIALOG"},""" +
            """"cover.blind":{"name":null,"icon":"mdi:blinds","tap":null,"roomSwitch":null,"confirm":"DIALOG"}},""" +
            """"roomTile":{"temperature":"sensor.kitchen_t","humidity":"none","showLights":false,""" +
            """"iconAction":"SCENE","scene":"scene.cooking"},""" +
            """"areaId":"kitchen","areaIcon":"mdi:countertop","iconFromArea":true}]}"""
        val config = decode(saved)

        val (garage, group) = config.items
        assertEquals(WidgetItem("cover.garage", tap = TapMode.QUICK, confirm = ConfirmMode.DIALOG), garage)
        assertFalse(garage.isGroup)
        assertTrue(group.isGroup)
        assertEquals("Kitchen", group.name)
        assertEquals(ItemStyle.CHIP, group.style)
        assertEquals(listOf("light.kitchen", "switch.kettle", "cover.blind"), group.members)
        assertEquals(
            GroupTile(temperature = "sensor.kitchen_t", humidity = GroupTile.HIDDEN, showLights = false, iconAction = GroupIconAction.SCENE, scene = "scene.cooking"),
            group.groupTile,
        )
        assertEquals(MemberSettings(name = "Kettle", tap = TapMode.QUICK, groupSwitch = true, confirm = ConfirmMode.DIALOG), group.memberSettings["switch.kettle"])
        assertEquals(MemberSettings(icon = "mdi:blinds", confirm = ConfirmMode.DIALOG), group.memberSettings["cover.blind"])
        assertTrue(group.inGroupSwitch("light.kitchen"))
        assertTrue(group.inGroupSwitch("switch.kettle"))
        assertEquals(ConfirmMode.DIALOG, group.confirmFor(listOf("cover.blind"), "open_cover"))
        assertEquals("kitchen", group.areaId)
        assertEquals("mdi:countertop", group.areaIcon)
        assertTrue(group.iconFromArea)
        assertTrue(group.followsArea)

        // Saved again, it is what 0.4.0 wrote, key for key: 0.4.0 and older read it after a downgrade.
        assertEquals(saved, WidgetConfigStore.encode(config))
    }

    // A widget edited in two places: an editor left open in the app, and a group's sheet (issue #12).
    private val kitchen = WidgetItem.group("Kitchen", null, listOf("light.kitchen"))
    private val opened = WidgetConfig(title = "Home", items = listOf(WidgetItem("light.hall"), kitchen, WidgetItem("sensor.t")))
    private val kitchenFromSheet = kitchen.copy(members = listOf("light.kitchen", "light.strip"))
    private val savedSince = opened.withItemEdits(kitchen, kitchenFromSheet)

    @Test
    fun `a group saved from its sheet changes just that group`() {
        assertEquals(
            WidgetConfig(title = "Home", items = listOf(WidgetItem("light.hall"), kitchenFromSheet, WidgetItem("sensor.t"))),
            savedSince,
        )
    }

    @Test
    fun `a group removed meanwhile is not brought back`() {
        val saved = WidgetConfig(items = listOf(WidgetItem("light.hall")))
        assertEquals(saved, saved.withItemEdits(kitchen, kitchenFromSheet))
    }

    @Test
    fun `an old copy of a group undoes nothing else saved since`() {
        // The sheet's editor took the group before it was made a chip elsewhere.
        val chip = opened.copy(items = opened.items.map { if (it == kitchen) kitchen.copy(style = ItemStyle.CHIP) else it })
        assertEquals(
            kitchenFromSheet.copy(style = ItemStyle.CHIP),
            chip.withItemEdits(kitchen, kitchenFromSheet).items[1],
        )
    }

    @Test
    fun `an editor without edits undoes nothing saved since`() {
        assertEquals(savedSince, savedSince.withEdits(base = opened, edited = opened))
    }

    @Test
    fun `an editor without edits keeps the order saved since`() {
        val reordered = opened.copy(items = listOf(WidgetItem("sensor.t"), WidgetItem("light.new"), WidgetItem("light.hall"), kitchen))
        assertEquals(reordered, reordered.withEdits(base = opened, edited = opened))
    }

    @Test
    fun `an editor's edits go in, the group edited elsewhere stays`() {
        val edited = opened.copy(
            title = "House",
            items = listOf(WidgetItem("sensor.t", ItemStyle.CHIP), kitchen, WidgetItem("light.new")),
        )
        assertEquals(
            WidgetConfig(
                title = "House",
                items = listOf(WidgetItem("sensor.t", ItemStyle.CHIP), kitchenFromSheet, WidgetItem("light.new")),
            ),
            savedSince.withEdits(base = opened, edited = edited),
        )
    }

    @Test
    fun `an item changed in both takes each side's changes`() {
        val edited = opened.copy(items = opened.items.map { if (it == kitchen) kitchen.copy(style = ItemStyle.CHIP) else it })
        assertEquals(
            kitchenFromSheet.copy(style = ItemStyle.CHIP),
            savedSince.withEdits(base = opened, edited = edited).items[1],
        )
    }

    @Test
    fun `a setting changed in both is as the editor has it`() {
        val edited = opened.copy(items = opened.items.map { if (it == kitchen) kitchen.copy(members = listOf("light.lamp")) else it })
        assertEquals(listOf("light.lamp"), savedSince.withEdits(base = opened, edited = edited).items[1].members)
    }

    @Test
    fun `an item added in the editor comes after the one before it there`() {
        val reordered = opened.copy(items = listOf(WidgetItem("sensor.t"), WidgetItem("light.hall"), kitchen))
        val edited = opened.copy(items = listOf(WidgetItem("light.hall"), WidgetItem("light.new"), kitchen, WidgetItem("sensor.t")))
        assertEquals(
            listOf("sensor.t", "light.hall", "light.new", kitchen.entityId),
            reordered.withEdits(base = opened, edited = edited).items.map { it.entityId },
        )
    }

    @Test
    fun `what was added or removed elsewhere stays so`() {
        val saved = opened.copy(title = "Elsewhere", items = listOf(kitchen, WidgetItem("sensor.t"), WidgetItem("light.added")))
        val edited = opened.copy(items = opened.items.map { if (it.entityId == "sensor.t") it.copy(style = ItemStyle.CHIP) else it })
        assertEquals(
            WidgetConfig(
                title = "Elsewhere",
                items = listOf(kitchen, WidgetItem("sensor.t", ItemStyle.CHIP), WidgetItem("light.added")),
            ),
            saved.withEdits(base = opened, edited = edited),
        )
    }

    @Test
    fun `an item removed elsewhere stays removed, even if the editor changed it`() {
        val saved = opened.copy(items = listOf(WidgetItem("light.hall"), WidgetItem("sensor.t")))
        val edited = opened.copy(items = opened.items.map { if (it == kitchen) kitchen.copy(style = ItemStyle.CHIP) else it })
        assertEquals(saved, saved.withEdits(base = opened, edited = edited))
    }

    @Test
    fun `an item the editor removed goes, even if changed elsewhere`() {
        val edited = opened.copy(items = listOf(WidgetItem("light.hall"), WidgetItem("sensor.t")))
        assertEquals(edited, savedSince.withEdits(base = opened, edited = edited))
    }

    @Test
    fun `an editor's order wins when it reordered`() {
        val edited = opened.copy(items = opened.items.reversed())
        val saved = savedSince.copy(items = savedSince.items + WidgetItem("light.added"))
        assertEquals(
            listOf("sensor.t", kitchen.entityId, "light.hall", "light.added"),
            saved.withEdits(base = opened, edited = edited).items.map { it.entityId },
        )
    }

    @Test
    fun `a new widget saves just what its editor has`() {
        val edited = WidgetConfig(title = "New", items = listOf(WidgetItem("light.hall"), kitchen))
        assertEquals(edited, WidgetConfig().withEdits(base = WidgetConfig(), edited = edited))
    }

    @Test
    fun `members' own settings merge member by member`() {
        // The editor renamed light.b; the sheet meanwhile added light.c with a name of its own.
        val group = WidgetItem.group("Kuchyň", null, listOf("light.a", "light.b"))
        val fromEditor = group.withMembers(group.members, mapOf("light.b" to MemberSettings(name = "Pásek")))
        val fromSheet = group.withMembers(listOf("light.a", "light.b", "light.c"), mapOf("light.c" to MemberSettings(name = "Lampa")))
        assertEquals(
            group.withMembers(
                listOf("light.a", "light.b", "light.c"),
                mapOf("light.b" to MemberSettings(name = "Pásek"), "light.c" to MemberSettings(name = "Lampa")),
            ),
            fromSheet.withEdits(group, fromEditor),
        )
    }

    @Test
    fun `the group tile's settings merge one by one`() {
        val group = WidgetItem.group("Kuchyň", null, listOf("light.a"))
        val fromEditor = group.copy(groupTile = GroupTile(temperature = "sensor.t"))
        val fromSheet = group.copy(groupTile = GroupTile(showLights = false))
        assertEquals(GroupTile(temperature = "sensor.t", showLights = false), fromSheet.withEdits(group, fromEditor).groupTile)
    }

    @Test
    fun `a member removed in the editor leaves no settings behind`() {
        val group = WidgetItem.group("Kuchyň", null, listOf("light.a", "light.b"))
        val fromEditor = group.withMembers(listOf("light.a"), emptyMap())
        val fromSheet = group.withMembers(group.members, mapOf("light.b" to MemberSettings(name = "Pásek")))
        assertEquals(group.withMembers(listOf("light.a"), emptyMap()), fromSheet.withEdits(group, fromEditor))
    }

    @Test
    fun `a member's settings put back to default don't undo a setting changed elsewhere`() {
        val group = WidgetItem.group("Kuchyň", null, listOf("light.a"))
            .let { it.withMembers(it.members, mapOf("light.a" to MemberSettings(name = "Strop"))) }
        val fromEditor = group.withMembers(group.members, emptyMap())
        val fromSheet = group.withMembers(group.members, mapOf("light.a" to MemberSettings(name = "Strop", groupSwitch = false)))
        assertEquals(
            group.withMembers(group.members, mapOf("light.a" to MemberSettings(groupSwitch = false))),
            fromSheet.withEdits(group, fromEditor),
        )
    }

    // --- Asking before triggering ---

    @Test
    fun `widgets and group members saved before confirmations read back without them`() {
        // As 0.3.2 saved them: every field it had, none for confirming.
        val saved = """{"title":null,"items":[""" +
            """{"entityId":"cover.garage","style":"TILE","name":null,"icon":null,"tap":"QUICK","members":[],"memberSettings":{},"roomTile":null},""" +
            """{"entityId":"hasstiles_room.ab12cd34","style":"TILE","name":"Hall","icon":null,"tap":null,"members":["lock.door"],""" +
            """"memberSettings":{"lock.door":{"name":"Door","icon":null,"tap":null,"roomSwitch":null}},"roomTile":null}]}"""
        val items = decode(saved).items
        assertEquals(WidgetItem("cover.garage", tap = TapMode.QUICK), items[0])
        assertEquals(ConfirmMode.NONE, items[0].confirm)
        assertEquals(MemberSettings(name = "Door"), items[1].memberSettings["lock.door"])
        assertEquals(ConfirmMode.NONE, items[1].member("lock.door").confirm)
    }

    @Test
    fun `an item's and a member's confirmation read back`() {
        val group = WidgetItem.group("Hall", null, emptyList())
            .withMembers(listOf("lock.door"), mapOf("lock.door" to MemberSettings(confirm = ConfirmMode.DIALOG)))
        val config = WidgetConfig(items = listOf(WidgetItem("cover.garage", confirm = ConfirmMode.DIALOG), group))
        assertEquals(config, decode(WidgetConfigStore.encode(config)))
        assertEquals(ConfirmMode.DIALOG, decode(WidgetConfigStore.encode(config)).items[1].member("lock.door").confirm)
    }

    @Test
    fun `a confirmation this version doesn't know still asks, with a dialog`() {
        // A newer version's mode (e.g. one asking for the screen lock), after a downgrade.
        val saved = """{"items":[{"entityId":"cover.garage","confirm":"UNLOCK"},""" +
            """{"entityId":"hasstiles_room.ab12cd34","members":["lock.door"],"memberSettings":{"lock.door":{"confirm":"UNLOCK"}}}]}"""
        val items = decode(saved).items
        assertEquals(WidgetItem("cover.garage", confirm = ConfirmMode.DIALOG), items[0])
        assertEquals(MemberSettings(confirm = ConfirmMode.DIALOG), items[1].memberSettings["lock.door"])
        // A damaged value (null) is the default, not a lost widget.
        assertEquals(WidgetItem("cover.garage"), decode("""{"items":[{"entityId":"cover.garage","confirm":null}]}""").items.single())
    }

    @Test
    fun `the confirmation's saved names don't change`() {
        assertEquals(listOf("NONE", "DIALOG"), ConfirmMode.entries.map { it.name })
        val encoded = WidgetConfigStore.encode(WidgetConfig(items = listOf(WidgetItem("cover.garage", confirm = ConfirmMode.DIALOG))))
        assertTrue(encoded, encoded.contains(""""confirm":"DIALOG""""))
    }

    @Test
    fun `only entities that trigger something can ask first`() {
        listOf("cover.garage", "valve.water", "lock.door", "switch.relay", "button.b", "input_button.b", "scene.s", "script.s", "vacuum.v", "lawn_mower.m")
            .forEach { assertTrue(it, WidgetItem.confirmable(it)) }
        listOf("light.lamp", "sensor.t", "climate.c", "media_player.tv", "hasstiles_room.ab12cd34")
            .forEach { assertFalse(it, WidgetItem.confirmable(it)) }
    }

    @Test
    fun `an entity set to ask asks for its own calls, but never to stop`() {
        val garage = WidgetItem("cover.garage", confirm = ConfirmMode.DIALOG)
        assertEquals(ConfirmMode.DIALOG, garage.confirmFor(listOf("cover.garage"), "toggle"))
        assertEquals(ConfirmMode.DIALOG, garage.confirmFor(listOf("cover.garage"), "set_cover_position"))
        assertEquals(ConfirmMode.NONE, garage.confirmFor(listOf("cover.garage"), "stop_cover"))
        assertEquals(ConfirmMode.NONE, WidgetItem("cover.garage").confirmFor(listOf("cover.garage"), "toggle"))
        val mower = WidgetItem("lawn_mower.m", confirm = ConfirmMode.DIALOG)
        assertEquals(ConfirmMode.DIALOG, mower.confirmFor(listOf("lawn_mower.m"), "start_mowing"))
        listOf("pause", "stop", "dock").forEach { assertEquals(it, ConfirmMode.NONE, mower.confirmFor(listOf("lawn_mower.m"), it)) }
        val vacuum = WidgetItem("vacuum.v", confirm = ConfirmMode.DIALOG)
        assertEquals(ConfirmMode.DIALOG, vacuum.confirmFor(listOf("vacuum.v"), "start"))
        assertEquals(ConfirmMode.DIALOG, vacuum.confirmFor(listOf("vacuum.v"), "clean_area"))
        listOf("pause", "return_to_base", "set_fan_speed").forEach { assertEquals(it, ConfirmMode.NONE, vacuum.confirmFor(listOf("vacuum.v"), it)) }
        // Set on something that can't ask (by hand, or a domain dropped later): it doesn't.
        assertEquals(ConfirmMode.NONE, WidgetItem("light.lamp", confirm = ConfirmMode.DIALOG).confirmFor(listOf("light.lamp"), "toggle"))
    }

    @Test
    fun `a service that never asks for one domain still asks for another`() {
        // "stop" is a vacuum's, not a cover's: a cover's own stop is stop_cover.
        val garage = WidgetItem("cover.garage", confirm = ConfirmMode.DIALOG)
        assertEquals(ConfirmMode.DIALOG, garage.confirmFor(listOf("cover.garage"), "stop"))
        assertEquals(ConfirmMode.NONE, WidgetItem("valve.water", confirm = ConfirmMode.DIALOG).confirmFor(listOf("valve.water"), "stop_valve"))
    }

    @Test
    fun `a member's row button shows unless it is set not to, and that is saved only then`() {
        val group = WidgetItem.group("Living room", null, emptyList()).withMembers(
            listOf("media_player.tv", "cover.blind"),
            mapOf("cover.blind" to MemberSettings(rowButton = false), "media_player.tv" to MemberSettings(rowButton = null)),
        )
        assertTrue(group.showsRowButton("media_player.tv"))
        assertFalse(group.showsRowButton("cover.blind"))
        // The default isn't a setting of its own.
        assertEquals(setOf("cover.blind"), group.memberSettings.keys)

        val encoded = WidgetConfigStore.encode(WidgetConfig(items = listOf(group)))
        assertTrue(encoded, encoded.contains(""""cover.blind":{"name":null,"icon":null,"tap":null,"roomSwitch":null,"confirm":"NONE","rowButton":false}"""))
        val back = decode(encoded).items.single()
        assertFalse(back.showsRowButton("cover.blind"))
        assertTrue(back.showsRowButton("media_player.tv"))
        // Settings saved without it (or a member set back to the default) don't write it.
        val named = WidgetConfigStore.encode(
            WidgetConfig(items = listOf(group.withMembers(group.members, mapOf("cover.blind" to MemberSettings(name = "Blind"))))),
        )
        assertFalse(named, named.contains("rowButton"))
    }

    @Test
    fun `hiding a member's row button in the editor merges with what was saved meanwhile`() {
        val saved = WidgetItem.group("Living room", null, emptyList()).withMembers(listOf("cover.blind"), emptyMap())
        val base = saved
        val edited = base.withMembers(base.members, mapOf("cover.blind" to MemberSettings(rowButton = false)))
        // Meanwhile the blind got a name from elsewhere.
        val now = saved.withMembers(saved.members, mapOf("cover.blind" to MemberSettings(name = "Blind")))
        assertEquals(MemberSettings(name = "Blind", rowButton = false), now.withEdits(base, edited).memberSettings["cover.blind"])
        // Shown again: back to the default, the name stays.
        val hidden = now.withEdits(base, edited)
        assertEquals(MemberSettings(name = "Blind"), hidden.withEdits(edited, base).memberSettings["cover.blind"])
    }

    @Test
    fun `a group asks when a member it calls is set to ask`() {
        val group = WidgetItem.group("Garage", null, emptyList()).withMembers(
            listOf("switch.opener", "light.a", "scene.leave"),
            mapOf(
                "switch.opener" to MemberSettings(groupSwitch = true, confirm = ConfirmMode.DIALOG),
                "scene.leave" to MemberSettings(confirm = ConfirmMode.DIALOG),
            ),
        )
        // The group's switch, with the opener in it; without it, the lights alone don't ask.
        assertEquals(ConfirmMode.DIALOG, group.confirmFor(listOf("light.a", "switch.opener"), "turn_on"))
        assertEquals(ConfirmMode.NONE, group.confirmFor(listOf("light.a"), "turn_on"))
        // Its tile's icon running a scene that is a member set to ask.
        assertEquals(ConfirmMode.DIALOG, group.confirmFor(listOf("scene.leave"), "turn_on"))
        // A member opened on its own keeps its setting.
        assertEquals(ConfirmMode.DIALOG, group.member("switch.opener").confirmFor(listOf("switch.opener"), "toggle"))
    }

    @Test
    fun `an editor's confirmation goes in, a name given elsewhere stays`() {
        val garage = WidgetItem("cover.garage")
        val base = WidgetConfig(items = listOf(garage))
        val edited = WidgetConfig(items = listOf(garage.copy(confirm = ConfirmMode.DIALOG)))
        val now = WidgetConfig(items = listOf(garage.copy(name = "Garage")))
        assertEquals(
            WidgetConfig(items = listOf(WidgetItem("cover.garage", name = "Garage", confirm = ConfirmMode.DIALOG))),
            now.withEdits(base, edited),
        )
        // And the other way: turned on elsewhere, an editor that only renamed keeps it on.
        val renamed = WidgetConfig(items = listOf(garage.copy(name = "Garage")))
        assertEquals(
            WidgetConfig(items = listOf(WidgetItem("cover.garage", name = "Garage", confirm = ConfirmMode.DIALOG))),
            edited.withEdits(base, renamed),
        )
    }

    @Test
    fun `a member's confirmation merges with its other settings`() {
        val group = WidgetItem.group("Hall", null, listOf("lock.door", "switch.relay"))
        val fromEditor = group.withMembers(group.members, mapOf("lock.door" to MemberSettings(confirm = ConfirmMode.DIALOG)))
        val fromSheet = group.withMembers(group.members, mapOf("lock.door" to MemberSettings(name = "Door")))
        assertEquals(
            group.withMembers(group.members, mapOf("lock.door" to MemberSettings(name = "Door", confirm = ConfirmMode.DIALOG))),
            fromSheet.withEdits(group, fromEditor),
        )
        // Turned off in the editor, it doesn't stay on because it was on when the editor opened.
        val asking = group.withMembers(group.members, mapOf("lock.door" to MemberSettings(confirm = ConfirmMode.DIALOG)))
        assertEquals(group.withMembers(group.members, emptyMap()), asking.withEdits(asking, group.withMembers(group.members, emptyMap())))
    }

    @Test
    fun `a member's style is saved only for a chip`() {
        val row = WidgetItem.group("Hall", null, listOf("sensor.co2")).withMembers(listOf("sensor.co2"), mapOf("sensor.co2" to MemberSettings(name = "Air")))
        val chip = row.withMembers(row.members, mapOf("sensor.co2" to MemberSettings(name = "Air", style = ItemStyle.CHIP)))
        fun settings(item: WidgetItem) = WidgetConfigStore.encode(WidgetConfig(items = listOf(item))).substringAfter("memberSettings")
        assertFalse("CHIP" in settings(row) || "style" in settings(row))
        assertEquals(chip, WidgetConfigStore.decode(WidgetConfigStore.encode(WidgetConfig(items = listOf(chip)))).items.single())
        assertEquals(ItemStyle.CHIP, chip.member("sensor.co2").style)
        assertEquals(TapMode.QUICK, chip.member("sensor.co2").tapMode)
    }

    @Test
    fun `a main entity is saved only when set, and asks first as the icon or the member is set`() {
        val group = WidgetItem.group("Garage", null, listOf("light.a")).copy(groupTile = GroupTile(showLights = false))
        val plain = WidgetConfigStore.encode(WidgetConfig(items = listOf(group)))
        assertFalse("\"main\"" in plain || "\"confirm\"" in plain.substringAfter("roomTile"))
        val main = group.copy(groupTile = GroupTile().withMain("cover.garage"))
        assertEquals(main, WidgetConfigStore.decode(WidgetConfigStore.encode(WidgetConfig(items = listOf(main)))).items.single())
        assertEquals("cover.garage", main.stateEntityId)
        assertEquals(group.entityId, group.stateEntityId)

        assertEquals(ConfirmMode.NONE, main.confirmFor(listOf("cover.garage"), "toggle"))
        val asks = main.copy(groupTile = main.tile.withConfirm("cover.garage", ConfirmMode.DIALOG))
        assertEquals(ConfirmMode.DIALOG, asks.confirmFor(listOf("cover.garage"), "toggle"))
        assertEquals(ConfirmMode.NONE, asks.confirmFor(listOf("light.a"), "turn_on"))
        assertEquals(asks, WidgetConfigStore.decode(WidgetConfigStore.encode(WidgetConfig(items = listOf(asks)))).items.single())
        val member = main.withMembers(listOf("cover.garage"), mapOf("cover.garage" to MemberSettings(confirm = ConfirmMode.DIALOG)))
        assertEquals(ConfirmMode.DIALOG, member.confirmFor(listOf("cover.garage"), "toggle"))
    }
}
