import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import java.io.OutputStream

plugins {
    id("oruto.java-library")
}

description = "Terminal themes, widget skins, and interactive showcase bridging oruto-tui and oruto-widgets"

// The native provider depends on oruto-tui and is only needed by the showcase.
val demoNative = configurations.create("demoNative") {
    isCanBeConsumed = false
    isTransitive = false
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
}

dependencies {
    api(project(":oruto-tui"))
    api(project(":oruto-widgets"))
    demoNative(project(":oruto-tui-native"))
    demoNative(project(":oruto-win32-abi"))
    testImplementation(project(":oruto-charts"))
}

val demoClass = "org.glavo.oruto.tui.demo.TuiShowcaseMain"

tasks.register<JavaExec>("runTuiDemo") {
    group = "application"
    description = "Run the interactive Oruto terminal UI showcase."
    classpath(tasks.jar, configurations.runtimeClasspath, demoNative)
    mainModule.set("org.glavo.oruto.tui.widgets")
    mainClass.set(demoClass)
    jvmArgs("--illegal-native-access=deny", "--enable-native-access=org.glavo.oruto.tui.nativeio")
    standardInput = System.`in`
}

val shadowJar = tasks.register<ShadowJar>("shadowJar") {
    group = "distribution"
    description = "Package the interactive terminal showcase and native terminal provider."
    archiveFileName.set("oruto-tui-all.jar")
    from(sourceSets.main.get().output)
    configurations.add(project.configurations.runtimeClasspath)
    configurations.add(demoNative)
    exclude("module-info.class", "META-INF/versions/**/module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()
    manifest.attributes("Main-Class" to demoClass, "Enable-Native-Access" to "ALL-UNNAMED")
}

val shadowJarSmoke = tasks.register<JavaExec>("shadowJarSmoke") {
    group = "verification"
    description = "Render the packaged terminal showcase once and exit on end of input."
    classpath(shadowJar)
    jvmArgs("--illegal-native-access=deny")
    // JavaExec supplies empty input by default. Keep ANSI output out of the build log.
    doFirst { standardOutput = OutputStream.nullOutputStream() }
}

tasks.check { dependsOn(shadowJarSmoke) }
