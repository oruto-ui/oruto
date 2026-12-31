import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    id("oruto.java-library")
}

val i18nCompiler = configurations.create("i18nCompiler") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val generateI18n = tasks.register<GenerateI18nTask>("generateI18n") {
    catalogs.set(layout.projectDirectory.dir("src/main/i18n"))
    destination.set(layout.buildDirectory.dir("generated/sources/i18n/main"))
    compiler.from(i18nCompiler)
    launcher.set(javaToolchains.launcherFor(java.toolchain))
    packageName.set("org.glavo.oruto.example.gallery")
    className.set("StudioMessages")
    baseLocale.set("en")
    strict.set(true)
}

sourceSets.main { java.srcDir(generateI18n) }

// Keep the shared SVGs on the Web Image classpath without including desktop fonts.
val logomarks = rootProject.layout.projectDirectory.dir("branding").asFileTree.matching {
    include("oruto-logomark.svg", "oruto-logomark-dark.svg")
}
val icons = sourceSets.create("icons")
configurations.named(icons.implementationConfigurationName) {
    extendsFrom(configurations.implementation.get())
}
dependencies {
    add(icons.compileOnlyConfigurationName, libs.jetbrains.annotations)
}
val generateGalleryIcons = tasks.register<JavaExec>("generateGalleryIcons") {
    val mark = rootProject.layout.projectDirectory.file("branding/oruto-logomark.svg")
    val darkMark = rootProject.layout.projectDirectory.file("branding/oruto-logomark-dark.svg")
    val destination = layout.buildDirectory.dir("generated/resources/icons")
    inputs.file(mark)
    inputs.file(darkMark)
    outputs.dir(destination)
    classpath = icons.runtimeClasspath
    mainClass.set("org.glavo.oruto.example.gallery.GenerateGalleryIcons")
    args(mark.asFile, destination.get().asFile, darkMark.asFile)
}

val mongolianFontAsset = configurations.create("mongolianFontAsset") {
    isCanBeConsumed = false
}

dependencies {
    mongolianFontAsset(project(path = ":examples:common", configuration = "mongolianFontAsset"))
}

tasks.processResources {
    from(generateGalleryIcons) {
        include("oruto-icon.rgba", "favicon.ico")
        into("org/glavo/oruto/example/gallery")
    }
    from(mongolianFontAsset) {
        into("org/glavo/oruto/example/gallery/fonts")
    }
    from(logomarks) { into("org/glavo/oruto/example/gallery") }
}
val galleryBranding = tasks.register<Sync>("galleryBranding") {
    from(tasks.processResources) {
        include("**/oruto-logomark*.svg", "META-INF/native-image/**")
    }
    into(layout.buildDirectory.dir("generated/resources/branding"))
}

dependencies {
    testImplementation(project(":oruto-test"))
    i18nCompiler(project(":oruto-i18n"))
    implementation(project(":oruto-i18n"))
    implementation(project(":oruto-devtools"))
    implementation(project(":oruto-theme-spectrum2"))
    implementation(project(":oruto-theme-material3"))
    implementation(project(":oruto-theme-fluent2"))
    implementation(project(":oruto-webview"))
    implementation(project(":oruto-media"))
    implementation(project(":oruto-terminal"))
    compileOnly(project(":oruto-media-mpv"))
    for (module in listOf("platform-web", "app", "core", "widgets", "widgets-svg", "widgets-collection", "widgets-editor", "widgets-osk", "charts", "charts-3d", "3d", "render-cpu", "render-gpu", "font", "text", "image", "image-png", "image-qoi", "print", "spi")) {
        implementation(project(":oruto-$module"))
    }
    for (backend in listOf("platform-macos", "platform-xdg", "platform-sdl3", "platform-kms", "platform-win32", "gpu-d3d11", "gpu-vulkan", "gpu-metal", "gpu-gl", "output-spout", "webview-system", "media-mpv", "media-system", "terminal-pty")) {
        runtimeOnly(project(":oruto-$backend"))
    }
}

