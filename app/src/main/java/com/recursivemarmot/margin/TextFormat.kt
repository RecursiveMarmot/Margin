package com.recursivemarmot.margin

import org.jsoup.nodes.Element
import kotlin.math.roundToInt

// Shared paragraph-format helpers for extracted text (EPUB, DOCX) and rich HTML.

// Adjust displayed paragraph indentation without changing the number of sections.
// Mode 1 adds two full-width spaces to paragraphs without leading whitespace;
// mode 2 removes leading indentation. Mode 0 keeps the source formatting.
internal fun applyReaderIndent(parts: List<String>, mode: Int): List<String> {
    if (mode != 1 && mode != 2) return parts
    fun space(c: Char) = c == '　' || c == ' ' || c == '\t' || c == ' '
    val result = ArrayList<String>(parts.size)
    var lineStart = true
    for (part in parts) {
        val out = StringBuilder(part.length + 4)
        for (c in part) {
            if (c == '\n') {
                out.append(c)
                lineStart = true
            } else if (lineStart) {
                if (space(c)) {
                    if (mode == 1) {
                        out.append(c)
                        lineStart = false
                    }
                } else {
                    if (mode == 1) out.append("　　")
                    out.append(c)
                    lineStart = false
                }
            } else out.append(c)
        }
        result += out.toString()
    }
    return result
}

internal fun indentSpaces(em: Double?): String {
    if (em == null || em < 0.25) return ""
    return "　".repeat(em.roundToInt().coerceIn(1, 8))
}

internal fun cssEm(em: Double): String {
    val value = if (em == em.roundToInt().toDouble()) em.roundToInt().toString()
    else "%.2f".format(em).trimEnd('0').trimEnd('.')
    return "${value}em"
}

internal fun cssIndentEm(value: String?): Double? {
    val token = value?.substringBefore('!')?.trim()?.lowercase()
        ?.split(Regex("\\s+"))?.firstOrNull() ?: return null
    val match = Regex("""^(-?(?:\d+\.?\d*|\.\d+))(em|rem|ex|ch|px|pt|pc|in|cm|mm|%)$""").find(token)
        ?: return null
    val n = match.groupValues[1].toDoubleOrNull() ?: return null
    return when (match.groupValues[2]) {
        "em", "rem", "ch" -> n
        "ex" -> n * 0.5
        "px" -> n / 16.0
        "pt" -> n / 12.0
        "pc" -> n
        "in" -> n * 6.0
        "cm" -> n * 72.0 / 2.54 / 12.0
        "mm" -> n * 72.0 / 25.4 / 12.0
        else -> null
    }
}

internal fun docxIndentEm(firstLineChars: String?, firstLine: String?,
                         hangingChars: String? = null, hanging: String? = null): Double? {
    if ((hangingChars?.toDoubleOrNull() ?: 0.0) > 0 || (hanging?.toDoubleOrNull() ?: 0.0) > 0) return null
    firstLineChars?.toDoubleOrNull()?.let { return if (it > 0) it / 100.0 else null }
    firstLine?.toDoubleOrNull()?.let { return if (it > 0) it / 240.0 else null }
    return null
}

internal fun parseDeclarations(style: String): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    for (part in style.split(';')) {
        val colon = part.indexOf(':')
        if (colon <= 0) continue
        val key = part.substring(0, colon).trim().lowercase()
        val value = part.substring(colon + 1)
            .replace(Regex("""(?i)\s*!important\s*$"""), "").trim()
        if (key.isNotEmpty() && value.isNotEmpty()) result[key] = value
    }
    return result
}

internal data class CssRule(val selector: String, val declarations: Map<String, String>, val specificity: Int)

