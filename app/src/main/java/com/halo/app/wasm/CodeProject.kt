package com.halo.app.wasm

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Collections

/** A closed, immutable build manifest. No filesystem paths or arbitrary flags cross the sandbox boundary. */
internal class CodeProject(val language: CommandLanguage, val entry: String, sources: Map<String, String>) {
    val files: Map<String, String> = Collections.unmodifiableMap(LinkedHashMap(sources))

    init {
        require(files.size in 1..16 && entry.endsWith("." + language.extension) && !files[entry].isNullOrEmpty())
        require('/' !in entry && files.keys.all { accepts(language, it) || libraryFile(language, it) })
        for ((alias, paths) in files.keys.filter { '/' in it }.groupBy { libraryName(it) }) {
            when (language) {
                CommandLanguage.PYTHON -> require("$alias/__init__.py" in paths && "$alias.py" !in files)
                CommandLanguage.JAVASCRIPT -> require("$alias/index.js" in paths && "$alias.js" !in files)
                CommandLanguage.RUST -> require("$alias/lib.rs" in paths)
                else -> Unit
            }
        }
        require(files.values.sumOf {
            require('\u0000' !in it && it.length <= 32768)
            it.encodeToByteArray(throwOnInvalidSequence = true).size.also { bytes -> require(bytes <= 32768) }
        } <= 131072)
        if (language == CommandLanguage.RUST) validateCrates()
        if (language.bundled) require(program().encodeToByteArray().size <= 32768)
    }

    private fun validateCrates() {
        val active = mutableSetOf<String>()
        val done = mutableSetOf<String>()
        fun visit(name: String) {
            if (name in done) return
            require("$name/lib.rs" in files && active.add(name))
            val deps = files["$name/crate.deps"]?.trimEnd('\n')?.lines().orEmpty()
            require(deps.size <= 15 && deps.distinct() == deps)
            for (dep in deps) {
                require(dep.matches(Regex("[a-z][a-z0-9_]{0,30}")))
                visit(dep)
            }
            active.remove(name)
            done.add(name)
        }
        files.keys.filter { '/' in it }.forEach { visit(libraryName(it)) }
    }

    fun packet(): ByteArray {
        require(!language.bundled)
        val data = ByteArrayOutputStream()
        DataOutputStream(data).use { out ->
            out.writeInt(files.size)
            for (name in listOf(entry) + (files.keys - entry).sorted()) {
                val bytes = files.getValue(name).encodeToByteArray()
                out.writeUTF(name)
                out.writeInt(bytes.size)
                out.write(bytes)
            }
        }
        return data.toByteArray()
    }

    /** Passed as a byte buffer to the guest interpreter only, never evaluated by the Android host. */
    fun program(): String {
        val main = files.getValue(entry)
        if (!language.bundled || files.size == 1) return main
        val modules = files - entry
        return if (language == CommandLanguage.PYTHON) {
            val table = modules.entries.joinToString { (name, body) ->
                val quoted = body.replace("\\", "\\\\").replace("'", "\\'").replace("\r", "\\r").replace("\n", "\\n")
                val module = name.removeSuffix("/__init__.py").removeSuffix(".py").replace('/', '.')
                "'$module':'$quoted'"
            }
            """
                import sys, _frozen_importlib
                class _Project:
                    files = {$table}
                    def find_spec(self, name, path=None, target=None):
                        if name in self.files:
                            return _frozen_importlib.ModuleSpec(name, self, is_package=name in {
                                ${modules.keys.filter { it.endsWith("/__init__.py") }.joinToString { "'${it.removeSuffix("/__init__.py").replace('/', '.')}'" }}
                            })
                    def create_module(self, spec): return None
                    def exec_module(self, mod):
                        mod.__file__ = mod.__name__ + '.py'
                        exec(compile(self.files[mod.__name__], mod.__file__, 'exec'), mod.__dict__)
                sys.meta_path.insert(0, _Project())
            """.trimIndent() + "\n" + main
        } else {
            val table = modules.entries.joinToString { (name, body) ->
                val key = if ('/' in name) name else "./$name"
                val js = if (!name.endsWith(".json")) body else {
                    val quoted = body.replace("\\", "\\\\").replace("'", "\\'").replace("\r", "\\r").replace("\n", "\\n")
                    "module.exports = JSON.parse('$quoted');"
                }
                "'$key':function(module,exports,require){\n$js\n}"
            }
            """
                const require = (() => {
                  const modules = {$table}, cache = Object.create(null);
                  function resolve(id, parent) {
                    if (typeof id !== 'string') throw Error('Expected module name');
                    let key = id;
                    if (id.startsWith('.')) {
                      const parts = parent.split('/');
                      const limit = parent.startsWith('@') ? 2 : 1;
                      parts.pop();
                      for (const part of id.split('/')) {
                        if (part === '.' || part === '') continue;
                        if (part === '..') {
                          if (parts.length <= limit) throw Error('Outside module ' + id);
                          parts.pop();
                        } else parts.push(part);
                      }
                      key = parts.join('/');
                    }
                    for (const ext of ['', '.js', '.cjs', '.json', '/index.js', '/index.cjs', '/index.json']) {
                      if (Object.prototype.hasOwnProperty.call(modules, key + ext)) return key + ext;
                    }
                    throw Error('Unknown file ' + id);
                  }
                  function load(id, parent) {
                    const path = resolve(id, parent);
                    if (!cache[path]) {
                      const mod = cache[path] = {exports:{}};
                      try { modules[path](mod, mod.exports, child => load(child, path)); }
                      catch (error) { delete cache[path]; throw error; }
                    }
                    return cache[path].exports;
                  }
                  return id => load(id, './$entry');
                })();
            """.trimIndent() + "\n" + main
        }
    }

