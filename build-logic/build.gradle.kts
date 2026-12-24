plugins {
    `kotlin-dsl`
}

dependencies {
    compileOnly(libs.android.gradle.api)
}

gradlePlugin {
    plugins {
        register("boltFfiAndroid") {
            id = "boltffi-android"
            implementationClass = "buildlogic.BoltFfiAndroidPlugin"
        }
    }
}
