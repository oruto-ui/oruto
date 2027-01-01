plugins { id("oruto.java-library") }

dependencies {
    implementation(project(":oruto-macos-objc"))
    implementation(project(":oruto-native-abi"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-gpu-metal"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
}

val internals = "org.glavo.oruto.platform.macos/org.glavo.oruto.platform.macos.internal=org.glavo.oruto.platform.macos.tests"
tasks.compileTestJava { options.compilerArgs.addAll(listOf("--add-exports", internals)) }
val testPath = files(tasks.jar, sourceSets.test.get().output, configurations.testRuntimeClasspath)
tasks.test {
    classpath = testPath
    jvmArgs("--add-exports", internals)
}

val macosLiveSmoke = tasks.register<JavaExec>("macosLiveSmoke") {
    onlyIf("Requires macOS") { System.getProperty("os.name").lowercase().contains("mac") }
    classpath = testPath
    mainModule.set("org.glavo.oruto.platform.macos.tests")
    mainClass.set("org.glavo.oruto.platform.macos.tests.MacOSLiveSmoke")
    jvmArgs("-XstartOnFirstThread", "--illegal-native-access=deny", "--add-exports", internals,
        "--enable-native-access=org.glavo.oruto.platform.macos,org.glavo.oruto.gpu.metal")
}
tasks.check { dependsOn(macosLiveSmoke) }
