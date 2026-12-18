// FFmpeg-dekoder (LGPL-2.1) til lyd (DTS, TrueHD, AC-3 …) og gamle videoformater (Xvid/DivX, MPEG-2).
// De færdigbyggede .so-filer i src/main/jniLibs laves med tools/build_ffmpeg_android.sh,
// så et almindeligt build kræver ingen NDK.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "androidx.media3.decoder.ffmpeg"
    compileSdk = 36

    defaultConfig {
        minSdk = 23
        consumerProguardFiles("proguard-rules.txt")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            System.getenv("FFMPEG_HOST_LIB_DIR")?.let { test.systemProperty("java.library.path", it) }
        }
    }
    lint {
        disable += "UnsafeOptInUsageError"
    }
}

dependencies {
    api(libs.media3.decoder)
    implementation(libs.media3.exoplayer)
    implementation("androidx.annotation:annotation:1.8.1")
    compileOnly("org.checkerframework:checker-qual:3.42.0")
    testImplementation(libs.junit)
}
