import java.io.File
import javax.inject.Inject
import org.apache.tools.ant.types.Commandline
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/** Compiles an executable shadow JAR into a standalone GraalVM 25 native binary (opt-in). */
abstract class BuildNativeImageTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jarFile: RegularFileProperty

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

    @TaskAction
    fun build() {
        val isWindows = System.getProperty("os.name").startsWith("Windows")
        val binName = if (isWindows) "native-image.cmd" else "native-image"
        val candidates = buildList {
            explicitBinary.orNull?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
            graalHome.orNull?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin/$binName")) }
            javaHome.orNull?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin/$binName")) }
            pathEnv.orNull?.split(File.pathSeparator)?.forEach { dir ->
                add(File(dir, binName))
                if (isWindows) add(File(dir, "native-image.exe"))
            }
        }
        val binary = candidates.firstOrNull { it.isFile }
            ?: throw GradleException(
                "GraalVM 25 native-image executable not found. " +
                    "Set GRAALVM_HOME to a GraalVM 25 installation or pass -Poruto.native.binary=<path>."
            )

        val dir = outputDir.get().asFile
        dir.mkdirs()
        val cmdArgs = mutableListOf(
            "--no-fallback",
            "--enable-native-access=ALL-UNNAMED",
            "--gc=${gcMode.get()}",
            // Font catalogs and virtual output surfaces close shared arenas at runtime.
            "-H:+UnlockExperimentalVMOptions", "-H:+SharedArenaSupport"
        )
        if (isWindows && !windowsConsole.get()) {
            // Keep GraalVM's main entry point when the GUI subsystem would otherwise expect WinMain.
            cmdArgs.add("-H:NativeLinkerOption=/SUBSYSTEM:WINDOWS")
            cmdArgs.add("-H:NativeLinkerOption=/ENTRY:mainCRTStartup")
        }
        cmdArgs.add("-H:-UnlockExperimentalVMOptions")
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
            args("-jar", jarFile.get().asFile.absolutePath)
        }
    }
}
