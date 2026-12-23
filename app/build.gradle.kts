import com.android.build.api.variant.HasHostTestsBuilder
import com.android.build.api.variant.HostTestBuilder
import org.gradle.api.tasks.Exec
import java.util.Properties

plugins {
    id("com.android.application")
}

val localSigningFile = rootProject.file("keystore.properties")
val localSigningProperties = Properties().apply {
    if (localSigningFile.isFile) {
        localSigningFile.inputStream().use { load(it) }
    }
}

fun signingValue(envValue: String?, key: String): String? =
    envValue?.takeIf { it.isNotBlank() }
        ?: localSigningProperties.getProperty(key)?.takeIf { it.isNotBlank() }

val signingStoreFileValue = signingValue(System.getenv("OBHOD_KEYSTORE_FILE"), "storeFile")
val signingStorePassword = signingValue(System.getenv("OBHOD_STORE_PASSWORD"), "storePassword")
val signingKeyAlias = signingValue(System.getenv("OBHOD_KEY_ALIAS"), "keyAlias")
val signingKeyPassword = signingValue(System.getenv("OBHOD_KEY_PASSWORD"), "keyPassword")

val signingStoreFile = signingStoreFileValue?.let { rootProject.file(it).takeIf(File::isFile) }
val releaseSigningReady = signingStoreFile != null &&
    !signingStorePassword.isNullOrBlank() &&
    !signingKeyAlias.isNullOrBlank() &&
    !signingKeyPassword.isNullOrBlank()

