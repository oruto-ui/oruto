plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-scene"))
    testImplementation(project(":oruto-image"))
    testImplementation(project(":oruto-core"))
}

sourceSets.test { java.srcDir("src/parity/java") }

val stripTests = "cloud.oruto.scene/cloud.oruto.scene.strips=cloud.oruto.render.cpu.tests"

tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", stripTests))
}

tasks.test {
    jvmArgs("--add-exports", stripTests)
}
