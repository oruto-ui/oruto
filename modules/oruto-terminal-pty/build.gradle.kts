plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-terminal"))
}

exportInternalsToTests("org.glavo.oruto.terminal.pty/org.glavo.oruto.terminal.pty.internal=org.glavo.oruto.terminal.pty.tests")
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.terminal.pty,org.glavo.oruto.nativeabi")
}
