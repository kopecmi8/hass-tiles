import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * Updates the Material Design Icons font (the same icon set Home Assistant uses for `mdi:` icons),
 * its name -> codepoint table and each icon's aliases (for searching in the icon picker) in
 * src/main/assets/mdi, so widgets can draw any icon an entity is configured with. The files are committed, so builds need no network (F-Droid builds offline);
 * run `./gradlew :app:updateMdi` after bumping `mdiFont` in libs.versions.toml.
 */
abstract class UpdateMdiTask : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun download() {
        val base = "https://cdn.jsdelivr.net/npm/@mdi/font@${version.get()}"
        val dir = outputDir.get().asFile.apply { mkdirs() }

        URI("$base/fonts/materialdesignicons-webfont.ttf").toURL().openStream().use { input ->
            dir.resolve("materialdesignicons.ttf").outputStream().use { input.copyTo(it) }
        }

        dir.resolve("LICENSE").writeText(URI("$base/LICENSE").toURL().readText())

        val css = URI("$base/css/materialdesignicons.css").toURL().readText()
        val rule = Regex("""\.mdi-([a-z0-9-]+)::before\s*\{\s*content:\s*"\\([0-9A-Fa-f]+)"""")
        val lines = rule.findAll(css).map { "${it.groupValues[1]} ${it.groupValues[2]}" }.toList()
        check(lines.size > 1000) { "Could not parse MDI codepoints (found ${lines.size})" }
        dir.resolve("codepoints.txt").writeText(lines.joinToString("\n"))

        // Other names for an icon ("couch" for sofa), from the SVG package of the same version:
        // "name alias alias ..." for each icon that has any.
        val names = lines.map { it.substringBefore(' ') }.toSet()
        @Suppress("UNCHECKED_CAST")
        val meta = groovy.json.JsonSlurper()
            .parseText(URI("https://cdn.jsdelivr.net/npm/@mdi/svg@${version.get()}/meta.json").toURL().readText())
            as List<Map<String, Any?>>
        val aliases = meta.mapNotNull { icon ->
            val name = icon["name"] as String
            val other = (icon["aliases"] as List<*>).map { it as String }
            if (name in names && other.isNotEmpty()) "$name ${other.joinToString(" ")}" else null
        }
        check(aliases.size > 1000) { "Could not parse MDI aliases (found ${aliases.size})" }
        dir.resolve("aliases.txt").writeText(aliases.joinToString("\n"))
    }
}

tasks.register<UpdateMdiTask>("updateMdi") {
    group = "assets"
    description = "Downloads the MDI font, codepoints and aliases into src/main/assets/mdi (committed)."
    version.set(libs.versions.mdiFont)
    outputDir.set(layout.projectDirectory.dir("src/main/assets/mdi"))
    outputs.upToDateWhen { false }
}

android {
    namespace = "io.github.kopecmi8.hasstiles"
    // Current AndroidX libraries need API 37.1+ to compile against; runtime behavior follows targetSdk.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        // Note: the applicationId can never change once the app is on Google Play.
        applicationId = "io.github.kopecmi8.hasstiles"
        minSdk = 26
        targetSdk = 36
        versionCode = 26
        versionName = "0.10.0"
    }

    signingConfigs {
        // Release signing comes from environment variables (set as GitHub Actions secrets).
        val keystore = System.getenv("SIGNING_KEYSTORE_PATH")
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // UI tests run on the JVM with Robolectric (in testDebugUnitTest, no emulator), which needs the
    // app's resources and assets (strings, the MDI font).
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric keeps each Android version the tests run on in memory; Gradle's 512 MB ran out.
        unitTests.all { it.maxHeapSize = "1g" }
    }

    // F-Droid rejects the encrypted dependency blob Google adds to APKs.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.glance.appwidget)
    implementation(libs.reorderable)
    implementation(libs.vico.compose.m3)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(project(":fake-home"))

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.work.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
