plugins { `java-gradle-plugin` }

repositories { maven { url = uri("@@REPO@@") } }

// jspecify holds annotations only and sits in no repository this offline build can reach.
dependencies {
    implementation("sh.ocx:ocx-gradle-plugin:0.1.0") { exclude(group = "org.jspecify") }
}

gradlePlugin {
    plugins {
        create("convention") {
            id = "fixture.convention"
            implementationClass = "fixture.ConventionPlugin"
        }
    }
}
