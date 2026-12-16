import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * Downloads the Material Design Icons font (the same icon set Home Assistant uses for `mdi:` icons)
 * and builds a name -> codepoint table, so widgets can draw any icon an entity is configured with.
 * Runs once; the result is cached in build/generated/mdi.
 */
abstract class DownloadMdiTask : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun download() {
        val base = "https://cdn.jsdelivr.net/npm/@mdi/font@${version.get()}"
        val dir = outputDir.get().asFile.resolve("mdi").apply { mkdirs() }

        URI("$base/fonts/materialdesignicons-webfont.ttf").toURL().openStream().use { input ->
            dir.resolve("materialdesignicons.ttf").outputStream().use { input.copyTo(it) }
        }

        val css = URI("$base/css/materialdesignicons.css").toURL().readText()
        val rule = Regex("""\.mdi-([a-z0-9-]+)::before\s*\{\s*content:\s*"\\([0-9A-Fa-f]+)"""")
        val lines = rule.findAll(css).map { "${it.groupValues[1]} ${it.groupValues[2]}" }.toList()
        check(lines.size > 1000) { "Could not parse MDI codepoints (found ${lines.size})" }
        dir.resolve("codepoints.txt").writeText(lines.joinToString("\n"))
    }
}

val downloadMdi = tasks.register<DownloadMdiTask>("downloadMdi") {
    version.set(libs.versions.mdiFont)
    outputDir.set(layout.buildDirectory.dir("generated/mdi"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(downloadMdi, DownloadMdiTask::outputDir)
    }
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
        versionCode = 4
        versionName = "0.2.1"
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

    // F-Droid rejects the encrypted dependency blob Google adds to APKs.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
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
}
