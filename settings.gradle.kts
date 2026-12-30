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

// Capture compiler error lines as GitHub Actions annotations via reflection.
try {
  val lmClass = Class.forName("org.gradle.internal.logging.LoggingManagerInternal")
  val lm = gradle.services.get(lmClass)
  val listenerClass = Class.forName("org.gradle.internal.logging.events.OutputEventListener")
  val proxy = java.lang.reflect.Proxy.newProxyInstance(
    listenerClass.classLoader, arrayOf(listenerClass)
  ) { _, method, args ->
    if (method.name == "onOutput" && args != null && args.isNotEmpty()) {
      val msg = args[0].toString()
      if (msg.contains("e: ") || msg.contains("error:")) {
        println("::error::KOTLINERR " + msg.replace("\n", " | ").take(900))
      }
    }
    null
  }
  lmClass.getMethod("addOutputEventListener", listenerClass).invoke(lm, proxy)
  println("::warning::log capture installed")
} catch (e: Exception) {
  println("::warning::log capture unavailable: " + e.message)
}
