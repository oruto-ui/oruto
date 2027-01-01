import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.JavaExec
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.register

plugins {
    id("oruto.java-library")
}

/** Configures the module, entry class, i18n bundle, and packaging metadata for a runnable Oruto example. */
interface ExampleAppExtension {
    /** JPMS module name containing the application entry point. */
    val mainModule: Property<String>

    /** Fully qualified class name declaring `main(String[])`. */
    val mainClass: Property<String>

    /** Generated message bundle package (defaults to the package of `mainClass`). */
    val i18nPackage: Property<String>

    /** Generated message bundle class name (required when `src/main/i18n` is present). */
    val i18nClass: Property<String>

    /** Base locale tag validated strictly against sibling catalogs. */
    val i18nBaseLocale: Property<String>

    /** File name of the executable shadow JAR produced under `build/libs`. */
    val archiveName: Property<String>

    /** Output executable name for the opt-in GraalVM native-image task. */
    val nativeImageName: Property<String>

    /** Whether to add `:examples:common` to the `api` configuration (default `true`). */
    val useExampleCommon: Property<Boolean>

    /** Additional JPMS module names appended to `--enable-native-access` on `run`. */
    val extraNativeAccessModules: ListProperty<String>
}

val exampleApp = extensions.create<ExampleAppExtension>("exampleApp")
exampleApp.i18nPackage.convention(exampleApp.mainClass.map { it.substringBeforeLast('.') })
exampleApp.i18nBaseLocale.convention("en")
exampleApp.archiveName.convention("oruto-${project.name}-all.jar")
exampleApp.nativeImageName.convention("oruto-${project.name}")
exampleApp.useExampleCommon.convention(true)
exampleApp.extraNativeAccessModules.convention(emptyList())

dependencies {
    for (backend in listOf("render-cpu", "render-gpu",
        "platform-macos", "platform-xdg", "platform-sdl3", "platform-win32", "platform-web",
        "gpu-d3d11", "gpu-vulkan", "gpu-metal", "gpu-gl")) {
        runtimeOnly(project(":oruto-$backend"))
    }
}

afterEvaluate {
    if (exampleApp.useExampleCommon.get()) {
        dependencies.add("api", project(":examples:common"))
    }
}

configureExampleMessages(exampleApp.i18nPackage, exampleApp.i18nClass, exampleApp.i18nBaseLocale)

val appClasspath = files(tasks.jar, configurations.runtimeClasspath)
val isMacOs = System.getProperty("os.name").lowercase().contains("mac")
val baseNativeAccessModules = listOf(
    "org.glavo.oruto.platform.macos", "org.glavo.oruto.platform.xdg", "org.glavo.oruto.platform.sdl3",
    "org.glavo.oruto.platform.win32", "org.glavo.oruto.win32.abi", "org.glavo.oruto.nativeabi",
    "org.glavo.oruto.gpu.d3d11", "org.glavo.oruto.gpu.vulkan", "org.glavo.oruto.gpu.metal", "org.glavo.oruto.gpu.gl"
)

val shadowJar = registerOrutoShadowJar(
    archiveFileName = exampleApp.archiveName,
    mainClass = exampleApp.mainClass,
    destinationDir = layout.buildDirectory.dir(providers.gradleProperty("exampleArchiveDir").orElse("libs"))
)

registerOrutoNativeImageTask(
    shadowJar = shadowJar,
    imageName = exampleApp.nativeImageName,
    description = "Compile oruto-${project.name} into a standalone native binary using GraalVM 25 (opt-in)."
)

tasks.register<JavaExec>("run") {
    group = "application"
    description = "Run this example on the best available platform backend."
    classpath = appClasspath
    mainModule.set(exampleApp.mainModule)
    mainClass.set(exampleApp.mainClass)
    jvmArgs("--illegal-native-access=deny")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        val extra = exampleApp.extraNativeAccessModules.get()
        listOf("--enable-native-access=" + (baseNativeAccessModules + extra).distinct().joinToString(","))
    })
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

val shadowJarSmoke = tasks.register<JavaExec>("shadowJarSmoke") {
    group = "verification"
    description = "Run a portable headless CPU smoke check from the executable shadow JAR."
    classpath = files(shadowJar)
    jvmArgs("--illegal-native-access=deny")
    args("--platform=headless", "--backend=cpu", "--smoke")
}

val shadowJarFile = shadowJar.flatMap { it.archiveFile }
tasks.test {
    jvmArgumentProviders.add(ExampleJarArgumentProvider("oruto.exampleJar", shadowJarFile))
}

tasks.check {
    dependsOn(smoke, shadowJarSmoke)
}
