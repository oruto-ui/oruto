plugins { id("oruto.java-library") }

dependencies {
    implementation(project(":oruto-macos-objc"))
    api(project(":oruto-media"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
    testRuntimeOnly(project(":oruto-media-mpv"))
}

val internals = "org.glavo.oruto.media.system/org.glavo.oruto.media.system.internal=org.glavo.oruto.media.system.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", internals))
}

tasks.test {
    providers.systemProperty("oruto.media.testVideo").orNull?.let { systemProperty("oruto.media.testVideo", it) }
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--add-exports", internals, "--enable-native-access=org.glavo.oruto.media.system,org.glavo.oruto.media.mpv")
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
}
