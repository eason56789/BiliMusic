import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

apply(plugin = "com.google.dagger.hilt.android")

// 加载签名配置（keystore.properties 不提交到 Git，见 .gitignore）
// 安全要求：release 构建必须显式提供真实密钥，禁止静默回退到默认密码。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(keystorePropertiesFile.inputStream())
}
val hasReleaseSigning = keystorePropertiesFile.exists() &&
    keystoreProperties.containsKey("STORE_FILE") &&
    keystoreProperties.containsKey("STORE_PASSWORD") &&
    keystoreProperties.containsKey("KEY_ALIAS") &&
    keystoreProperties.containsKey("KEY_PASSWORD")

android {
    namespace = "com.bilimusic"
    compileSdk = 36

    // 只保留中文+默认语言，剔除库自带的多国语言资源（约省 1-2MB）
    androidResources {
        localeFilters += "zh"
    }

    defaultConfig {
        applicationId = "com.bilimusic"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "2.0.0"
        multiDexEnabled = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        create("release") {
            // 仅当 keystore.properties 完整提供签名信息时才配置；
            // 缺失时留空，assembleRelease 会因缺少 storeFile 明确报错，而不是用弱默认值签名。
            if (hasReleaseSigning) {
                storeFile = file(keystoreProperties["STORE_FILE"] as String)
                storePassword = keystoreProperties.getProperty("STORE_PASSWORD")
                keyAlias = keystoreProperties.getProperty("KEY_ALIAS")
                keyPassword = keystoreProperties.getProperty("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    // 仅在真正构建 release 时校验签名配置（debug 构建不受影响）
    gradle.taskGraph.whenReady {
        if (allTasks.any { it.name.contains("Release", ignoreCase = true) } && !hasReleaseSigning) {
            throw GradleException(
                "无法构建 release：缺少 keystore.properties（需包含 STORE_FILE/STORE_PASSWORD/KEY_ALIAS/KEY_PASSWORD）。" +
                    "请用 keytool 生成自己的密钥并填写，不要提交到仓库。"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            freeCompilerArgs.addAll(
                "-opt-in=kotlin.RequiresOptIn",
                "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
                "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
                "-opt-in=androidx.media3.common.util.UnstableApi",
            )
        }
    }

    buildFeatures {
        compose = true
    }

    // composeOptions removed — Kotlin 2.0+ Compose Compiler Plugin handles this automatically

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.whenTaskAdded {
    if (name.startsWith("check") && name.contains("AarMetadata")) {
        enabled = false
    }
}

dependencies {
    // Core
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")

    // Compose BOM
    implementation(platform("androidx.compose:compose-bom:2026.08.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3:1.5.0-alpha26") // 覆盖 BOM 的 1.4.0：MaterialExpressiveTheme/MotionScheme/MaterialShapes 在该版本才公开
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")

    // Material3 included via BOM

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.7.6")

    // Hilt - DI
    implementation("com.google.dagger:hilt-android:2.55")
    ksp("com.google.dagger:hilt-compiler:2.55")
    implementation("androidx.hilt:hilt-navigation-compose:1.1.0")

    // Room - Local database
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")

    // Retrofit - Network (2.10.0+ 内置 R8/suspend 泛型修复，不依赖被 R8 剥掉的 Signature)
    implementation("com.squareup.retrofit2:retrofit:2.10.0")
    implementation("com.squareup.retrofit2:converter-gson:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // Media compat - MediaStyle通知
    implementation("androidx.media:media:1.7.0")
    // ExoPlayer - Media playback（仅用 ProgressiveMediaSource，不需要 HLS/UI）
    implementation("androidx.media3:media3-exoplayer:1.2.1")
    implementation("androidx.media3:media3-session:1.2.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.2.1")

    // Coil - Image loading
    implementation("io.coil-kt:coil-compose:2.5.0")

    // DataStore - Preferences
    implementation("androidx.datastore:datastore-preferences:1.0.0")


    // Palette - Color extraction from images
    implementation("androidx.palette:palette-ktx:1.0.0")

    // Gson
    implementation("com.google.code.gson:gson:2.10.1")

    // Haze - Behind-content blur (frosted glass)
    implementation("dev.chrisbanes.haze:haze:0.5.4")

    // ZXing - QR code generation
    implementation("com.google.zxing:core:3.5.3")

    // Testing
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.08.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
