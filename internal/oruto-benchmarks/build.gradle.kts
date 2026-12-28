import org.gradle.api.provider.Provider
import org.gradle.process.CommandLineArgumentProvider

plugins {
    java
}

group = "org.glavo.oruto"
version = "0.1.0-SNAPSHOT"

java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-serial,-processing,-exports"))
}

tasks.processResources {
    from(rootProject.file("modules/oruto-font/src/test/resources/org/glavo/oruto/font/tests/slice.ttf"))
}

dependencies {
    implementation(project(":oruto-core"))
    implementation(project(":oruto-widgets"))
    implementation(project(":oruto-3d"))
    implementation(project(":oruto-charts"))
    implementation(project(":oruto-render-cpu"))
    implementation(libs.jmh.core)
    annotationProcessor(libs.jmh.annprocess)
    compileOnly(libs.jetbrains.annotations)
}

/** Configuration-cache-safe provider splitting optional `-PjmhArgs` while ignoring blank inputs. */
class JmhArgumentProvider(private val raw: Provider<String>) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> {
        val trimmed = raw.get().trim()
        return if (trimmed.isEmpty()) emptyList() else trimmed.split(Regex("\\s+"))
    }
}

tasks.register<JavaExec>("runBenchmarks") {
    group = "benchmark"
    description = "Runs CPU renderer benchmarks with optional -PjmhArgs."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("org.openjdk.jmh.Main")
    jvmArgs("--illegal-native-access=deny")
    argumentProviders.add(JmhArgumentProvider(providers.gradleProperty("jmhArgs").orElse("-wi 1 -i 1 -f 1")))
}
