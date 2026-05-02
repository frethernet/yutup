plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.yutup.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.yutup.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 65
        versionName = "0.4.51"

externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=none"
            }
        }

    }

val keystorePath = System.getenv("YUTUP_KEYSTORE")
        ?: "${System.getProperty("user.home")}/.secrets/yutup-release.jks"
    val passPath = System.getenv("YUTUP_KEYSTORE_PASS")
        ?: "${System.getProperty("user.home")}/.secrets/yutup-release.txt"
    val keystoreFile = file(keystorePath)
    val keystorePass = file(passPath).takeIf { it.exists() }?.readText()?.trim()
    signingConfigs {
        if (keystoreFile.exists() && keystorePass != null) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystorePass
                keyAlias = "yutup"
                keyPassword = keystorePass
            }
        }
    }

splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    sourceSets {
        getByName("main") {
            kotlin.srcDirs("src/main/kotlin")

java.srcDirs("src/main/java")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {

buildConfig = true
    }

    buildTypes {
        release {

isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )

signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
            val brokerUrl = System.getenv("YUTUP_DEV_BROKER_URL")
                ?: rootProject.file("dev-broker.txt").takeIf { it.exists() }?.readText()?.trim()
                ?: ""
            val brokerSecret = System.getenv("YUTUP_DEV_BROKER_SECRET")
                ?: rootProject.file("dev-secret.txt").takeIf { it.exists() }?.readText()?.trim()
                ?: ""
            buildConfigField("String", "DEV_BROKER_URL", "\"$brokerUrl\"")
            buildConfigField("String", "DEV_BROKER_SECRET", "\"$brokerSecret\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "/META-INF/{AL2.0,LGPL2.1}"
            )
        }

jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.webkit:webkit:1.10.0")
    implementation("com.google.android.material:material:1.11.0")
    
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

implementation("androidx.media:media:1.7.0")

implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
}
