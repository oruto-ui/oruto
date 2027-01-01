import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Provider
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register

/** Generates strictly checked messages when an example has localized catalogs. */
fun Project.configureExampleMessages(
    packageName: Provider<String>,
    className: Provider<String>,
    baseLocale: Provider<String> = providers.provider { "en" }
) {
    val directory = layout.projectDirectory.dir("src/main/i18n")
    if (!directory.asFile.isDirectory) return

    val compilerPath = configurations.create("i18nCompiler") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }
    dependencies.add(compilerPath.name, project(":oruto-i18n"))
    val java = extensions.getByType<JavaPluginExtension>()
    val tool = extensions.getByType<JavaToolchainService>().launcherFor(java.toolchain)
    val generate = tasks.register<GenerateI18nTask>("generateI18n") {
        catalogs.set(directory)
        destination.set(layout.buildDirectory.dir("generated/sources/i18n/main"))
        compiler.from(compilerPath)
        launcher.set(tool)
        this.packageName.set(packageName)
        this.className.set(className)
        this.baseLocale.set(baseLocale)
        strict.set(true)
    }
    java.sourceSets.named("main") { this.java.srcDir(generate) }
}
