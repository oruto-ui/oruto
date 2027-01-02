import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test

plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-render-cpu"))
}

// Opt-in Vector API SIMD module: keep incubator flags strictly scoped to this module only.
val incubatorArgs = listOf("--add-modules", "jdk.incubator.vector")

tasks.named<JavaCompile>("compileJava") {
    options.compilerArgs.addAll(incubatorArgs)
}

tasks.named<JavaCompile>("compileTestJava") {
    options.compilerArgs.addAll(incubatorArgs)
    options.compilerArgs.add("--add-exports=org.glavo.oruto.render.cpu/org.glavo.oruto.render.cpu.internal.kernel=org.glavo.oruto.render.cpu.simd.tests")
}

tasks.named<Test>("test") {
    jvmArgs(incubatorArgs)
    jvmArgs("--add-exports=org.glavo.oruto.render.cpu/org.glavo.oruto.render.cpu.internal.kernel=org.glavo.oruto.render.cpu.simd.tests")
}

useModularMainJarInTests()
