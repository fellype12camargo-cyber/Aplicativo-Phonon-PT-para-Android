plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.phononpt.tts"
    compileSdk = 35
    // usa o NDK instalado (o build.bat passa a versao); padrao: r27c
    ndkVersion = (project.findProperty("phonon.ndk") as String?)?.takeIf { it.isNotBlank() } ?: "27.2.12479018"

    defaultConfig {
        applicationId = "com.phononpt.tts"
        minSdk = 24
        targetSdk = 35
        versionCode = 212
        versionName = "2.1.2"

        ndk {
            // 64 e 32 bits. A ponte JNI compila para todos; a libptts_ffi de 32 bits
            // só entra se o build_native conseguir compilá-la (veja o LEIAME).
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }
        externalNativeBuild {
            cmake { cppFlags += ""; arguments += listOf("-DANDROID_STL=none") }
        }
    }

    // APKs separados por ABI (cada um bem menor) + um universal com todos
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Para instalar sem Play Store, assina com a chave de depuração.
            // Troque por uma chave sua se for distribuir.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // o modelo precisa ficar sem compressão no APK (é copiado direto para a memória interna)
    androidResources {
        noCompress += listOf("gguf", "safetensors", "json")
    }

    packaging {
        jniLibs { useLegacyPackaging = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
}
