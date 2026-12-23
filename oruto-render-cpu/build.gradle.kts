plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-scene"))
    testImplementation(project(":oruto-image"))
}

val stripTests = "cloud.oruto.render.cpu/cloud.oruto.render.cpu.internal.strips=cloud.oruto.render.cpu.tests"

tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", stripTests))
}

tasks.test {
    jvmArgs("--add-exports", stripTests)
}
