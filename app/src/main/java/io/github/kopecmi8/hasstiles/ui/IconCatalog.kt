package io.github.kopecmi8.hasstiles.ui

import android.content.Context
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import java.text.Normalizer

/**
 * Finds Material Design Icons by name, by their aliases ("couch" for sofa) and by everyday words,
 * Czech or English ("kuchyň", "light"), for the icon picker.
 */
internal class IconCatalog(names: Collection<String>, private val aliases: Map<String, List<String>>) {

    /** Every icon, alphabetically. */
    val names: List<String> = names.sorted()
    private val known = names.toHashSet()

    fun has(name: String): Boolean = name in known

    /**
     * The icons matching [query], best first: the exact name, then names and aliases starting with
     * it, then those containing all of its words ("light ceiling"), then icons for a word it means
     * ("svetlo" → lightbulbs), then names and aliases containing it. Empty for a blank query.
     */
    fun search(query: String): List<String> {
        val q = normalize(query).trim().removePrefix("mdi:").trim().replace(Regex("[\\s_]+"), "-")
        val words = q.split('-').filter { it.isNotEmpty() }
        // Only separators ("-", "_") would otherwise match every hyphenated name.
        if (words.isEmpty()) return emptyList()
        val fromKeywords = IconSuggestions.forWords(q).filter { it in known }.withIndex().associate { (i, n) -> n to i }

        fun rank(name: String): Int? {
            val other = aliases[name].orEmpty()
            return when {
                name == q -> 0
                name.startsWith(q) -> 1
                other.any { it == q } -> 2
                other.any { it.startsWith(q) } || name.split('-').any { it.startsWith(q) } -> 3
                words.size > 1 && words.all { w -> w in name || other.any { w in it } } -> 4
                name in fromKeywords -> 5
                q in name || other.any { q in it } -> 6
                else -> null
            }
        }
        return names.mapNotNull { name -> rank(name)?.let { Triple(name, it, fromKeywords[name] ?: Int.MAX_VALUE) } }
            .sortedWith(compareBy({ it.second }, { it.third }, { it.first.length }, { it.first }))
            .map { it.first }
    }

    companion object {
        @Volatile private var shared: IconCatalog? = null

        /**
         * The catalog of the icons the app ships, built once: reading the aliases and sorting every
         * name takes a moment, so [ConfigureViewModel] builds it off the main thread beforehand.
         */
        fun shared(context: Context): IconCatalog = shared ?: synchronized(this) {
            shared ?: run {
                MdiIcons.ensureLoaded(context)
                val built = IconCatalog(MdiIcons.allNames, MdiIcons.aliases(context))
                // Not kept without the font's names, so a later call can try again.
                if (built.names.isNotEmpty()) shared = built
                built
            }
        }

        /** Lower case without diacritics: "Kuchyň" → "kuchyn". */
        fun normalize(text: String): String =
            Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    }
}

/** Icons worth offering first: for an entity's kind, or for a group by its name. */
internal object IconSuggestions {

