import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import org.gradle.process.CommandLineArgumentProvider

/** Supplies the executable JAR to tests through the example's existing system property. */
class ExampleJarArgumentProvider(
    @get:Input val propertyName: String,
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val jarFile: Provider<RegularFile>
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> =
        listOf("-D$propertyName=${jarFile.get().asFile.absolutePath}")
}

/** Registers the standard executable Shadow JAR task merging JPMS service descriptors. */
fun Project.registerOrutoShadowJar(
    archiveFileName: Provider<String>,
    mainClass: Provider<String>,
    destinationDir: Provider<org.gradle.api.file.Directory>,
    extraConfigurations: List<Configuration> = emptyList(),
    description: String = "Package this application and its runtime backends into an executable shadow JAR."
): TaskProvider<ShadowJar> {
    val sourceSets = extensions.getByType(SourceSetContainer::class.java)
    val runtimeClasspath = configurations.named("runtimeClasspath")
    return tasks.register<ShadowJar>("shadowJar") {
        group = "distribution"
        this.description = description
        this.archiveFileName.set(archiveFileName)
        destinationDirectory.set(destinationDir)
        from(sourceSets.named("main").map { it.output })
        configurations.add(runtimeClasspath.get())
        for (extra in extraConfigurations) {
            configurations.add(extra)
        }
        exclude("module-info.class", "META-INF/versions/**/module-info.class")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
        mergeServiceFiles()
        inputs.property("mainClass", mainClass)
        doFirst {
            manifest.attributes(
                mapOf(
                    "Main-Class" to mainClass.get(),
                    "Enable-Native-Access" to "ALL-UNNAMED"
                )
            )
        }
    }
}

/** Registers the opt-in GraalVM 25 native-image build task backed by the given Shadow JAR. */
fun Project.registerOrutoNativeImageTask(
    shadowJar: TaskProvider<ShadowJar>,
    imageName: Provider<String>,
    description: String,
    windowsConsole: Provider<Boolean> = providers.provider { false }
): TaskProvider<BuildNativeImageTask> = tasks.register<BuildNativeImageTask>("buildNativeImage") {
    group = "distribution"
    this.description = description
    dependsOn(shadowJar)
    jarFile.set(shadowJar.flatMap { it.archiveFile })
    outputDir.set(layout.buildDirectory.dir("native"))
    this.imageName.set(imageName)
    this.windowsConsole.set(windowsConsole)
    quickBuild.set(providers.gradleProperty("oruto.native.quick").map { it.toBoolean() }.orElse(false))
    gcMode.set(providers.gradleProperty("oruto.native.gc").orElse("serial"))
    threadCount.set(providers.gradleProperty("oruto.native.threads"))
    explicitBinary.set(providers.gradleProperty("oruto.native.binary"))
    graalHome.set(providers.environmentVariable("GRAALVM_HOME"))
    javaHome.set(providers.environmentVariable("JAVA_HOME"))
    pathEnv.set(providers.environmentVariable("PATH"))
}
