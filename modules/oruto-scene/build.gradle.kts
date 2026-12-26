plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-spi"))
}

val rasterTests = listOf("raster", "strips").map {
    "--add-exports=org.glavo.oruto.scene/org.glavo.oruto.scene.$it=org.glavo.oruto.scene.tests"
}

tasks.compileTestJava {
    options.compilerArgs.addAll(rasterTests)
}

tasks.test {
    jvmArgs(rasterTests)
}
