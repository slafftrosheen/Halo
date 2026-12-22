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
        for ((alias, paths) in files.keys.filter { '/' in it }.groupBy { it.substringBefore('/') }) {
            when (language) {
                CommandLanguage.PYTHON -> require("$alias/__init__.py" in paths && "$alias.py" !in files)
                CommandLanguage.JAVASCRIPT -> require(paths.size == 1 && "$alias." + language.extension !in files)
                CommandLanguage.RUST -> require("$alias/lib.rs" in paths)
                else -> Unit
            }
        }
        require(files.values.sumOf {
            require('\u0000' !in it && it.length <= 32768)
            it.encodeToByteArray(throwOnInvalidSequence = true).size.also { bytes -> require(bytes <= 32768) }
        } <= 131072)
        if (language.bundled) require(program().encodeToByteArray().size <= 32768)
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
                                ${modules.keys.filter { it.endsWith("/__init__.py") }.joinToString { "'${it.substringBefore('/')}'" }}
                            })
                    def create_module(self, spec): return None
                    def exec_module(self, mod):
                        mod.__file__ = mod.__name__ + '.py'
                        exec(compile(self.files[mod.__name__], mod.__file__, 'exec'), mod.__dict__)
                sys.meta_path.insert(0, _Project())
            """.trimIndent() + "\n" + main
        } else {
            val table = modules.entries.joinToString { (name, body) ->
                val key = if ('/' in name) name.substringBefore('/') + ".js" else "./$name"
                "'$key':function(module,exports,require){\n$body\n}"
            }
            """
                const require = (() => {
                  const modules = {$table}, cache = Object.create(null);
                  function load(id) {
                    const path = id.endsWith('.js') ? id : id + '.js';
                    if (!Object.hasOwnProperty.call(modules,path)) throw Error('Unknown file ' + path);
                    if (!cache[path]) {
                      const mod = cache[path] = {exports:{}};
                      modules[path](mod, mod.exports, load);
                    }
                    return cache[path].exports;
                  }
                  return load;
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

        fun libraryFile(language: CommandLanguage, path: String): Boolean {
            val alias = path.substringBefore('/')
            val pattern = if (language == CommandLanguage.JAVASCRIPT) "[a-z][a-z0-9_-]{0,62}" else "[a-z][a-z0-9_]{0,30}"
            if (!alias.matches(Regex(pattern)) || '/' !in path) return false
            val name = path.substringAfter('/')
            return when (language) {
                CommandLanguage.PYTHON -> name.matches(Regex("""[A-Za-z_][A-Za-z0-9_]{0,62}\.py"""))
                CommandLanguage.JAVASCRIPT -> name == "index.js"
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
