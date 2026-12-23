import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/** Settings for locked-phone alerts through Google. Public identifiers from the owner's Firebase project, not secrets; empty = not available. */
fun setting(name: String) = "\"" + (providers.gradleProperty(name).orNull ?: "").replace("\"", "") + "\""

android {
    namespace = "app.lullo"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.lullo.monitor"
        minSdk = 29
        targetSdk = 37
        versionCode = 100000
        versionName = "10.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SITE", setting("lullo.site").let { if (it == "\"\"") "\"https://jaimeew7675-boop.github.io/lullo/\"" else it })
        for ((k, v) in listOf("FCM_PROJECT" to "lullo.fcm.project", "FCM_APP" to "lullo.fcm.app", "FCM_KEY" to "lullo.fcm.key", "FCM_SENDER" to "lullo.fcm.sender")) buildConfigField("String", k, setting(v))
    }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        debug { applicationIdSuffix = ".test"; resValue("string", "app_name", "Lullo TEST") }
        release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"); resValue("string", "app_name", "Lullo") }
    }
    buildFeatures.resValues = true
    // one download per processor type on Google Play; the debug APK carries them all
    bundle { abi { enableSplit = true } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { warningsAsErrors = false; abortOnError = true; checkReleaseBuilds = false; disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion") }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxParallelForks = 3; it.jvmArgs("-Xmx2g"); it.systemProperty("robolectric.graphicsMode", "NATIVE"); it.systemProperty("shots", rootProject.file("../tests/out/native-android").path) } } }
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/**") }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(libs.webrtc.android)
    implementation(libs.okhttp)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.zxing)
    // messaging only: no analytics, crash reporting or advertising id
    implementation(libs.firebase.messaging) { exclude(group = "com.google.firebase", module = "firebase-analytics") }
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.robolectric)
    testImplementation(libs.junit)
    testImplementation(libs.compose.test)
    // on an emulator or phone: the real camera, microphone, key store, database, service and WebRTC
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.rules)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.manifest)
}
