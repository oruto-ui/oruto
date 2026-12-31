import java.io.File
import javax.inject.Inject
import org.apache.tools.ant.types.Commandline
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/** Compiles an executable shadow JAR or modular entry point into a standalone GraalVM 25 native binary (opt-in). */
abstract class BuildNativeImageTask : DefaultTask() {
    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jarFile: RegularFileProperty

    @get:Optional
    @get:Classpath
    abstract val modulePath: ConfigurableFileCollection

    @get:Optional
    @get:Input
    abstract val mainModule: Property<String>

    @get:Optional
    @get:Input
    abstract val mainClass: Property<String>

    @get:Input
    abstract val enableAllUnnamedNativeAccess: Property<Boolean>

    @get:Input
    abstract val sharedArenaSupport: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Input
    abstract val imageName: Property<String>

    @get:Input
    abstract val quickBuild: Property<Boolean>

    /** Whether Windows should attach or allocate a console at startup. */
    @get:Input
    abstract val windowsConsole: Property<Boolean>

    /** Additional native-image options after the task defaults and before the input JAR. */
    @get:Input
    abstract val extraArgs: ListProperty<String>

    init {
        windowsConsole.convention(true)
        enableAllUnnamedNativeAccess.convention(true)
        sharedArenaSupport.convention(true)
        extraArgs.convention(
            project.providers.gradleProperty("oruto.native.args")
                .map { Commandline.translateCommandline(it).toList() }
                .orElse(emptyList())
        )
    }

    @get:Input
    abstract val gcMode: Property<String>

    @get:Optional
    @get:Input
    abstract val threadCount: Property<String>

    @get:Optional
    @get:Input
    abstract val explicitBinary: Property<String>

    @get:Internal
    abstract val graalHome: Property<String>

    @get:Internal
    abstract val javaHome: Property<String>

    @get:Internal
    abstract val pathEnv: Property<String>

    @get:Inject
    abstract val execOperations: ExecOperations

    companion object {
        /** Locates the GraalVM 25 `native-image` binary from explicit path, environment homes, or `PATH`. */
        fun findBinary(explicit: String?, graalHome: String?, javaHome: String?, pathEnv: String?): File? {
            val isWindows = System.getProperty("os.name").startsWith("Windows")
            val binName = if (isWindows) "native-image.cmd" else "native-image"
            val candidates = buildList {
                explicit?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
                graalHome?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin/$binName")) }
                javaHome?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin/$binName")) }
                pathEnv?.split(File.pathSeparator)?.forEach { dir ->
                    add(File(dir, binName))
                    if (isWindows) add(File(dir, "native-image.exe"))
                }
            }
            return candidates.firstOrNull { it.isFile }
        }
    }

    @TaskAction
    fun build() {
        val isWindows = System.getProperty("os.name").startsWith("Windows")
        val binary = findBinary(explicitBinary.orNull, graalHome.orNull, javaHome.orNull, pathEnv.orNull)
            ?: throw GradleException(
                "GraalVM 25 native-image executable not found. " +
                    "Set GRAALVM_HOME to a GraalVM 25 installation or pass -Poruto.native.binary=<path>."
            )

        val dir = outputDir.get().asFile
        dir.mkdirs()
        val cmdArgs = mutableListOf("--no-fallback")
        if (enableAllUnnamedNativeAccess.get()) {
            cmdArgs.add("--enable-native-access=ALL-UNNAMED")
        }
        cmdArgs.add("--gc=${gcMode.get()}")
        if (sharedArenaSupport.get() || (isWindows && !windowsConsole.get())) {
            cmdArgs.add("-H:+UnlockExperimentalVMOptions")
            if (sharedArenaSupport.get()) {
                // Font catalogs and virtual output surfaces close shared arenas at runtime.
                cmdArgs.add("-H:+SharedArenaSupport")
            }
            if (isWindows && !windowsConsole.get()) {
                // Keep GraalVM's main entry point when the GUI subsystem would otherwise expect WinMain.
                cmdArgs.add("-H:NativeLinkerOption=/SUBSYSTEM:WINDOWS")
                cmdArgs.add("-H:NativeLinkerOption=/ENTRY:mainCRTStartup")
            }
            cmdArgs.add("-H:-UnlockExperimentalVMOptions")
        }
        cmdArgs.add("-o")
        cmdArgs.add(File(dir, imageName.get()).absolutePath)
        if (quickBuild.get()) {
            cmdArgs.add("-Ob")
        }
        threadCount.orNull?.takeIf { it.isNotBlank() }?.let { n ->
            cmdArgs.add("--parallelism=$n")
            cmdArgs.add("-J-XX:ActiveProcessorCount=$n")
        }
        execOperations.exec {
            executable(binary.absolutePath)
            args(cmdArgs)
            args(extraArgs.get())
            if (jarFile.isPresent) {
                args("-jar", jarFile.get().asFile.absolutePath)
            } else {
                args("--module-path", modulePath.asPath)
                args("-m", "${mainModule.get()}/${mainClass.get()}")
            }
        }
    }
}
