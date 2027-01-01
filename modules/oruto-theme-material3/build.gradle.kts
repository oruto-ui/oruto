plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-widgets"))
    api(project(":oruto-image"))
}

useThemeParityTests()
