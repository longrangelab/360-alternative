import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing is read from keystore.properties (never committed) or from
// environment variables in CI. Without either, release builds are left unsigned.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key) ?: System.getenv(env)

// Firebase settings come from app/google-services.json, which is NOT committed
// (each person who builds the app uses their own free Firebase project).
// Only the server address is read from it; no data is readable without the
// family key, which never leaves the phones.
data class FirebaseCfg(val apiKey: String, val appId: String, val projectId: String, val dbUrl: String)
val firebaseCfg: FirebaseCfg = run {
    val f = file("google-services.json")
    if (!f.exists()) return@run FirebaseCfg("", "", "", "")
    @Suppress("UNCHECKED_CAST")
    val json = JsonSlurper().parse(f) as Map<String, Any?>
    val info = json["project_info"] as Map<String, Any?>
    val clients = json["client"] as List<Map<String, Any?>>
    val client = clients.firstOrNull {
        val ci = it["client_info"] as Map<String, Any?>
        val ai = ci["android_client_info"] as Map<String, Any?>
        ai["package_name"] == "org.familymap.app"
    } ?: clients.first()
    val appId = (client["client_info"] as Map<String, Any?>)["mobilesdk_app_id"] as String
    val apiKey = ((client["api_key"] as List<Map<String, Any?>>).first())["current_key"] as String
    val projectId = info["project_id"] as String
    val dbUrl = (info["firebase_url"] as String?) ?: "https://$projectId-default-rtdb.firebaseio.com"
    FirebaseCfg(apiKey, appId, projectId, dbUrl)
}

android {
    namespace = "org.familymap.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.familymap.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 5
        versionName = "1.0.4"
        buildConfigField("String", "FB_API_KEY", "\"${firebaseCfg.apiKey}\"")
        buildConfigField("String", "FB_APP_ID", "\"${firebaseCfg.appId}\"")
        buildConfigField("String", "FB_PROJECT_ID", "\"${firebaseCfg.projectId}\"")
        buildConfigField("String", "FB_DB_URL", "\"${firebaseCfg.dbUrl}\"")
    }

    signingConfigs {
        create("release") {
            val storePath = signingValue("storeFile", "FM_KEYSTORE_PATH")
            if (storePath != null) {
                storeFile = file(storePath)
                storePassword = signingValue("storePassword", "FM_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "FM_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "FM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val rel = signingConfigs.getByName("release")
            if (rel.storeFile != null) signingConfig = rel
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-database")
    implementation("com.google.firebase:firebase-auth")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
