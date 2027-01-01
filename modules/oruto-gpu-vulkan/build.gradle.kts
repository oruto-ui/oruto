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

exportInternalsToTests("org.glavo.oruto.gpu.vulkan/org.glavo.oruto.gpu.vulkan.internal=org.glavo.oruto.gpu.vulkan.tests")
useModularMainJarInTests()

tasks.test {
    val cacheDir = layout.buildDirectory.dir("test-pipeline-cache")
    val requireDevice = providers.systemProperty("oruto.vulkan.requireDevice").orElse("false")
    val validation = providers.systemProperty("oruto.vulkan.validation").orElse("false")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Doruto.vulkan.requireDevice=${requireDevice.get()}",
            "-Doruto.vulkan.validation=${validation.get()}",
            "-Doruto.vulkan.pipelineCacheDir=${cacheDir.get().asFile.absolutePath}"
        )
    })
    jvmArgs("--enable-native-access=org.glavo.oruto.gpu.vulkan,org.glavo.oruto.platform.win32")
}