    companion object {
        private val filename = Regex("[a-zA-Z][a-zA-Z0-9_]{0,62}\\.[a-z]+")
        fun accepts(language: CommandLanguage, name: String) = filename.matches(name) &&
            (name.endsWith("." + language.extension) ||
                (language == CommandLanguage.C || language == CommandLanguage.CPP) &&
                name.substringAfterLast('.') in setOf("h", "hpp"))

        fun libraryName(path: String) = if (path.startsWith('@')) path.split('/').take(2).joinToString("/")
            else path.substringBefore('/')

        fun libraryFile(language: CommandLanguage, path: String): Boolean {
            val alias = libraryName(path)
            val pattern = if (language == CommandLanguage.JAVASCRIPT)
                "(@[a-z][a-z0-9_-]{0,62}/)?[a-z][a-z0-9_-]{0,62}" else "[a-z][a-z0-9_]{0,30}"
            if (!alias.matches(Regex(pattern)) || !path.startsWith("$alias/")) return false
            val name = path.removePrefix("$alias/")
            return when (language) {
                CommandLanguage.PYTHON -> name.matches(Regex("""([A-Za-z_][A-Za-z0-9_]{0,40}/){0,3}[A-Za-z_][A-Za-z0-9_]{0,62}\.py"""))
                CommandLanguage.JAVASCRIPT -> name.matches(Regex("""([a-zA-Z0-9_-]{1,63}/){0,4}[a-zA-Z0-9_-][a-zA-Z0-9_.-]{0,62}\.(js|cjs|json)"""))
                CommandLanguage.RUST -> name == "crate.deps" ||
                    name.matches(Regex("""([a-zA-Z_][a-zA-Z0-9_]{0,40}/){0,3}[a-zA-Z_][a-zA-Z0-9_]{0,62}\.rs"""))
                else -> accepts(language, name)
            }
        }

        fun libraryExample(language: CommandLanguage): CodeProject {
            val base = example(language)
            val main = base.files.getValue(base.entry)
            val helper = base.files.getValue("sales." + language.extension)
            val files = when (language) {
                CommandLanguage.PYTHON -> mapOf(base.entry to main, "sales/__init__.py" to helper)
                CommandLanguage.JAVASCRIPT -> mapOf(base.entry to main.replace("./sales", "sales"), "sales/index.js" to helper)
                CommandLanguage.RUST -> mapOf(base.entry to main.removePrefix("mod sales;\n"), "sales/lib.rs" to helper)
                CommandLanguage.GO -> mapOf(base.entry to main.replace("import \"fmt\"", "import \"fmt\"\nimport \"halo.local/sales\"")
                    .replace("total(d)", "sales.Total(d)"), "sales/sales.go" to
                    helper.replace("package main", "package sales").replace("total(", "Total("))
                CommandLanguage.C, CommandLanguage.CPP -> mapOf(base.entry to main.replace("sales.h", "sales/sales.h"),
                    "sales/sales.h" to base.files.getValue("sales.h"), "sales/sales." + language.extension to helper)
            }
            return CodeProject(language, base.entry, files)
        }

        fun example(language: CommandLanguage): CodeProject {
            val ext = language.extension
            val main = language.starterText()
            fun withHelper(expression: String): String {
                val calculation = Regex("""\b(?:day|d)\s*\*\s*4\b""")
                check(calculation.findAll(main).count() == 1)
                return main.replace(calculation, expression)
            }
            val files = when (language) {
                CommandLanguage.PYTHON -> mapOf("main.py" to "from sales import total\n" + withHelper("total(day)"),
                    "sales.py" to "def total(day):\n    return day * 4\n")
                CommandLanguage.JAVASCRIPT -> mapOf("main.js" to "const total = require('./sales');\n" + withHelper("total(d)"),
                    "sales.js" to "module.exports = day => day * 4;\n")
                CommandLanguage.C, CommandLanguage.CPP -> mapOf(
                    "main.$ext" to "#include \"sales.h\"\n" + withHelper("total(d)"),
                    "sales.h" to "int total(int day);\n",
                    "sales.$ext" to "#include \"sales.h\"\nint total(int day) { return day * 4; }\n")
                CommandLanguage.RUST -> mapOf("main.rs" to "mod sales;\n" + withHelper("sales::total(d)"),
                    "sales.rs" to "pub fn total(day: i32) -> i32 { day * 4 }\n")
                CommandLanguage.GO -> mapOf("main.go" to withHelper("total(d)"),
                    "sales.go" to "package main\nfunc total(day int) int { return day * 4 }\n")
            }
            return CodeProject(language, "main.$ext", files)
        }
    }
}
