plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-gpu-d3d11"))
    testImplementation(project(":oruto-render-gpu"))
}

val exportsForTests = listOf("output.spout", "gpu.d3d11").flatMap {
    listOf("--add-exports", "org.glavo.oruto.$it/org.glavo.oruto.$it.internal=org.glavo.oruto.output.spout.tests")
}
tasks.compileTestJava {
    options.compilerArgs.addAll(exportsForTests)
}
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(exportsForTests)
    jvmArgs("--enable-native-access=org.glavo.oruto.output.spout.tests,org.glavo.oruto.output.spout,org.glavo.oruto.gpu.d3d11")
}
