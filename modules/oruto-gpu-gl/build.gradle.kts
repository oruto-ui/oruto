plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-shader"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
    testImplementation(project(":oruto-font"))
    testImplementation(project(":oruto-text"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-platform-win32"))
}

sourceSets.test {
    java.srcDir(rootProject.file("modules/oruto-render-cpu/src/parity/java"))
    java.srcDir(rootProject.file("modules/oruto-render-gpu/src/parity/java"))
}

val internalTests = "cloud.oruto.gpu.gl/cloud.oruto.gpu.gl.internal=cloud.oruto.gpu.gl.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", internalTests))
}

tasks.test {
    systemProperty("oruto.gl.pipelineCacheDir", layout.buildDirectory.dir("test-program-cache").get().asFile.absolutePath)
    // Load classes from the same named module to match runtime native-access checks.
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs("--add-exports", internalTests, "--enable-native-access=cloud.oruto.gpu.gl,cloud.oruto.platform.win32")
}
