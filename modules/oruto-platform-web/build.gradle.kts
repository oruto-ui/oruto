plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    implementation(project(":oruto-gpu-web"))
    implementation(project(":oruto-image"))
    implementation(project(":oruto-image-png"))
    implementation(project(":oruto-shader"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-webview"))
    testImplementation(project(":oruto-media"))
    testImplementation(project(":oruto-widgets"))
    testImplementation(project(":oruto-render-cpu"))
}

// Compile WGSL and ESSL outside the Web Image reachability graph.
val webGpuDirectory = layout.buildDirectory.dir("webgpu")
val generateWebGpuAssets = tasks.register<JavaExec>("generateWebGpuAssets") {
    group = "build"
    description = "Generate standalone WebGPU and WebGL2 modules and shaders for browser-local applications."
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("org.glavo.oruto.platform.web.internal.protocol.WebGPUAssets")
    outputs.dir(webGpuDirectory)
    args(webGpuDirectory.get().asFile.absolutePath)
}

configurations.consumable("webGpuAssets") {
    outgoing.artifact(webGpuDirectory) { builtBy(generateWebGpuAssets) }
}

configurations.consumable("videoScriptAsset") {
    outgoing.artifact(layout.projectDirectory.file("src/main/resources/org/glavo/oruto/platform/web/client/video.js"))
}

tasks.check { dependsOn(generateWebGpuAssets) }

val codecAccess = "--add-exports=org.glavo.oruto.platform.web/org.glavo.oruto.platform.web.internal.protocol=org.glavo.oruto.platform.web.tests"
val internalAccess = "--add-exports=org.glavo.oruto.platform.web/org.glavo.oruto.platform.web.internal=org.glavo.oruto.platform.web.tests"
tasks.compileTestJava { options.compilerArgs.addAll(listOf(codecAccess, internalAccess)) }
tasks.test {
    // Gradle runs modular tests against exploded classes and a separate resource directory.
    jvmArgs(codecAccess, internalAccess, "--patch-module=org.glavo.oruto.platform.web=${layout.buildDirectory.dir("resources/main").get()}")
    // Keep Unix socket names short and inside the writable project directory.
    systemProperty("java.io.tmpdir", layout.buildDirectory.get().asFile.absolutePath)
}
