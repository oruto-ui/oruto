plugins {
    id("oruto.java-library")
}

val demo = sourceSets.create("demo")
val demoJar = tasks.register<Jar>("demoJar") {
    archiveClassifier.set("demo")
    from(demo.output)
}

dependencies {
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-font"))
    implementation(project(":oruto-image"))
    implementation(project(":oruto-image-png"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-widgets"))
    testRuntimeOnly(project(":oruto-widgets-svg"))
    testRuntimeOnly(project(":oruto-widgets-collection"))
    testRuntimeOnly(project(":oruto-widgets-editor"))
    testImplementation(project(":oruto-webview"))
    testImplementation(project(":oruto-media"))
    testImplementation(project(":oruto-terminal"))
    testRuntimeOnly(project(":oruto-app"))
    testRuntimeOnly(project(":oruto-i18n"))
    testRuntimeOnly(project(":oruto-theme-spectrum2"))
    testRuntimeOnly(project(":oruto-theme-material3"))
    testRuntimeOnly(project(":oruto-charts"))
    testRuntimeOnly(project(":oruto-charts-3d"))
    testRuntimeOnly(project(":oruto-3d"))
    testRuntimeOnly(project(":oruto-print"))
    testRuntimeOnly(project(":oruto-devtools"))
    testRuntimeOnly(project(":oruto-platform-web"))
    testRuntimeOnly(project(":oruto-font-svg"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
    testImplementation(files(demoJar))
    testImplementation(project(":examples:gallery")) { isTransitive = false }
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-gpu-d3d11"))

    // The desktop application composes the backend and renderer outside the published module.
    add(demo.compileOnlyConfigurationName, libs.jetbrains.annotations)
    add(demo.implementationConfigurationName, project(":examples:gallery")) { isTransitive = false }
    add(demo.implementationConfigurationName, files(tasks.jar))
    add(demo.implementationConfigurationName, project(":oruto-win32-abi"))
    add(demo.implementationConfigurationName, project(":oruto-core"))
    add(demo.implementationConfigurationName, project(":oruto-widgets"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-widgets-svg"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-widgets-collection"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-widgets-editor"))
    add(demo.implementationConfigurationName, project(":oruto-webview"))
    add(demo.implementationConfigurationName, project(":oruto-media"))
    add(demo.implementationConfigurationName, project(":oruto-terminal"))
    add(demo.implementationConfigurationName, project(":oruto-app"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-i18n"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-theme-spectrum2"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-theme-material3"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-charts"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-charts-3d"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-3d"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-print"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-devtools"))
    add(demo.implementationConfigurationName, project(":oruto-platform-web"))
    add(demo.runtimeOnlyConfigurationName, project(":oruto-font-svg"))
    add(demo.implementationConfigurationName, project(":oruto-render-cpu"))
    add(demo.implementationConfigurationName, project(":oruto-render-gpu"))
    add(demo.implementationConfigurationName, project(":oruto-gpu-d3d11"))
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
abstract class ImageModules : CommandLineArgumentProvider {
    @get:Classpath
    abstract val modules: ConfigurableFileCollection

    override fun asArguments() = listOf("--module-path", modules.asPath)
}

fun findWin32NativeImage(graalHome: String?, pathEnv: String?): File? =
    (listOfNotNull(graalHome?.let { File(it, "bin") }) +
        pathEnv.orEmpty().split(File.pathSeparator).map(::File))
        .flatMap { listOf(File(it, "native-image.cmd"), File(it, "native-image.exe")) }
        .firstOrNull { it.isFile }

val buildSmokeImage = tasks.register<Exec>("buildSmokeImage") {
    outputs.file(imageFile)
    onlyIf("Requires Windows") { windows }
    val graalHome = providers.environmentVariable("GRAALVM_HOME")
    val pathEnv = providers.environmentVariable("PATH")
    workingDir(imageDir)
    argumentProviders.add(objects.newInstance<ImageModules>().apply { modules.from(demoPath) })
    args("--no-fallback", "-Ob", demoNativeAccess, "-o", "oruto-smoke", "-m", "$demoModule/$demoClass")
    doFirst {
        val binary = findWin32NativeImage(graalHome.orNull, pathEnv.orNull)
            ?: throw GradleException("native-image not found. Set GRAALVM_HOME or add native-image to PATH.")
        imageDir.get().asFile.mkdirs()
        executable(binary)
    }
}

tasks.register<Exec>("nativeImageSmoke") {
    group = "verification"
    description = "Build and run the hidden Win32 smoke application with GraalVM 25."
    dependsOn(buildSmokeImage)
    val graalHome = providers.environmentVariable("GRAALVM_HOME")
    val pathEnv = providers.environmentVariable("PATH")
    onlyIf {
        if (!windows) {
            it.logger.lifecycle("Skipping Win32 native-image smoke on this operating system.")
            false
        } else if (findWin32NativeImage(graalHome.orNull, pathEnv.orNull) == null) {
            it.logger.lifecycle("Skipping native-image smoke. Set GRAALVM_HOME or add native-image to PATH.")
            false
        } else {
            true
        }
    }
    executable(imageFile.get().asFile)
    args("--smoke")
}
