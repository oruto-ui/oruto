plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-widgets"))
    api(project(":oruto-image"))
}

useThemeParityTests()
exportInternalsToTests(
    "org.glavo.oruto.theme.material3/org.glavo.oruto.theme.material3.internal=org.glavo.oruto.theme.material3.tests"
)
