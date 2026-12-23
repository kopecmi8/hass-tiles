package io.github.kopecmi8.hasstiles.data

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisibilityTest {

    private fun state(id: String, value: String, vararg attributes: Pair<String, Any>) = EntityState(
        id,
        value,
        buildJsonObject {
            attributes.forEach { (key, v) ->
                when (v) {
                    is Number -> put(key, v)
                    is Boolean -> put(key, v)
                    else -> put(key, v.toString())
                }
            }
        },
    )

    private fun states(vararg s: EntityState) = s.associateBy { it.entityId }

    @Test
    fun `a state condition holds when the entity is one of its states`() {
        val home = StateCondition("person.michal", state = listOf("home", "Work"))
        assertTrue(home.isMet(states(state("person.michal", "home")), null))
        assertTrue(home.isMet(states(state("person.michal", "Work")), null))
        assertFalse(home.isMet(states(state("person.michal", "not_home")), null))
    }

    @Test
    fun `a state_not condition holds when the entity is none of them`() {
        val armed = StateCondition("alarm_control_panel.house", stateNot = listOf("disarmed"))
        assertTrue(armed.isMet(states(state("alarm_control_panel.house", "armed_away")), null))
        assertFalse(armed.isMet(states(state("alarm_control_panel.house", "disarmed")), null))
    }

    @Test
    fun `unavailable is a state like any other, as in Home Assistant`() {
        val unavailable = states(state("light.lamp", "unavailable"))
        assertFalse(StateCondition("light.lamp", state = listOf("on")).isMet(unavailable, null))
        assertTrue(StateCondition("light.lamp", stateNot = listOf("off")).isMet(unavailable, null))
    }

    @Test
    fun `an entity whose state isn't known yet shows its item`() {
        assertTrue(StateCondition("person.michal", state = listOf("home")).isMet(emptyMap(), null))
    }

    @Test
    fun `an attribute's value is compared, numbers by value`() {
        val climate = states(state("climate.living", "heat", "hvac_action" to "heating", "temperature" to 21.0))
        assertTrue(StateCondition("climate.living", "hvac_action", state = listOf("heating")).isMet(climate, null))
        assertTrue(StateCondition("climate.living", "temperature", state = listOf("21")).isMet(climate, null))
        assertTrue(StateCondition("climate.living", "temperature", state = listOf("21.0")).isMet(climate, null))
        assertFalse(StateCondition("climate.living", "temperature", state = listOf("22")).isMet(climate, null))
    }

    @Test
    fun `an attribute the entity doesn't have is none of the values`() {
        val lamp = states(state("light.lamp", "off"))
        assertFalse(StateCondition("light.lamp", "brightness", state = listOf("255")).isMet(lamp, null))
        assertTrue(StateCondition("light.lamp", "brightness", stateNot = listOf("255")).isMet(lamp, null))
    }

    @Test
    fun `a connection condition follows where the app reaches Home Assistant, and holds while not known`() {
        assertTrue(ConnectionCondition(home = true).isMet(emptyMap(), true))
        assertFalse(ConnectionCondition(home = true).isMet(emptyMap(), false))
        assertTrue(ConnectionCondition(home = false).isMet(emptyMap(), false))
        assertTrue(ConnectionCondition(home = false).isMet(emptyMap(), null))
    }

    @Test
    fun `an item shows only when every condition holds`() {
        val item = WidgetItem(
            "cover.garage",
            visibility = listOf(ConnectionCondition(home = false), StateCondition("person.michal", state = listOf("not_home"))),
        )
        val away = states(state("person.michal", "not_home"))
        assertTrue(item.isShown(away, false))
        assertFalse(item.isShown(away, true))
        assertFalse(item.isShown(states(state("person.michal", "home")), false))
        assertTrue(WidgetItem("light.lamp").isShown(emptyMap(), true))
    }

    @Test
    fun `conditions are saved in Home Assistant's shape and read back`() {
        val item = WidgetItem(
            "light.lamp",
            visibility = listOf(StateCondition("sun.sun", state = listOf("below_horizon")), ConnectionCondition(home = true)),
        )
        val saved = WidgetConfigStore.encode(WidgetConfig(items = listOf(item)))
        assertTrue(saved, saved.contains(""""condition":"state""""))
        assertTrue(saved, saved.contains(""""condition":"connection""""))
        assertEquals(WidgetConfig(items = listOf(item)), WidgetConfigStore.decode(saved))
    }

    @Test
    fun `a condition of a kind from a newer version is kept as it was and holds`() {
        val saved = """{"items":[{"entityId":"light.lamp","visibility":[""" +
            """{"condition":"time","after":"06:00"},{"condition":"connection","home":false}]}]}"""
        val item = WidgetConfigStore.decode(saved).items.single()
        assertEquals(2, item.visibility.size)
        val unknown = item.visibility[0] as UnknownCondition
        assertEquals(JsonPrimitive("06:00"), unknown.saved["after"])
        assertTrue(item.isShown(emptyMap(), false))
        assertFalse(item.isShown(emptyMap(), true))
        // Saved again here, it is still there for the newer version.
        val again = WidgetConfigStore.encode(WidgetConfig(items = listOf(item)))
        assertEquals(item, WidgetConfigStore.decode(again).items.single())
        assertTrue(again, again.contains(""""after":"06:00""""))
    }

    @Test
    fun `a broken condition doesn't lose the widget`() {
        val saved = """{"items":[{"entityId":"light.lamp","visibility":[{"condition":"state","state":"oops"}]}]}"""
        val item = WidgetConfigStore.decode(saved).items.single()
        assertEquals("light.lamp", item.entityId)
        assertTrue(item.visibility.single() is UnknownCondition)
    }

    @Test
    fun `a widget saved before visibility shows its items always`() {
        val saved = """{"title":null,"items":[{"entityId":"light.lamp","style":"TILE","name":null,"icon":null}]}"""
        assertEquals(emptyList<VisibilityCondition>(), WidgetConfigStore.decode(saved).items.single().visibility)
    }

    @Test
    fun `the entities conditions look at are followed, the members' too`() {
        val group = WidgetItem.group("Kitchen", null, listOf("light.a", "light.b")).copy(
            visibility = listOf(StateCondition("person.michal", state = listOf("home"))),
            memberSettings = mapOf(
                "light.b" to MemberSettings(visibility = listOf(StateCondition("sun.sun", state = listOf("below_horizon")))),
                // Settings of an entity that is no longer a member don't count.
                "light.gone" to MemberSettings(visibility = listOf(StateCondition("input_boolean.x", state = listOf("on")))),
            ),
        )
        assertEquals(listOf("light.a", "light.b", "person.michal", "sun.sun"), group.entityIds)
        assertEquals(
            listOf("cover.garage", "binary_sensor.door"),
            WidgetItem("cover.garage", visibility = listOf(StateCondition("binary_sensor.door", stateNot = listOf("off")))).entityIds,
        )
    }

    @Test
    fun `a member's visibility comes with it as an item`() {
        val conditions = listOf(ConnectionCondition(home = true))
        val group = WidgetItem.group("Hall", null, listOf("light.a")).copy(memberSettings = mapOf("light.a" to MemberSettings(visibility = conditions)))
        assertEquals(conditions, group.member("light.a").visibility)
        assertTrue(group.followsConnection)
        assertFalse(WidgetItem("light.a").followsConnection)
    }

    @Test
    fun `an editor's change of conditions merges onto the item as saved now`() {
        val base = WidgetItem("light.lamp")
        val edited = base.copy(visibility = listOf(ConnectionCondition(home = true)))
        val savedMeanwhile = base.copy(name = "Lamp")
        assertEquals(savedMeanwhile.copy(visibility = edited.visibility), savedMeanwhile.withEdits(base, edited))
    }

    @Test
    fun `values match regardless of case, as the app shows them capitalized`() {
        val tv = states(state("media_player.tv", "idle"))
        assertTrue(StateCondition("media_player.tv", state = listOf("Idle")).isMet(tv, null))
        assertFalse(StateCondition("media_player.tv", stateNot = listOf("IDLE")).isMet(tv, null))
    }
}
