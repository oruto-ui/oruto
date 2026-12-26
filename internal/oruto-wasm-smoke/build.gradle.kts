plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-render-cpu"))
}

val entryPoint = "org.glavo.oruto.wasm.smoke.RenderSmoke"
val applicationClasspath = sourceSets.main.get().runtimeClasspath

val jvmSmoke = tasks.register<JavaExec>("jvmSmoke") {
    group = "verification"
    description = "Verify the reference frames on the JVM."
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    classpath = applicationClasspath
    mainClass.set(entryPoint)
}

tasks.check { dependsOn(jvmSmoke) }

val buildWebImage = tasks.register<BuildWebImageTask>("buildWebImage") {
    group = "distribution"
    description = "Compile the render smoke test to WasmGC using GraalVM Web Image."
    classpath.from(applicationClasspath)
    mainClass.set(entryPoint)
    imageName.set("oruto-smoke")
    outputDir.set(layout.buildDirectory.dir("web-image"))
}

tasks.register<Exec>("wasmSmoke") {
    group = "verification"
    description = "Check both reference frames on the JVM and in Node.js."
    dependsOn(jvmSmoke, buildWebImage)
    workingDir(buildWebImage.flatMap { it.outputDir })
    commandLine("node", file("verify.mjs"))
}
