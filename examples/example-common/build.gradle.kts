plugins {
    id("oruto.java-library")
}

dependencies {
    for (module in listOf("i18n", "base", "spi", "font", "text", "image", "scene", "core", "widgets", "render-cpu", "render-gpu")) {
        api(project(":oruto-$module"))
    }
}
