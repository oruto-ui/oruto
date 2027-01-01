plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-native-input"))
    api(project(":oruto-spi"))
}

exportInternalsToTests("org.glavo.oruto.platform.sdl3/org.glavo.oruto.platform.sdl3.internal=org.glavo.oruto.platform.sdl3.tests")
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.platform.sdl3")
}
