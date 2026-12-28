import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/**
 * Opt-in Android emulator/device smoke test installing the built APK, exercising launch,
 * background/foreground surface recreation, and Back navigation via `adb`.
 */
abstract class AndroidEmulatorSmokeTask : DefaultTask() {
    /** Signed APK file to install and launch. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkFile: RegularFileProperty

    /** Android application package name. */
    @get:Input
    abstract val packageName: Property<String>

    /** Fully qualified launch Activity class name. */
    @get:Input
    abstract val activityClass: Property<String>

    /** Android SDK installation directory (`ANDROID_HOME`). */
    @get:Internal
    abstract val androidHome: Property<String>

    /** Process PATH used to locate `adb` when `ANDROID_HOME` is unset. */
    @get:Internal
    abstract val pathEnv: Property<String>

    /** Process runner injected by Gradle. */
    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun verify() {
        val isWindows = System.getProperty("os.name").startsWith("Windows")
        val adbName = if (isWindows) "adb.exe" else "adb"
        val adb = buildList {
            androidHome.orNull?.takeIf { it.isNotBlank() }?.let { add(File(it, "platform-tools/$adbName")) }
            pathEnv.orNull?.split(File.pathSeparator)?.forEach { add(File(it, adbName)) }
        }.firstOrNull { it.isFile }
            ?: throw GradleException("adb not found. Set ANDROID_HOME or add platform-tools to PATH.")

        val apk = apkFile.get().asFile
        if (!apk.isFile) {
            throw GradleException("APK not found at ${apk.absolutePath}. Run buildAndroidApk first.")
        }

        val devicesOut = runCapture(adb, "devices")
        if (devicesOut.lines().none { it.endsWith("\tdevice") }) {
            throw GradleException("No online Android emulator or device attached to adb.")
        }

        val pkg = packageName.get()
        val component = "$pkg/${activityClass.get()}"
        execOperations.exec { executable(adb.absolutePath); args("install", "-r", apk.absolutePath) }
        execOperations.exec { executable(adb.absolutePath); args("logcat", "-c") }
        execOperations.exec { executable(adb.absolutePath); args("shell", "am", "start", "-W", "-n", component) }
        Thread.sleep(1_500L)

        // Simulate backgrounding (surfaceDestroyed) and returning (surfaceCreated, generation increment).
        execOperations.exec { executable(adb.absolutePath); args("shell", "input", "keyevent", "KEYCODE_HOME") }
        Thread.sleep(1_000L)
        execOperations.exec { executable(adb.absolutePath); args("shell", "am", "start", "-W", "-n", component) }
        Thread.sleep(1_000L)

        // Exercise Back navigation and capture diagnostics.
        execOperations.exec { executable(adb.absolutePath); args("shell", "input", "keyevent", "KEYCODE_BACK") }
        Thread.sleep(500L)

        val logcat = runCapture(adb, "logcat", "-d", "-s", "OrutoAndroid", "OrutoAndroidJni", "AndroidRuntime:E")
        if (logcat.contains("FATAL EXCEPTION") || logcat.contains("SIGSEGV")) {
            throw GradleException("Android emulator smoke detected crash:\n$logcat")
        }

        val memInfo = runCapture(adb, "shell", "dumpsys", "meminfo", pkg)
        logger.lifecycle("Android emulator smoke passed. APK=${apk.length()} bytes\n${memInfo.lines().take(20).joinToString("\n")}")
    }

    private fun runCapture(adb: File, vararg args: String): String {
        val out = ByteArrayOutputStream()
        execOperations.exec {
            executable(adb.absolutePath)
            args(args.toList())
            standardOutput = out
        }
        return out.toString(Charsets.UTF_8)
    }
}
