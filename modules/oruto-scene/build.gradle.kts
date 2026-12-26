plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-spi"))
}

val rasterTests = "org.glavo.oruto.scene/org.glavo.oruto.scene.raster=org.glavo.oruto.scene.tests"

tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", rasterTests))
}

tasks.test {
    jvmArgs("--add-exports", rasterTests)
}
