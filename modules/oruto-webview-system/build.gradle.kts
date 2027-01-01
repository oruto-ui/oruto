plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    implementation(project(":oruto-macos-objc"))
    api(project(":oruto-webview"))
    for (module in listOf("platform-win32", "platform-macos", "platform-xdg", "render-cpu", "render-gpu", "gpu-d3d11")) {
        testImplementation(project(":oruto-$module"))
    }
}

val exportsForTests = exportInternalsToTests(
    "org.glavo.oruto.webview.system/org.glavo.oruto.webview.system.internal=org.glavo.oruto.webview.system.tests",
    "org.glavo.oruto.platform.win32/org.glavo.oruto.platform.win32.internal=org.glavo.oruto.webview.system.tests"
)
useModularMainJarInTests()

tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    jvmArgs("--enable-native-access=org.glavo.oruto.webview.system,org.glavo.oruto.platform.win32,org.glavo.oruto.win32.abi,org.glavo.oruto.gpu.d3d11,org.glavo.oruto.platform.macos,org.glavo.oruto.platform.xdg")
}

val livePath = files(tasks.jar, sourceSets.test.get().output, configurations.testRuntimeClasspath)
val wkWebViewLiveTest = tasks.register<JavaExec>("wkWebViewLiveTest") {
    onlyIf("Requires AppKit") { System.getProperty("os.name").startsWith("Mac") }
    classpath = livePath
    mainModule.set("org.glavo.oruto.webview.system.tests")
    mainClass.set("org.glavo.oruto.webview.system.tests.WkWebViewLiveTest")
    jvmArgs(exportsForTests)
    jvmArgs("-XstartOnFirstThread", "--illegal-native-access=deny",
        "--enable-native-access=org.glavo.oruto.webview.system,org.glavo.oruto.platform.macos")
}
tasks.check { dependsOn(wkWebViewLiveTest) }
