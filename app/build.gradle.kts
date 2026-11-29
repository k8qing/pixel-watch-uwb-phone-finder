plugins {
    id("com.android.application")
}

android {
    namespace = "dev.uwbsearch.uwbtest"
    compileSdk = 37

    defaultConfig {
        // Same APK runs on the phone (initiator) and the watch (responder).
        applicationId = "dev.uwbsearch.uwbtest"
        minSdk = 36 // android.ranging (RangingManager) arrived in API 36
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Wearable Data Layer: watch -> phone "start finding" message.
    implementation("com.google.android.gms:play-services-wearable:20.0.1")

    // Watch "Find phone" tile (static widget).
    implementation("androidx.wear.tiles:tiles:1.6.2")
    implementation("androidx.wear.protolayout:protolayout:1.4.2")
    implementation("androidx.concurrent:concurrent-futures:1.3.0")
}
