import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import javax.inject.Inject

/** Generates one statically typed Java bundle per source directory. */
@CacheableTask
abstract class GenerateI18nTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val catalogs: DirectoryProperty
    @get:Input abstract val baseLocale: Property<String>
    @get:Input abstract val packageName: Property<String>
    @get:Input abstract val className: Property<String>
    @get:Input abstract val strict: Property<Boolean>
    @get:Classpath abstract val compiler: ConfigurableFileCollection
    @get:Nested abstract val launcher: Property<JavaLauncher>
    @get:OutputDirectory abstract val destination: DirectoryProperty
    @get:Inject abstract val exec: ExecOperations

    @TaskAction
    fun generate() {
        val output = destination.get().asFile
        exec.javaexec {
            executable = launcher.get().executablePath.asFile.absolutePath
            classpath(compiler)
            mainClass.set("org.glavo.oruto.i18n.compiler.I18nCompilerMain")
            args(catalogs.get().asFile, output, baseLocale.get(), packageName.get(), className.get(), strict.get())
        }
        val generated = output.resolve(packageName.get().replace('.', '/')).resolve(className.get() + ".java")
        output.walkTopDown().filter { it.isFile && it.extension == "java" && it != generated }.forEach { it.delete() }
    }
}
