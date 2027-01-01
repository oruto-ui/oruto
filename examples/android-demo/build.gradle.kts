import org.gradle.api.attributes.Usage

plugins {
    id("oruto.example-app")
}

// Isolated Android runtime graph excluding desktop FFM backends contributed by oruto.example-app.
val androidNativeRuntime = configurations.create("androidNativeRuntime") {
    isCanBeConsumed = false
    isCanBeResolved = true
    extendsFrom(configurations.implementation.get())
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
    }
}

dependencies {
    implementation(project(":oruto-app"))
    implementation(project(":oruto-widgets"))
    implementation(project(":oruto-widgets-editor"))
    implementation(project(":oruto-theme-material3"))
    api(project(":oruto-platform-android"))
    androidNativeRuntime(project(":oruto-android-entry"))
    androidNativeRuntime(project(":oruto-render-cpu"))
    androidNativeRuntime(project(":oruto-render-gpu"))
    androidNativeRuntime(project(":oruto-gpu-vulkan"))
    androidNativeRuntime(project(":oruto-gpu-gl"))
    testImplementation(project(":oruto-test"))
}

exampleApp {
    mainModule.set("org.glavo.oruto.example.android")
    mainClass.set("org.glavo.oruto.example.android.AndroidDemoApp")
    useExampleCommon.set(false)
}

val androidAbi = providers.gradleProperty("oruto.android.abi").orElse("arm64-v8a")
val androidApi = providers.gradleProperty("oruto.android.api").map { it.toInt() }.orElse(26)
val androidCompileSdk = providers.gradleProperty("oruto.android.compileSdk").map { it.toInt() }.orElse(35)
val androidQuick = providers.gradleProperty("oruto.android.quick").map { it.toBoolean() }.orElse(false)

// Opt-in Android cross-build tasks (never wired into check/build).
val buildAndroidNativeLib = tasks.register<BuildAndroidNativeLibTask>("buildAndroidNativeLib") {
    group = "distribution"
    description = "Cross-compile examples/android-demo into liboruto_app.so + liboruto_android_jni.so (opt-in)."
    dependsOn(tasks.jar)
    classpathFiles.from(tasks.jar, androidNativeRuntime)
    rootModules.set(
        listOf(
            "org.glavo.oruto.android.entry",
            "org.glavo.oruto.example.android",
            "org.glavo.oruto.render.cpu",
            "org.glavo.oruto.render.gpu",
            "org.glavo.oruto.gpu.vulkan",
            "org.glavo.oruto.gpu.gl"
        )
    )
    abi.set(androidAbi)
    apiLevel.set(androidApi)
    quickBuild.set(androidQuick)
    jniSourceDir.set(rootProject.layout.projectDirectory.dir("android/native"))
    outputDir.set(layout.buildDirectory.dir("android-native"))
    graalHome.set(providers.environmentVariable("GRAALVM_HOME"))
    androidNdkHome.set(providers.environmentVariable("ANDROID_NDK_HOME"))
    pathEnv.set(providers.environmentVariable("PATH"))
}

val buildAndroidApk = tasks.register<BuildAndroidApkTask>("buildAndroidApk") {
    group = "distribution"
    description = "Package signed debug APK for examples/android-demo (opt-in)."
    dependsOn(buildAndroidNativeLib)
    abi.set(androidAbi)
    compileSdk.set(androidCompileSdk)
    apkBaseName.set("oruto-android-demo")
    runtimeSrcDir.set(rootProject.layout.projectDirectory.dir("android/oruto-android-runtime/src/main/java"))
    appAndroidDir.set(layout.projectDirectory.dir("android"))
    nativeLibsDir.set(buildAndroidNativeLib.flatMap { it.outputDir })
    outputDir.set(layout.buildDirectory.dir("android"))
    androidHome.set(providers.environmentVariable("ANDROID_HOME"))
}

tasks.register<AndroidEmulatorSmokeTask>("androidEmulatorSmoke") {
    group = "verification"
    description = "Install and smoke-test the Android demo APK on an attached adb device or emulator (opt-in)."
    dependsOn(buildAndroidApk)
    apkFile.set(buildAndroidApk.flatMap { out -> out.outputDir.file(androidAbi.map { abi -> "oruto-android-demo-$abi.apk" }) })
    packageName.set("org.glavo.oruto.example.android")
    activityClass.set("org.glavo.oruto.example.android.OrutoDemoActivity")
    androidHome.set(providers.environmentVariable("ANDROID_HOME"))
    pathEnv.set(providers.environmentVariable("PATH"))
}
