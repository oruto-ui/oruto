plugins {
    id("oruto.java-library")
}

description = "Widget-free terminal UI platform host, ANSI cell differ, and scene renderer"

dependencies {
    for (module in listOf("base", "spi", "font", "text", "scene", "core", "theme")) {
        api(project(":oruto-$module"))
    }
}
