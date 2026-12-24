plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-webview"))
    for (module in listOf("platform-win32", "platform-macos", "platform-xdg", "render-cpu")) {
        testImplementation(project(":oruto-$module"))
    }
}

val exportsForTests = listOf("webview.system", "platform.win32").flatMap {
    listOf("--add-exports", "cloud.oruto.$it/cloud.oruto.$it.internal=cloud.oruto.webview.system.tests")
}
tasks.compileTestJava {
    options.compilerArgs.addAll(exportsForTests)
}
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(exportsForTests)
    jvmArgs("--illegal-native-access=deny", "--enable-native-access=cloud.oruto.webview.system,cloud.oruto.platform.win32,cloud.oruto.platform.macos,cloud.oruto.platform.xdg")
}

val livePath = files(tasks.jar, sourceSets.test.get().output, configurations.testRuntimeClasspath)
val wkWebViewLiveTest by tasks.registering(JavaExec::class) {
    onlyIf("Requires AppKit") { System.getProperty("os.name").startsWith("Mac") }
    classpath = livePath
    mainModule.set("cloud.oruto.webview.system.tests")
    mainClass.set("cloud.oruto.webview.system.tests.WkWebViewLiveTest")
    jvmArgs("-XstartOnFirstThread", "--illegal-native-access=deny",
        "--enable-native-access=cloud.oruto.webview.system,cloud.oruto.platform.macos")
}
tasks.check { dependsOn(wkWebViewLiveTest) }
