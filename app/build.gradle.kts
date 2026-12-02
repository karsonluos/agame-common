plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "cn.karsonluos.agame.common"
    compileSdk = 37

    defaultConfig {
        applicationId = "cn.karsonluos.agame.common"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        manifestPlaceholders["AMAP_API_KEY"] =
            providers.gradleProperty("AMAP_API_KEY").orElse("sample-amap-key").get()
        manifestPlaceholders["GOOGLE_MAPS_API_KEY"] =
            providers.gradleProperty("GOOGLE_MAPS_API_KEY").orElse("").get()
        resValue(
            "string",
            "mapbox_access_token",
            providers.gradleProperty("MAPBOX_ACCESS_TOKEN").orElse("").get(),
        )
        resValue(
            "string",
            "games_app_id",
            providers.gradleProperty("GOOGLE_PLAY_GAMES_APP_ID").orElse("000000000000").get(),
        )
    }

    buildFeatures {
        resValues = true
        compose = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        jvmToolchain(17)
    }
}

dependencies {
    // Integration verification: only depend on implementation / business modules
    // to verify transitive contract `api` exposure, dual-provider SPI merging,
    // AndroidX Startup manifest merging, and R8 consumer ProGuard rules.
    implementation(project(":admob_next_gen"))
    implementation(project(":gpay"))
    implementation(project(":amapmap"))
    implementation(project(":mapboxmap"))
    implementation(project(":googlemap"))
    implementation(project(":openfreemap"))
    implementation(project(":osmmap"))
    implementation(project(":amaplocation"))
    implementation(project(":googlelocation"))
    implementation(project(":mapboxlocation"))
    implementation(project(":trajectory"))
    implementation(project(":sportui"))
    implementation(project(":gpgsranking"))
    implementation(project(":miaozhi"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.constraintlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
