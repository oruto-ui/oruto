plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-macos-objc"))
    implementation(project(":oruto-native-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-shader"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
    testImplementation(project(":oruto-font"))
    testImplementation(project(":oruto-text"))
    testImplementation(project(":oruto-core"))
}

sourceSets.test {
    java.srcDir(rootProject.file("modules/oruto-render-cpu/src/parity/java"))
    java.srcDir(rootProject.file("modules/oruto-render-gpu/src/parity/java"))
}

val metadataTests = "org.glavo.oruto.gpu.metal/org.glavo.oruto.gpu.metal.internal=org.glavo.oruto.gpu.metal.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", metadataTests))
}

tasks.test {
    // Load classes and native metadata from the same named module.
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs("--add-exports", metadataTests, "--enable-native-access=org.glavo.oruto.gpu.metal")
}
