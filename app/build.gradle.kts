import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Firebase の設定値はリポジトリに入れず firebase.properties に置く。無ければ遠隔操作なしで動く。
val fb = Properties().apply {
    rootProject.file("firebase.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "jp.kidslauncher"
    compileSdk = 35
    defaultConfig {
        applicationId = "jp.kidslauncher"
        minSdk = 29
        targetSdk = 33
        versionCode = 2
        versionName = "0.2"
        for (k in listOf("apiKey", "projectId", "appId"))
            buildConfigField("String", "FB_" + k.uppercase(), "\"${fb.getProperty(k, "")}\"")
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    testImplementation("junit:junit:4.13.2")
}
