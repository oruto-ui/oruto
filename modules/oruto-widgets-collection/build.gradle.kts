plugins {
    id("oruto.java-library")
}

description = "Virtualized table, tree, and grid widgets built on oruto-widgets"

dependencies {
    api(project(":oruto-widgets"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
}
