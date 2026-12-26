plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.zhiwei.chatreview"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.zhiwei.chatreview"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "1.4.1"

        resourceConfigurations += listOf("zh", "zh-rCN", "en")

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        val keystorePath = System.getenv("ZHIWEI_KEYSTORE_PATH")?.trim().orEmpty()
        val storePass = System.getenv("ZHIWEI_KEYSTORE_PASS_FILE")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { file(it).takeIf { f -> f.isFile }?.readText(Charsets.UTF_8)?.trim() }
            ?: System.getenv("ZHIWEI_KEYSTORE_PASSWORD")?.trim().orEmpty()
        val keyAliasValue = System.getenv("ZHIWEI_KEY_ALIAS")?.trim().orEmpty()
            .ifEmpty { "zhiwei-release" }
        val keyPass = System.getenv("ZHIWEI_KEY_PASS_FILE")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { file(it).takeIf { f -> f.isFile }?.readText(Charsets.UTF_8)?.trim() }
            ?: System.getenv("ZHIWEI_KEY_PASSWORD")?.trim()?.takeIf { it.isNotEmpty() }
            ?: storePass

        if (keystorePath.isNotEmpty() && storePass.isNotEmpty()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = storePass
                keyAlias = keyAliasValue
                keyPassword = keyPass
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
                ?: if (project.findProperty("zhiwei.debugSignRelease") == "true") {
                    signingConfigs.getByName("debug")
                } else {
                    null
                }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/*.version",
                "/META-INF/version-control-info.textproto",
                "/DebugProbesKt.bin",
                "/kotlin-tooling-metadata.json",
                "/**/*.kotlin_builtins",
            )
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    // On-device inference (W4A32) & offline Chinese OCR (PP-OCRv6 tiny, reusing ONNX Runtime)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")

    // Whole-database AES-256 encryption (SQLCipher + Android Keystore)
    implementation("net.zetetic:sqlcipher-android:4.6.1")
    implementation("androidx.sqlite:sqlite:2.4.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")

    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
