plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-scene"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-image"))
}

val stripTests = "cloud.oruto.scene/cloud.oruto.scene.strips=cloud.oruto.render.gpu.tests"

tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", stripTests))
}

tasks.test {
    jvmArgs("--add-exports", stripTests)
}
