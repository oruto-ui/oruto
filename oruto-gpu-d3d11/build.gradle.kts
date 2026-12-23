plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
    testImplementation(project(":oruto-font"))
    testImplementation(project(":oruto-text"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-platform-win32"))
}

sourceSets.test { java.srcDir(rootProject.file("oruto-render-cpu/src/parity/java")) }

val metadataTests = "cloud.oruto.gpu.d3d11/cloud.oruto.gpu.d3d11.internal=cloud.oruto.gpu.d3d11.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", metadataTests))
}

tasks.test {
    // Load classes and embedded shaders from the same named module.
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs("--add-opens", metadataTests.replace(".internal=", ".shaders="))
    jvmArgs("--add-exports", metadataTests, "--enable-native-access=cloud.oruto.gpu.d3d11,cloud.oruto.platform.win32")
}

val source = rootProject.layout.projectDirectory.file("shaders/oruto_ui.slang")
val portable = layout.projectDirectory.file("src/main/resources/cloud/oruto/gpu/d3d11/shaders/oruto_ui.hlsl")
val compiler = providers.environmentVariable("PATH").getOrElse("").split(File.pathSeparator)
    .flatMap { listOf(File(it, "slangc"), File(it, "slangc.exe")) }.firstOrNull { it.isFile }
val stages = listOf("sdf_box", "sdf_shadow", "sparse_strip", "image_quad", "glyph_quad", "layer_composite", "kawase_blur")
val shaders = stages.flatMap { name ->
    listOf("vs" to "vertex", "ps" to "fragment").map { (prefix, stage) ->
        val entry = "${prefix}_$name"
        val output = layout.buildDirectory.file("shaders/$entry.hlsl")
        tasks.register<Exec>("compileShader_$entry") {
            enabled = compiler != null
            inputs.file(source)
            outputs.file(output)
            if (compiler != null) {
                inputs.file(compiler)
                commandLine(compiler, source.asFile, "-target", "hlsl", "-profile", "sm_5_0",
                    "-entry", entry, "-stage", stage, "-o", output.get().asFile)
            }
        }
    }
}

tasks.register("compileShaders") {
    group = "build"
    description = "Validate each Slang entry and refresh the combined SM 5.0 source."
    dependsOn(shaders)
    val available = compiler != null
    val input = source.asFile
    val output = portable.asFile
    doLast {
        // The common subset is itself valid multi-entry HLSL. Preserve entry names and register bindings.
        if (available) output.writeBytes(input.readBytes())
        else logger.lifecycle("Skipping shader regeneration: slangc is not on PATH.")
    }
}

tasks.check {
    val input = source.asFile
    val output = portable.asFile
    inputs.files(input, output)
    doLast {
        check(input.readBytes().contentEquals(output.readBytes())) {
            "Shader resources differ. Run :oruto-gpu-d3d11:compileShaders with slangc installed."
        }
    }
}
