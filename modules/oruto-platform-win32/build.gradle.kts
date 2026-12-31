plugins {
    id("oruto.java-library")
}

val demo = sourceSets.create("demo")
val demoJar = tasks.register<Jar>("demoJar") {
    archiveClassifier.set("demo")
    from(demo.output)
}

val galleryApiDeps = listOf(
    ":oruto-core",
    ":oruto-widgets",
    ":oruto-webview",
    ":oruto-media",
    ":oruto-terminal",
    ":oruto-app",
    ":oruto-platform-web",
    ":oruto-render-cpu",
    ":oruto-render-gpu",
    ":oruto-gpu-d3d11"
)
val galleryRuntimeDeps = listOf(
    ":oruto-widgets-svg",
    ":oruto-widgets-collection",
    ":oruto-widgets-editor",
    ":oruto-widgets-osk",
    ":oruto-i18n",
    ":oruto-theme-spectrum2",
    ":oruto-theme-material3",
    ":oruto-theme-fluent2",
    ":oruto-charts",
    ":oruto-charts-3d",
    ":oruto-3d",
    ":oruto-print",
    ":oruto-devtools"
)

dependencies {
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-font"))
    implementation(project(":oruto-image"))
    implementation(project(":oruto-image-png"))
    for (dep in galleryApiDeps) {
        testImplementation(project(dep))
    }
    for (dep in galleryRuntimeDeps) {
        testRuntimeOnly(project(dep))
    }
    testImplementation(project(":oruto-test"))
    testImplementation(files(demoJar))
    testImplementation(project(":examples:gallery")) { isTransitive = false }

    // The desktop application composes the backend and renderer outside the published module.
    add(demo.compileOnlyConfigurationName, libs.jetbrains.annotations)
    add(demo.implementationConfigurationName, project(":examples:gallery")) { isTransitive = false }
    add(demo.implementationConfigurationName, files(tasks.jar))
    add(demo.implementationConfigurationName, project(":oruto-win32-abi"))
    for (dep in galleryApiDeps) {
        add(demo.implementationConfigurationName, project(dep))
    }
    for (dep in galleryRuntimeDeps) {
        add(demo.runtimeOnlyConfigurationName, project(dep))
    }
}

val nativeAccess = "--enable-native-access=org.glavo.oruto.platform.win32"
val demoNativeAccess = "$nativeAccess,org.glavo.oruto.gpu.d3d11"
val demoModule = "org.glavo.oruto.platform.win32.demo"
val demoClass = "org.glavo.oruto.platform.win32.demo.Win32SmokeDemo"
val demoRuntime = configurations.named(demo.runtimeClasspathConfigurationName)
val demoPath = files(demoJar, demoRuntime)

val internalAccess = "org.glavo.oruto.platform.win32/org.glavo.oruto.platform.win32.internal=org.glavo.oruto.platform.win32.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", internalAccess))
}

tasks.test {
    jvmArgs("--add-exports", internalAccess)
    // Keep deny for all other modules, including the black-box tests.
    jvmArgs(nativeAccess)
}

tasks.register<JavaExec>("runWin32Demo") {
    group = "application"
    description = "Open the interactive Win32 demo, or pass --args=--smoke for hidden windows."
    classpath = demoPath
    mainModule.set(demoModule)
    mainClass.set(demoClass)
    jvmArgs("--illegal-native-access=deny", demoNativeAccess)
}

val d3d11Smoke = tasks.register<JavaExec>("d3d11Smoke") {
    group = "verification"
    description = "Present the hidden demo through Direct3D 11."
    onlyIf("Requires Windows") { System.getProperty("os.name").startsWith("Windows") }
    classpath = demoPath
    mainModule.set(demoModule)
    mainClass.set(demoClass)
    jvmArgs("--illegal-native-access=deny", demoNativeAccess)
    args("--smoke", "--backend=d3d11")
}

tasks.check {
    dependsOn(d3d11Smoke)
}

val windows = System.getProperty("os.name").startsWith("Windows")
val imageDir = layout.buildDirectory.dir("native-image")
val imageFile = imageDir.map { it.file("oruto-smoke.exe") }

val buildSmokeImage = tasks.register<BuildNativeImageTask>("buildSmokeImage") {
    onlyIf("Requires Windows") { windows }
    modulePath.from(demoPath)
    mainModule.set(demoModule)
    mainClass.set(demoClass)
    outputDir.set(imageDir)
    imageName.set("oruto-smoke")
    quickBuild.set(true)
    gcMode.set("serial")
    enableAllUnnamedNativeAccess.set(false)
    sharedArenaSupport.set(false)
    extraArgs.set(listOf(demoNativeAccess))
    explicitBinary.set(providers.gradleProperty("oruto.native.binary"))
    graalHome.set(providers.environmentVariable("GRAALVM_HOME"))
    javaHome.set(providers.environmentVariable("JAVA_HOME"))
    pathEnv.set(providers.environmentVariable("PATH"))
}

tasks.register<Exec>("nativeImageSmoke") {
    group = "verification"
    description = "Build and run the hidden Win32 smoke application with GraalVM 25."
    dependsOn(buildSmokeImage)
    val graalHome = providers.environmentVariable("GRAALVM_HOME")
    val javaHome = providers.environmentVariable("JAVA_HOME")
    val pathEnv = providers.environmentVariable("PATH")
    val explicit = providers.gradleProperty("oruto.native.binary")
    onlyIf {
        if (!windows) {
            it.logger.lifecycle("Skipping Win32 native-image smoke on this operating system.")
            false
        } else if (BuildNativeImageTask.findBinary(explicit.orNull, graalHome.orNull, javaHome.orNull, pathEnv.orNull) == null) {
            it.logger.lifecycle("Skipping native-image smoke. Set GRAALVM_HOME or add native-image to PATH.")
            false
        } else {
            true
        }
    }
    executable(imageFile.get().asFile)
    args("--smoke")
}
