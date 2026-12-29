plugins {
    id("oruto.java-library")
}

description = "SVG widget and icon painter adapters bridging oruto-widgets and oruto-svg"

dependencies {
    api(project(":oruto-widgets"))
    api(project(":oruto-svg"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
}
