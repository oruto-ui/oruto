plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
    testRuntimeOnly(project(":oruto-image-png"))
    testImplementation(project(":oruto-core"))
}

val decoderExports = listOf("--add-exports",
    "org.glavo.oruto.font/org.glavo.oruto.font.internal=org.glavo.oruto.font.tests",
    "--add-exports", "org.glavo.oruto.font/org.glavo.oruto.font.internal.hint=org.glavo.oruto.font.tests")
tasks.compileTestJava {
    options.compilerArgs.addAll(decoderExports)
}
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(decoderExports)
    systemProperty("java.io.tmpdir", temporaryDir.absolutePath)
}