// The browser uses the gallery classes and portable dependencies without native runtime providers.
val galleryClasses = sourceSets.main.get().output.classesDirs
val wasm = sourceSets.create("wasm") {
    compileClasspath += galleryClasses
    runtimeClasspath += galleryClasses
}
configurations.named(wasm.implementationConfigurationName) {
    extendsFrom(configurations.implementation.get())
}
dependencies {
    add(wasm.implementationConfigurationName, project(":oruto-app-wasm"))
    add(wasm.compileOnlyConfigurationName, libs.webimage.preview)
    add(wasm.compileOnlyConfigurationName, libs.jetbrains.annotations)
}

configurations.consumable("wasmArchitectureClasses") {
    outgoing.artifact(tasks.named<JavaCompile>(wasm.compileJavaTaskName).flatMap { it.destinationDirectory })
}

tasks.check { dependsOn(wasm.classesTaskName) }

tasks.test {
    inputs.dir("src/wasm/fonts")
}

val buildWebImage = tasks.register<BuildWebImageTask>("buildWebImage") {
    group = "distribution"
    description = "Compile the browser-local gallery using GraalVM Web Image."
    classpath.from(wasm.runtimeClasspath, galleryBranding)
    mainClass.set("org.glavo.oruto.example.gallery.WasmGallery")
    extraArgs.addAll("--add-modules", "org.graalvm.webimage.api")
    extraArgs.add("--initialize-at-build-time=org.glavo.oruto.text.unicode,org.glavo.oruto.font.TableTag")
    imageName.set("oruto-gallery")
    outputDir.set(layout.buildDirectory.dir("web-image"))
}

// Keep the compiler output available for fast iterations and size comparisons.
val optimizeWeb = providers.gradleProperty("oruto.wasm.optimize").map { it.toBooleanStrict() }.orElse(false).get()
val optimizeWebImage = tasks.register<Exec>("optimizeWebImage") {
    group = "distribution"
    description = "Minimize the gallery module with Binaryen before distribution."
    val name = "oruto-gallery.js.wasm"
    val source = buildWebImage.flatMap { it.outputDir.file(name) }
    val target = layout.buildDirectory.file("optimized-web-image/$name")
    val binary = if (System.getProperty("os.name").startsWith("Windows")) "wasm-opt.exe" else "wasm-opt"
    val directory = providers.gradleProperty("oruto.wasm.binaryenBin").orNull
    val optimizer = directory?.let { file(it).resolve(binary) }
    if (optimizer != null) inputs.file(optimizer)
    inputs.file(source)
    outputs.file(target)
    // Avoid introducing experimental instructions unsupported by standard WasmGC browsers.
    val options = listOf("--enable-gc", "--enable-reference-types", "--enable-exception-handling",
        "--enable-bulk-memory", "--enable-multivalue", "--enable-mutable-globals", "--enable-sign-ext",
        "--enable-nontrapping-float-to-int", "-Oz")
    inputs.property("options", options)
    executable(optimizer?.absolutePath ?: binary)
    args(source.get().asFile)
    args(options)
    args("-o", target.get().asFile)
}

// GraalVM 25.6 reads the entire response into a second buffer before compilation.
val streamWebImage = tasks.register("streamWebImage") {
    val name = "oruto-gallery.js"
    val launcher = buildWebImage.flatMap { it.outputDir.file(name) }
    val target = layout.buildDirectory.file("optimized-web-image/$name")
    inputs.file(launcher)
    outputs.file(target)
    doLast {
        val source = launcher.get().asFile.readText().replace("\r\n", "\n")
        val buffered = """
            const file = await runtime.fetchData(wasmPath);
            const result = await WebAssembly.instantiate(file, wasmImports);
        """.trimIndent().prependIndent("    ")
        val streaming = """
            const response = await fetch(wasmPath);
            if (!response.ok) throw new Error("Failed to load " + wasmPath + " (" + response.status + ")");
            const result = WebAssembly.instantiateStreaming && response.headers.get("content-type") === "application/wasm"
                ? await WebAssembly.instantiateStreaming(response, wasmImports)
                : await WebAssembly.instantiate(await response.arrayBuffer(), wasmImports);
        """.trimIndent().prependIndent("    ")
        // Leave unfamiliar compiler output intact, including future streaming implementations.
        val result = if (source.indexOf(buffered) >= 0 && source.indexOf(buffered) == source.lastIndexOf(buffered)) {
            source.replaceFirst(buffered, streaming)
        } else {
            logger.info("Keeping the compiler's original Wasm loader.")
            source
        }
        target.get().asFile.writeText(result)
    }
}

