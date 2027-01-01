import java.io.OutputStream

plugins {
    id("oruto.java-library")
}

description = "Interactive runnable showcase demonstrating Oruto's terminal UI backend"

// The native provider depends on oruto-tui and is only needed by the showcase.
val demoNative = configurations.create("demoNative") {
    isCanBeConsumed = false
    isTransitive = false
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
}

dependencies {
    api(project(":oruto-tui-widgets"))
    demoNative(project(":oruto-tui-native"))
    demoNative(project(":oruto-win32-abi"))
    demoNative(project(":oruto-native-abi"))
}

val demoClass = "org.glavo.oruto.example.tui.TUIShowcaseMain"

tasks.register<JavaExec>("runTuiDemo") {
    group = "application"
    description = "Run the interactive Oruto terminal UI showcase."
    classpath(tasks.jar, configurations.runtimeClasspath, demoNative)
    mainModule.set("org.glavo.oruto.example.tui")
    mainClass.set(demoClass)
    jvmArgs("--illegal-native-access=deny", "--enable-native-access=org.glavo.oruto.tui.nativeio,org.glavo.oruto.nativeabi")
    standardInput = System.`in`
}

val shadowJar = registerOrutoShadowJar(
    archiveFileName = providers.provider { "oruto-tui-all.jar" },
    mainClass = providers.provider { demoClass },
    destinationDir = layout.buildDirectory.dir("libs"),
    extraConfigurations = listOf(demoNative),
    description = "Package the interactive terminal showcase and native terminal provider."
)

val shadowJarSmoke = tasks.register<JavaExec>("shadowJarSmoke") {
    group = "verification"
    description = "Render the packaged terminal showcase once and exit on end of input."
    classpath(shadowJar)
    jvmArgs("--illegal-native-access=deny")
    // JavaExec supplies empty input by default. Keep ANSI output out of the build log.
    doFirst { standardOutput = OutputStream.nullOutputStream() }
}

tasks.check { dependsOn(shadowJarSmoke) }
