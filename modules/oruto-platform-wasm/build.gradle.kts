plugins {
    id("oruto.java-library")
}

val videoScriptAsset = configurations.create("videoScriptAsset") {
    isCanBeConsumed = false
}

dependencies {
    api(project(":oruto-spi"))
    implementation(project(":oruto-gpu-web"))
    compileOnly(libs.webimage.preview)
    testImplementation(project(":oruto-render-cpu"))
    videoScriptAsset(project(path = ":oruto-platform-web", configuration = "videoScriptAsset"))
}

val internalAccess = "--add-exports=org.glavo.oruto.platform.wasm/org.glavo.oruto.platform.wasm.internal=org.glavo.oruto.platform.wasm.tests"
tasks.compileTestJava { options.compilerArgs.add(internalAccess) }
tasks.test { jvmArgs(internalAccess) }

// Embed the same DOM controller in Web Image without a runtime import or dynamic evaluation.
val generateVideoScript = tasks.register("generateVideoScript") {
    val scriptFile = videoScriptAsset.elements.map { it.single().asFile }
    val output = layout.buildDirectory.dir("generated/sources/video")
    inputs.file(scriptFile)
    outputs.dir(output)
    doLast {
        val body = scriptFile.get().readText().replace("\r\n", "\n").replace("export function", "function")
            .replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        val file = output.get().file("org/glavo/oruto/platform/wasm/VideoScript.java").asFile
        file.parentFile.mkdirs()
        file.writeText("""
            package org.glavo.oruto.platform.wasm;

            /// Compile-time DOM controller for the browser bridge.
            @org.jetbrains.annotations.NotNullByDefault
            final class VideoScript {
                /// JavaScript declarations for native video slots.
                static final String SOURCE = "$body";
            }
        """.trimIndent() + "\n")
    }
}
sourceSets.main { java.srcDir(generateVideoScript) }
