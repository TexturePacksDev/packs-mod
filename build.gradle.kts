// Root project: holds the shared buildscript classpath. loom-back-compat puts both Fabric Loom
// variants on it so every Stonecutter node shares one Loom class loader.
buildscript {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        gradlePluginPortal()
        mavenCentral()
    }
}

tasks.register("printNodes") {
    group = "help"
    description = "Lists the Gradle projects of this build."
    val names = subprojects.map { it.path }
    doLast { names.forEach { println(it) } }
}

// Architecture guardrail (analogous to :core:checkNoMinecraft):
// Every Stonecutter version/loader conditional (`//?`) in mod/src/main must live inside the
// isolated compat, platform, mixin, loader glue, or dev packages — never in feature or UI code.
tasks.register("checkCompatBoundary") {
    group = "verification"
    description = "Fails if Stonecutter directives leak outside compat/platform/mixin/loader/dev packages."
    val srcRoot = file("mod/src/main/java/gg/texturepacks/mod")
    inputs.dir(srcRoot)
    doLast {
        val allowedDirs = listOf("gui/compat/", "platform/", "mixin/", "neoforge/", "compat/", "dev/", "loader/")
        val allowedFiles = setOf("PacksMod.java")
        val violations = mutableListOf<String>()
        srcRoot.walkTopDown().filter { it.isFile && it.extension == "java" }.forEach { f ->
            val rel = f.relativeTo(srcRoot).invariantSeparatorsPath
            val allowed = rel in allowedFiles || allowedDirs.any { rel.startsWith(it) }
            if (!allowed) {
                f.readLines().forEachIndexed { idx, line ->
                    if (line.contains("//?")) {
                        violations.add("mod/src/main/java/gg/texturepacks/mod/$rel:${idx + 1}: ${line.trim()}")
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Stonecutter directives leaked outside compat/platform/mixin/loader packages:\n" +
                    violations.joinToString("\n") +
                    "\nMove version/loader branches into gui/compat/ or platform/ to keep updates fast."
            )
        }
    }
}
