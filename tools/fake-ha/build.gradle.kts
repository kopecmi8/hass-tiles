// A fake Home Assistant for trying the app on an emulator; see README.md. Plain JVM, not part of the app.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

dependencies {
    implementation(project(":fake-home"))
    // MockWebServer is OkHttp's test server; here it serves the home over REST and WebSocket.
    implementation(libs.okhttp.mockwebserver)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

application {
    mainClass = "io.github.kopecmi8.hasstiles.fakeha.server.MainKt"
}

// `./gradlew :fake-ha:run --args='--scenario my.json'` reads paths from the repository root.
tasks.named<JavaExec>("run") {
    workingDir = rootDir
}
