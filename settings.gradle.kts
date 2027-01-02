pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven {
            url = uri("https://maven.mozilla.org/maven2")
        }
        mavenCentral()
    }
}

rootProject.name = "browser"
include(":app")
include(":baselineprofile")
include(":browser-core")
include(":browser-engine-gecko")
include(":data")
include(":feature-address-autofill")
include(":feature-form-input-autofill")
include(":feature-bitwarden-request")
include(":feature-browser")
include(":feature-dev-tools")
include(":feature-find-in-page")
include(":feature-media")
include(":feature-mock-location")
include(":feature-network-log")
include(":feature-readability")
include(":feature-tabs")
include(":feature-theme-color")
include(":feature-twitter-share")
include(":feature-webapk")
include(":feature-webauthn-compat")
include(":feature-web-share-files")
include(":feature-translator-api")
include(":feature-viewport-scale")
include(":proto")
include(":resources")
include(":ui:common")
include(":ui:browser")
include(":ui:tabs")
include(":ui:test-tags")
include(":ui:settings")
include(":ui:history")
include(":ui:extensions")
include(":ui:downloads")
include(":webapk-builder")
include(":webapk-shell")
