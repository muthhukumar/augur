pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
// The UI is Tint (https://github.com/muthhukumar/tint). Build against the Tint checkout beside
// this repo (../tint) with a composite build; -PtintLocal also forces it. If ../tint is absent,
// the published dev.tint:tint package is read from GitHub Packages, which needs a token with
// read:packages: TINT_PACKAGES_TOKEN, a gpr.key Gradle property, or the gh CLI's login.
val tintDir = settingsDir.resolve("../tint")
val tintLocal = providers.gradleProperty("tintLocal").isPresent || tintDir.isDirectory
fun packagesToken(): String =
    providers.environmentVariable("TINT_PACKAGES_TOKEN").orNull?.takeIf { it.isNotBlank() }
        ?: providers.gradleProperty("gpr.key").orNull
        ?: runCatching { providers.exec { commandLine("gh", "auth", "token"); isIgnoreExitValue = true }.standardOutput.asText.get().trim() }.getOrDefault("")

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        if (!tintLocal) maven("https://maven.pkg.github.com/muthhukumar/tint") {
            name = "TintPackages"
            content { includeGroup("dev.tint") }
            credentials {
                username = providers.environmentVariable("GITHUB_ACTOR").orNull ?: "muthhukumar"
                password = packagesToken()
            }
        }
    }
}
if (tintLocal) includeBuild(tintDir) {
    dependencySubstitution { substitute(module("dev.tint:tint")).using(project(":tint")) }
}

rootProject.name = "Augur"
include(":app")
include(":core:design")
include(":core:data")
include(":core:context")
include(":engine")
include(":eval")
include(":feature:home")
include(":feature:onboarding")
include(":feature:search")
include(":feature:settings")
include(":benchmark")
