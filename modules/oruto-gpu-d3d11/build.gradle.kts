plugins {
    id("oruto.java-library")
}

val mongolianFont = configurations.create("mongolianFont") {
    isCanBeConsumed = false
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-shader"))
    mongolianFont(project(path = ":examples:common", configuration = "mongolianFontAsset"))
    testImplementation(project(":oruto-platform-win32"))
}

useGPUParityTests()

exportInternalsToTests("org.glavo.oruto.gpu.d3d11/org.glavo.oruto.gpu.d3d11.internal=org.glavo.oruto.gpu.d3d11.tests")
useModularMainJarInTests()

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
    jvmArgs("--enable-native-access=org.glavo.oruto.gpu.d3d11,org.glavo.oruto.platform.win32,org.glavo.oruto.win32.abi")
    jvmArgumentProviders.add(objects.newInstance<MongolianFontArgumentProvider>().apply {
        font.fileProvider(mongolianFont.elements.map { it.single().asFile })
    })
}