internal fun cssSpecificity(selector: String): Int {
    var ids = 0
    var classes = 0
    var tags = 0
    for (part in selector.replace(">", " ").trim().split(Regex("\\s+"))) {
        var i = 0
        while (i < part.length) {
            when (part[i]) {
                '#' -> { ids++; i = scanCssName(part, i + 1) }
                '.', '[', ':' -> { classes++; i = scanCssName(part, i + 1) }
                '*', ' ' -> i++
                else -> { tags++; i = scanCssName(part, i) }
            }
        }
    }
    return ids * 100 + classes * 10 + tags
}

internal fun scanCssName(text: String, from: Int): Int {
    var i = from
    while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '-' || text[i] == '_' || text[i] == ']' || text[i] == '=' || text[i] == '"' || text[i] == '\'')) i++
    return i
}

internal fun parseCssRules(css: String): List<CssRule> {
    val clean = css.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
    val rules = mutableListOf<CssRule>()
    for (match in Regex("""([^{}]+)\{([^{}]*)\}""").findAll(clean)) {
        val declarations = parseDeclarations(match.groupValues[2])
        if (declarations.isEmpty()) continue
        for (raw in match.groupValues[1].split(',')) {
            val selector = raw.trim().replace(Regex("\\s+"), " ")
            if (selector.isEmpty() || selector.startsWith("@") || "::" in selector) continue
            rules += CssRule(selector, declarations, cssSpecificity(selector))
        }
    }
    return rules
}

private fun docxAttr(el: Element, name: String): String? {
    val namespaced = el.attr("w:$name")
    val plain = el.attr(name)
    return when {
        namespaced.isNotEmpty() -> namespaced
        plain.isNotEmpty() -> plain
        else -> null
    }
}

internal data class DocxStyles(val defaultIndent: Double?, val styles: Map<String, Double?>)

internal fun docxChild(el: Element, name: String): Element? =
    el.children().firstOrNull { it.tagName().equals("w:$name", true) || it.tagName().equals(name, true) }

internal fun docxIndentOf(ind: Element?): Double? = ind?.let {
    docxIndentEm(docxAttr(it, "firstLineChars"), docxAttr(it, "firstLine"),
        docxAttr(it, "hangingChars"), docxAttr(it, "hanging"))
}

internal fun docxIndentOfPPr(pPr: Element?): Double? = docxIndentOf(pPr?.let { docxChild(it, "ind") })

internal fun docxStyles(root: Element): DocxStyles {
    val default = root.getElementsByTag("w:pPrDefault").firstOrNull()
        ?.let { docxChild(it, "pPr") }?.let(::docxIndentOfPPr)
    val raw = mutableMapOf<String, Pair<String?, Double?>>()
    root.getElementsByTag("w:style").forEach { style ->
        val type = docxAttr(style, "type")
        if (type != null && !type.equals("paragraph", true)) return@forEach
        val id = docxAttr(style, "styleId") ?: return@forEach
        val based = docxChild(style, "basedOn")?.let { docxAttr(it, "val") }
        raw[id] = based to docxIndentOfPPr(docxChild(style, "pPr"))
    }
    val resolved = mutableMapOf<String, Double?>()
    fun resolve(id: String, seen: Set<String>): Double? {
        if (resolved.containsKey(id)) return resolved[id]
        if (id in seen) return null
        val (based, own) = raw[id] ?: return null
        val value = own ?: based?.let { resolve(it, seen + id) }
        resolved[id] = value
        return value
    }
    raw.keys.toList().forEach { resolve(it, emptySet()) }
    return DocxStyles(default, resolved)
}

internal fun paragraphIndentEm(pPr: Element?, styles: DocxStyles): Double? {
    val pStyle = pPr?.let { docxChild(it, "pStyle") }?.let { docxAttr(it, "val") }
    val ind = pPr?.let { docxChild(it, "ind") }
    if (ind != null) return docxIndentOf(ind)
    val fromStyle = pStyle?.let { id ->
        styles.styles[id] ?: styles.styles.entries.firstOrNull { it.key.equals(id, true) }?.value
    }
    return fromStyle ?: styles.defaultIndent
}
