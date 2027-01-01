plugins { id("oruto.java-library") }

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-macos-objc"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-media"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
    testRuntimeOnly(project(":oruto-media-mpv"))
}

exportInternalsToTests("org.glavo.oruto.media.system/org.glavo.oruto.media.system.internal=org.glavo.oruto.media.system.tests")
useModularMainJarInTests()

tasks.test {
    providers.systemProperty("oruto.media.testVideo").orNull?.let { systemProperty("oruto.media.testVideo", it) }
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--enable-native-access=org.glavo.oruto.media.system,org.glavo.oruto.media.mpv,org.glavo.oruto.win32.abi")
}
