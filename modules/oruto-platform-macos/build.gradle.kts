plugins { id("oruto.java-library") }

dependencies {
    implementation(project(":oruto-macos-objc"))
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-native-input"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-gpu-metal"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
}

val testExports = exportInternalsToTests("org.glavo.oruto.platform.macos/org.glavo.oruto.platform.macos.internal=org.glavo.oruto.platform.macos.tests")

val testPath = files(tasks.jar, sourceSets.test.get().output, configurations.testRuntimeClasspath)
tasks.test {
    classpath = testPath
}

val macosLiveSmoke = tasks.register<JavaExec>("macosLiveSmoke") {
    onlyIf("Requires macOS") { System.getProperty("os.name").lowercase().contains("mac") }
    classpath = testPath
    mainModule.set("org.glavo.oruto.platform.macos.tests")
    mainClass.set("org.glavo.oruto.platform.macos.tests.MacOSLiveSmoke")
    jvmArgs(testExports)
    jvmArgs("-XstartOnFirstThread", "--illegal-native-access=deny",
        "--enable-native-access=org.glavo.oruto.platform.macos,org.glavo.oruto.gpu.metal")
}
tasks.check { dependsOn(macosLiveSmoke) }
