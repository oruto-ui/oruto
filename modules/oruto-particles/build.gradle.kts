plugins {
    id("oruto.java-library")
}

description = "Allocation-free SoA 2D particle simulation and single-batch TriangleMesh rendering for Oruto"

dependencies {
    api(project(":oruto-core"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
}
