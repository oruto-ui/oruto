import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/** Shares the common Mongolian test font with shaping and GPU parity tests independently of their working directory. */
abstract class MongolianFontArgumentProvider : CommandLineArgumentProvider {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val font: RegularFileProperty

    override fun asArguments() = listOf("-Doruto.mongolianFont=${font.get().asFile.absolutePath}")
}
