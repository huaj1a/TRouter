plugins {
    id("java-library")
    alias(libs.plugins.jetbrains.kotlin.jvm)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.vanniktech.maven.publish)
}

group = "io.github.huaj1a"
version = "1.1.0"
val artifactId = "trouter-compiler"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}
kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}

dependencies {
    kapt(libs.auto.service)
    compileOnly(libs.auto.service)
    implementation(project(":trouter-annotation"))
}

mavenPublishing {
    coordinates(group.toString(), artifactId, version.toString())

    pom {
        name = artifactId
        url = "https://github.com/huaj1a/TRouter"
        description = "TRouter compiler"

        licenses {
            license {
                name.set("Apache License 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0")
                distribution.set("repo")
            }
        }

        developers {
            developer {
                name = "huaj1a"
                url = "https://github.com/huaj1a"
                email = "huaj1a.venus@gmail.com"
            }
        }

        scm {
            connection.set("scm:git:git://github.com/huaj1a/TRouter.git")
            developerConnection.set("scm:git:ssh://github.com/huaj1a/TRouter.git")
            url.set("https://github.com/huaj1a/TRouter.git")
        }
    }

    publishToMavenCentral()
    signAllPublications()
}
 