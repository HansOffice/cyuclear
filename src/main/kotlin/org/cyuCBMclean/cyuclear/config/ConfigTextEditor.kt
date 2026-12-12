package org.cyuCBMclean.cyuclear.config

import org.cyuCBMclean.cyuclear.Cyuclear
import java.io.File

object ConfigTextEditor {
    fun setScalar(path: String, value: String) = setScalar(configFile(), path, value)

    fun setList(path: String, values: List<String>) = setList(configFile(), path, values)

    internal fun setScalar(file: File, path: String, value: String) {
        val original = file.readText(Charsets.UTF_8)
        val lines = splitLines(original)
        val index = findPath(lines, path) ?: throw IllegalArgumentException("找不到配置项 $path")
        val line = lines[index]
        val separator = line.indexOf(':')
        val suffix = inlineComment(line.substring(separator + 1))
        val safeValue = value.replace("\r", " ").replace("\n", " ")
        lines[index] = line.substring(0, separator + 1) + " " + safeValue + if (suffix == null) "" else " $suffix"
        write(file, original, lines)
    }

    internal fun setList(file: File, path: String, values: List<String>) {
        val original = file.readText(Charsets.UTF_8)
        val lines = splitLines(original)
        val index = findPath(lines, path) ?: throw IllegalArgumentException("找不到配置项 $path")
        val line = lines[index]
        val separator = line.indexOf(':')
        val suffix = inlineComment(line.substring(separator + 1))
        val baseIndent = indent(line)
        var end = index + 1
        while (end < lines.size) {
            val trimmed = lines[end].trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                val lineIndent = indent(lines[end])
                if (lineIndent < baseIndent || (lineIndent == baseIndent && !trimmed.startsWith("- "))) break
            }
            end++
        }
        for (lineIndex in end - 1 downTo index + 1) {
            val trimmed = lines[lineIndex].trimStart()
            if (trimmed.startsWith("- ") && indent(lines[lineIndex]) >= baseIndent) lines.removeAt(lineIndex)
        }
        if (values.isEmpty()) {
            lines[index] = line.substring(0, separator + 1) + " []" + if (suffix == null) "" else " $suffix"
        } else {
            lines[index] = line.substring(0, separator + 1) + if (suffix == null) "" else " $suffix"
            val itemIndent = " ".repeat(baseIndent + 2)
            val additions = values.map { raw ->
                val sanitized = raw.replace("\r", "").replace("\n", " ").replace("'", "''")
                "$itemIndent- '$sanitized'"
            }
            lines.addAll(index + 1, additions)
        }
        write(file, original, lines)
    }

    internal fun inlineComment(afterColon: String): String? {
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (i in afterColon.indices) {
            val c = afterColon[i]
            if (inDouble) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inDouble = false
                }
                continue
            }
            if (inSingle) {
                if (c == '\'') inSingle = false
                continue
            }
            when (c) {
                '\'' -> inSingle = true
                '"' -> inDouble = true
                '#' -> if (i == 0 || afterColon[i - 1].isWhitespace()) return afterColon.substring(i)
            }
        }
        return null
    }

    private fun splitLines(text: String): MutableList<String> {
        val clean = if (text.startsWith("\uFEFF")) text.substring(1) else text
        val lines = clean.replace("\r\n", "\n").split('\n').toMutableList()
        if (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.lastIndex)
        return lines
    }

    private fun findPath(lines: List<String>, path: String): Int? {
        val parts = path.split('.')
        val stack = ArrayList<Pair<Int, String>>()
        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("- ")) continue
            val separator = trimmed.indexOf(':')
            if (separator <= 0) continue
            val level = indent(line)
            while (stack.isNotEmpty() && stack.last().first >= level) stack.removeAt(stack.lastIndex)
            val key = trimmed.substring(0, separator).trim().trim('\'', '"')
            val current = stack.map { it.second } + key
            if (current == parts) return index
            stack.add(level to key)
        }
        return null
    }

    private fun indent(line: String): Int = line.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) Int.MAX_VALUE else it }

    private fun write(file: File, original: String, lines: List<String>) {
        val newline = if (original.contains("\r\n")) "\r\n" else "\n"
        val bom = if (original.startsWith("\uFEFF")) "\uFEFF" else ""
        ConfigFiles.atomicWrite(file, bom + lines.joinToString(newline, postfix = newline))
    }

    private fun configFile(): File = File(Cyuclear.instance.dataFolder, "rules.yml")
}
