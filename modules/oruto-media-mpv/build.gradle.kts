plugins { id("oruto.java-library") }

dependencies {
    implementation(project(":oruto-native-abi"))
    api(project(":oruto-media"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
}

val internals = "org.glavo.oruto.media.mpv/org.glavo.oruto.media.mpv.internal=org.glavo.oruto.media.mpv.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", internals))
}

tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--add-exports", internals, "--enable-native-access=org.glavo.oruto.media.mpv")
    providers.systemProperty("oruto.mpv.path").orNull?.let { systemProperty("oruto.mpv.path", it) }
    inputs.property("mpvEnvironmentPath", providers.environmentVariable("ORUTO_MPV_PATH").orElse(""))
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
}
