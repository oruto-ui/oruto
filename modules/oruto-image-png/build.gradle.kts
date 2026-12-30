plugins {
    id("oruto.java-library")
}

description = "Pure-Java PNG and APNG image codec plugin"

dependencies {
    api(project(":oruto-image"))
}
