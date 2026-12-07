import java.io.File
import java.util.Properties

plugins {
    id("com.android.application") version "8.13.0"
    id("org.jetbrains.kotlin.android") version "2.3.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20"
}

val localProps = Properties().apply {
    val lp = rootProject.file("local.properties")
    if (lp.isFile) lp.inputStream().use { load(it) }
}

val modRoot = file("../phigros-next")

fun findSdkDir(): File? {
    val p = localProps.getProperty("sdk.dir")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
    return p?.let { File(it) }?.takeIf { it.isDirectory }
}

fun findClangInNdk(ndkDir: File): File? {
    val prebuilt = File(ndkDir, "toolchains/llvm/prebuilt")
    val hosts = prebuilt.listFiles()?.filter { it.isDirectory } ?: return null
    val isWin = System.getProperty("os.name").lowercase().contains("windows")
    val binName = if (isWin) "aarch64-linux-android26-clang.cmd" else "aarch64-linux-android26-clang"
    return hosts.map { File(it, "bin/$binName") }.firstOrNull { it.isFile }
}

val ndkClang: File = run {
    System.getenv("ANDROID_NDK_CLANG")?.let { File(it) }?.takeIf { it.isFile }?.let { return@run it }
    System.getenv("ANDROID_NDK_HOME")?.let { findClangInNdk(File(it)) }?.let { return@run it }
    findSdkDir()?.let { sdk ->
        File(sdk, "ndk").listFiles()?.filter { it.isDirectory }
            ?.sortedByDescending { it.name }
            ?.firstNotNullOfOrNull { findClangInNdk(it) }
            ?.let { return@run it }
    }
    throw GradleException("Android NDK clang not found. Set ANDROID_NDK_CLANG, ANDROID_NDK_HOME, or sdk.dir in local.properties.")
}

val jniOutDir = layout.buildDirectory.dir("generated-jni/arm64-v8a")
val unityStubJar = layout.buildDirectory.file("generated-stubs/unity-stub.jar")

val buildUnityStubJar by tasks.registering {
    inputs.file(File(modRoot, "stub-unity/com/unity3d/player/UnityPlayerActivity.java"))
    outputs.file(unityStubJar)
    doLast {
        val sdk = findSdkDir() ?: throw GradleException("Android SDK not found for unity-stub compilation.")
        val androidJar = listOf(36, 35, 34).map { File(sdk, "platforms/android-$it/android.jar") }.firstOrNull { it.isFile }
            ?: throw GradleException("platforms/android-*/android.jar not found under $sdk")
        val classesDir = layout.buildDirectory.dir("tmp/unity-stub-classes").get().asFile
        classesDir.deleteRecursively()
        classesDir.mkdirs()
        val outJar = unityStubJar.get().asFile
        outJar.parentFile.mkdirs()
        val javaHome = File(System.getProperty("java.home"))
        val isWin = System.getProperty("os.name").lowercase().contains("windows")
        val javac = File(javaHome, "bin/" + if (isWin) "javac.exe" else "javac").absolutePath
        val jarTool = File(javaHome, "bin/" + if (isWin) "jar.exe" else "jar").absolutePath
        providers.exec {
            commandLine(javac, "--release", "17", "-cp", androidJar.absolutePath, "-d", classesDir.absolutePath,
                File(modRoot, "stub-unity/com/unity3d/player/UnityPlayerActivity.java").absolutePath)
        }.result.get().assertNormalExitValue()
        providers.exec {
            commandLine(jarTool, "cf", outJar.absolutePath, "-C", classesDir.absolutePath, ".")
        }.result.get().assertNormalExitValue()
    }
}

val prepareStockResources by tasks.registering(Exec::class) {
    inputs.file("tools/prepare_stock_res.py")
    outputs.dir(layout.buildDirectory.dir("generated-stock-res"))
    outputs.file(layout.buildDirectory.file("stable-ids.txt"))
    val stockResDir = localProps.getProperty("phigros.decResDir")
        ?: System.getenv("PHIGROS_DEC_RES")
        ?: file("stock-res").absolutePath
    commandLine("python", file("tools/prepare_stock_res.py").absolutePath, "--src-res", stockResDir)
}

val buildNativeSo by tasks.registering(Exec::class) {
    inputs.files(fileTree(File(modRoot, "native")) { include("*.c", "*.h") })
    outputs.file(jniOutDir.map { it.file("libphigros_next.so") })
    doFirst { jniOutDir.get().asFile.mkdirs() }
    commandLine(
        ndkClang.absolutePath,
        "-shared", "-fPIC", "-O2", "-std=c11", "-Wall", "-Wextra", "-Werror",
        "-Wno-unused-function", "-fstack-protector-strong",
        "-Wl,-z,max-page-size=16384", "-Wl,-z,relro,-z,now",
        "-o", jniOutDir.get().file("libphigros_next.so").asFile.absolutePath,
        File(modRoot, "native/module.c").absolutePath,
        "-llog", "-ldl"
    )
}

android {
    namespace = "com.phigros.next"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.PigeonGames.Phigros.offline"
        minSdk = 26
        targetSdk = 35
        versionCode = 161
        versionName = "4.1.0"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("AndroidManifest.xml")
            java.setSrcDirs(listOf(File(modRoot, "src")))
            res.setSrcDirs(listOf(layout.buildDirectory.dir("generated-stock-res"), File(modRoot, "res")))
            assets.setSrcDirs(listOf(File(modRoot, "assets")))
            jniLibs.srcDir(layout.buildDirectory.dir("generated-jni"))
        }
    }

    androidResources {
        additionalParameters += listOf(
            "--stable-ids",
            layout.buildDirectory.file("stable-ids.txt").get().asFile.absolutePath
        )
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += listOf("META-INF/*.kotlin_module", "META-INF/AL2.0", "META-INF/LGPL2.1")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.named("preBuild") {
    dependsOn(prepareStockResources, buildNativeSo, buildUnityStubJar)
}

dependencies {
    val xposedJar = listOfNotNull(
        localProps.getProperty("xposed.apiJar")?.let { File(it) },
        System.getenv("XPOSED_API_JAR")?.let { File(it) },
        File(modRoot, "libs/api-82.jar")
    ).firstOrNull { it.isFile }
    if (xposedJar != null) {
        compileOnly(files(xposedJar))
    } else {
        compileOnly("de.robv.android.xposed:api:82")
    }
    compileOnly(files(unityStubJar))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("top.yukonga.miuix.kmp:miuix-android:0.8.8")
    implementation("top.yukonga.miuix.kmp:miuix-icons-android:0.8.8")
    implementation("top.yukonga.miuix.kmp:miuix-navigation3-ui-android:0.8.8")
    implementation("androidx.navigation3:navigation3-runtime-android:1.1.0-beta01")
    implementation("dev.chrisbanes.haze:haze-android:1.6.10")
}
