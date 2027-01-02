package io.github.kopecmi8.hasstiles.fakeha.server

import io.github.kopecmi8.hasstiles.fakeha.home.FakeHome
import io.github.kopecmi8.hasstiles.fakeha.home.Scenario
import java.io.File
import java.net.InetAddress
import java.time.Duration
import kotlin.system.exitProcess

private const val USAGE = """A fake Home Assistant for trying Hass Tiles. See tools/fake-ha/README.md.

    ./gradlew -q :fake-ha:run --args='--port 8766 --scenario minimal'

  --port N          port to listen on (default 8765)
  --bind ADDRESS    address to listen on (default 127.0.0.1); any other lets the network use /fake/ without a token
  --scenario S      built-in scenario (home, minimal) or a JSON file (default home)
  --calls FILE      also append each service call, as one JSON line, to FILE
  --delay S         seconds each service call takes, to see the app's busy state (default 0)
  --settle S        seconds until opening/closing/returning ends in open/closed/docked (default 2)
  --reject-token    answer every request as if the token were revoked (401, auth_invalid)
  --quiet           don't log requests to stderr

Relative paths are read from the repository root under Gradle, from the current directory otherwise."""

fun main(args: Array<String>) {
    var port = 8765
    var bind = "127.0.0.1"
    var scenarioName = "home"
    var options = FakeHaServer.Options()
    var settle = Duration.ofSeconds(2)

    val rest = args.iterator()
    fun value(flag: String): String = if (rest.hasNext()) rest.next() else fail("$flag needs a value")
    fun seconds(flag: String): Duration =
        value(flag).toDoubleOrNull()?.takeIf { it >= 0 }?.let { Duration.ofMillis((it * 1000).toLong()) } ?: fail("$flag takes seconds")
    while (rest.hasNext()) {
        when (val flag = rest.next()) {
            "--port" -> port = value(flag).toIntOrNull() ?: fail("--port takes a number")
            "--bind" -> bind = value(flag)
            "--scenario" -> scenarioName = value(flag)
            "--calls" -> options = options.copy(calls = File(value(flag)).absoluteFile)
            "--delay" -> options = options.copy(delay = seconds(flag))
            "--settle" -> settle = seconds(flag)
            "--reject-token" -> options = options.copy(rejectToken = true)
            "--quiet" -> options = options.copy(quiet = true)
            "-h", "--help" -> {
                println(USAGE)
                return
            }
            else -> fail("unknown option $flag")
        }
    }

    val file = File(scenarioName)
    val scenario = when {
        file.isFile -> Scenario.parse(file.readText())
        else -> builtInScenario(scenarioName) ?: fail("no scenario file $scenarioName, and no built-in one of that name (home, minimal)")
    }
    val home = FakeHome(scenario, settle)
    val address = InetAddress.getByName(bind)
    val server = FakeHaServer(home, options).start(address, port)
    Runtime.getRuntime().addShutdownHook(Thread { server.close(); home.close() })
    System.err.println(
        "Fake Home Assistant on http://$bind:${server.port} ($scenarioName, ${home.states().size} entities, " +
            "${home.areas.size} areas); any token works.",
    )
    if (!address.isLoopbackAddress) {
        System.err.println("Warning: listening on $bind, so anyone who can reach it can read and change the home over /fake/ without a token.")
    }
    Thread.currentThread().join()
}

/** A scenario shipped with the fake: "home" or "minimal", or null when there is none of that [name]. */
internal fun builtInScenario(name: String): Scenario? =
    FakeHaServer::class.java.getResourceAsStream("/scenarios/$name.json")?.use { Scenario.parse(it.readBytes().decodeToString()) }

private fun fail(message: String): Nothing {
    System.err.println("fake-ha: $message\n\n$USAGE")
    exitProcess(2)
}
