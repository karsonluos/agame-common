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
        maven {
            url = uri("https://repos.xiaomi.com/maven")
            credentials {
                username = providers.gradleProperty("MI_MAVEN_USERNAME")
                    .orElse(providers.environmentVariable("MI_MAVEN_USERNAME"))
                    .orElse("mi-gamesdk")
                    .get()
                password = providers.gradleProperty("MI_MAVEN_PASSWORD")
                    .orElse(providers.environmentVariable("MI_MAVEN_PASSWORD"))
                    .orNull
            }
            content {
                includeGroupByRegex("com\\.xiaomi.*")
            }
        }
        maven {
            url = uri("https://developer.honor.com/repo")
            content {
                includeGroupByRegex("com\\.(hi)?honor.*")
            }
        }
        maven {
            url = uri("https://artifact.bytedance.com/repository/pangle")
            content {
                includeGroupByRegex("com\\.pangle.*")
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
include(":ads_gromore")
include(":ads_ylh")
include(":gpay")
include(":mipay")
include(":honorpay")
include(":cnpay")
include(":cnpay_alipay")
include(":cnpay_wechat")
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
include(":diaglog")
include(":entitlement")
