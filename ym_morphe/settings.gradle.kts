rootProject.name = "ym_morphe"

pluginManagement {
    includeBuild("../morphe-patches-gradle-plugin")
    repositories {
        mavenLocal()
        gradlePluginPortal()
        google()
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/MorpheApp/registry")
            credentials {
                username = providers.gradleProperty("gpr.user").getOrElse(System.getenv("GITHUB_ACTOR"))
                password = providers.gradleProperty("gpr.key").getOrElse(System.getenv("GITHUB_TOKEN"))
            }
        }
        maven { url = uri("https://jitpack.io") }
    }
}

plugins {
    id("software.morphe.patches")
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

settings {
    extensions {
        defaultNamespace = "app.morphe.extension"
        proguardFiles(rootProject.projectDir.resolve("extensions/proguard-rules.pro").toString())
    }
}

// Optional local builds, used here without GitHub Packages credentials.
mapOf("morphe-patcher" to listOf("app.morphe:morphe-patcher", "io.github.morpheapp:morphe-patcher"))
    .forEach { (path, modules) ->
        val dir = file("../$path")
        if (dir.exists()) includeBuild(dir) {
            dependencySubstitution { modules.forEach { substitute(module(it)).using(project(":")) } }
        }
    }
file("../morphe-patches-library").let { dir ->
    if (dir.exists()) includeBuild(dir) {
        dependencySubstitution {
            listOf("app.morphe", "io.github.morpheapp").forEach { group ->
                substitute(module("$group:morphe-patches-library")).using(project(":patch-library"))
                substitute(module("$group:morphe-extensions-library")).using(project(":extension-library"))
            }
        }
    }
}
