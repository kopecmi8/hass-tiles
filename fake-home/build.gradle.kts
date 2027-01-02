// A made-up home that answers as Home Assistant does, without a network. The app's demo runs on it, and so
// does the fake Home Assistant for an emulator (tools/fake-ha). Plain JVM: nothing of Android in it.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// As the app, which has it in its APK.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

dependencies {
    api(libs.kotlinx.serialization.json)
}
