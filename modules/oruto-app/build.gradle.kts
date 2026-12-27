plugins {
    id("oruto.java-library")
}

dependencies {
    testImplementation(project(":oruto-gpu-web"))
    for (module in listOf(
        "base", "spi", "font", "text", "image", "scene", "core", "widgets", "svg", "render-cpu", "render-gpu"
    )) {
        api(project(":oruto-$module"))
    }
}
