package io.legado.app.help.webView

/**
 * 测试用的轻量 ES5 语法扫描器。
 *
 * Rhino 的 `VERSION_1_8` 仍会接受箭头函数、`const`/`let`、展开等扩展，无法单独作为
 * ES5 门禁；这里先剥掉字符串与注释，再拒绝 ES6+ 关键字、操作符和 ES6 全局对象。
 * 只针对本仓库生成的注入脚本，不追求完整 ES5 parser。
 */
internal object Es5SyntaxCheck {

    private val BANNED_KEYWORDS = setOf(
        "const", "let", "class", "extends", "super", "import", "export", "async", "await", "yield",
    )

    private val BANNED_GLOBALS = setOf(
        "Map", "Set", "WeakMap", "WeakSet", "Symbol", "Proxy", "Reflect",
    )

    private val BANNED_OPERATORS = listOf(
        "=>", "?.", "??", "...", "**", "`", "&&=", "||=", "??=",
    )

    private val BANNED_STATICS = listOf(
        "Array.from", "Object.assign", "Object.entries", "Object.values",
        "String.raw", "Number.isNaN", "Number.isFinite",
    )

    private val IDENTIFIER = Regex("[A-Za-z_$][A-Za-z0-9_$]*")
    private val GENERATOR = Regex("""\bfunction\s*\*""")
    private val FOR_OF = Regex("""\bfor\s*\([^)]*\bof\b""")

    fun violations(script: String): List<String> {
        val stripped = stripStringsAndComments(script)
        val result = ArrayList<String>()

        for (operator in BANNED_OPERATORS) {
            var index = stripped.indexOf(operator)
            while (index >= 0) {
                result += "non-ES5 operator '$operator' at ${location(script, index)}"
                index = stripped.indexOf(operator, index + operator.length)
            }
        }

        IDENTIFIER.findAll(stripped).forEach { match ->
            val word = match.value
            if (word in BANNED_KEYWORDS || word in BANNED_GLOBALS) {
                result += "non-ES5 identifier '$word' at ${location(script, match.range.first)}"
            }
        }

        for (static in BANNED_STATICS) {
            val index = stripped.indexOf(static)
            if (index >= 0) {
                result += "non-ES5 static '$static' at ${location(script, index)}"
            }
        }

        GENERATOR.find(stripped)?.let {
            result += "non-ES5 generator at ${location(script, it.range.first)}"
        }
        FOR_OF.find(stripped)?.let {
            result += "non-ES5 for-of loop at ${location(script, it.range.first)}"
        }
        return result
    }

    private fun stripStringsAndComments(script: String): String {
        val out = StringBuilder(script.length)
        var i = 0
        while (i < script.length) {
            val ch = script[i]
            when {
                ch == '/' && i + 1 < script.length && script[i + 1] == '/' -> {
                    while (i < script.length && script[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }
                ch == '/' && i + 1 < script.length && script[i + 1] == '*' -> {
                    out.append("  ")
                    i += 2
                    while (i < script.length) {
                        if (script[i] == '*' && i + 1 < script.length && script[i + 1] == '/') {
                            out.append("  ")
                            i += 2
                            break
                        }
                        out.append(if (script[i] == '\n') '\n' else ' ')
                        i++
                    }
                }
                ch == '\'' || ch == '"' -> {
                    val quote = ch
                    out.append(' ')
                    i++
                    while (i < script.length) {
                        val c = script[i]
                        if (c == '\\' && i + 1 < script.length) {
                            out.append("  ")
                            i += 2
                            continue
                        }
                        if (c == quote) {
                            out.append(' ')
                            i++
                            break
                        }
                        out.append(if (c == '\n') '\n' else ' ')
                        i++
                    }
                }
                ch == '`' -> {
                    // 保留反引号，让模板字符串被 BANNED_OPERATORS 捕获。
                    out.append('`')
                    i++
                }
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun location(script: String, index: Int): String {
        var line = 1
        var column = 1
        for (i in 0 until index.coerceAtMost(script.length)) {
            if (script[i] == '\n') {
                line++
                column = 1
            } else {
                column++
            }
        }
        return "line $line, col $column"
    }
}
