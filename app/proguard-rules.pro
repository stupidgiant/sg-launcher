# Keep the app's own code intact; libraries are still shrunk.
-keep class app.stupidgiant.launcher.** { *; }
-dontwarn org.jspecify.annotations.**
