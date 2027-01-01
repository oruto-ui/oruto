plugins {
    id("oruto.internal-java")
}

val coreClasses = configurations.create("coreClasses") {
    isCanBeConsumed = false
    isTransitive = false
}

val browserClasses = configurations.create("browserClasses") {
    isCanBeConsumed = false
    isTransitive = false
}

val platformClasses = configurations.create("platformClasses") {
    isCanBeConsumed = false
    isTransitive = false
}

val desktopBridgeClasses = configurations.create("desktopBridgeClasses") {
    isCanBeConsumed = false
    isTransitive = false
}

val abiClasses = configurations.create("abiClasses") {
    isCanBeConsumed = false
    isTransitive = false
}

val processedResources = configurations.create("processedResources") {
    isCanBeConsumed = false
    isTransitive = false
}

val ffmBackendModules = listOf(
    "platform-macos", "platform-xdg", "platform-sdl3", "platform-kms", "platform-win32", "platform-android",
    "gpu-d3d11", "gpu-vulkan", "gpu-metal", "gpu-gl", "output-spout", "webview-system", "media-mpv",
    "media-system", "audio-system", "tui-native", "terminal-pty", "image-system"
)
val ffmAbiModules = listOf("win32-abi", "native-abi", "macos-objc")
val coreModules = listOf(
    "base", "spi", "font", "text", "image", "image-png", "image-qoi", "image-jpeg", "scene", "svg", "shader", "print",
    "render-cpu", "render-gpu", "core", "theme", "widgets", "widgets-svg", "widgets-collection", "widgets-editor",
    "widgets-osk", "widgets-docking", "widgets-document", "widgets-filechooser", "theme-spectrum2", "theme-material3", "theme-fluent2", "charts", "charts-3d",
    "3d", "canvas", "particles", "devtools", "audio", "media", "media-ffmpeg", "webview", "i18n", "test", "app", "app-wasm", "android-entry", "tui",
    "tui-widgets", "terminal", "platform-web", "platform-wasm", "gpu-web"
)
val exampleModules = listOf("common", "gallery", "chat", "android-demo", "tui-demo", "benchmark")

dependencies {
    desktopBridgeClasses(project(path = ":oruto-platform-swing", configuration = "architectureClasses"))
    processedResources(project(path = ":oruto-platform-swing", configuration = "architectureResources"))
    for (module in ffmAbiModules) {
        abiClasses(project(path = ":oruto-$module", configuration = "architectureClasses"))
        processedResources(project(path = ":oruto-$module", configuration = "architectureResources"))
    }
    for (module in ffmBackendModules) {
        platformClasses(project(path = ":oruto-$module", configuration = "architectureClasses"))
        processedResources(project(path = ":oruto-$module", configuration = "architectureResources"))
    }
    for (module in coreModules) {
        coreClasses(project(path = ":oruto-$module", configuration = "architectureClasses"))
        processedResources(project(path = ":oruto-$module", configuration = "architectureResources"))
    }
    for (example in exampleModules) {
        coreClasses(project(path = ":examples:$example", configuration = "architectureClasses"))
        processedResources(project(path = ":examples:$example", configuration = "architectureResources"))
    }
    browserClasses(project(path = ":examples:gallery", configuration = "wasmArchitectureClasses"))
    testCompileOnly(libs.jetbrains.annotations)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

abstract class CoreClassPaths : CommandLineArgumentProvider {
    @get:Classpath
    abstract val directories: ConfigurableFileCollection

    @get:Classpath
    abstract val desktopBridges: ConfigurableFileCollection

    @get:Classpath
    abstract val backends: ConfigurableFileCollection

    @get:Classpath
    abstract val abiHelpers: ConfigurableFileCollection

    @get:Classpath
    abstract val browser: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resources: ConfigurableFileCollection

    @get:Input
    abstract val ffmModules: ListProperty<String>

    @get:Input
    abstract val backendCount: Property<Int>

    @get:Internal
    abstract val rootDir: Property<String>

    override fun asArguments() = listOf(
        "-Doruto.classes=${directories.asPath}",
        "-Doruto.desktopBridges=${desktopBridges.asPath}",
        "-Doruto.backends=${backends.asPath}",
        "-Doruto.abi=${abiHelpers.asPath}",
        "-Doruto.resources=${resources.asPath}",
        "-Doruto.ffmModules=${ffmModules.get().joinToString(",")}",
        "-Doruto.backendCount=${backendCount.get()}",
        "-Doruto.browser=${browser.singleFile}",
        "-Doruto.root=${rootDir.get()}"
    )
}

val classPaths = objects.newInstance<CoreClassPaths>()
classPaths.directories.from(coreClasses)
classPaths.desktopBridges.from(desktopBridgeClasses)
classPaths.backends.from(platformClasses)
classPaths.abiHelpers.from(abiClasses)
classPaths.resources.from(processedResources)
classPaths.ffmModules.set((ffmAbiModules + ffmBackendModules).map { "oruto-$it" })
classPaths.backendCount.set(ffmBackendModules.size)
classPaths.browser.from(browserClasses)
classPaths.rootDir.set(rootProject.projectDir.absolutePath)

val ffmSourceGlobs = (ffmAbiModules + ffmBackendModules).map { "modules/oruto-$it/src/main/java/**/*.java" }

tasks.test {
    inputs.files(rootProject.fileTree(".") {
        exclude("**/build/**", ".gradle/**", ".git/**")
        include(
            *(ffmSourceGlobs + listOf(
                "modules/oruto-*/src/main/resources/**",
                "examples/*/src/main/resources/**"
            )).toTypedArray()
        )
    })
    jvmArgumentProviders.add(classPaths)
}
