plugins {
    id("oruto.java-library")
}

description = "Pure-Java QOI image codec plugin"

dependencies {
    api(project(":oruto-image"))
}
