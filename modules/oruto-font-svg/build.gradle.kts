plugins {
    id("oruto.java-library")
}

description = "Optional OpenType SVG glyph compiler bridging oruto-core and oruto-svg"

dependencies {
    api(project(":oruto-core"))
    api(project(":oruto-svg"))
}
