plugins {
    `java-library`
    `maven-publish`
    signing
}

// C-501 to C-504, C-525: what a module needs to reach Maven Central. The values below are written once, here, and apply to
// every publication of the module: the library, the plugin's own publication and its marker.
val projectUrl = "https://github.com/ocx-sh/ocx-sdk-java"
val scmPath = "ocx-sh/ocx-sdk-java.git"

// The display name and the description of each module that applies this convention.
val moduleName =
    when (project.name) {
        "ocx-sdk" -> "OCX SDK"
        "ocx-gradle-plugin" -> "OCX Gradle plugin"
        else -> throw GradleException("ocx.publishing has no display name for the module ${project.name}")
    }
val moduleDescription =
    when (project.name) {
        "ocx-sdk" -> "Typed Java calls for the ocx command line."
        else -> "Gradle plugin that provisions OCX packages for a Gradle build."
    }

java {
    withSourcesJar()
    withJavadocJar()
}

publishing {
    repositories {
        maven {
            name = "staging"
            url = uri(rootProject.layout.buildDirectory.dir("central-staging"))
        }
    }
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set(moduleName)
            description.set(moduleDescription)
            url.set(projectUrl)
            licenses {
                license {
                    name.set("Apache-2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                }
            }
            developers {
                developer {
                    id.set("michael-herwig")
                    name.set("Michael Herwig")
                    url.set("https://github.com/michael-herwig")
                }
            }
            scm {
                connection.set("scm:git:git://github.com/$scmPath")
                developerConnection.set("scm:git:ssh://git@github.com/$scmPath")
                url.set("https://github.com/$scmPath")
            }
        }
    }
}

// C-503: signing is wired for every publication and stays inert until a key is given. The key reaches the build only
// through these three properties, never through gpg on the machine, and it is never logged.
val signingKey = providers.gradleProperty("signingInMemoryKey")
val signingKeyId = providers.gradleProperty("signingInMemoryKeyId")
val signingKeyPassword = providers.gradleProperty("signingInMemoryKeyPassword")

signing {
    isRequired = false
    if (signingKey.isPresent) {
        useInMemoryPgpKeys(signingKeyId.orNull, signingKey.get(), signingKeyPassword.orNull)
    }
    sign(publishing.publications)
}

// C-502: archives that hold the same bytes on every build, and no generation time in the Javadoc.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    filePermissions { unix("rw-r--r--") }
    dirPermissions { unix("rwxr-xr-x") }
}

tasks.javadoc {
    (options as StandardJavadocDocletOptions).addBooleanOption("notimestamp", true)
}

// C-525: the compatibility gate runs before any sign, checksum or upload. The staging clean task of the root build
// runs first, so the repository holds one run and nothing older.
tasks.withType<Sign>().configureEach {
    dependsOn(tasks.named("apiCompat"))
}
tasks.withType<PublishToMavenRepository>().configureEach {
    dependsOn(tasks.named("apiCompat"))
    mustRunAfter(rootProject.tasks.named("cleanCentralStaging"))
}

// `publishPlugins` of the Plugin Portal plugin is no PublishToMavenRepository, and it follows the same order.
tasks.configureEach {
    if (name == "publishPlugins") dependsOn(tasks.named("apiCompat"))
}
