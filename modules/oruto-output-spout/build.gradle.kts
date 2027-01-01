plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-gpu-d3d11"))
    testImplementation(project(":oruto-render-gpu"))
}

exportInternalsToTests(
    "org.glavo.oruto.output.spout/org.glavo.oruto.output.spout.internal=org.glavo.oruto.output.spout.tests",
    "org.glavo.oruto.gpu.d3d11/org.glavo.oruto.gpu.d3d11.internal=org.glavo.oruto.output.spout.tests"
)
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.output.spout.tests,org.glavo.oruto.output.spout,org.glavo.oruto.gpu.d3d11,org.glavo.oruto.win32.abi")
}