val webGpuAssets = configurations.create("webGpuAssets") {
    isCanBeConsumed = false
}
dependencies {
    webGpuAssets(project(path = ":oruto-platform-web", configuration = "webGpuAssets"))
}

val fontPolicies = listOf("SYSTEM_REQUIRED", "SYSTEM_PREFERRED", "BUNDLED_ONLY")
val webFontPolicy = providers.gradleProperty("oruto.wasm.fontPolicy").orElse("SYSTEM_PREFERRED").get()
require(webFontPolicy in fontPolicies) {
    "Invalid oruto.wasm.fontPolicy '$webFontPolicy'. Expected one of ${fontPolicies.joinToString()}."
}

// All policies share a single Web Image. Keep test distributions separate from the selected release.
fun webDirectory(policy: String) = if (policy == webFontPolicy) "web" else "web-tests/$policy"

val galleryPwaIconsJson = GenerateWasmPwaTask.iconsJson(
    GenerateWasmPwaTask.IconEntry("icon-192.png", "192x192", "image/png"),
    GenerateWasmPwaTask.IconEntry("icon-512.png", "512x512", "image/png"),
    GenerateWasmPwaTask.IconEntry("icon-maskable-512.png", "512x512", "image/png", "maskable"),
    GenerateWasmPwaTask.IconEntry("oruto-logomark.svg", "any", "image/svg+xml")
)

fun configureGalleryPwa(task: GenerateWasmPwaTask, stagedDir: Provider<Directory>, pwaDir: Provider<Directory>) {
    task.appName.set("Oruto Gallery")
    task.shortName.set("Oruto")
    task.appDescription.set("Oruto UI showcase running offline via WebAssembly.")
    task.themeColor.set("#f3f5fa")
    task.backgroundColor.set("#f3f5fa")
    task.displayMode.set("standalone")
    task.startUrl.set("./")
    task.scopeUrl.set("./")
    task.iconEntriesJson.set(galleryPwaIconsJson)
    task.assetDir.set(stagedDir)
    task.outputDir.set(pwaDir)
}

fun CopySpec.configureGalleryWebStaticAssets(policy: String) {
    from(webGpuAssets)
    from(logomarks)
    from(generateGalleryIcons) {
        include("favicon.ico", "icon-180.png", "icon-192.png", "icon-512.png", "icon-maskable-512.png")
    }
    from("src/wasm/web") {
        filesMatching("index.html") {
            filter<org.apache.tools.ant.filters.ReplaceTokens>("tokens" to mapOf("fontPolicy" to policy))
        }
    }
    if (policy != "SYSTEM_REQUIRED") {
        into("fonts") {
            from("src/wasm/fonts") { include("*.ttf", "*-OFL.txt") }
            from(mongolianFontAsset)
            from("src/main/resources/org/glavo/oruto/example/gallery/fonts") {
                include("OFL.txt")
                rename("OFL.txt", "NotoSansMongolian-OFL.txt")
            }
        }
    }
}

