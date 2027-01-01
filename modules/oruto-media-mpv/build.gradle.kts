plugins { id("oruto.java-library") }

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-media"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
}

exportInternalsToTests("org.glavo.oruto.media.mpv/org.glavo.oruto.media.mpv.internal=org.glavo.oruto.media.mpv.tests")
useModularMainJarInTests()

tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--enable-native-access=org.glavo.oruto.media.mpv")
    providers.systemProperty("oruto.mpv.path").orNull?.let { systemProperty("oruto.mpv.path", it) }
    inputs.property("mpvEnvironmentPath", providers.environmentVariable("ORUTO_MPV_PATH").orElse(""))
}
