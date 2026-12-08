package com.dockit.convert

import org.w3c.dom.Element
import java.io.InputStream

/**
 * Offline DOCX -> HTML. Supports paragraphs, headings, alignment, bold/italic/underline/strike,
 * font size & colour, bullet/numbered lists (as bullets), hyperlinks, tables and embedded images.
 */
object DocxToHtml {

    fun convert(input: InputStream, title: String = "Document"): String =
        convert(OoxmlPackage.read(input), title)

    fun convert(pkg: OoxmlPackage, title: String = "Document"): String {
        val docPath = "word/document.xml"
        val doc = pkg.xml(docPath) ?: throw ConversionException("Not a Word (.docx) file")
        val body = doc.documentElement.child("body") ?: throw ConversionException("Empty document")
        val ctx = Ctx(pkg, pkg.relationships(docPath), headingStyles(pkg), listStyles(pkg))
        val sb = StringBuilder()
        renderBlocks(body, ctx, sb)
        return HtmlTemplate.wrap(title, sb.toString())
    }

    private class Ctx(
        val pkg: OoxmlPackage,
        val rels: Map<String, String>,
        val headingLevels: Map<String, Int>,
        val listStyles: Set<String>,
    )

    /** Styles that carry numbering themselves (e.g. "List Bullet"), so paragraphs have no numPr. */
    private fun listStyles(pkg: OoxmlPackage): Set<String> {
        val styles = pkg.xml("word/styles.xml")?.documentElement ?: return emptySet()
        return styles.childElements("style").filter { st ->
            val name = st.child("name")?.attr("val")?.lowercase() ?: ""
            st.child("pPr")?.child("numPr") != null || name.startsWith("list bullet") || name.startsWith("list number")
        }.mapNotNull { it.attr("styleId") }.toSet()
    }

    /** styleId -> heading level, from styles.xml (handles localized style ids). */
    private fun headingStyles(pkg: OoxmlPackage): Map<String, Int> {
        val map = HashMap<String, Int>()
        val styles = pkg.xml("word/styles.xml")?.documentElement ?: return map
        for (style in styles.childElements("style")) {
            val id = style.attr("styleId") ?: continue
            val name = style.child("name")?.attr("val")?.lowercase() ?: ""
            val outline = style.child("pPr")?.child("outlineLvl")?.attr("val")?.toIntOrNull()
            val level = when {
                name == "title" -> 1
                name.startsWith("heading ") -> name.removePrefix("heading ").trim().toIntOrNull()
                outline != null -> outline + 1
                else -> null
            }
            if (level != null) map[id] = level.coerceIn(1, 6)
        }
        return map
    }

    private fun renderBlocks(container: Element, ctx: Ctx, sb: StringBuilder) {
        for (el in container.childElements()) {
            when (el.local) {
                "p" -> renderParagraph(el, ctx, sb)
                "tbl" -> renderTable(el, ctx, sb)
                "sdt" -> el.child("sdtContent")?.let { renderBlocks(it, ctx, sb) }
            }
        }
    }

    private fun renderParagraph(p: Element, ctx: Ctx, sb: StringBuilder) {
        val pPr = p.child("pPr")
        val styleId = pPr?.child("pStyle")?.attr("val")
        val level = styleId?.let { ctx.headingLevels[it] ?: builtinHeading(it) }
        val isList = pPr?.child("numPr") != null || (styleId != null && styleId in ctx.listStyles)
        val css = StringBuilder()
        when (pPr?.child("jc")?.attr("val")) {
            "center" -> css.append("text-align:center;")
            "right", "end" -> css.append("text-align:right;")
            "both", "distribute" -> css.append("text-align:justify;")
        }
        pPr?.child("ind")?.let { ind ->
            val left = (ind.attr("left") ?: ind.attr("start"))?.toIntOrNull()
            if (left != null && left > 0 && !isList) css.append("margin-left:${left / 20}pt;")
        }
        val inner = StringBuilder()
        renderInline(p, ctx, inner)

        val tag = if (level != null) "h$level" else "p"
        val cls = if (isList) " class=\"li\"" else ""
        val style = if (css.isNotEmpty()) " style=\"$css\"" else ""
        sb.append('<').append(tag).append(cls).append(style).append('>')
        if (isList) {
            val ilvl = pPr?.child("numPr")?.child("ilvl")?.attr("val")?.toIntOrNull() ?: 0
            if (ilvl > 0) sb.append("<span style=\"display:inline-block;width:${ilvl * 18}pt\"></span>")
            sb.append(if (ilvl % 2 == 0) "•&nbsp;" else "◦&nbsp;")
        }
        sb.append(inner).append("</").append(tag).append(">\n")
    }

    private fun builtinHeading(styleId: String): Int? {
        val s = styleId.lowercase()
        if (s == "title") return 1
        if (s.startsWith("heading")) return s.removePrefix("heading").toIntOrNull()?.coerceIn(1, 6)
        return null
    }

