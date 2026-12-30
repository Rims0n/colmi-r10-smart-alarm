plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.colmir10.sleepbridge"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.colmir10.sleepbridge"
        minSdk = 26
        targetSdk = 35
        versionCode = 19
        versionName = "9.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // v3/v4: Health Connect (→ 삼성 헬스). 1.1.0-beta01 은 compileSdk 35 / AGP 8.6+ 를 요구하는 마지막 버전.
    // (1.1.0-beta02·rc·1.1.0 정식은 compileSdk 36 + AGP 8.9.1 이상이 필요해 이 워크플로(Gradle 8.10.2 / AGP 8.7.3)에서 쓸 수 없다)
    implementation("androidx.health.connect:connect-client:1.1.0-beta01")

    testImplementation("junit:junit:4.13.2")
}
