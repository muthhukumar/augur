pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
// The UI is Tint (github.com/muthhukumar/tint), read from GitHub Packages (private). Reading it needs a
// token with read:packages: TINT_PACKAGES_TOKEN (the CI secret), a gpr.key Gradle property, or the gh
// CLI's login (gh auth refresh -h github.com -s read:packages).
// -PtintLocal builds against the Tint sources in ../tint instead, so no token is needed and Tint
// changes show up at once (a composite build; AGP and Kotlin must match Tint's).
val tintLocal = providers.gradleProperty("tintLocal").isPresent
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
if (tintLocal) includeBuild("../tint") {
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
