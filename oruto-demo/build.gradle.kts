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
    packageName.set("cloud.oruto.demo")
    className.set("StudioMessages")
    baseLocale.set("en")
    strict.set(true)
}

sourceSets.main { java.srcDir(generateI18n) }

dependencies {
    i18nCompiler(project(":oruto-i18n"))
    implementation(project(":oruto-i18n"))
    implementation(project(":oruto-devtools"))
    implementation(project(":oruto-webview"))
    for (module in listOf("platform-web", "core", "widgets", "charts", "3d", "render-cpu", "render-gpu", "font", "text", "image", "print", "spi")) {
        implementation(project(":oruto-$module"))
    }
    for (backend in listOf("platform-macos", "platform-xdg", "platform-win32", "gpu-d3d11", "gpu-vulkan", "gpu-metal", "gpu-gl", "output-spout", "webview-system")) {
        runtimeOnly(project(":oruto-$backend"))
    }
}

val demoClass = "cloud.oruto.demo.OrutoDemoMain"
val demoPath = files(tasks.jar, configurations.runtimeClasspath)
val shadowJar = tasks.register<ShadowJar>("shadowJar") {
    group = "distribution"
    archiveFileName.set("oruto-demo-all.jar")
    // A separate output allows verification while Windows has the published JAR open.
    destinationDirectory.set(layout.buildDirectory.dir(providers.gradleProperty("demoArchiveDir").orElse("libs")))
    from(sourceSets.main.get().output)
    configurations.add(project.configurations.runtimeClasspath)
    exclude("module-info.class", "META-INF/versions/**/module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()
    manifest.attributes("Main-Class" to demoClass, "Enable-Native-Access" to "ALL-UNNAMED")
}

tasks.test {
    inputs.file(shadowJar.flatMap { it.archiveFile })
    systemProperty("oruto.demoJar", shadowJar.get().archiveFile.get().asFile.absolutePath)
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
            classpath = demoPath
            mainModule.set("cloud.oruto.demo")
            mainClass.set(demoClass)
            if (platform != "web" && platform != "headless") {
                jvmArgs("--enable-native-access=cloud.oruto.platform.macos,cloud.oruto.platform.xdg,cloud.oruto.platform.win32,cloud.oruto.gpu.d3d11,cloud.oruto.gpu.vulkan,cloud.oruto.gpu.metal,cloud.oruto.gpu.gl,cloud.oruto.output.spout,cloud.oruto.webview.system")
            }
        }
        args("--platform=$platform", "--backend=$backend")
        if (smoke) args("--smoke")
        if (smoke && backend == "vulkan") systemProperty("oruto.demo.optionalVulkan", "true")
        if (name == "runWebDemo") {
            args("--web-port=8080")
            // Gradle's --args replaces the default arguments. Keep this launch web-only.
            argumentProviders.add(CommandLineArgumentProvider { listOf("--platform=web") })
        }
    }

launch("runDemo", "auto").configure {
    jvmArgs("-XX:InitialHeapSize=16m", "-XX:MinHeapFreeRatio=15", "-XX:MaxHeapFreeRatio=35",
            "-XX:G1PeriodicGCInterval=15000")
}
launch("runWebDemo", "web")
val smokeChecks = listOf(
    launch("headlessExportSmoke", "headless", "cpu").also { task ->
        task.configure {
            args("--export-frames=" + layout.buildDirectory.dir("headless-export-smoke").get().asFile,
                "--export-count=3", "--export-size=320x200", "--transparent")
        }
    },
    launch("spout2DemoSmoke", "win32", "d3d11").also { task ->
        task.configure { args("--spout-sender=OrutoDemoSmoke", "--export-count=3", "--export-size=320x200", "--transparent") }
    },
    launch("macosDemoSmoke", "macos", "cpu"),
    launch("macosMetalDemoSmoke", "macos", "metal"),
    launch("shadowJarMacosSmoke", "macos", bundled = true),
    launch("xdgDemoSmoke", "xdg", "cpu"),
    launch("xdgVulkanDemoSmoke", "xdg", "vulkan"),
    launch("xdgGlesDemoSmoke", "xdg", "gles"),
    launch("shadowJarXdgSmoke", "xdg", bundled = true),
    launch("webDemoSmoke", "web"),
    launch("shadowJarWebSmoke", "web", bundled = true),
    launch("shadowJarDevToolsSmoke", "web", bundled = true).also { task ->
        task.configure { args("--devtools") }
    },
    launch("win32MirrorSmoke", "win32", "cpu").also { task ->
        task.configure { args("--mirror-web") }
    },
    launch("win32DemoSmoke", "win32", "cpu"),
    launch("d3d11DemoSmoke", "win32", "d3d11"),
    launch("vulkanDemoSmoke", "win32", "vulkan"),
    launch("win32OpenGlDemoSmoke", "win32", "opengl"),
    launch("shadowJarVulkanSmoke", "win32", "vulkan", bundled = true),
    launch("shadowJarWin32Smoke", "win32", bundled = true)
)
tasks.check { dependsOn(smokeChecks) }