val webDistributions = fontPolicies.associateWith { policy ->
    val release = policy == webFontPolicy
    val stagedDir = layout.buildDirectory.dir("web-stage/$policy")
    val pwaDir = layout.buildDirectory.dir("web-pwa/$policy")
    val output = layout.buildDirectory.dir(webDirectory(policy))
    val stageTask = tasks.register<Sync>(if (release) "stageWebDist" else "stageTestWebDist_$policy") {
        group = if (release) "distribution" else "verification"
        description = "Stage browser-local gallery assets with the $policy font policy."
        inputs.property("fontPolicy", policy)
        inputs.property("optimize", optimizeWeb)
        if (optimizeWeb) from(optimizeWebImage, streamWebImage)
        else from(buildWebImage)
        configureGalleryWebStaticAssets(policy)
        into(stagedDir)
    }
    val pwaTask = tasks.register<GenerateWasmPwaTask>(if (release) "generateWebPwa" else "generateTestWebPwa_$policy") {
        group = if (release) "distribution" else "verification"
        description = "Generate PWA manifest and offline service worker for the $policy gallery distribution."
        dependsOn(stageTask)
        configureGalleryPwa(this, stagedDir, pwaDir)
    }
    tasks.register<Sync>(if (release) "webDist" else "testWebDist_$policy") {
        group = if (release) "distribution" else "verification"
        description = "Assemble the browser-local gallery with the $policy font policy."
        from(stageTask)
        from(pwaTask)
        into(output)
    }
}

// Lightweight OpenJDK-only fixtures exercising the real GenerateWasmPwaTask without GraalVM Web Image.
val pwaTestStageDir = layout.buildDirectory.dir("pwa-test-stage/system")
val pwaTestFixtureDir = layout.buildDirectory.dir("pwa-test-fixture/system")
val stagePwaTestFixture = tasks.register<Sync>("stagePwaTestFixture") {
    inputs.property("fontPolicy", "SYSTEM_REQUIRED")
    configureGalleryWebStaticAssets("SYSTEM_REQUIRED")
    into(pwaTestStageDir)
}
val generatePwaTestFixture = tasks.register<GenerateWasmPwaTask>("generatePwaTestFixture") {
    dependsOn(stagePwaTestFixture)
    configureGalleryPwa(this, pwaTestStageDir, pwaTestFixtureDir)
}

val pwaTestStageBundledDir = layout.buildDirectory.dir("pwa-test-stage/bundled")
val pwaTestFixtureBundledDir = layout.buildDirectory.dir("pwa-test-fixture/bundled")
val stagePwaTestFixtureBundled = tasks.register<Sync>("stagePwaTestFixtureBundled") {
    inputs.property("fontPolicy", "BUNDLED_ONLY")
    configureGalleryWebStaticAssets("BUNDLED_ONLY")
    into(pwaTestStageBundledDir)
}
val generatePwaTestFixtureBundled = tasks.register<GenerateWasmPwaTask>("generatePwaTestFixtureBundled") {
    dependsOn(stagePwaTestFixtureBundled)
    configureGalleryPwa(this, pwaTestStageBundledDir, pwaTestFixtureBundledDir)
}

fun browserCheck(name: String, probe: String, scale: String, policy: String = "SYSTEM_REQUIRED") =
    tasks.register<Exec>(name) {
        group = "verification"
        description = "Run $probe with $policy at ${scale}x scale in headless Chromium."
        dependsOn(webDistributions.getValue(policy))
        workingDir(layout.buildDirectory.dir(webDirectory(policy)))
        commandLine("node", file("src/test/browser/smoke.mjs"), ".", probe, scale)
    }

