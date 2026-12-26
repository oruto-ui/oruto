import org.gradle.api.file.RegularFile
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/** Shares the gallery font with shaping and GPU parity tests independently of their working directory. */
class MongolianFontArgumentProvider(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val font: RegularFile
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("-Doruto.mongolianFont=${font.asFile.absolutePath}")
}
