import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// 签名口令：全部来自本地 keystore.properties（不入库，见 .gitignore）。
// 仓库里不放任何证书或口令：谁 clone 下来都拿不到发布私钥，
// 别人构建时 release 会自动降级为未签名 APK，用于验证能否打包。
val keystorePropsFile = rootProject.file("keystore.properties")
val signingProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

/** 四个键齐全才算「有签名配置」，缺一个就不签，避免打出签错证书的包 */
val hasSigningConfig = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .all { !signingProps.getProperty(it).isNullOrBlank() }

if (!hasSigningConfig) {
    logger.lifecycle(
        "提示：未找到完整的 keystore.properties，release 将产出「未签名」APK。" +
            " 发布前请按 README「签名说明」配置自己的证书。"
    )
}

android {
    namespace = "com.sage.keyphone"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sage.keyphone"
        minSdk = 24
        targetSdk = 34
        versionCode = 141
        versionName = "1.4.1"
        // 只保留中英文资源，减小体积
        resourceConfigurations += listOf("zh", "en")
    }

    signingConfigs {
        if (hasSigningConfig) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // debug 用于开发自测：不混淆、可调试、使用默认 debug 签名。
        debug {
            isMinifyEnabled = false
            // 不加 applicationIdSuffix / versionNameSuffix：
            // 保证 debug 与 release 的应用标识和版本号严格统一为指令指定值。
        }
        // release 用于正式发布：开启代码压缩与混淆，使用本地配置的正式签名。
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasSigningConfig) signingConfigs.getByName("release") else null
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

    buildFeatures {
        compose = true
        // 调试后门要用 BuildConfig.DEBUG 判断构建类型；AGP 8 起默认不生成，需显式开启
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // AndroidX 与 Compose BOM 之外只多一个 pinyin4j：
    // 汉字转拼音是 T9 拼音输入法的前提，纯 Java、无 Android 依赖、约 200KB，
    // 自己维护一份拼音表既不准也难覆盖多音字，所以这一处用库。
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.pinyin4j)
    // v1.4.0：MIUIx 组件库（MIUI/HyperOS 风格 Compose 组件）
    implementation(libs.miuix)

    // Room：本地数据库（runtime + ktx(Flow 扩展) + KSP 注解处理器）
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // CameraX：相机预览 / 拍照 / 生命周期
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)

    // Coil：Compose 图片加载（相册缩略图 / 壁纸）
    implementation(libs.coil.compose)
}
