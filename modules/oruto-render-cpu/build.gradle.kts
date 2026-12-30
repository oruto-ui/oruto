plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-scene"))
    testImplementation(project(":oruto-image"))
    testRuntimeOnly(project(":oruto-image-png"))
    testImplementation(project(":oruto-core"))
}

sourceSets.test { java.srcDir("src/parity/java") }

val stripTests = "org.glavo.oruto.scene/org.glavo.oruto.scene.strips=org.glavo.oruto.render.cpu.tests"

tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", stripTests))
}

tasks.test {
    jvmArgs("--add-exports", stripTests)
}