    /** Everyday words (diacritics left out, matched as word beginnings) and icons that go with them. */
    private val KEYWORDS: List<Pair<List<String>, List<String>>> = listOf(
        listOf("obyvak", "obyvaci", "living", "lounge", "gauc", "pohovk", "sofa", "couch") to
            listOf("sofa-outline", "sofa", "sofa-single-outline", "television", "lamp", "floor-lamp"),
        listOf("kuchyn", "kitchen", "varn", "sporak", "trouba", "oven") to
            listOf("stove", "countertop-outline", "fridge-outline", "microwave", "toaster-oven", "chef-hat", "pot-steam-outline", "coffee-maker-outline", "dishwasher"),
        listOf("jidel", "dining", "stul", "table") to
            listOf("silverware-fork-knife", "table-chair", "table-furniture", "food-fork-drink"),
        listOf("loznic", "bedroom", "spani", "sleep", "postel", "bed") to
            listOf("bed-outline", "bed", "bed-double-outline", "bed-king-outline", "sleep", "lamp"),
        listOf("detsk", "deti", "child", "kid", "nursery", "hrac", "play") to
            listOf("teddy-bear", "baby-carriage", "human-child", "toy-brick-outline", "cradle-outline", "bunk-bed-outline"),
        listOf("koupel", "bath", "sprch", "shower", "vana") to
            listOf("shower-head", "shower", "bathtub-outline", "bathtub", "toothbrush", "mirror", "water-boiler"),
        listOf("zachod", "toalet", "toilet", "wc") to listOf("toilet", "paper-roll-outline", "human-male-female"),
        listOf("pracovn", "kancel", "office", "study", "prace", "work") to
            listOf("desk", "desk-lamp", "laptop", "monitor", "chair-rolling", "briefcase-outline", "bookshelf"),
        listOf("chodb", "predsin", "hall", "vstup", "entr", "zadver") to
            listOf("door", "door-open", "coat-rack", "shoe-formal", "key-variant", "stairs"),
        listOf("schod", "stair") to listOf("stairs", "stairs-up", "stairs-down"),
        listOf("garaz", "garage", "car") to
            listOf("garage", "garage-open", "garage-variant", "car", "car-electric", "ev-station"),
        listOf("zahrad", "garden", "yard", "travnik", "lawn") to
            listOf("flower", "tree", "sprout", "grass", "watering-can", "robot-mower", "sprinkler-variant"),
        listOf("teras", "balkon", "patio", "balcony", "porch") to
            listOf("balcony", "umbrella-beach-outline", "grill", "table-chair", "flower-outline", "outdoor-lamp"),
        listOf("sklep", "basement", "cellar") to listOf("home-floor-negative-1", "bottle-wine-outline", "archive-outline", "stairs-down"),
        listOf("puda", "podkrovi", "attic") to listOf("home-roof", "home-floor-3", "archive-outline"),
        listOf("dilna", "workshop", "naradi", "tools") to listOf("hammer-wrench", "tools", "toolbox-outline", "saw-blade"),
        listOf("pradeln", "laundry", "pracka", "washing", "susick", "dryer") to
            listOf("washing-machine", "tumble-dryer", "hanger", "tshirt-crew-outline", "iron-outline"),
        listOf("satn", "closet", "wardrobe") to listOf("wardrobe-outline", "hanger", "tshirt-crew-outline"),
        listOf("bazen", "pool", "virivk") to listOf("pool", "hot-tub", "pool-thermometer", "waves"),
        listOf("posilov", "gym", "fitness", "sport") to listOf("dumbbell", "weight-lifter", "bike", "run"),
        listOf("kotel", "boiler", "technick", "utility") to listOf("water-boiler", "heat-pump-outline", "fire", "gauge"),
        listOf("dum", "domov", "home", "house") to listOf("home", "home-outline", "home-variant-outline", "home-assistant"),
        listOf("svetl", "lamp", "zarov", "osvetl", "light", "bulb", "luster") to
            listOf("lightbulb", "lightbulb-outline", "ceiling-light", "floor-lamp", "lamp", "desk-lamp", "wall-sconce", "led-strip-variant", "chandelier", "light-recessed", "lightbulb-group", "track-light"),
        listOf("zasuv", "outlet", "plug", "socket") to listOf("power-plug", "power-socket-eu", "power-socket-de", "power-plug-outline"),
        listOf("vypin", "switch", "spinac") to listOf("toggle-switch-variant", "light-switch", "power", "electric-switch"),
        listOf("topen", "heat", "radiator", "teplo", "teplot", "temp", "termost", "thermo") to
            listOf("radiator", "thermostat", "thermometer", "fire", "heat-wave", "heating-coil", "heat-pump-outline"),
        listOf("klima", "chlaz", "cool", "air-cond") to listOf("air-conditioner", "snowflake", "fan", "thermostat"),
        listOf("ventil", "vetr", "fan") to listOf("fan", "ceiling-fan", "air-filter", "air-purifier", "weather-windy"),
        listOf("vlhk", "humid") to listOf("water-percent", "air-humidifier", "water-outline"),
        listOf("okn", "window") to listOf("window-closed-variant", "window-open-variant", "window-closed", "window-open"),
        listOf("dver", "door", "brank", "gate") to listOf("door", "door-open", "door-closed-lock", "gate", "gate-open", "doorbell"),
        listOf("zaluz", "rolet", "zaves", "blind", "shutter", "curtain", "shade") to
            listOf("blinds", "blinds-open", "roller-shade", "roller-shade-closed", "window-shutter", "window-shutter-open", "curtains", "curtains-closed"),
        listOf("zamek", "zamk", "lock") to listOf("lock", "lock-open-variant", "lock-smart", "key-variant"),
        listOf("alarm", "zabezp", "secur", "ochran") to listOf("shield-home", "shield-lock", "alarm-light", "bell-ring", "cctv"),
        listOf("kamer", "camera", "cctv") to listOf("cctv", "camera", "webcam", "doorbell-video"),
        listOf("pohyb", "motion", "pritom", "presence", "occupan") to
            listOf("motion-sensor", "walk", "run", "account-eye", "home-account"),
        listOf("kour", "smoke", "pozar", "fire") to listOf("smoke-detector", "smoke-detector-variant", "fire", "fire-alert"),
        listOf("voda", "water", "unik", "leak") to listOf("water", "water-outline", "water-alert", "pipe-leak", "water-pump", "valve"),
        listOf("televiz", "tv", "film", "movie") to listOf("television", "television-classic", "projector", "movie-open-outline", "remote-tv"),
        listOf("hudb", "music", "repro", "speaker", "radio") to
            listOf("speaker", "music", "music-note", "speaker-wireless", "radio", "headphones", "volume-high"),
        listOf("vysav", "vacuum", "uklid", "clean") to listOf("robot-vacuum", "robot-vacuum-variant", "vacuum-outline", "broom"),
        listOf("mycka", "dishwash") to listOf("dishwasher", "silverware-clean"),
        listOf("lednic", "fridge", "mrazak", "freezer") to listOf("fridge-outline", "fridge", "snowflake"),
        listOf("kava", "kavovar", "coffee") to listOf("coffee", "coffee-maker-outline", "coffee-outline", "kettle"),
        listOf("konvic", "kettle", "caj", "tea") to listOf("kettle", "kettle-steam-outline", "tea-outline"),
        listOf("energ", "elektr", "proud", "power", "spotreb", "electric") to
            listOf("lightning-bolt", "flash", "meter-electric-outline", "transmission-tower", "home-lightning-bolt-outline", "sine-wave"),
        listOf("solar", "fotovolt", "panel") to listOf("solar-power-variant", "solar-panel", "solar-power", "white-balance-sunny"),
        listOf("bater", "battery", "akumul") to listOf("battery", "battery-charging", "battery-high", "home-battery-outline"),
        listOf("nabij", "charg", "wallbox") to listOf("ev-station", "ev-plug-type2", "battery-charging", "power-plug"),
        listOf("plyn", "gas") to listOf("gas-burner", "meter-gas-outline", "fire"),
        listOf("pocasi", "weather", "slunc", "sun", "dest", "rain") to
            listOf("weather-partly-cloudy", "weather-sunny", "weather-rainy", "weather-snowy", "umbrella", "weather-night"),
        listOf("zavlaz", "zalev", "irrig", "sprinkl") to listOf("sprinkler-variant", "sprinkler", "watering-can", "water-pump"),
        listOf("rostlin", "kvetin", "plant", "flower") to listOf("flower", "flower-outline", "sprout", "leaf", "flower-tulip-outline", "cactus"),
        listOf("pes", "psi", "dog") to listOf("dog", "dog-side", "paw", "bone"),
        listOf("kock", "cat") to listOf("cat", "paw"),
        listOf("zvire", "mazlic", "pet") to listOf("paw", "dog", "cat", "fish", "rabbit"),
        listOf("ryb", "akvar", "fish", "aquar") to listOf("fish", "fishbowl-outline"),
        listOf("osob", "clovek", "person", "people", "rodin", "family") to
            listOf("account", "account-outline", "human-male", "human-female", "account-group", "human-male-female-child"),
        listOf("pocitac", "computer", "pc", "server", "network", "wifi", "router") to
            listOf("desktop-tower-monitor", "laptop", "server", "router-wireless", "wifi", "lan", "nas"),
        listOf("tiskarn", "printer") to listOf("printer", "printer-3d"),
        listOf("telefon", "mobil", "phone") to listOf("cellphone", "phone", "tablet"),
        listOf("hodin", "clock", "time", "budik") to listOf("clock-outline", "alarm", "timer-outline", "calendar"),
        listOf("scen", "scene", "rezim", "mode", "nalad") to listOf("palette", "palette-outline", "movie-open-outline", "party-popper", "weather-night"),
        listOf("skript", "script", "automat") to listOf("script-text", "robot", "play-circle-outline", "cog"),
        listOf("noc", "night", "dobrou") to listOf("weather-night", "sleep", "power-sleep", "moon-waning-crescent"),
        listOf("rano", "morning", "budik") to listOf("weather-sunset-up", "alarm", "coffee"),
        listOf("odchod", "away", "leave", "prichod", "arrive") to listOf("home-export-outline", "home-import-outline", "exit-run", "car"),
        listOf("dovolen", "vacation", "holiday") to listOf("airplane", "palm-tree", "beach", "bag-suitcase-outline"),
        listOf("vanoc", "christmas", "stromek") to listOf("pine-tree", "string-lights", "gift-outline", "snowflake"),
    )