android {
    namespace = "com.heaventreat.obhod"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.heaventreat.obhod"
        minSdk = 30
        targetSdk = 37
        ndkVersion = "27.2.12479018"
        versionCode = 2
        versionName = "2.3.1"
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    if (releaseSigningReady) {
        signingConfigs {
            create("release") {
                storeFile = signingStoreFile!!
                storePassword = signingStorePassword!!
                keyAlias = signingKeyAlias!!
                keyPassword = signingKeyPassword!!
            }
        }
    }

    buildTypes {
        release {
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../core/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/*.version",
                "/META-INF/com/android/build/gradle/app-metadata.properties",
                "/META-INF/version-control-info.textproto",
                "/DebugProbesKt.bin",
                "/kotlin/**"
            )
        }
    }
}

if (!releaseSigningReady &&
    gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
) {
    throw GradleException(
        "Release signing is not configured. Set OBHOD_KEYSTORE_FILE, OBHOD_STORE_PASSWORD, " +
            "OBHOD_KEY_ALIAS and OBHOD_KEY_PASSWORD, or provide a complete keystore.properties."
    )
}

androidComponents {
    beforeVariants { variantBuilder ->
        val hostTests = (variantBuilder as? HasHostTestsBuilder)?.hostTests
        val unitTests = hostTests?.get(HostTestBuilder.UNIT_TEST_TYPE)
        if (unitTests != null) unitTests.enable = true
    }
}

// Build the Telegram proxy's Rust cdylib with the Android NDK and package it
// from the generated directory (the source tree stays free of build outputs).
val rustCrateDir = rootProject.file("native/tgwsproxy")
val rustTargetDir = layout.buildDirectory.dir("rust/target")
val rustJniLibsDir = layout.buildDirectory.dir("generated/rust/jniLibs")

android.sourceSets.getByName("main").jniLibs.srcDir(rustJniLibsDir.get().asFile)

fun registerRustBuild(name: String, target: String, abi: String, clangName: String) =
    tasks.register<Exec>(name) {
        val ndkDir = androidComponents.sdkComponents.ndkDirectory.get().asFile
        val ndkBinDir = ndkDir.resolve("toolchains/llvm/prebuilt/${
            when {
                System.getProperty("os.name").lowercase().contains("win") -> "windows-x86_64"
                System.getProperty("os.name").lowercase().contains("mac") -> "darwin-x86_64"
                else -> "linux-x86_64"
            }
        }/bin")
        val llvmAr = ndkBinDir.resolve(if (System.getProperty("os.name").lowercase().contains("win")) "llvm-ar.exe" else "llvm-ar")
        val clang = ndkBinDir.resolve(clangName + if (System.getProperty("os.name").lowercase().contains("win")) ".cmd" else "")
        val targetEnv = target.uppercase().replace('-', '_')
        val library = rustTargetDir.get().file("$target/release/libtgwsproxy.so").asFile
        val abiLibrary = rustJniLibsDir.get().file("$abi/libtgwsproxy.so").asFile

        workingDir(rustCrateDir)
        commandLine(
            "cargo", "build", "--release", "--locked",
            "--manifest-path", rustCrateDir.resolve("Cargo.toml").absolutePath,
            "--target", target,
            "--target-dir", rustTargetDir.get().asFile.absolutePath
        )
        environment("CARGO_TARGET_${targetEnv}_LINKER", clang.absolutePath)
        environment("CC_$target", clang.absolutePath)
        environment("CC_${targetEnv.lowercase()}", clang.absolutePath)
        environment("AR_$target", llvmAr.absolutePath)
        environment("AR_${targetEnv.lowercase()}", llvmAr.absolutePath)
        inputs.files(fileTree(rustCrateDir.resolve("src")), rustCrateDir.resolve("Cargo.toml"), rustCrateDir.resolve("Cargo.lock"))
        outputs.files(library, abiLibrary)
        doLast {
            if (!library.isFile) throw GradleException("Rust build did not produce ${library.absolutePath}")
            copy {
                from(library)
                into(abiLibrary.parentFile)
            }
        }
    }

val rustTargets = listOf(
    listOf("buildTelegramRustArm64", "aarch64-linux-android", "arm64-v8a", "aarch64-linux-android30-clang"),
    listOf("buildTelegramRustArm32", "armv7-linux-androideabi", "armeabi-v7a", "armv7a-linux-androideabi30-clang"),
    listOf("buildTelegramRustX86_64", "x86_64-linux-android", "x86_64", "x86_64-linux-android30-clang")
)
val rustBuildTasks = rustTargets.map { (name, target, abi, clangName) ->
    registerRustBuild(name, target, abi, clangName)
}
val buildTelegramRust = tasks.register("buildTelegramRust") {
    dependsOn(rustBuildTasks)
}
val grapeLangDir = file("src/main/manda")
// Prebuilt UI dex is checked in under src/main/assets/obhod_ui.dex and used by
// regular builds. This task only regenerates it when GrapeLang sources and the
// GrapeBundle compiler are available (not part of preBuild).
val grapeLangPrebuiltDexFile = file("src/main/assets/obhod_ui.dex")

val buildGrapeLangUi = tasks.register<Exec>("buildGrapeLangUi") {
    val sdkDir = androidComponents.sdkComponents.sdkDirectory.get().asFile
    val androidJar = listOf(
        sdkDir.resolve("platforms/android-37.0/android.jar"),
        sdkDir.resolve("platforms/android-37/android.jar"),
        sdkDir.resolve("platforms/android-36/android.jar")
    ).firstOrNull { it.isFile }
        ?: throw GradleException("android.jar not found in ${sdkDir.resolve("platforms")}")

    val osName = System.getProperty("os.name").lowercase()
    val archName = System.getProperty("os.arch").lowercase()
    val mandaBinName = when {
        osName.contains("win") -> "manda-windows-x86_64.exe"
        archName.contains("aarch64") || archName.contains("arm64") -> "manda-linux-aarch64"
        else -> "manda-linux-x86_64"
    }
    val mandaBin = rootProject.file("other_sources/GrapeBundle-f72e94/bin/$mandaBinName")

    workingDir(grapeLangDir)
    environment("MANDA_ANDROID_JAR", androidJar.absolutePath)
    commandLine(mandaBin.absolutePath, "build")
    inputs.files(
        fileTree(grapeLangDir.resolve("src")),
        grapeLangDir.resolve("manda.kdl"),
        grapeLangDir.resolve("stubs/obhod_bridge.mstub")
    )
    outputs.file(grapeLangPrebuiltDexFile)
}

tasks.named("preBuild").configure {
    dependsOn(buildTelegramRust)
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-ktx:1.13.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