    private fun renderInline(container: Element, ctx: Ctx, sb: StringBuilder) {
        for (el in container.childElements()) {
            when (el.local) {
                "r" -> renderRun(el, ctx, sb)
                "hyperlink" -> {
                    val href = el.relAttr("id")?.let { externalTarget(ctx, it) }
                    if (href != null) sb.append("<a href=\"${escapeHtml(href)}\">")
                    renderInline(el, ctx, sb)
                    if (href != null) sb.append("</a>")
                }
                "ins", "smartTag", "fldSimple", "customXml" -> renderInline(el, ctx, sb)
                "sdt" -> el.child("sdtContent")?.let { renderInline(it, ctx, sb) }
            }
        }
    }

    private fun externalTarget(ctx: Ctx, id: String): String? {
        val relsDoc = ctx.pkg.xml("word/_rels/document.xml.rels") ?: return null
        return relsDoc.documentElement.childElements("Relationship")
            .firstOrNull { it.getAttribute("Id") == id }?.getAttribute("Target")
    }

    private fun renderRun(r: Element, ctx: Ctx, sb: StringBuilder) {
        val rPr = r.child("rPr")
        fun on(name: String): Boolean {
            val e = rPr?.child(name) ?: return false
            val v = e.attr("val")
            return v == null || (v != "0" && v != "false" && v != "none")
        }
        val open = StringBuilder()
        val close = StringBuilder()
        val css = StringBuilder()
        rPr?.child("sz")?.attr("val")?.toIntOrNull()?.let { css.append("font-size:${it / 2.0}pt;") }
        rPr?.child("color")?.attr("val")?.takeIf { it.matches(Regex("[0-9A-Fa-f]{6}")) && it != "000000" }
            ?.let { css.append("color:#$it;") }
        rPr?.child("highlight")?.attr("val")?.takeIf { it != "none" }?.let { css.append("background:$it;") }
        when (rPr?.child("vertAlign")?.attr("val")) {
            "superscript" -> { open.append("<sup>"); close.insert(0, "</sup>") }
            "subscript" -> { open.append("<sub>"); close.insert(0, "</sub>") }
        }
        if (on("b")) { open.append("<b>"); close.insert(0, "</b>") }
        if (on("i")) { open.append("<i>"); close.insert(0, "</i>") }
        if (on("u")) { open.append("<u>"); close.insert(0, "</u>") }
        if (on("strike") || on("dstrike")) { open.append("<s>"); close.insert(0, "</s>") }
        if (css.isNotEmpty()) { open.insert(0, "<span style=\"$css\">"); close.append("</span>") }

        val content = StringBuilder()
        for (el in r.childElements()) {
            when (el.local) {
                "t" -> content.append(escapeHtml(el.textContent).replace("  ", " &nbsp;"))
                "tab" -> content.append("&emsp;")
                "br", "cr" -> content.append(if (el.attr("type") == "page") "<br>" else "<br>")
                "noBreakHyphen" -> content.append("-")
                "drawing", "pict", "object" -> renderImages(el, ctx, content)
                "sym" -> el.attr("char")?.toIntOrNull(16)?.let { content.appendCodePoint(it) }
            }
        }
        if (content.isEmpty()) return
        sb.append(open).append(content).append(close)
    }

    private fun renderImages(el: Element, ctx: Ctx, sb: StringBuilder) {
        // DrawingML: a:blip r:embed ; VML: v:imagedata r:id
        val ids = el.descendants("blip").mapNotNull { it.relAttr("embed") } +
            el.descendants("imagedata").mapNotNull { it.relAttr("id") }
        // Size from wp:extent (EMU)
        val extent = el.descendants("extent").firstOrNull()
        val widthPt = extent?.attr("cx")?.toLongOrNull()?.let { it / 12700.0 }
        for (id in ids) {
            val path = ctx.rels[id] ?: continue
            val uri = ctx.pkg.imageDataUri(path) ?: continue
            val style = if (widthPt != null) " style=\"width:${String.format(java.util.Locale.ROOT, "%.1f", widthPt)}pt;max-width:100%\"" else ""
            sb.append("<img src=\"$uri\"$style>")
        }
    }

    private fun renderTable(tbl: Element, ctx: Ctx, sb: StringBuilder) {
        sb.append("<table>\n")
        for (tr in tbl.childElements("tr")) {
            sb.append("<tr>")
            for (tc in tr.childElements("tc")) {
                val tcPr = tc.child("tcPr")
                val vMerge = tcPr?.child("vMerge")
                if (vMerge != null && vMerge.attr("val") != "restart") continue // continuation cell
                val span = tcPr?.child("gridSpan")?.attr("val")?.toIntOrNull() ?: 1
                val shade = tcPr?.child("shd")?.attr("fill")?.takeIf { it.matches(Regex("[0-9A-Fa-f]{6}")) }
                sb.append("<td")
                if (span > 1) sb.append(" colspan=\"$span\"")
                if (shade != null) sb.append(" style=\"background:#$shade\"")
                sb.append('>')
                renderBlocks(tc, ctx, sb)
                sb.append("</td>")
            }
            sb.append("</tr>\n")
        }
        sb.append("</table>\n")
    }
}
