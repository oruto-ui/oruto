import java.io.File

/** Shared GraalVM 25 `native-image` binary discovery for desktop, Android, and Web Image tasks. */
object GraalVMTooling {
    /** Returns whether the current build host is Windows. */
    fun isWindows(): Boolean = System.getProperty("os.name").startsWith("Windows")

    /** Returns the platform `native-image` launcher filename (`native-image.cmd` on Windows). */
    fun nativeImageName(windows: Boolean = isWindows()): String =
        if (windows) "native-image.cmd" else "native-image"

    /** Locates `native-image` from an explicit binary path, `GRAALVM_HOME`, `JAVA_HOME`, or `PATH`. */
    fun findNativeImage(
        explicit: String? = null,
        graalHome: String? = null,
        javaHome: String? = null,
        pathEnv: String? = null,
        windows: Boolean = isWindows()
    ): File? {
        val binName = nativeImageName(windows)
        val candidates = buildList {
            explicit?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
            graalHome?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin/$binName")) }
            javaHome?.takeIf { it.isNotBlank() }?.let { add(File(it, "bin/$binName")) }
            pathEnv?.split(File.pathSeparator)?.forEach { dir ->
                if (dir.isNotBlank()) {
                    add(File(dir, binName))
                    if (windows) add(File(dir, "native-image.exe"))
                }
            }
        }
        return candidates.firstOrNull { it.isFile }
    }
}
