import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("androidx.baselineprofile")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bili.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bili.tv"
        minSdk = 23
        targetSdk = 36
        versionCode = 159
        versionName = "1.30.7"
        testInstrumentationRunner = "com.bili.tv.BiliTestRunner"
        val sourceId = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.get().trim()
        val sourceDigest = MessageDigest.getInstance("SHA-256")
        (fileTree("src").files + file("build.gradle.kts")).sortedBy { it.relativeTo(projectDir).invariantSeparatorsPath }.forEach {
            sourceDigest.update(it.relativeTo(projectDir).invariantSeparatorsPath.toByteArray())
            sourceDigest.update(it.readBytes())
        }
        val sourceFingerprint = sourceDigest.digest().joinToString("") { "%02x".format(it) }.take(16)
        val buildId = sourceId + "-" + sourceFingerprint
        buildConfigField("String", "DIAGNOSTIC_BUILD_ID", "\"$buildId\"")
        buildConfigField("String", "TELEMETRY_URL", "\"https://stats.yaronluo.com/v1/events\"")
        buildConfigField("String", "TELEMETRY_HEARTBEAT_URL", "\"https://stats.yaronluo.com/v1/heartbeat\"")
        val diagnosticEndpoint = providers.gradleProperty("diagnosticUploadUrl")
            .orElse("https://stats.yaronluo.com/api/reports").get()
        require(diagnosticEndpoint.isEmpty() || diagnosticEndpoint.startsWith("https://"))
        buildConfigField("String", "DIAGNOSTIC_UPLOAD_URL", "\"${diagnosticEndpoint.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        create("beta") {
            initWith(getByName("release"))
            applicationIdSuffix = ".beta"
            versionNameSuffix = "-beta"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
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
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")

    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.brotli:dec:0.1.2")

    baselineProfile(project(":baselineprofile"))

    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.5.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}

baselineProfile {
    automaticGenerationDuringBuild = false
}

val compilePlaybackSurface = tasks.register<CompilePlaybackSurfaceTask>("compilePlaybackSurface") {
    val sdkLevel = android.compileSdk ?: error("compileSdk is unset")
    sdkJar.set(android.sdkDirectory.resolve("platforms/android-$sdkLevel/android.jar"))
    source.set(file("src/playbackSurface/java/com/bili/tv/player/PlaybackSurface.java"))
    outputJar.set(layout.buildDirectory.file("generated/playback-surface/playback-surface.jar"))
    stub.set(CompilePlaybackSurfaceTask.STUB)
    val home = File(System.getProperty("java.home"))
    val javac = listOf(
        File(home, "bin/javac"),
        File(home, "bin/javac.exe"),
        home.resolve("../bin/javac").canonicalFile,
        home.resolve("../bin/javac.exe").canonicalFile,
    ).firstOrNull { it.canExecute() } ?: error("javac not found under $home")
    javacPath.set(javac.absolutePath)
}

dependencies {
    implementation(files(compilePlaybackSurface))
}

val verifyAndroidTestMedia by tasks.registering {
    val media = fileTree("src/androidTest/assets") { include("**/*.mp4", "**/*.flv") }
    inputs.files(media)
    doLast {
        val pointers = media.files.filter { file ->
            file.inputStream().use { it.readNBytes(80) }.toString(Charsets.UTF_8)
                .startsWith("version https://git-lfs.github.com/spec/v1")
        }
        check(pointers.isEmpty()) {
            "Android test media are Git LFS pointers: ${pointers.joinToString { it.name }}. " +
                "Install Git LFS, then run git lfs install --local and git lfs pull --include='app/src/androidTest/assets/*'."
        }
    }
}
tasks.matching { it.name == "mergeDebugAndroidTestAssets" }.configureEach {
    dependsOn(verifyAndroidTestMedia)
}
