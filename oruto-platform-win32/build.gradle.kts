import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    id("oruto.java-library")
    alias(libs.plugins.shadow) apply false
}

val demo = sourceSets.create("demo")
val demoJar = tasks.register<Jar>("demoJar") {
    archiveClassifier.set("demo")
    from(demo.output)
}

dependencies {
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-widgets"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
    testImplementation(project(":oruto-test"))
    testImplementation(files(demoJar))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-gpu-d3d11"))

    // The desktop application composes the backend and renderer outside the published module.
    add(demo.compileOnlyConfigurationName, libs.jetbrains.annotations)
    add(demo.implementationConfigurationName, files(tasks.jar))
    add(demo.implementationConfigurationName, project(":oruto-core"))
    add(demo.implementationConfigurationName, project(":oruto-widgets"))
    add(demo.implementationConfigurationName, project(":oruto-render-cpu"))
    add(demo.implementationConfigurationName, project(":oruto-render-gpu"))
    add(demo.implementationConfigurationName, project(":oruto-gpu-d3d11"))
}

val nativeAccess = "--enable-native-access=cloud.oruto.platform.win32"
val demoNativeAccess = "$nativeAccess,cloud.oruto.gpu.d3d11"
val demoModule = "cloud.oruto.demo.win32"
val demoClass = "cloud.oruto.demo.win32.Win32SmokeDemo"
val demoRuntime = configurations.named(demo.runtimeClasspathConfigurationName)
val demoPath = files(demoJar, demoRuntime)

val internalAccess = "cloud.oruto.platform.win32/cloud.oruto.platform.win32.internal=cloud.oruto.platform.win32.tests"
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

val shadowJar = tasks.register<ShadowJar>("shadowJar") {
    group = "distribution"
    description = "Package the Win32 demo and its runtime dependencies in one executable JAR."
    archiveBaseName.set("oruto-win32-demo")
    archiveClassifier.set("all")
    from(demo.output)
    configurations.add(demoRuntime)
    exclude("module-info.class", "META-INF/versions/**/module-info.class")
    manifest.attributes("Main-Class" to demoClass, "Enable-Native-Access" to "ALL-UNNAMED")
}

val shadowJarSmoke = tasks.register<JavaExec>("shadowJarSmoke") {
    group = "verification"
    description = "Run the standalone demo JAR with hidden windows."
    onlyIf("Requires Windows") { System.getProperty("os.name").startsWith("Windows") }
    classpath = files(shadowJar)
    jvmArgs("--illegal-native-access=deny")
    args("--smoke")
}

tasks.check {
    dependsOn(shadowJarSmoke, d3d11Smoke)
}

val windows = System.getProperty("os.name").startsWith("Windows")
val nativeImage = (listOfNotNull(providers.environmentVariable("GRAALVM_HOME").orNull?.let { File(it, "bin") }) +
        providers.environmentVariable("PATH").getOrElse("").split(File.pathSeparator).map(::File))
    .flatMap { listOf(File(it, "native-image.cmd"), File(it, "native-image.exe")) }
    .firstOrNull { it.isFile }

val imageDir = layout.buildDirectory.dir("native-image")
val imageFile = imageDir.map { it.file("oruto-smoke.exe") }
abstract class ImageModules : CommandLineArgumentProvider {
    @get:Classpath
    abstract val modules: ConfigurableFileCollection

    override fun asArguments() = listOf("--module-path", modules.asPath)
}

val buildSmokeImage = tasks.register<Exec>("buildSmokeImage") {
    outputs.file(imageFile)
    enabled = windows && nativeImage != null
    if (nativeImage != null) {
        inputs.file(nativeImage)
        workingDir(imageDir)
        executable(nativeImage)
        args("--no-fallback", "-Ob", demoNativeAccess, "-o", "oruto-smoke", "-m", "$demoModule/$demoClass")
        argumentProviders.add(objects.newInstance<ImageModules>().apply { modules.from(demoPath) })
    }
}

tasks.register<Exec>("nativeImageSmoke") {
    group = "verification"
    description = "Build and run the hidden Win32 smoke application with GraalVM 25."
    dependsOn(buildSmokeImage)
    val reason = when {
        !windows -> "Skipping Win32 native-image smoke on this operating system."
        nativeImage == null -> "Skipping native-image smoke. Set GRAALVM_HOME or add native-image to PATH."
        else -> null
    }
    onlyIf {
        if (reason != null) it.logger.lifecycle(reason)
        reason == null
    }
    executable(imageFile.get().asFile)
    args("--smoke")
}
