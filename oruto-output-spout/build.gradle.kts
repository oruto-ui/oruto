plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    for (module in listOf("gpu-d3d11", "render-gpu", "render-cpu", "core", "scene", "base")) {
        testImplementation(project(":oruto-$module"))
    }
}

val exportsForTests = listOf("output.spout", "gpu.d3d11").flatMap {
    listOf("--add-exports", "cloud.oruto.$it/cloud.oruto.$it.internal=cloud.oruto.output.spout.tests")
}
tasks.compileTestJava {
    options.compilerArgs.addAll(exportsForTests)
}
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(exportsForTests)
    jvmArgs("--illegal-native-access=deny", "--enable-native-access=cloud.oruto.output.spout.tests,cloud.oruto.output.spout,cloud.oruto.gpu.d3d11")
}
