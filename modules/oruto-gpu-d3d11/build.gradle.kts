plugins {
    id("oruto.java-library")
}

val mongolianFont = configurations.create("mongolianFont") {
    isCanBeConsumed = false
}

dependencies {
    implementation(project(":oruto-native-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-shader"))
    mongolianFont(project(path = ":examples:common", configuration = "mongolianFontAsset"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
    testImplementation(project(":oruto-font"))
    testImplementation(project(":oruto-text"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-platform-win32"))
}

sourceSets.test {
    java.srcDir(rootProject.file("modules/oruto-render-cpu/src/parity/java"))
    java.srcDir(rootProject.file("modules/oruto-render-gpu/src/parity/java"))
}

val metadataTests = "org.glavo.oruto.gpu.d3d11/org.glavo.oruto.gpu.d3d11.internal=org.glavo.oruto.gpu.d3d11.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", metadataTests))
}

val dxbcDirectory = layout.buildDirectory.dir("generated/resources/dxbc")
val precompileDxbc = tasks.register<JavaExec>("precompileDxbc") {
    onlyIf("D3DCompiler is a Windows system library") { System.getProperty("os.name").startsWith("Windows") }
    classpath = files(tasks.compileJava.flatMap { it.destinationDirectory }, configurations.runtimeClasspath)
    mainClass.set("org.glavo.oruto.gpu.d3d11.internal.Pipelines")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    args(dxbcDirectory.get().dir("org/glavo/oruto/gpu/d3d11/shaders").asFile.absolutePath)
    outputs.dir(dxbcDirectory)
}
sourceSets.main { resources.srcDir(precompileDxbc) }

tasks.test {
    // Load classes and native metadata from the same named module.
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs("--add-exports", metadataTests, "--enable-native-access=org.glavo.oruto.gpu.d3d11,org.glavo.oruto.platform.win32")
    jvmArgumentProviders.add(objects.newInstance<MongolianFontArgumentProvider>().apply {
        font.fileProvider(mongolianFont.elements.map { it.single().asFile })
    })
}
