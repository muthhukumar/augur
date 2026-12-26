import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Version bumps on local APK builds (-PnoBump skips it). CI passes VERSION_CODE / VERSION_NAME instead.
val versionPropertiesFile = rootProject.file("version.properties")
val versionProps = Properties().apply { versionPropertiesFile.inputStream().use { load(it) } }
fun versionInt(key: String) = versionProps.getProperty(key).trim().toInt()
val isApkBuild = gradle.startParameter.taskNames.any { task ->
    task.lowercase().let { "assemble" in it || "bundle" in it || "package" in it }
}
// CI (release-apk.yml) passes VERSION_CODE / VERSION_NAME; local builds bump version.properties.
val ciVersionCode = System.getenv("VERSION_CODE")?.toIntOrNull()
val ciVersionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() }
val bump = isApkBuild && !project.hasProperty("noBump") && ciVersionCode == null
val resolvedVersionCode = ciVersionCode ?: (versionInt("versionCode") + if (bump) 1 else 0)
val resolvedPatch = versionInt("versionPatch") + if (bump) 1 else 0
val resolvedVersionName = ciVersionName ?: "${versionInt("versionMajor")}.${versionInt("versionMinor")}.$resolvedPatch"
if (bump) {
    versionProps.setProperty("versionCode", resolvedVersionCode.toString())
    versionProps.setProperty("versionPatch", resolvedPatch.toString())
    versionPropertiesFile.outputStream().use { versionProps.store(it, "APK version, bumped on APK builds") }
}

// Release signing comes from the git-ignored keystore.properties. Create it with scripts/make-keystore.sh.
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.muthukumar.augur"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.muthukumar.augur"
        minSdk = 37
        targetSdk = 37
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
    }

    signingConfigs {
        create("release") {
            storeFile = keystoreProps.getProperty("storeFile")?.let { rootProject.file(it) }
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Macrobenchmark target (:benchmark): the release build, profileable, signed with the release key
        // so it installs over a release build's data (Augur stays onboarded and default home).
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core:design"))
    implementation(project(":core:data"))
    implementation(project(":core:context"))
    implementation(project(":feature:home"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:search"))
    implementation(project(":feature:settings"))
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.kotlin.metadata) // Hilt 2.61 reads class metadata only up to Kotlin 2.4 with the version it brings
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}

// Launcher icon guard: a new app must ship its own mark, never the template's placeholder circle.
// scripts/check-launcher-icon.sh fails this build (make install / apk / release) and the CI release
// until res/drawable/ic_launcher_foreground.xml is the app's own. The template repo itself is exempt
// while applicationId is still com.example.app; rename a copy and the guard switches on.
val checkLauncherIcon = tasks.register<Exec>("checkLauncherIcon") {
    group = "verification"
    description = "Fails if the launcher icon is still the template's placeholder."
    workingDir = rootProject.projectDir
    commandLine(
        "bash", rootProject.file("scripts/check-launcher-icon.sh").absolutePath,
        "--res", file("src/main/res").absolutePath,
        "--manifest", file("src/main/AndroidManifest.xml").absolutePath,
    )
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkLauncherIcon) }
