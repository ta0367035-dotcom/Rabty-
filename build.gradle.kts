// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.kotlin.android) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.google.devtools.ksp) apply false
  alias(libs.plugins.secrets) apply false
  alias(libs.plugins.google.services) apply false
}

// Surface build failure as a GitHub Actions annotation so it is readable via API.
gradle.buildFinished {
  val failure = this.failure
  if (failure != null) {
    var cause: Throwable? = failure
    var depth = 0
    while (cause != null && depth < 6) {
      val msg = (cause.message ?: cause.toString()).replace("\n", " | ").take(900)
      println("::error::BUILDFAIL[$depth] $msg")
      cause = cause.cause
      depth++
    }
  }
}

// Capture error log lines as annotations (compiler e: messages).
try {
  val loggingManager = gradle.services.get(org.gradle.internal.logging.LoggingManagerInternal::class.java)
  loggingManager.addOutputEventListener { event ->
    try {
      val msg = event.toString()
      if (msg.contains("e: ") || msg.contains("error:")) {
        println("::error::KOTLINERR " + msg.replace("\n", " | ").take(900))
      }
    } catch (ignored: Exception) {}
  }
} catch (ignored: Exception) {
  println("::warning::log capture unavailable: " + ignored.message)
}
