plugins { `java-gradle-plugin` }

// The test passes the file repository of the published plugin as -Pfixture.repo.
repositories {
    maven { url = uri(providers.gradleProperty("fixture.repo").get()) }
}

dependencies {
    // The file repository holds no jspecify, which only carries nullness annotations.
    implementation("sh.ocx:ocx-gradle-plugin:0.1.0") {
        exclude(group = "org.jspecify")
    }
}

gradlePlugin {
    plugins {
        register("convention") {
            id = "fixture.convention"
            implementationClass = "fixture.Convention"
        }
    }
}
