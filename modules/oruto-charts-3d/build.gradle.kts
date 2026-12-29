plugins {
    id("oruto.java-library")
}

description = "Interactive hardware Z-buffered 3D scientific charts built on oruto-charts and oruto-3d"

dependencies {
    api(project(":oruto-charts"))
    api(project(":oruto-3d"))
    testImplementation(project(":oruto-print"))
    testImplementation(project(":oruto-test"))
}
