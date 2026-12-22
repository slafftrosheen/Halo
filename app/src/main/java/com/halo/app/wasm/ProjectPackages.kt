package com.halo.app.wasm

import java.io.File

internal class ProjectPackages(private val store: ProjectStore, private val folder: ProjectStore.Folder) {
    class Plan(val folder: ProjectStore.Folder, val snapshot: LocalGit.State,
               val requests: List<PackageSpec>, val downloads: List<PackageDownload> = emptyList())

    fun requested(): List<PackageSpec> {
        val files = store.files(folder)
        return Registry.entries.filter { it.manifest in files }.flatMap {
            PackageSpec.manifest(it, store.open(folder, it.manifest).text)
        }.also { require(it.size <= 10) }
    }

    fun records(): List<String> = if (File(folder.directory, "halo.packages").exists())
        store.open(folder, "halo.packages").text.lines().filter { it.isNotBlank() } else emptyList()

    fun plan(specs: List<PackageSpec>?, allowed: () -> Boolean): Plan = synchronized(store) {
        val git = LocalGit(folder.directory, allowed)
        val state = git.status()
        val requests = specs ?: requested()
        require(requests.size in 1..10)
        require(requests.distinctBy { it.id }.size == requests.size)
        git.checkCurrent(state)
        Plan(folder, state, requests.toList())
    }

    fun download(plan: Plan, allowed: () -> Boolean, progress: (String) -> Unit,
                 client: PublicPackages = PublicPackages()): Plan {
        check(plan.folder.directory == folder.directory && plan.downloads.isEmpty())
        val git = LocalGit(folder.directory, allowed)
        synchronized(store) { git.checkCurrent(plan.snapshot) }
        val packages = client.resolve(plan.requests, allowed, progress)
        synchronized(store) { git.checkCurrent(plan.snapshot) }
        return Plan(folder, plan.snapshot, plan.requests, packages)
    }

    /** Hold the project owner's lock only during local checks and the staged commit. */
    fun install(review: Plan, allowed: () -> Boolean) = synchronized(store) {
        check(review.folder.directory == folder.directory && review.downloads.isNotEmpty())
        val git = LocalGit(folder.directory, allowed)
        git.checkCurrent(review.snapshot)
        val old = records().toMutableList()
        val locked = File(folder.directory, "halo.deps").takeIf { it.exists() }?.let {
            store.open(folder, it.name).text.lines().filter(String::isNotBlank)
        }.orEmpty()
        if (store.files(folder).any { it.startsWith("vendor/") &&
                CommandLanguage.entries.any { lang -> CodeProject.libraryFile(lang, it.removePrefix("vendor/")) } }) {
            val pins = store.previewPins(folder)
            require(pins.before == pins.after)
        } else require(locked.isEmpty())
        git.updateWorkingTree(review.snapshot) { stage ->
            val dest = ProjectStore.Folder(stage, folder.title, folder.head)
            fun insert(path: String, text: String) {
                val file = File(stage, path)
                if (file.exists()) require(store.open(dest, path).text == text)
                else store.save(dest, path, null, text, allowed)
            }
            for (pkg in review.downloads) {
                val existing = old.filter { it.startsWith(pkg.spec.id + "@") }
                require(existing.isEmpty() || existing.single() == pkg.record)
                if (existing.isEmpty()) old += pkg.record
                pkg.sources.forEach { (key, value) -> insert("vendor/$key", value) }
                pkg.notices.forEach { (key, value) -> insert("licenses/" + pkg.spec.registry.name.lowercase() +
                    "/" + pkg.spec.name + "/" + key, value) }
            }
            val record = File(stage, "halo.packages")
            store.save(dest, record.name, if (record.exists()) store.open(dest, record.name).text else null,
                old.sorted().joinToString("\n", postfix = "\n"), allowed)
            val pins = store.previewPins(dest)
            require(pins.after.lines().containsAll(locked))
            store.pin(pins, allowed)
            for (registry in review.downloads.map { it.spec.registry }.distinct()) {
                val entry = when (registry) {
                    Registry.NPM -> "main.js"
                    Registry.PYPI -> "main.py"
                    Registry.CARGO -> "main.rs"
                }
                if (File(stage, entry).isFile) store.build(store.open(dest, entry))
            }
        }
        check(store.previewPins(folder).let { it.after == it.before })
    }
}
