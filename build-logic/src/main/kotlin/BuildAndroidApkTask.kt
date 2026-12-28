import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/**
 * Opt-in Android APK packaging task driving `aapt2`, `javac`, `d8`, `zipalign`, and `apksigner`
 * from `ANDROID_HOME` without coupling desktop builds to the Android Gradle Plugin.
 */
abstract class BuildAndroidApkTask : DefaultTask() {
    /** Target Android ABI (`arm64-v8a` or `x86_64`). */
    @get:Input
    abstract val abi: Property<String>

    /** Android compile SDK API level (defaults to 35). */
    @get:Input
    abstract val compileSdk: Property<Int>

    /** Output APK filename prefix (e.g. `oruto-android-demo`). */
    @get:Input
    abstract val apkBaseName: Property<String>

    /** Source root for `android/oruto-android-runtime/src/main/java`. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val runtimeSrcDir: DirectoryProperty

    /** Directory containing the demo app `AndroidManifest.xml` and `src/main/java`. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val appAndroidDir: DirectoryProperty

    /** Directory containing shared libraries under `jniLibs/<abi>/` produced by [BuildAndroidNativeLibTask]. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val nativeLibsDir: DirectoryProperty

    /** Output directory receiving the signed APK. */
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    /** Android SDK installation directory (`ANDROID_HOME`). */
    @get:Internal
    abstract val androidHome: Property<String>

    /** Process runner injected by Gradle. */
    @get:Inject
    abstract val execOperations: ExecOperations

    init {
        abi.convention("arm64-v8a")
        compileSdk.convention(35)
        apkBaseName.convention("oruto-android-demo")
    }

    @TaskAction
    fun build() {
        val sdkRoot = androidHome.orNull?.takeIf { it.isNotBlank() }?.let(::File)
            ?: throw GradleException("ANDROID_HOME is not set. Install Android SDK API ${compileSdk.get()}+ and set ANDROID_HOME.")
        val androidJar = File(sdkRoot, "platforms/android-${compileSdk.get()}/android.jar")
        if (!androidJar.isFile) {
            throw GradleException("Missing Android platform JAR: ${androidJar.absolutePath}")
        }
        val buildToolsRoot = File(sdkRoot, "build-tools")
        val buildTools = buildToolsRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.maxByOrNull { it.name }
            ?: throw GradleException("No Android build-tools found under ${buildToolsRoot.absolutePath}")

        val isWindows = System.getProperty("os.name").startsWith("Windows")
        fun tool(name: String, bat: Boolean = false): File {
            val ext = if (isWindows) (if (bat) ".bat" else ".exe") else ""
            return File(buildTools, "$name$ext").also {
                if (!it.isFile) throw GradleException("Missing Android build tool: ${it.absolutePath}")
            }
        }

        val aapt2 = tool("aapt2")
        val d8 = tool("d8", bat = true)
        val zipalign = tool("zipalign")
        val apksigner = tool("apksigner", bat = true)

        val outRoot = outputDir.get().asFile
        val workDir = File(outRoot, "work-${abi.get()}")
        workDir.deleteRecursively()
        workDir.mkdirs()

        val classesDir = File(workDir, "classes").apply { mkdirs() }
        val dexDir = File(workDir, "dex").apply { mkdirs() }
        val javaFiles = buildList {
            runtimeSrcDir.get().asFile.walkTopDown().filter { it.extension == "java" }.forEach(::add)
            File(appAndroidDir.get().asFile, "src/main/java")
                .takeIf { it.isDirectory }
                ?.walkTopDown()
                ?.filter { it.extension == "java" }
                ?.forEach(::add)
        }
        if (javaFiles.isEmpty()) {
            throw GradleException("No Android Java source files found to compile.")
        }

        execOperations.exec {
            executable("javac")
            args("--release", "11", "-cp", androidJar.absolutePath, "-d", classesDir.absolutePath)
            args(javaFiles.map { it.absolutePath })
        }

        val classFiles = classesDir.walkTopDown().filter { it.extension == "class" }.map { it.absolutePath }.toList()
        execOperations.exec {
            executable(d8.absolutePath)
            args("--min-api", "26", "--lib", androidJar.absolutePath, "--output", dexDir.absolutePath)
            args(classFiles)
        }

        val manifest = File(appAndroidDir.get().asFile, "AndroidManifest.xml")
        val baseApk = File(workDir, "base.apk")
        execOperations.exec {
            executable(aapt2.absolutePath)
            args("link", "-o", baseApk.absolutePath, "-I", androidJar.absolutePath, "--manifest", manifest.absolutePath)
        }

        val unalignedApk = File(workDir, "unaligned.apk")
        val jniAbiDir = File(nativeLibsDir.get().asFile, "jniLibs/${abi.get()}")
        packageApk(baseApk, File(dexDir, "classes.dex"), abi.get(), jniAbiDir, unalignedApk)

        val alignedApk = File(workDir, "aligned.apk")
        execOperations.exec {
            executable(zipalign.absolutePath)
            args("-f", "4", unalignedApk.absolutePath, alignedApk.absolutePath)
        }

        val debugKeystore = ensureDebugKeystore()
        val finalApk = File(outRoot, "${apkBaseName.get()}-${abi.get()}.apk")
        execOperations.exec {
            executable(apksigner.absolutePath)
            args(
                "sign",
                "--ks", debugKeystore.absolutePath,
                "--ks-pass", "pass:android",
                "--key-pass", "pass:android",
                "--ks-key-alias", "androiddebugkey",
                "--out", finalApk.absolutePath,
                alignedApk.absolutePath
            )
        }
        logger.lifecycle("Built signed Android APK: ${finalApk.absolutePath} (${finalApk.length()} bytes)")
    }

    private fun packageApk(baseApk: File, dexFile: File, targetAbi: String, jniAbiDir: File, destination: File) {
        ZipFile(baseApk).use { input ->
            ZipOutputStream(FileOutputStream(destination)).use { output ->
                for (entry in input.entries()) {
                    output.putNextEntry(ZipEntry(entry.name))
                    input.getInputStream(entry).use { it.copyTo(output) }
                    output.closeEntry()
                }
                output.putNextEntry(ZipEntry("classes.dex"))
                dexFile.inputStream().use { it.copyTo(output) }
                output.closeEntry()

                jniAbiDir.listFiles()?.filter { it.extension == "so" }?.sortedBy { it.name }?.forEach { so ->
                    output.putNextEntry(ZipEntry("lib/$targetAbi/${so.name}"))
                    so.inputStream().use { it.copyTo(output) }
                    output.closeEntry()
                }
            }
        }
    }

    private fun ensureDebugKeystore(): File {
        val keystore = File(System.getProperty("user.home"), ".android/debug.keystore")
        if (keystore.isFile) return keystore
        keystore.parentFile?.mkdirs()
        execOperations.exec {
            executable("keytool")
            args(
                "-genkeypair", "-v",
                "-keystore", keystore.absolutePath,
                "-storepass", "android",
                "-alias", "androiddebugkey",
                "-keypass", "android",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-validity", "10000",
                "-dname", "CN=Android Debug,O=Android,C=US"
            )
        }
        return keystore
    }
}
