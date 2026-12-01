pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "ZhimoIME"
include(":app")
if (providers.gradleProperty("includeLegacyUpdater").orNull == "true") include(":updater")
