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
    systemProperty("oruto.gl.pipelineCacheDir", layout.buildDirectory.dir("test-program-cache").get().asFile.absolutePath)
    jvmArgs("--enable-native-access=org.glavo.oruto.gpu.gl,org.glavo.oruto.platform.win32")
}
