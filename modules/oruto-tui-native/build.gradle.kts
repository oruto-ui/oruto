plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-tui"))
}

exportInternalsToTests("org.glavo.oruto.tui.nativeio/org.glavo.oruto.tui.nativeio.internal=org.glavo.oruto.tui.nativeio.tests")
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.tui.nativeio,org.glavo.oruto.nativeabi")
}
