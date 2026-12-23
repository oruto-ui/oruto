plugins {
    id("oruto.java-library")
}

dependencies {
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
    java.srcDir(rootProject.file("oruto-render-cpu/src/parity/java"))
    java.srcDir(rootProject.file("oruto-render-gpu/src/parity/java"))
}

val metadataTests = "cloud.oruto.gpu.d3d11/cloud.oruto.gpu.d3d11.internal=cloud.oruto.gpu.d3d11.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", metadataTests))
}

tasks.test {
    // Load classes and native metadata from the same named module.
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs("--add-exports", metadataTests, "--enable-native-access=cloud.oruto.gpu.d3d11,cloud.oruto.platform.win32")
}
