plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-spi"))
}

val rasterTests = "cloud.oruto.scene/cloud.oruto.scene.raster=cloud.oruto.scene.tests"

tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", rasterTests))
}

tasks.test {
    jvmArgs("--add-exports", rasterTests)
}
