package com.dockit.convert

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Base64
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** An Office Open XML package (docx/xlsx/pptx) loaded fully into memory. */
class OoxmlPackage private constructor(private val entries: Map<String, ByteArray>) {

    fun has(path: String) = entries.containsKey(normalize(path))

    fun bytes(path: String): ByteArray? = entries[normalize(path)]

    fun xml(path: String): Document? = bytes(path)?.let { parseXml(it) }

    /** Relationship id -> absolute target path for the part at [partPath]. */
    fun relationships(partPath: String): Map<String, String> {
        val dir = partPath.substringBeforeLast('/', "")
        val name = partPath.substringAfterLast('/')
        val relsPath = (if (dir.isEmpty()) "" else "$dir/") + "_rels/$name.rels"
        val doc = xml(relsPath) ?: return emptyMap()
        val result = HashMap<String, String>()
        for (rel in doc.documentElement.childElements("Relationship")) {
            if (rel.getAttribute("TargetMode") == "External") continue
            val target = rel.getAttribute("Target")
            result[rel.getAttribute("Id")] = resolve(dir, target)
        }
        return result
    }

    /** Returns a data: URI for an image part, or null if missing/unsupported. */
    fun imageDataUri(path: String): String? {
        val data = bytes(path) ?: return null
        val mime = when (path.substringAfterLast('.').lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            else -> return null // emf/wmf etc. cannot be shown in a browser
        }
        return "data:$mime;base64," + Base64.getEncoder().encodeToString(data)
    }

    companion object {
        private const val MAX_TOTAL_BYTES = 200L * 1024 * 1024

        fun read(input: InputStream): OoxmlPackage {
            val map = HashMap<String, ByteArray>()
            var total = 0L
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val data = zip.readBytes()
                    total += data.size
                    if (total > MAX_TOTAL_BYTES) throw ConversionException("File is too large")
                    map[normalize(entry.name)] = data
                }
            }
            if (map.isEmpty()) throw ConversionException("Not a valid Office file")
            return OoxmlPackage(map)
        }

        fun read(bytes: ByteArray) = read(ByteArrayInputStream(bytes))

        private fun normalize(path: String) = path.trimStart('/')

        internal fun resolve(baseDir: String, target: String): String {
            if (target.startsWith("/")) return target.trimStart('/')
            val parts = ArrayList<String>()
            if (baseDir.isNotEmpty()) parts.addAll(baseDir.split('/'))
            for (seg in target.split('/')) {
                when (seg) {
                    "", "." -> {}
                    ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                    else -> parts.add(seg)
                }
            }
            return parts.joinToString("/")
        }

        fun parseXml(bytes: ByteArray): Document {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            }
            return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        }
    }
}

class ConversionException(message: String) : Exception(message)

// ---- DOM helpers (match by local name, ignoring namespace prefixes) ----

internal val Node.local: String get() = localName ?: nodeName.substringAfter(':')

internal fun Element.childElements(name: String? = null): List<Element> {
    val out = ArrayList<Element>()
    var n = firstChild
    while (n != null) {
        if (n is Element && (name == null || n.local == name)) out.add(n)
        n = n.nextSibling
    }
    return out
}

internal fun Element.child(name: String): Element? {
    var n = firstChild
    while (n != null) {
        if (n is Element && n.local == name) return n
        n = n.nextSibling
    }
    return null
}

/** All descendant elements with the given local name, in document order. */
internal fun Element.descendants(name: String): List<Element> {
    val out = ArrayList<Element>()
    fun walk(e: Element) {
        for (c in e.childElements()) {
            if (c.local == name) out.add(c)
            walk(c)
        }
    }
    walk(this)
    return out
}

/** Attribute by local name, regardless of prefix (e.g. w:val, r:embed). */
internal fun Element.attr(name: String): String? {
    val attrs = attributes
    for (i in 0 until attrs.length) {
        val a = attrs.item(i)
        if (a.local == name) return a.nodeValue
    }
    return null
}

/**
 * A relationship-namespace attribute such as r:id / r:embed. Needed because elements like
 * p:sldId carry both a plain `id` and an `r:id`.
 */
internal fun Element.relAttr(name: String): String? {
    val attrs = attributes
    for (i in 0 until attrs.length) {
        val a = attrs.item(i)
        if (a.local == name && (a.namespaceURI?.contains("relationships") == true || a.nodeName.startsWith("r:"))) return a.nodeValue
    }
    return null
}

internal fun escapeHtml(s: String): String {
    val sb = StringBuilder(s.length + 16)
    for (c in s) when (c) {
        '<' -> sb.append("&lt;")
        '>' -> sb.append("&gt;")
        '&' -> sb.append("&amp;")
        '"' -> sb.append("&quot;")
        else -> sb.append(c)
    }
    return sb.toString()
}
