plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-scene"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-image"))
    testRuntimeOnly(project(":oruto-image-png"))
}

val stripTests = "org.glavo.oruto.scene/org.glavo.oruto.scene.strips=org.glavo.oruto.render.gpu.tests"
val internalTests = "org.glavo.oruto.render.gpu/org.glavo.oruto.render.gpu.internal=org.glavo.oruto.render.gpu.tests"

tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", stripTests, "--add-exports", internalTests))
}

tasks.test {
    jvmArgs("--add-exports", stripTests, "--add-exports", internalTests)
}
