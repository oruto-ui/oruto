import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.register
import org.gradle.process.CommandLineArgumentProvider

plugins {
    id("oruto.java-library")
}

/// Configures the module, entry class, i18n bundle, and shadow JAR name for a runnable Oruto example.
interface ExampleAppExtension {
    /// JPMS module name containing the application entry point.
    val mainModule: Property<String>

    /// Fully qualified class name declaring `main(String[])`.
    val mainClass: Property<String>

    /// Generated message bundle package (defaults to the package of `mainClass`).
    val i18nPackage: Property<String>

    /// Generated message bundle class name (required when `src/main/i18n` is present).
    val i18nClass: Property<String>

    /// Base locale tag validated strictly against sibling catalogs.
    val i18nBaseLocale: Property<String>

    /// File name of the executable shadow JAR produced under `build/libs`.
    val archiveName: Property<String>
}

val exampleApp = extensions.create<ExampleAppExtension>("exampleApp")
exampleApp.i18nPackage.convention(exampleApp.mainClass.map { it.substringBeforeLast('.') })
exampleApp.i18nBaseLocale.convention("en")
exampleApp.archiveName.convention("${project.name}-all.jar")

val i18nCompiler = configurations.create("i18nCompiler") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    i18nCompiler(project(":oruto-i18n"))
    implementation(project(":examples:example-common"))
    for (module in listOf("i18n", "core", "widgets", "image", "text", "font", "spi", "render-cpu", "render-gpu", "scene", "base")) {
        implementation(project(":oruto-$module"))
    }
    for (backend in listOf("platform-macos", "platform-xdg", "platform-win32", "platform-web",
        "gpu-d3d11", "gpu-vulkan", "gpu-metal")) {
        runtimeOnly(project(":oruto-$backend"))
    }
}

val i18nDir = layout.projectDirectory.dir("src/main/i18n")
if (i18nDir.asFile.isDirectory) {
    val generateI18n = tasks.register<GenerateI18nTask>("generateI18n") {
        catalogs.set(i18nDir)
        destination.set(layout.buildDirectory.dir("generated/sources/i18n/main"))
        compiler.from(i18nCompiler)
        launcher.set(javaToolchains.launcherFor(java.toolchain))
        packageName.set(exampleApp.i18nPackage)
        className.set(exampleApp.i18nClass)
        baseLocale.set(exampleApp.i18nBaseLocale)
        strict.set(true)
    }
    sourceSets.main {
        java.srcDir(generateI18n)
    }
}

val appClasspath = files(tasks.jar, configurations.runtimeClasspath)
val isMacOs = System.getProperty("os.name").lowercase().contains("mac")
val nativeAccessArg = "--enable-native-access=cloud.oruto.platform.macos,cloud.oruto.platform.xdg," +
    "cloud.oruto.platform.win32,cloud.oruto.gpu.d3d11,cloud.oruto.gpu.vulkan,cloud.oruto.gpu.metal"

val shadowJar = tasks.register<ShadowJar>("shadowJar") {
    group = "distribution"
    description = "Package this example and all runtime backends into an executable shadow JAR."
    archiveFileName.set(exampleApp.archiveName)
    destinationDirectory.set(layout.buildDirectory.dir(providers.gradleProperty("exampleArchiveDir").orElse("libs")))
    from(sourceSets.main.get().output)
    configurations.add(project.configurations.runtimeClasspath)
    exclude("module-info.class", "META-INF/versions/**/module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()
}

afterEvaluate {
    shadowJar.configure {
        manifest.attributes(
            "Main-Class" to exampleApp.mainClass.get(),
            "Enable-Native-Access" to "ALL-UNNAMED"
        )
    }
}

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

val shadowJarSmoke = tasks.register<JavaExec>("shadowJarSmoke") {
    group = "verification"
    description = "Run a portable headless CPU smoke check from the executable shadow JAR."
    classpath = files(shadowJar)
    mainClass.set(exampleApp.mainClass)
    jvmArgs("--illegal-native-access=deny", "--enable-native-access=ALL-UNNAMED")
    args("--platform=headless", "--backend=cpu", "--smoke")
}

val shadowJarFile = shadowJar.flatMap { it.archiveFile }
tasks.test {
    jvmArgumentProviders.add(ExampleJarArgumentProvider(shadowJarFile))
}

/// Configuration-cache-safe provider exposing the packaged shadow JAR path as `-Doruto.exampleJar`.
class ExampleJarArgumentProvider(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val jarFile: Provider<RegularFile>
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> =
        listOf("-Doruto.exampleJar=${jarFile.get().asFile.absolutePath}")
}

tasks.check {
    dependsOn(smoke, shadowJarSmoke)
}
