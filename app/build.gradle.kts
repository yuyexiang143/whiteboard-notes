plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.whiteboardnotes"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.whiteboardnotes"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation(platform("androidx.compose:compose-bom:2026.03.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // 锁定本机已缓存版本，避免离线解析到缺失传递依赖
    constraints {
        implementation("androidx.compose.ui:ui-tooling:1.10.6")
        implementation("androidx.compose.runtime:runtime:1.10.6")
        implementation("androidx.compose.runtime:runtime-android:1.10.6")
        implementation("androidx.compose.runtime:runtime-saveable:1.10.6")
        implementation("androidx.compose.runtime:runtime-saveable-android:1.10.6")
        implementation("androidx.lifecycle:lifecycle-common-jvm:2.10.0")
        implementation("androidx.lifecycle:lifecycle-runtime-android:2.10.0")
        implementation("androidx.lifecycle:lifecycle-viewmodel-android:2.10.0")
        implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
        implementation("androidx.lifecycle:lifecycle-runtime-compose-android:2.10.0")
        implementation("androidx.lifecycle:lifecycle-livedata:2.10.0")
        implementation("androidx.lifecycle:lifecycle-livedata-core:2.10.0")
        implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.10.0")
        implementation("androidx.lifecycle:lifecycle-process:2.10.0")
        implementation("androidx.lifecycle:lifecycle-common-java8:2.10.0")
        implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0")
        implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
        implementation("androidx.lifecycle:lifecycle-viewmodel:2.10.0")
        implementation("androidx.lifecycle:lifecycle-runtime:2.10.0")
        implementation("androidx.lifecycle:lifecycle-common:2.10.0")
        implementation("androidx.savedstate:savedstate-compose:1.4.0")
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.11.0")
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    }

    debugImplementation("androidx.compose.ui:ui-tooling")
}
