import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Embeds the browser video DOM controller JavaScript into a compile-time Java constant for Web Image. */
@CacheableTask
abstract class GenerateVideoScriptTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val scriptFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val body = scriptFile.get().asFile.readText()
            .replace("\r\n", "\n")
            .replace("export function", "function")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        val target = outputDir.file("org/glavo/oruto/platform/wasm/VideoScript.java").get().asFile
        target.parentFile.mkdirs()
        target.writeText(
            """
            package org.glavo.oruto.platform.wasm;

            /// Compile-time DOM controller for the browser bridge.
            @org.jetbrains.annotations.NotNullByDefault
            final class VideoScript {
                /// JavaScript declarations for native video slots.
                static final String SOURCE = "$body";
            }
            """.trimIndent() + "\n"
        )
    }
}
