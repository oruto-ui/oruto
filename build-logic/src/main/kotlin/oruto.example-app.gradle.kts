import org.gradle.api.provider.Property
import org.gradle.api.tasks.JavaExec
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.register

plugins {
    id("oruto.java-library")
}

/// Configures the module and entry class for a runnable Oruto example application.
interface ExampleAppExtension {
    /// JPMS module name containing the application entry point.
    val mainModule: Property<String>

    /// Fully qualified class name declaring `main(String[])`.
    val mainClass: Property<String>
}

val exampleApp = extensions.create<ExampleAppExtension>("exampleApp")

dependencies {
    implementation(project(":examples:example-common"))
    for (module in listOf("core", "widgets", "image", "text", "font", "spi", "render-cpu", "render-gpu", "scene", "base")) {
        implementation(project(":oruto-$module"))
    }
    for (backend in listOf("platform-macos", "platform-xdg", "platform-win32", "platform-web",
        "gpu-d3d11", "gpu-vulkan", "gpu-metal")) {
        runtimeOnly(project(":oruto-$backend"))
    }
}

val appClasspath = files(tasks.jar, configurations.runtimeClasspath)
val isMacOs = System.getProperty("os.name").lowercase().contains("mac")
val nativeAccessArg = "--enable-native-access=cloud.oruto.platform.macos,cloud.oruto.platform.xdg," +
    "cloud.oruto.platform.win32,cloud.oruto.gpu.d3d11,cloud.oruto.gpu.vulkan,cloud.oruto.gpu.metal"

tasks.register<JavaExec>("run") {
    group = "application"
    description = "Run this example on the best available platform backend."
    classpath = appClasspath
    mainModule.set(exampleApp.mainModule)
    mainClass.set(exampleApp.mainClass)
    jvmArgs("--illegal-native-access=deny", nativeAccessArg)
    if (isMacOs) jvmArgs("-XstartOnFirstThread")
    args("--platform=auto", "--backend=auto")
}

tasks.register<JavaExec>("runWeb") {
    group = "application"
    description = "Run this example over the browser web transport on port 8080."
    classpath = appClasspath
    mainModule.set(exampleApp.mainModule)
    mainClass.set(exampleApp.mainClass)
    jvmArgs("--illegal-native-access=deny")
    args("--platform=web", "--web-port=8080")
}

val smoke = tasks.register<JavaExec>("smoke") {
    group = "verification"
    description = "Run a portable headless CPU smoke check for this example."
    classpath = appClasspath
    mainModule.set(exampleApp.mainModule)
    mainClass.set(exampleApp.mainClass)
    jvmArgs("--illegal-native-access=deny")
    args("--platform=headless", "--backend=cpu", "--smoke")
}

tasks.check {
    dependsOn(smoke)
}
