import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin: no Android imports, so every scorer and the ranker run as fast JVM tests and inside
// the :eval replay CLI exactly as they run on the phone.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_25 } }

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("failed"); showStandardStreams = true }
}