browserCheck("browserStartup", "startup.js", "1", "BUNDLED_ONLY")
val browserLocalFontsSmoke = browserCheck("browserLocalFontsSmoke", "local-fonts.js", "1")
val browserPreferredFontsSmoke = browserCheck("browserPreferredFontsSmoke", "preferred-fonts.js", "1", "SYSTEM_PREFERRED")
val browserBundledFontsSmoke = browserCheck("browserBundledFontsSmoke", "bundled-fonts.js", "1", "BUNDLED_ONLY")
val browserThemeSmoke = browserCheck("browserThemeSmoke", "theme.js", "1")
val browserAccessibilitySmoke = browserCheck("browserAccessibilitySmoke", "accessibility.js", "1")
val browserLifecycleSmoke = browserCheck("browserLifecycleSmoke", "lifecycle.js", "1.5")
val browserFallbackSmoke = browserCheck("browserFallbackSmoke", "no-adapter.js", "1")
browserCheck("browserGpuSwitchSmoke", "gpu-switch.js", "1")
val browserWebGl2HiDpiSmoke = browserCheck("browserWebGl2HiDpiSmoke", "gl-probe.js", "1.5")
browserCheck("browserWebGl2Smoke", "gl-probe.js", "1").configure {
    dependsOn(browserWebGl2HiDpiSmoke)
}
val browserWebGpuHiDpiSmoke = browserCheck("browserWebGpuHiDpiSmoke", "gpu-probe.js", "1.5")
browserCheck("browserWebGpuSmoke", "gpu-probe.js", "1").configure {
    dependsOn(browserWebGpuHiDpiSmoke)
}
browserCheck("browserSmoke", "probe.js", "1").configure {
    dependsOn(browserThemeSmoke, browserAccessibilitySmoke, browserLifecycleSmoke, browserFallbackSmoke, browserLocalFontsSmoke,
        browserPreferredFontsSmoke, browserBundledFontsSmoke)
}

