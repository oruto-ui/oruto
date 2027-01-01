import org.gradle.api.Project
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named

/** Adds the same qualified JPMS exports to test compilation and execution, including custom smoke launches. */
fun Project.exportInternalsToTests(vararg exports: String): List<String> {
    val args = exports.map { "--add-exports=$it" }
    tasks.named<JavaCompile>("compileTestJava") { options.compilerArgs.addAll(args) }
    tasks.named<Test>("test") { jvmArgs(args) }
    return args
}

/** Tests the packaged module so that resources and classes share the same JPMS identity. */
fun Project.useModularMainJarInTests() {
    val main = extensions.getByType<SourceSetContainer>().named("main").get()
    val mainJar = files(tasks.named("jar"))
    tasks.named<Test>("test") { classpath = classpath.minus(main.output).plus(mainJar) }
}

/** Adds shared test sources and the modules required to compile them. */
private fun Project.parityTests(sources: List<String>, dependencies: List<String>) {
    val tests = extensions.getByType<SourceSetContainer>().named("test").get()
    for (module in sources) tests.java.srcDir(rootProject.file("modules/oruto-$module/src/parity/java"))
    for (module in dependencies) this.dependencies.add("testImplementation", project(":oruto-$module"))
}

/** Runs both software reference and GPU parity suites against a hardware backend. */
fun Project.useGPUParityTests() {
    parityTests(listOf("render-cpu", "render-gpu"), listOf("render-gpu", "render-cpu", "image", "font", "text", "core"))
}

/** Runs the shared widget parity suite against a theme. */
fun Project.useThemeParityTests() {
    parityTests(listOf("widgets"), listOf("widgets-editor", "render-cpu", "test"))
}
