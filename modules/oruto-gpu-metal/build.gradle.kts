plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-macos-objc"))
    implementation(project(":oruto-native-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-shader"))
}

useGPUParityTests()

exportInternalsToTests("org.glavo.oruto.gpu.metal/org.glavo.oruto.gpu.metal.internal=org.glavo.oruto.gpu.metal.tests")
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.gpu.metal")
}
