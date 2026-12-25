plugins {
    id("oruto.example-app")
}

exampleApp {
    mainModule.set("cloud.oruto.example.chat")
    mainClass.set("cloud.oruto.example.chat.ChatAppMain")
    i18nClass.set("ChatMessages")
}

// Opt-in GraalVM 25 native-image build (never wired into check/build).
tasks.register<Exec>("buildNativeImage") {
    group = "distribution"
    description = "Compile oruto-chat into a standalone native binary using GraalVM 25 (opt-in)."
    val shadowJar = tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar")
    dependsOn(shadowJar)

    val jarFile = shadowJar.flatMap { it.archiveFile }
    val outDir = layout.buildDirectory.dir("native")
    val quickBuild = providers.gradleProperty("oruto.native.quick").map { it.toBoolean() }.orElse(false)
    val threadCount = providers.gradleProperty("oruto.native.threads")
    val gcMode = providers.gradleProperty("oruto.native.gc").orElse("serial")
    val explicitBinary = providers.gradleProperty("oruto.native.binary")
    val graalHome = providers.environmentVariable("GRAALVM_HOME")
    val javaHome = providers.environmentVariable("JAVA_HOME")
    val pathEnv = providers.environmentVariable("PATH")
    val isWindows = System.getProperty("os.name").startsWith("Windows")

    inputs.file(jarFile)
    outputs.dir(outDir)

    doFirst {
        val candidates = buildList {
            explicitBinary.orNull?.let { add(File(it)) }
            val binName = if (isWindows) "native-image.cmd" else "native-image"
            graalHome.orNull?.let { add(File(it, "bin/$binName")) }
            javaHome.orNull?.let { add(File(it, "bin/$binName")) }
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

        val dir = outDir.get().asFile
        dir.mkdirs()
        executable(binary.absolutePath)
        val cmdArgs = mutableListOf(
            "--no-fallback",
            "--enable-native-access=ALL-UNNAMED",
            "--gc=${gcMode.get()}",
            "-H:Name=oruto-chat",
            "-H:Path=${dir.absolutePath}",
            "-jar", jarFile.get().asFile.absolutePath
        )
        if (quickBuild.get()) {
            cmdArgs.add("-Ob")
        }
        threadCount.orNull?.let { n ->
            cmdArgs.add("--parallelism=$n")
            cmdArgs.add("-J-XX:ActiveProcessorCount=$n")
        }
        args(cmdArgs)
    }
}

