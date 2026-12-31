plugins {
    java
}

group = "org.glavo.oruto"
version = "0.1.0-SNAPSHOT"

java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))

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

val ffmBackendModules = listOf(
    "platform-macos", "platform-xdg", "platform-sdl3", "platform-kms", "platform-win32", "platform-android",
    "gpu-d3d11", "gpu-vulkan", "gpu-metal", "gpu-gl", "output-spout", "webview-system", "media-mpv",
    "media-system", "tui-native", "terminal-pty", "image-system"
)
val ffmAbiModules = listOf("win32-abi")

dependencies {
    desktopBridgeClasses(project(path = ":oruto-platform-swing", configuration = "architectureClasses"))
    for (module in ffmAbiModules) {
        abiClasses(project(path = ":oruto-$module", configuration = "architectureClasses"))
    }
    for (module in ffmBackendModules) {
        platformClasses(project(path = ":oruto-$module", configuration = "architectureClasses"))
    }
    for (module in listOf("base", "spi", "font", "text", "image", "image-png", "image-qoi", "image-jpeg", "scene", "svg", "shader", "print", "render-cpu", "render-gpu",
            "core", "theme", "widgets", "widgets-svg", "widgets-collection", "widgets-editor", "widgets-osk", "widgets-docking", "theme-spectrum2", "theme-material3", "theme-fluent2",
            "charts", "charts-3d", "3d", "canvas", "devtools", "media", "webview", "i18n", "test", "app", "app-wasm", "android-entry", "tui", "tui-widgets", "terminal", "platform-web", "platform-wasm", "gpu-web")) {
        coreClasses(project(path = ":oruto-$module", configuration = "architectureClasses"))
    }
    for (example in listOf("common", "gallery", "chat", "android-demo", "tui-demo")) {
        coreClasses(project(path = ":examples:$example", configuration = "architectureClasses"))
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

    @get:Input
    abstract val ffmModules: ListProperty<String>

    @get:Internal
    abstract val rootDir: Property<String>

    override fun asArguments() = listOf(
        "-Doruto.classes=${directories.asPath}",
        "-Doruto.desktopBridges=${desktopBridges.asPath}",
        "-Doruto.backends=${backends.asPath}",
        "-Doruto.abi=${abiHelpers.asPath}",
        "-Doruto.ffmModules=${ffmModules.get().joinToString(",")}",
        "-Doruto.browser=${browser.singleFile}",
        "-Doruto.root=${rootDir.get()}"
    )
}

val classPaths = objects.newInstance<CoreClassPaths>()
classPaths.directories.from(coreClasses)
classPaths.desktopBridges.from(desktopBridgeClasses)
classPaths.backends.from(platformClasses)
classPaths.abiHelpers.from(abiClasses)
classPaths.ffmModules.set((ffmAbiModules + ffmBackendModules).map { "oruto-$it" })
classPaths.browser.from(browserClasses)
classPaths.rootDir.set(rootProject.projectDir.absolutePath)

tasks.test {
    inputs.files(rootProject.fileTree(".") {
        exclude("**/build/**", ".gradle/**", ".git/**")
        include(
            "modules/oruto-gpu-*/src/main/java/**/*.java",
            "modules/oruto-platform-*/src/main/java/**/*.java",
            "modules/oruto-output-*/src/main/java/**/*.java",
            "modules/oruto-win32-abi/src/main/java/**/*.java",
            "modules/oruto-webview-system/src/main/java/**/*.java",
            "modules/oruto-media-mpv/src/main/java/**/*.java",
            "modules/oruto-media-system/src/main/java/**/*.java",
            "modules/oruto-image-system/src/main/java/**/*.java",
            "modules/oruto-tui-native/src/main/java/**/*.java",
            "modules/oruto-terminal-pty/src/main/java/**/*.java",
            "modules/oruto-*/src/main/resources/META-INF/native-image/**/reachability-metadata.json",
            "examples/*/src/main/resources/META-INF/native-image/**/reachability-metadata.json",
            "modules/oruto-*/src/main/resources/META-INF/services/**",
            "examples/*/src/main/resources/META-INF/services/**"
        )
    })
    useJUnitPlatform()
    jvmArgs("--illegal-native-access=deny")
    jvmArgumentProviders.add(classPaths)
}
