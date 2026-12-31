plugins {
    id("oruto.java-library")
}

description = "Widget-free terminal UI platform host, ANSI cell differ, and scene renderer"

dependencies {
    for (module in listOf("base", "spi", "font", "scene", "core")) {
        api(project(":oruto-$module"))
    }
    implementation(project(":oruto-text"))
}
