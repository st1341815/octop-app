plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// 本机配置（android/local.properties，gitignored，不进仓库）：sdk.dir / apkArchiveDir / debugKeystore
val localProps: Map<String, String> = rootProject.file("local.properties")
    .takeIf { it.exists() }
    ?.readLines()
    ?.mapNotNull { l ->
        val i = l.indexOf('=')
        if (i <= 0 || l.trimStart().startsWith("#")) null else l.substring(0, i).trim() to l.substring(i + 1).trim()
    }?.toMap() ?: emptyMap()

android {
    namespace = "com.octop.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.octop.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 19
        versionName = "1.1.14"
    }

    signingConfigs {
        // 钉死 debug 证书：AGP 默认用 $HOME/.android/debug.keystore，只要 HOME 变了（比如 CI/沙箱）
        // 就会生成一把新证书 → 覆盖安装报「与已安装的应用签名不同」。配了 debugKeystore 就只用这一把。
        getByName("debug") {
            localProps["debugKeystore"]?.takeIf { it.isNotBlank() }?.let { p ->
                val ks = file(p)
                if (ks.exists()) {
                    storeFile = ks
                    storePassword = "android"
                    keyAlias = "androiddebugkey"
                    keyPassword = "android"
                }
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            // 第一版交付 debug 包（直接安装）。签名/混淆留到分发需求出现时再说。
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    // 网络：OkHttp（REST + WebSocket）+ kotlinx-serialization 解析 JSON。
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // token 存 EncryptedSharedPreferences。
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    testImplementation("junit:junit:4.13.2")
}

// ---- 出包归档：APK 生成后移动到外部目录，不留在仓库目录下 ----
// 归档目录（以及其它本机配置）配在 android/local.properties（gitignored，不进仓库）：
//   apkArchiveDir=/path/to/archive
// 没配（或配 0）就不归档，产物留在 build/ 下。也可用环境变量 APK_ARCHIVE_DIR 覆盖。
val apkArchiveDir: String? = run {
    // 注意：build 脚本里 `java` 被 Java 插件扩展遮住，不能用 java.util.Properties，手写 key=value 解析
    val f = rootProject.file("local.properties")
    val fromFile = if (f.exists()) {
        f.readLines().map { it.trim() }
            .firstOrNull { it.startsWith("apkArchiveDir=") }
            ?.substringAfter("=")?.trim()
    } else null
    (fromFile?.ifEmpty { null } ?: System.getenv("APK_ARCHIVE_DIR"))
        ?.trim()?.takeIf { it.isNotEmpty() && it != "0" }
}

tasks.register("archiveDebugApk") {
    group = "build"
    description = "把 debug APK 移动到 apkArchiveDir 并删掉 build/ 下的副本"
    val archDir = apkArchiveDir
    val vName = android.defaultConfig.versionName ?: "0"
    onlyIf { archDir != null }
    doLast {
        val out = layout.buildDirectory.dir("outputs/apk/debug").get().asFile
        val apks = out.listFiles { f -> f.isFile && f.name.endsWith(".apk") } ?: emptyArray()
        if (apks.isEmpty()) {
            logger.lifecycle("archiveDebugApk: $out 下没有 APK，跳过")
            return@doLast
        }
        val targetDir = file(archDir!!).apply { mkdirs() }
        apks.forEach { apk ->
            val dest = File(targetDir, "octop-android-client-v$vName-debug.apk")
            apk.copyTo(dest, overwrite = true)
            // 权限对齐其它归档产物：rw-r--r--（这里 `java` 被 Java 插件扩展遮住，不能用 java.nio；
            // 先全部清掉写位再只给 owner：setWritable(true, false) 会变成 rw-rw-rw-）
            dest.setExecutable(false, false)
            dest.setWritable(false, false)
            dest.setWritable(true, true)
            dest.setReadable(true, false)
            apk.delete()
            logger.lifecycle("archiveDebugApk: ${dest.absolutePath} (${dest.length()} B)")
        }
    }
}

// assembleDebug 由 AGP 在 afterEvaluate 才注册，configuration 阶段不能 named()，用 matching
//
tasks.matching { it.name == "assembleDebug" }.configureEach { finalizedBy("archiveDebugApk") }
