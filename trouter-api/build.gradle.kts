import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.vanniktech.maven.publish)
}

group = "io.github.huaj1a"
version = "1.1.3"
val artifactId = "trouter-api"

android {
    namespace = "com.huaj1a.trouter"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 26

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.material3)

    api(project(":trouter-annotation"))
    annotationProcessor(project(":trouter-compiler"))
    implementation(libs.permissionx)
}

mavenPublishing {
    coordinates(group.toString(), artifactId, version.toString())

    pom {
        name = artifactId
        url = "https://github.com/huaj1a/TRouter"
        description = "TRouter api"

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