val galleryClass = "org.glavo.oruto.example.gallery.OrutoGalleryMain"
val galleryPath = files(tasks.jar, configurations.runtimeClasspath)
val shadowJar = tasks.register<ShadowJar>("shadowJar") {
    group = "distribution"
    archiveFileName.set("oruto-gallery-all.jar")
    // A separate output allows verification while Windows has the published JAR open.
    destinationDirectory.set(layout.buildDirectory.dir(providers.gradleProperty("galleryArchiveDir").orElse("libs")))
    from(sourceSets.main.get().output)
    configurations.add(project.configurations.runtimeClasspath)
    exclude("module-info.class", "META-INF/versions/**/module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()
    manifest.attributes("Main-Class" to galleryClass, "Enable-Native-Access" to "ALL-UNNAMED")
}

tasks.test {
    // Keep bundled fonts in the same JPMS module as DemoFonts.
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgumentProviders.add(GalleryJarArgumentProvider(shadowJar.flatMap { it.archiveFile }))
    jvmArgumentProviders.add(DirectoryPropertyArgumentProvider(
        "oruto.galleryIconsDir",
        layout.buildDirectory.dir("generated/resources/icons").also { dependsOn(generateGalleryIcons) }
    ))
    jvmArgumentProviders.add(DirectoryPropertyArgumentProvider(
        "oruto.pwaFixtureDir",
        generatePwaTestFixture.flatMap { it.outputDir }
    ))
    jvmArgumentProviders.add(DirectoryPropertyArgumentProvider(
        "oruto.pwaFixtureBundledDir",
        generatePwaTestFixtureBundled.flatMap { it.outputDir }
    ))
}

/** Configuration-cache-safe provider exposing the packaged gallery JAR path as `-Doruto.galleryJar`. */
class GalleryJarArgumentProvider(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val jarFile: Provider<RegularFile>
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> =
        listOf("-Doruto.galleryJar=${jarFile.get().asFile.absolutePath}")
}

/** Configuration-cache-safe provider exposing a generated directory path as a JVM system property. */
class DirectoryPropertyArgumentProvider(
    @get:Input
    val propertyName: String,
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val directory: Provider<Directory>
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> =
        listOf("-D$propertyName=${directory.get().asFile.absolutePath}")
}

fun launch(name: String, platform: String, backend: String = "auto", bundled: Boolean = false) =
    tasks.register<JavaExec>(name) {
        val smoke = name.endsWith("Smoke")
        group = if (smoke) "verification" else "application"
        val mac = System.getProperty("os.name").lowercase().contains("mac")
        if (platform == "macos") onlyIf("Requires macOS") { mac }
        if (mac && platform != "web" && platform != "headless") jvmArgs("-XstartOnFirstThread")
        if (platform == "xdg") onlyIf("Requires XDG graphical session") {
            System.getProperty("os.name").lowercase() in setOf("linux", "freebsd", "openbsd", "netbsd") &&
                listOf("WAYLAND_DISPLAY", "DISPLAY").any { !System.getenv(it).isNullOrBlank() }
        }
        if (platform == "win32") onlyIf("Requires Windows") { System.getProperty("os.name").startsWith("Windows") }
        jvmArgs("--illegal-native-access=deny")
        if (bundled) {
            classpath = files(shadowJar)
        } else {
            classpath = galleryPath
            mainModule.set("org.glavo.oruto.example.gallery")
            mainClass.set(galleryClass)
            if (name == "runWebGallery") {
                jvmArgs("--enable-native-access=org.glavo.oruto.terminal.pty")
            } else if (platform != "web" && platform != "headless") {
                jvmArgs("--enable-native-access=org.glavo.oruto.platform.macos,org.glavo.oruto.platform.xdg,org.glavo.oruto.platform.sdl3,org.glavo.oruto.platform.kms,org.glavo.oruto.platform.win32,org.glavo.oruto.gpu.d3d11,org.glavo.oruto.gpu.vulkan,org.glavo.oruto.gpu.metal,org.glavo.oruto.gpu.gl,org.glavo.oruto.output.spout,org.glavo.oruto.webview.system,org.glavo.oruto.media.mpv,org.glavo.oruto.media.system,org.glavo.oruto.terminal.pty")
            }
        }
        args("--platform=$platform", "--backend=$backend")
        if (smoke) args("--smoke")
        if (smoke && backend == "vulkan") systemProperty("oruto.demo.optionalVulkan", "true")
        if (smoke && backend == "opengl") systemProperty("oruto.demo.optionalOpenGl", "true")
        if (name == "runWebGallery") {
            args("--web-port=8080")
            // Gradle's --args replaces the default arguments. Keep this launch web-only.
            argumentProviders.add(CommandLineArgumentProvider { listOf("--platform=web") })
        }
    }

launch("runGallery", "auto").configure {
    systemProperty("oruto.gallery.dedicatedRenderThread",
        providers.gradleProperty("oruto.gallery.dedicatedRenderThread").getOrElse("false"))
    jvmArgs("-XX:InitialHeapSize=16m", "-XX:MinHeapFreeRatio=15", "-XX:MaxHeapFreeRatio=35",
            "-XX:G1PeriodicGCInterval=15000")
}
launch("runWebGallery", "web")
val smokeChecks = listOf(
    launch("headlessExportSmoke", "headless", "cpu").also { task ->
        val exportOut = layout.buildDirectory.dir("headless-export-smoke")
        task.configure {
            outputs.dir(exportOut)
            argumentProviders.add(CommandLineArgumentProvider {
                listOf("--export-frames=${exportOut.get().asFile.absolutePath}")
            })
            args("--export-count=3", "--export-size=320x200", "--transparent")
        }
    },
    launch("spout2GallerySmoke", "win32", "d3d11").also { task ->
        task.configure { args("--spout-sender=OrutoGallerySmoke", "--export-count=3", "--export-size=320x200", "--transparent") }
    },
    launch("macosGallerySmoke", "macos", "cpu"),
    launch("macosMetalGallerySmoke", "macos", "metal"),
    launch("shadowJarMacosSmoke", "macos", bundled = true),
    launch("xdgGallerySmoke", "xdg", "cpu"),
    launch("xdgVulkanGallerySmoke", "xdg", "vulkan"),
    launch("xdgGlesGallerySmoke", "xdg", "gles"),
    launch("shadowJarXdgSmoke", "xdg", bundled = true),
    launch("webGallerySmoke", "web"),
    launch("shadowJarWebSmoke", "web", bundled = true),
    launch("shadowJarDevToolsSmoke", "web", bundled = true).also { task ->
        task.configure { args("--devtools") }
    },
    launch("win32MirrorSmoke", "win32", "cpu").also { task ->
        task.configure { args("--mirror-web") }
    },
    launch("win32GallerySmoke", "win32", "cpu"),
    launch("d3d11GallerySmoke", "win32", "d3d11"),
    launch("vulkanGallerySmoke", "win32", "vulkan"),
    launch("win32OpenGlGallerySmoke", "win32", "opengl"),
    launch("shadowJarVulkanSmoke", "win32", "vulkan", bundled = true),
    launch("shadowJarWin32Smoke", "win32", bundled = true)
)
tasks.check { dependsOn(smokeChecks) }

// --- Opt-in GraalVM 25 native-image & fast JDK 25 jlink packaging (never wired into check/build) ---

tasks.register<BuildNativeImageTask>("buildNativeImage") {
    group = "distribution"
    description = "Compile oruto-gallery into a standalone native binary using GraalVM 25 (opt-in)."
    dependsOn(shadowJar)
    jarFile.set(shadowJar.flatMap { it.archiveFile })
    outputDir.set(layout.buildDirectory.dir("native"))
    imageName.set("oruto-gallery")
    windowsConsole.set(providers.gradleProperty("oruto.native.console").map { it.toBoolean() }.orElse(false))
    quickBuild.set(providers.gradleProperty("oruto.native.quick").map { it.toBoolean() }.orElse(false))
    gcMode.set(providers.gradleProperty("oruto.native.gc").orElse("serial"))
    threadCount.set(providers.gradleProperty("oruto.native.threads"))
    explicitBinary.set(providers.gradleProperty("oruto.native.binary"))
    graalHome.set(providers.environmentVariable("GRAALVM_HOME"))
    javaHome.set(providers.environmentVariable("JAVA_HOME"))
    pathEnv.set(providers.environmentVariable("PATH"))
}

tasks.register<Exec>("buildJlinkImage") {
    group = "distribution"
    description = "Package oruto-gallery with a minimal java.desktop-free JDK 25 jlink runtime (opt-in)."
    dependsOn(shadowJar)

    val jarFile = shadowJar.flatMap { it.archiveFile }
    val bundleDir = layout.buildDirectory.dir("jlink/oruto-gallery")
    val runtimeDir = bundleDir.map { it.dir("runtime") }
    val launcher = javaToolchains.launcherFor(java.toolchain)
    val isWindows = System.getProperty("os.name").startsWith("Windows")

    inputs.file(jarFile)
    inputs.property("jdkVersion", launcher.map { it.metadata.jvmVersion })
    outputs.dir(bundleDir)

    doFirst {
        val out = bundleDir.get().asFile
        if (out.exists()) out.deleteRecursively()
        out.mkdirs()
        val javaBin = launcher.get().metadata.installationPath.dir("bin").asFile
        val jlinkExe = File(javaBin, if (isWindows) "jlink.exe" else "jlink")
        if (!jlinkExe.isFile) {
            throw GradleException("jlink not found at ${jlinkExe.absolutePath}")
        }
        executable(jlinkExe.absolutePath)
        args(
            "--add-modules", "java.base,java.net.http,jdk.management",
            "--strip-debug",
            "--no-man-pages",
            "--no-header-files",
            "--compress=zip-6",
            "--output", runtimeDir.get().asFile.absolutePath
        )
    }

    doLast {
        val out = bundleDir.get().asFile
        val srcJar = jarFile.get().asFile
        srcJar.copyTo(File(out, srcJar.name), overwrite = true)
        val flags = "-XX:InitialHeapSize=16m -XX:MinHeapFreeRatio=15 -XX:MaxHeapFreeRatio=35 " +
            "-XX:G1PeriodicGCInterval=15000 --enable-native-access=ALL-UNNAMED"
        File(out, "run-oruto-gallery.bat").writeText(
            "@echo off\r\n\"%~dp0runtime\\bin\\java.exe\" $flags -jar \"%~dp0${srcJar.name}\" %*\r\n"
        )
        val sh = File(out, "run-oruto-gallery.sh")
        sh.writeText(
            "#!/bin/sh\nDIR=\"$(cd \"$(dirname \"$0\")\" && pwd)\"\n" +
                "exec \"\$DIR/runtime/bin/java\" $flags -jar \"\$DIR/${srcJar.name}\" \"\$@\"\n"
        )
        sh.setExecutable(true)
    }
}
