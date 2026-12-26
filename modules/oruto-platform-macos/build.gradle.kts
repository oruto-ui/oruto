plugins { id("oruto.java-library") }

dependencies {
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-gpu-metal"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
}

val internals = "cloud.oruto.platform.macos/cloud.oruto.platform.macos.internal=cloud.oruto.platform.macos.tests"
tasks.compileTestJava { options.compilerArgs.addAll(listOf("--add-exports", internals)) }
val testPath = files(tasks.jar, sourceSets.test.get().output, configurations.testRuntimeClasspath)
tasks.test {
    classpath = testPath
    jvmArgs("--add-exports", internals)
}

val macosLiveSmoke by tasks.registering(JavaExec::class) {
    onlyIf("Requires macOS") { System.getProperty("os.name").lowercase().contains("mac") }
    classpath = testPath
    mainModule.set("cloud.oruto.platform.macos.tests")
    mainClass.set("cloud.oruto.platform.macos.tests.MacosLiveSmoke")
    jvmArgs("-XstartOnFirstThread", "--illegal-native-access=deny", "--add-exports", internals,
        "--enable-native-access=cloud.oruto.platform.macos,cloud.oruto.gpu.metal")
}
tasks.check { dependsOn(macosLiveSmoke) }
