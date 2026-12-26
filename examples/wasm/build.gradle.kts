plugins {
    id("oruto.java-library")
}

dependencies {
    compileOnly(libs.webimage.preview)
    implementation(project(":oruto-platform-wasm"))
    implementation(project(":oruto-core"))
}

val fonts = rootProject.layout.projectDirectory.dir(
    "examples/common/src/main/resources/org/glavo/oruto/example/common/fonts"
)

val buildWebImage = tasks.register<BuildWebImageTask>("buildWebImage") {
    group = "distribution"
    description = "Compile the canvas example to WasmGC."
    classpath.from(sourceSets.main.get().runtimeClasspath)
    mainClass.set("org.glavo.oruto.example.wasm.WasmDemo")
    extraArgs.addAll("--add-modules", "org.graalvm.webimage.api")
    // Inflate the immutable Unicode tables on the build JVM. Web Image has no native zip library.
    extraArgs.add("--initialize-at-build-time=org.glavo.oruto.text.unicode,org.glavo.oruto.font.TableTag")
    imageName.set("oruto-wasm")
    outputDir.set(layout.buildDirectory.dir("web-image"))
}

val webDist = tasks.register<Sync>("webDist") {
    group = "distribution"
    description = "Assemble a static browser application in build/web."
    from(buildWebImage)
    from("src/main/web")
    from(fonts) { include("NotoSansMongolian-Regular.ttf", "OFL.txt") }
    into(layout.buildDirectory.dir("web"))
}

tasks.register<Exec>("browserSmoke") {
    group = "verification"
    description = "Exercise the compiled button and canvas resize in headless Chromium."
    dependsOn(webDist)
    workingDir(layout.buildDirectory.dir("web"))
    commandLine("node", file("src/test/browser/smoke.mjs"), ".",
        "oruto-wasm", file("src/test/browser/probe.js"), "1.5")
}