    /** Common room icons, after those matching the group's name. */
    private val ROOMS = listOf(
        "sofa-outline", "bed-outline", "stove", "silverware-fork-knife", "shower-head", "toilet", "desk",
        "teddy-bear", "door", "stairs", "garage", "flower", "balcony", "washing-machine", "home-floor-negative-1",
        "home-roof", "home-outline", "tree", "pool", "dumbbell", "hammer-wrench", "television", "hanger", "fire",
    )

    /** Every icon suggested anywhere, so tests can check the font has them all. */
    internal val all: Set<String> get() = (KEYWORDS.flatMap { it.second } + ROOMS).toSet()

    /** Icons for the words in [text] (a group's name, a search): those of each matching word, in order. */
    fun forWords(text: String): List<String> {
        val words = IconCatalog.normalize(text).split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
        return KEYWORDS.filter { (stems, _) ->
            words.any { w -> stems.any { s -> w.startsWith(s) || (w.length >= 3 && s.startsWith(w)) } }
        }.flatMap { it.second }.distinct()
    }

    /** For a group: icons matching its name first, then the usual room icons. */
    fun forGroup(name: String): List<String> = (forWords(name) + ROOMS).distinct()

    /** For an entity: icons for its kind ([domain] and [deviceClass]), then for the words in its [name]. */
    fun forEntity(domain: String, deviceClass: String?, name: String?): List<String> {
        val byKind = when (domain) {
            "light" -> forWords("light")
            "switch", "input_boolean" -> if (deviceClass == "outlet") forWords("outlet") else forWords("switch outlet light fan")
            "fan" -> forWords("fan")
            "climate", "water_heater" -> forWords("heat cool")
            "humidifier" -> forWords("humid")
            "cover" -> when (deviceClass) {
                "garage" -> forWords("garage")
                "door", "gate" -> forWords("door")
                "window" -> forWords("window")
                else -> forWords("blind")
            }
            "valve" -> forWords("water irrigation")
            "lock" -> forWords("lock door")
            "media_player" -> forWords("tv music")
            "vacuum", "lawn_mower" -> forWords("vacuum garden")
            "alarm_control_panel" -> forWords("alarm")
            "camera" -> forWords("camera")
            "person", "device_tracker" -> forWords("person phone")
            "scene", "script", "automation", "button", "input_button" -> forWords("scene script night morning away")
            "sensor", "binary_sensor" -> when (deviceClass) {
                "temperature" -> forWords("temp")
                "humidity", "moisture" -> forWords("humid water")
                "power", "energy", "voltage", "current" -> forWords("power solar battery")
                "battery" -> forWords("battery")
                "door", "garage_door", "opening" -> forWords("door garage")
                "window" -> forWords("window")
                "motion", "occupancy", "presence" -> forWords("motion")
                "smoke", "gas", "carbon_monoxide" -> forWords("smoke gas")
                "illuminance" -> forWords("sun light")
                else -> forWords("temp humid power")
            }
            "weather", "sun" -> forWords("weather")
            else -> emptyList()
        }
        return (byKind + forWords(name.orEmpty())).distinct()
    }
}
