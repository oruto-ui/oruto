plugins {
    id("oruto.java-library")
}

description = "Optional zero-bundle OS-native FFM audio output backends (WASAPI, PulseAudio/PipeWire, ALSA, CoreAudio, AAudio)"

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-audio"))
}

exportInternalsToTests("org.glavo.oruto.audio.system/org.glavo.oruto.audio.system.internal=org.glavo.oruto.audio.system.tests")
useModularMainJarInTests()

tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--enable-native-access=org.glavo.oruto.audio.system,org.glavo.oruto.win32.abi")
}
