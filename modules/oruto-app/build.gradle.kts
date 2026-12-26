plugins {
    id("oruto.java-library")
}

dependencies {
    for (module in listOf(
        "base", "spi", "font", "text", "image", "scene", "core", "widgets", "svg", "render-cpu", "render-gpu"
    )) {
        api(project(":oruto-$module"))
    }
}
