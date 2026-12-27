plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-webview"))
    for (module in listOf("platform-win32", "platform-macos", "platform-xdg", "render-cpu", "render-gpu", "gpu-d3d11")) {
        testImplementation(project(":oruto-$module"))
    }
}

val exportsForTests = listOf("webview.system", "platform.win32").flatMap {
    listOf("--add-exports", "org.glavo.oruto.$it/org.glavo.oruto.$it.internal=org.glavo.oruto.webview.system.tests")
}
tasks.compileTestJava {
    options.compilerArgs.addAll(exportsForTests)
}
tasks.test {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(exportsForTests)
    jvmArgs("--enable-native-access=org.glavo.oruto.webview.system,org.glavo.oruto.platform.win32,org.glavo.oruto.gpu.d3d11,org.glavo.oruto.platform.macos,org.glavo.oruto.platform.xdg")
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
