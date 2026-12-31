pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "Rabta"

include(":app")

gradle.buildFinished {
    val f = failure
    if (f != null) {
        var e: Throwable? = f
        var depth = 0
        while (e != null && depth < 8) {
            val msg = (e.message ?: e.toString()).replace("\n", " | ").take(900)
            println("::error::BUILDFAIL " + msg)
            e = e.cause
            depth++
        }
    }
}
