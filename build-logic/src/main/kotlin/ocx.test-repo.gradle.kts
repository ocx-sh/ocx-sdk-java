plugins {
    `maven-publish`
}

// The file repository every functional test resolves the plugin and the library from. It sits in the root build
// directory, so both modules publish into one place, and no fixture resolves anything from the internet.
val testRepoDir = rootProject.layout.buildDirectory.dir("plugin-repo")

publishing {
    repositories {
        maven {
            name = "testRepo"
            url = uri(testRepoDir)
        }
    }
}

// `java-gradle-plugin` supplies the plugin's own publications and the marker; any other module that applies this
// convention publishes its Java component under group `sh.ocx` and its project name. The release step reuses it.
if (!pluginManager.hasPlugin("java-gradle-plugin")) {
    pluginManager.withPlugin("java") {
        publishing {
            publications {
                register<MavenPublication>("mavenJava") {
                    groupId = "sh.ocx"
                    artifactId = project.name
                    from(components["java"])
                }
            }
        }
    }
}
