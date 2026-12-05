plugins {
    alias(libs.plugins.android.application)
}

val configuredApiBaseUrl = providers.gradleProperty("PANTRYPAL_API_BASE_URL")

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "vn.edu.pantrypal"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "vn.edu.pantrypal.mvp"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "APP_CHECK_REQUIRED", "false")
            buildConfigField(
                "String",
                "API_BASE_URL",
                "\"${configuredApiBaseUrl.orElse("http://10.0.2.2:8001/").get()}\"",
            )
        }
        release {
            isMinifyEnabled = false
            buildConfigField("boolean", "APP_CHECK_REQUIRED", "true")
            buildConfigField(
                "String",
                "API_BASE_URL",
                "\"${configuredApiBaseUrl.orElse("").get()}\"",
            )
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets.getByName("test").resources.srcDir("../../contracts/fixtures/v1")
}

dependencies {
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.appcheck)
    debugImplementation(libs.firebase.appcheck.debug)
    releaseImplementation(libs.firebase.appcheck.playintegrity)
    implementation(libs.retrofit)
    implementation(libs.retrofit.moshi)
    implementation(libs.moshi)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.livedata)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.arch.core.testing)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
