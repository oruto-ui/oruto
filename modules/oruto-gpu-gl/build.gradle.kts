plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-shader"))
    testImplementation(project(":oruto-platform-win32"))
}

useGPUParityTests()

exportInternalsToTests("org.glavo.oruto.gpu.gl/org.glavo.oruto.gpu.gl.internal=org.glavo.oruto.gpu.gl.tests")
useModularMainJarInTests()

tasks.test {
    val cacheDir = layout.buildDirectory.dir("test-program-cache")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Doruto.gl.pipelineCacheDir=${cacheDir.get().asFile.absolutePath}")
    })
    jvmArgs("--enable-native-access=org.glavo.oruto.gpu.gl,org.glavo.oruto.platform.win32")
}
