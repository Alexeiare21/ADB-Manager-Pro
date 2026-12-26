pluginManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2"); maven("https://repo1.maven.org/maven2"); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2"); maven("https://repo1.maven.org/maven2") } }
rootProject.name = "ADB-Manager-Pro"
include(":app")
