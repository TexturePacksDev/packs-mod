import groovy.json.JsonSlurper

plugins {
    id("dev.kikugie.stonecutter")
}

@Suppress("UNCHECKED_CAST")
val manifest = JsonSlurper().parse(rootProject.file("versions.json")) as Map<String, Any>
@Suppress("UNCHECKED_CAST")
val supportedLoaders = (manifest["loaders"] as List<String>).toTypedArray()
@Suppress("UNCHECKED_CAST")
val targetLoaderByNode = (manifest["targets"] as List<Map<String, Any>>).associate {
    (it["node"] as String) to (it["loader"] as String)
}

// The committed sources are in the vcsVersion form. Other nodes are generated from them at build time.
stonecutter active (manifest["vcsVersion"] as String)

stonecutter parameters {
    val loader = targetLoaderByNode[current.project] ?: "fabric"
    constants.match(loader, *supportedLoaders)
    replacements {
        // 1.21.11 renamed ResourceLocation to Identifier; write Identifier in sources.
        string(current.parsed >= "1.21.11") {
            replace("ResourceLocation", "Identifier")
        }
    }
}
