import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/**
 * Opt-in GraalVM 25 Native Image + Android NDK cross-build task producing
 * `jniLibs/<abi>/liboruto_app.so` and `jniLibs/<abi>/liboruto_android_jni.so`.
 */
abstract class BuildAndroidNativeLibTask : DefaultTask() {
    /** Runtime classpath (application JAR and all backend modules). */
    @get:Classpath
    abstract val classpathFiles: ConfigurableFileCollection

    /** Target Android ABI (`arm64-v8a` or `x86_64`). */
    @get:Input
    abstract val abi: Property<String>

    /** Minimum Android API level (defaults to 26). */
    @get:Input
    abstract val apiLevel: Property<Int>

    /** Enables GraalVM quick-build (`-Ob`) for faster local iterations. */
    @get:Input
    abstract val quickBuild: Property<Boolean>

    /** JPMS root modules passed via `-p`/`--add-modules`; empty falls back to `-cp`. */
    @get:Input
    abstract val rootModules: ListProperty<String>

    /** Root directory containing `include/oruto_android_bridge.h` and `src/oruto_android_jni.c`. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val jniSourceDir: DirectoryProperty

    /** Destination directory under which `jniLibs/<abi>/` is written. */
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    /** GraalVM 25 installation path read at execution time. */
    @get:Internal
    abstract val graalHome: Property<String>

    /** Android NDK r27+ installation path read at execution time. */
    @get:Internal
    abstract val androidNdkHome: Property<String>

    /** Process PATH used as fallback for locating `native-image`. */
    @get:Internal
    abstract val pathEnv: Property<String>

    /** Process runner injected by Gradle. */
    @get:Inject
    abstract val execOperations: ExecOperations

    init {
        abi.convention("arm64-v8a")
        apiLevel.convention(26)
        quickBuild.convention(false)
        rootModules.convention(emptyList())
    }

    @TaskAction
    fun build() {
        val targetAbi = abi.get().trim()
        val api = apiLevel.get()
        val (graalTarget, clangTriple) = when (targetAbi) {
            "arm64-v8a" -> "linux-aarch64" to "aarch64-linux-android$api-clang"
            "x86_64" -> "linux-x86_64" to "x86_64-linux-android$api-clang"
            else -> throw GradleException("Unsupported Android ABI '$targetAbi'. Expected arm64-v8a or x86_64.")
        }

        val isWindows = System.getProperty("os.name").startsWith("Windows")
        val nativeImageName = if (isWindows) "native-image.cmd" else "native-image"
        val graalCandidates = buildList {
            graalHome.orNull?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin/$nativeImageName")) }
            pathEnv.orNull?.split(File.pathSeparator)?.forEach { dir ->
                add(File(dir, nativeImageName))
                if (isWindows) add(File(dir, "native-image.exe"))
            }
        }
        val nativeImage = graalCandidates.firstOrNull { it.isFile }
            ?: throw GradleException(
                "GraalVM 25 native-image not found. Set GRAALVM_HOME before invoking buildAndroidNativeLib."
            )

        val ndkRoot = androidNdkHome.orNull?.takeIf { it.isNotBlank() }?.let(::File)
            ?: throw GradleException(
                "ANDROID_NDK_HOME is not set. Install Android NDK r27+ and set ANDROID_NDK_HOME."
            )
        val hostTag = detectNdkHostTag(ndkRoot)
        val clangExt = if (isWindows) ".cmd" else ""
        val clang = File(ndkRoot, "toolchains/llvm/prebuilt/$hostTag/bin/$clangTriple$clangExt")
        if (!clang.isFile) {
            throw GradleException("Android NDK compiler not found at: ${clang.absolutePath}")
        }

        val jniLibDir = File(outputDir.get().asFile, "jniLibs/$targetAbi")
        jniLibDir.mkdirs()
        val appLibPrefix = File(jniLibDir, "liboruto_app").absolutePath
        val appSharedLib = File(jniLibDir, "liboruto_app.so")
        val jniSharedLib = File(jniLibDir, "liboruto_android_jni.so")
        val srcRoot = jniSourceDir.get().asFile
        val jniC = File(srcRoot, "src/oruto_android_jni.c")
        val includeDir = File(srcRoot, "include")

        val modules = rootModules.get()
        val nativeImageArgs = mutableListOf(
            "--shared",
            "--no-fallback",
            "--target=$graalTarget",
            "--initialize-at-build-time=org.glavo.oruto.text.unicode,org.glavo.oruto.font.TableTag",
            "-Dos.name=Android"
        )
        if (modules.isNotEmpty()) {
            nativeImageArgs.add("--enable-native-access=org.glavo.oruto.platform.android,org.glavo.oruto.gpu.vulkan,org.glavo.oruto.gpu.gl")
        } else {
            nativeImageArgs.add("--enable-native-access=ALL-UNNAMED")
        }
        nativeImageArgs.addAll(
            listOf(
                "-H:+UnlockExperimentalVMOptions",
                "-H:+SharedArenaSupport",
                "-H:CCompilerPath=${clang.absolutePath}",
                "-H:-UnlockExperimentalVMOptions"
            )
        )
        if (modules.isNotEmpty()) {
            nativeImageArgs.addAll(listOf("-p", classpathFiles.asPath, "--add-modules", modules.joinToString(",")))
        } else {
            nativeImageArgs.addAll(listOf("-cp", classpathFiles.asPath))
        }
        nativeImageArgs.addAll(listOf("-o", appLibPrefix))
        if (quickBuild.get()) {
            nativeImageArgs.add("-Ob")
        }

        execOperations.exec {
            executable(nativeImage.absolutePath)
            args(nativeImageArgs)
        }

        execOperations.exec {
            executable(clang.absolutePath)
            args(
                "-std=c11",
                "-shared",
                "-fPIC",
                "-Wall",
                "-Wextra",
                "-O2",
                "-I${includeDir.absolutePath}",
                jniC.absolutePath,
                appSharedLib.absolutePath,
                "-landroid",
                "-llog",
                "-Wl,-rpath,\$ORIGIN",
                "-o", jniSharedLib.absolutePath
            )
        }
    }

    private fun detectNdkHostTag(ndkRoot: File): String {
        val prebuilt = File(ndkRoot, "toolchains/llvm/prebuilt")
        val os = System.getProperty("os.name").lowercase()
        val preferred = when {
            os.startsWith("windows") -> listOf("windows-x86_64")
            os.contains("mac") -> listOf("darwin-arm64", "darwin-x86_64")
            else -> listOf("linux-x86_64")
        }
        return preferred.firstOrNull { File(prebuilt, it).isDirectory }
            ?: throw GradleException("Android NDK LLVM prebuilt toolchain not found under ${prebuilt.absolutePath}")
    }
}
