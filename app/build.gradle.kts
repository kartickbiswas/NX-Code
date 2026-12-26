plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.gms.google.services)
    alias(libs.plugins.google.firebase.crashlytics)
}

val thirdPartyNoticesDir = layout.buildDirectory.dir("generated/thirdPartyNotices")

android {
    namespace = "com.nexbytex.nxcode"
    compileSdk {
        version = release(37)
    }

    ndkVersion = "27.2.12479018"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    defaultConfig {
        applicationId = "com.nexbytex.nxcode"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // AGP 9 rejects Provider instances in the source-set API; resolve the
    // generated directory and keep it populated by the copy task below.
    sourceSets.getByName("main").assets.srcDir(thirdPartyNoticesDir.get().asFile)
}

val copyThirdPartyNotices = tasks.register<Copy>("copyThirdPartyNotices") {
    from(rootProject.file("THIRD_PARTY_NOTICES.md"))
    into(thirdPartyNoticesDir)
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(copyThirdPartyNotices)
}

dependencies {
    implementation(libs.activity)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.livedata)
    implementation(libs.material)
    implementation(libs.navigation.fragment)
    implementation(libs.viewpager2)
    implementation(libs.recyclerview)
    implementation(libs.core.splashscreen)
    implementation(libs.room.runtime)
    implementation(libs.litertlm)
    // WebViewAssetLoader: serves preview files under a single local HTTPS origin.
    implementation(libs.webkit)
    annotationProcessor(libs.room.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.arch.core.testing)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}