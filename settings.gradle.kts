import java.util.Properties

val properties = Properties()
if (file("local.properties").exists()) {
    file("local.properties").inputStream().use { properties.load(it) }
}

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven { url = uri("https://jitpack.io") }
    }
}

dependencyResolutionManagement {
    repositories {
        if (properties.getProperty("USE_MAVEN_LOCAL") == "true") {
            mavenLocal()
        }
        google()
        mavenCentral()
        exclusiveContent {
            forRepository { maven("https://maven.repebble.com") }
            filter {
                includeGroup("io.github.coredevices.kable")
                includeGroup("io.github.coredevices.haversine")
                includeGroup("io.github.coredevices.speex")
            }
        }
        maven(url = "https://jitpack.io")
        mavenLocal()
    }
}

rootProject.name = "libpebbleroot"

include(":libpebble3")
include(":blobdbgen")
include(":blobannotations")
include(":toolschemagen")
include(":toolschemaannotations")
include(":composeApp")
include(":androidApp")
include(":pebble")
include(":util")
include(":mcp")
include(":index-ai")
include(":resampler")
include(":cactus")
include(":cactus-native")
include(":libindex")
include(":experimental")
include(":krisp-stubs")
