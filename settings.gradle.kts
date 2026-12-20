pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven {
            url = uri("https://api.mapbox.com/downloads/v2/releases/maven")
            authentication {
                create<org.gradle.authentication.http.BasicAuthentication>("basic")
            }
            credentials {
                username = "mapbox"
                password = providers.gradleProperty("MAPBOX_DOWNLOADS_TOKEN")
                    .orElse(providers.environmentVariable("MAPBOX_DOWNLOADS_TOKEN"))
                    .orNull
            }
        }
        mavenLocal()
    }
}

rootProject.name = "agame_common"
include(":app")
include(":frame")
include(":iads")
include(":adsui")
include(":ipay")
include(":paywallui")
include(":ads_admob")
include(":admob_next_gen")
include(":gpay")
include(":imap")
include(":ilocation")
include(":mapboxmap")
include(":googlemap")
include(":googlelocation")
include(":mapboxlocation")
include(":amapmap")
include(":amaplocation")
include(":openfreemap")
include(":osmmap")
include(":iranking")
include(":gpgsranking")
include(":miaozhi")
include(":trajectory")
include(":sportcore")
include(":sportui")
