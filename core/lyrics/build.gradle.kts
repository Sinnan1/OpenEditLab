import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
}

val localProps = Properties().apply {
    val propsFile = rootProject.file("local.properties")
    if (propsFile.exists()) {
        propsFile.inputStream().use { load(it) }
    }
}
val androidSdkDir: String = localProps.getProperty("sdk.dir")
    ?: System.getenv("ANDROID_HOME")
    ?: System.getenv("ANDROID_SDK_ROOT")
    ?: error("Android SDK directory not found")

val pinnedNdkVersion = "27.1.12297006"
val pinnedCmakeVersion = "3.22.1"
val v82JniOutDir = layout.buildDirectory.dir("generated/whisperV82JniLibs")
val v82BuildDir = layout.buildDirectory.dir("whisper_v82/arm64-v8a")

android {
    namespace = "com.yourorg.appname.core.lyrics"
    compileSdk = 37
    ndkVersion = pinnedNdkVersion

    defaultConfig {
        minSdk = 26

        ndk {
            // Keeps debug/device builds fast on modern 64-bit phones.
            // Release builds can add "armeabi-v7a" here if 32-bit device support is needed.
            abiFilters += "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DWHISPER_VARIANT=baseline",
                    "-DGGML_CPU_ARM_ARCH=armv8-a",
                    "-DWHISPER_BUILD_EXAMPLES=OFF",
                    "-DWHISPER_BUILD_TESTS=OFF",
                    "-DWHISPER_BUILD_SERVER=OFF",
                    "-DGGML_OPENMP=OFF",
                    "-DBUILD_SHARED_LIBS=OFF",
                )
                cppFlags += listOf("-O3", "-std=c++17")
                cFlags += listOf("-O3")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = pinnedCmakeVersion
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories += v82JniOutDir.get().asFile.absolutePath
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

val cmakeBin = file("$androidSdkDir/cmake/$pinnedCmakeVersion/bin/cmake.exe").takeIf { it.exists() }
    ?: file("$androidSdkDir/cmake/$pinnedCmakeVersion/bin/cmake")
val ninjaBin = file("$androidSdkDir/cmake/$pinnedCmakeVersion/bin/ninja.exe").takeIf { it.exists() }
    ?: file("$androidSdkDir/cmake/$pinnedCmakeVersion/bin/ninja")
val ndkToolchain = file("$androidSdkDir/ndk/$pinnedNdkVersion/build/cmake/android.toolchain.cmake")
val cppSourceDir = file("src/main/cpp")

val configureWhisperV82 = tasks.register<Exec>("configureWhisperV82Arm64") {
    group = "build"
    description = "Configures isolated ARMv8.2+dotprod+fp16 whisper_jni_v82 CMake build"
    inputs.file(file("src/main/cpp/CMakeLists.txt"))
    inputs.file(file("src/main/cpp/whisper_jni.cpp"))
    outputs.dir(v82BuildDir)

    val outBuild = v82BuildDir.get().asFile
    val outLibDir = v82JniOutDir.get().asFile.resolve("arm64-v8a")

    doFirst {
        outBuild.mkdirs()
        outLibDir.mkdirs()
    }

    commandLine(
        cmakeBin.absolutePath,
        "-S", cppSourceDir.absolutePath,
        "-B", outBuild.absolutePath,
        "-G", "Ninja",
        "-DCMAKE_MAKE_PROGRAM=${ninjaBin.absolutePath}",
        "-DCMAKE_TOOLCHAIN_FILE=${ndkToolchain.absolutePath}",
        "-DANDROID_ABI=arm64-v8a",
        "-DANDROID_PLATFORM=android-26",
        "-DANDROID_STL=c++_shared",
        "-DCMAKE_BUILD_TYPE=Release",
        "-DWHISPER_VARIANT=v82",
        "-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16",
        "-DCMAKE_LIBRARY_OUTPUT_DIRECTORY=${outLibDir.absolutePath}",
        "-DWHISPER_BUILD_EXAMPLES=OFF",
        "-DWHISPER_BUILD_TESTS=OFF",
        "-DWHISPER_BUILD_SERVER=OFF",
        "-DGGML_OPENMP=OFF",
        "-DBUILD_SHARED_LIBS=OFF",
    )
}

val buildWhisperV82 = tasks.register<Exec>("buildWhisperV82Arm64") {
    group = "build"
    description = "Builds isolated libwhisper_jni_v82.so (ARMv8.2+dotprod+fp16)"
    dependsOn(configureWhisperV82)
    inputs.file(file("src/main/cpp/whisper_jni.cpp"))
    inputs.file(file("src/main/cpp/CMakeLists.txt"))
    outputs.file(v82JniOutDir.map { it.file("arm64-v8a/libwhisper_jni_v82.so") })

    val outBuild = v82BuildDir.get().asFile
    commandLine(
        cmakeBin.absolutePath,
        "--build", outBuild.absolutePath,
        "--target", "whisper_jni_v82",
    )
}

tasks.matching { it.name == "mergeDebugJniLibFolders" || it.name == "mergeReleaseJniLibFolders" }
    .configureEach {
        dependsOn(buildWhisperV82)
    }

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
