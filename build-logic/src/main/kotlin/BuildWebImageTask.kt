import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import org.apache.tools.ant.types.Commandline
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/** Compiles a Java entry point into a JavaScript launcher and its WasmGC module. */
abstract class BuildWebImageTask : DefaultTask() {
    /** Application classes, resources and runtime dependencies. */
    @get:Classpath abstract val classpath: ConfigurableFileCollection
    /** Fully qualified Java main class. */
    @get:Input abstract val mainClass: Property<String>
    /** File name without the .js or .js.wasm suffix. */
    @get:Input abstract val imageName: Property<String>
    /** Directory reserved for the two deployable files. */
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    /** Additional native-image options before the application classpath. */
    @get:Input abstract val extraArgs: ListProperty<String>
    /** Oracle GraalVM installation with Web Image support. */
    @get:Optional @get:Input abstract val graalHome: Property<String>
    /** Directory containing Binaryen's wasm-as, if absent from PATH. */
    @get:Optional @get:Input abstract val binaryenBin: Property<String>
    /** Search path inherited by the image builder. */
    @get:Input abstract val pathEnv: Property<String>
    /** Process runner for the selected GraalVM installation. */
    @get:Inject abstract val execOperations: ExecOperations
    /** Publishes the runtime files without intermediate WAT output. */
    @get:Inject abstract val fileOperations: FileSystemOperations

    init {
        val providers = project.providers
        extraArgs.addAll(
            providers.gradleProperty("oruto.wasm.args")
                .orElse(providers.gradleProperty("oruto.native.args"))
                .map { Commandline.translateCommandline(it).toList() }
                .orElse(emptyList())
        )
        graalHome.convention(providers.gradleProperty("oruto.wasm.graalHome")
            .orElse(providers.environmentVariable("GRAALVM_HOME")))
        binaryenBin.convention(providers.gradleProperty("oruto.wasm.binaryenBin"))
        pathEnv.convention(providers.environmentVariable("PATH").orElse(""))
    }

    /** Builds in task-local scratch space so compiler diagnostics stay out of the distribution. */
    @TaskAction
    fun build() {
        val windows = System.getProperty("os.name").startsWith("Windows")
        val home = graalHome.orNull?.let(::File)
        val tool = if (windows) "bin/native-image.cmd" else "bin/native-image"
        if (home == null || !home.resolve(tool).isFile || !home.resolve("lib/svm/tools/svm-wasm").isDirectory) {
            throw GradleException("Set GRAALVM_HOME or -Poruto.wasm.graalHome to Oracle GraalVM with Web Image support.")
        }
        val path = listOfNotNull(binaryenBin.orNull, pathEnv.get()).joinToString(File.pathSeparator)
        val assembler = if (windows) "wasm-as.exe" else "wasm-as"
        if (path.split(File.pathSeparator).none { File(it, assembler).isFile }) {
            throw GradleException("Add Binaryen's wasm-as to PATH or set -Poruto.wasm.binaryenBin to its directory.")
        }

        val name = imageName.get()
        val scratch = temporaryDir.resolve("image")
        fileOperations.delete { delete(scratch) }
        scratch.mkdirs()
        val modules = if (windows) windowsBuilderModules(home) else null
        execOperations.exec {
            executable(home.resolve(tool).absolutePath)
            workingDir(scratch)
            val pathKey = environment.keys.firstOrNull { it.equals("PATH", ignoreCase = windows) } ?: "PATH"
            environment(pathKey, path)
            val options = extraArgs.get()
            args("--tool:svm-wasm")
            if (options.none { it.startsWith("-O") }) args("-Ob")
            if (modules != null) args("-J--limit-modules=$modules")
            args(options)
            args("-cp", classpath.asPath, "-o", name, mainClass.get())
        }
        val launcher = scratch.resolve("$name.js")
        val wasm = scratch.resolve("$name.js.wasm")
        if (!launcher.isFile || !wasm.isFile) {
            throw GradleException("Web Image did not produce $launcher and $wasm.")
        }
        fileOperations.sync {
            from(launcher, wasm)
            into(outputDir)
        }
    }

    /** Excludes the Windows provider that requires JNI registration unavailable in Web Image. */
    private fun windowsBuilderModules(home: File): String {
        val svm = home.resolve("lib/svm")
        val modulePath = listOf(svm.resolve("builder"), svm.resolve("tools/svm-wasm/builder"))
        val output = ByteArrayOutputStream()
        execOperations.exec {
            executable(home.resolve("bin/java.exe").absolutePath)
            args("--module-path", modulePath.joinToString(File.pathSeparator), "--list-modules")
            standardOutput = output
        }
        return output.toString(Charsets.UTF_8).lineSequence()
            .map { it.substringBefore(' ').substringBefore('@') }
            .filter { it.isNotEmpty() && it != "jdk.crypto.mscapi" }
            .joinToString(",")
    }
}
