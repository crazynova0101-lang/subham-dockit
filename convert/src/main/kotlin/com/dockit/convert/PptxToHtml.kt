package com.dockit.convert

import org.w3c.dom.Element
import java.io.InputStream
import java.util.Locale

/**
 * Offline PPTX -> HTML. Each slide becomes one fixed-aspect box; text boxes and pictures are
 * absolutely positioned using their EMU offsets, so the layout roughly matches the original.
 * Theme colours, gradients, charts and SmartArt are not rendered.
 */
object PptxToHtml {

    data class Result(val html: String, val slideCount: Int, val widthEmu: Long, val heightEmu: Long) {
        val landscape: Boolean get() = widthEmu >= heightEmu
    }

    fun convert(input: InputStream, title: String = "Presentation"): Result =
        convert(OoxmlPackage.read(input), title)

    fun convert(pkg: OoxmlPackage, title: String = "Presentation"): Result {
        val presPath = "ppt/presentation.xml"
        val pres = pkg.xml(presPath) ?: throw ConversionException("Not a PowerPoint (.pptx) file")
        val root = pres.documentElement
        val sz = root.child("sldSz")
        val cx = sz?.attr("cx")?.toLongOrNull() ?: 9144000L
        val cy = sz?.attr("cy")?.toLongOrNull() ?: 6858000L
        val rels = pkg.relationships(presPath)
        val slidePaths = root.child("sldIdLst")?.childElements("sldId").orEmpty()
            .mapNotNull { it.relAttr("id")?.let { id -> rels[id] } }
            .filter { pkg.has(it) }

        val sb = StringBuilder()
        for (path in slidePaths) {
            val slide = pkg.xml(path)?.documentElement ?: continue
            if (slide.attr("show") == "0") continue
            val slideRels = pkg.relationships(path)
            val tree = slide.child("cSld")?.child("spTree") ?: continue
            val bg = slide.child("cSld")?.child("bg")?.descendants("srgbClr")?.firstOrNull()?.attr("val")
            sb.append("<div class=\"slide\"")
            if (bg != null) sb.append(" style=\"background:#$bg\"")
            sb.append(">\n")
            renderTree(tree, Ctx(pkg, slideRels, cx, cy), sb)
            sb.append("</div>\n")
        }
        val count = slidePaths.size
        if (count == 0) throw ConversionException("Presentation has no slides")
        val ratio = String.format(Locale.ROOT, "%.4f", cx.toDouble() / cy)
        val css = """
            body { padding: 0; }
            .slide { position: relative; width: 100%; aspect-ratio: $ratio; overflow: hidden;
                     background: #fff; container-type: inline-size; box-sizing: border-box;
                     border-bottom: 1px solid #ddd; }
            .shape { position: absolute; box-sizing: border-box; overflow: hidden; }
            .shape p { margin: 0; line-height: 1.15; }
            .shape img { width: 100%; height: 100%; object-fit: contain; display: block; }
        """.trimIndent()
        return Result(HtmlTemplate.wrap(title, sb.toString(), css), count, cx, cy)
    }

    private class Ctx(val pkg: OoxmlPackage, val rels: Map<String, String>, val cx: Long, val cy: Long)

    private fun pct(v: Long, total: Long) = String.format(Locale.ROOT, "%.3f%%", v * 100.0 / total)

    private fun renderTree(tree: Element, ctx: Ctx, sb: StringBuilder) {
        for (el in tree.childElements()) {
            when (el.local) {
                "sp" -> renderShape(el, ctx, sb)
                "pic" -> renderPicture(el, ctx, sb)
                "grpSp" -> renderTree(el, ctx, sb) // child offsets are used as-is (approximation)
                "graphicFrame" -> renderGraphicFrame(el, ctx, sb)
            }
        }
    }

    private fun box(el: Element, ctx: Ctx): String? {
        val xfrm = el.child("spPr")?.child("xfrm") ?: el.child("xfrm") ?: return null
        val off = xfrm.child("off") ?: return null
        val ext = xfrm.child("ext") ?: return null
        val x = off.attr("x")?.toLongOrNull() ?: 0
        val y = off.attr("y")?.toLongOrNull() ?: 0
        val w = ext.attr("cx")?.toLongOrNull() ?: 0
        val h = ext.attr("cy")?.toLongOrNull() ?: 0
        return "left:${pct(x, ctx.cx)};top:${pct(y, ctx.cy)};width:${pct(w, ctx.cx)};height:${pct(h, ctx.cy)};"
    }

    private fun placeholderType(el: Element): String? =
        el.descendants("ph").firstOrNull()?.let { it.attr("type") ?: "body" }

    private fun renderShape(sp: Element, ctx: Ctx, sb: StringBuilder) {
        val txBody = sp.child("txBody")
        val ph = placeholderType(sp)
        val isTitle = ph == "title" || ph == "ctrTitle"
        val pos = box(sp, ctx)
        val fill = sp.child("spPr")?.child("solidFill")?.child("srgbClr")?.attr("val")
        val text = txBody?.let { renderText(it, ctx, isTitle) }
        if (text.isNullOrBlank() && fill == null) return
        // Placeholders without their own position inherit it from the layout; use typical defaults.
        val style = StringBuilder(pos ?: when (ph) {
            "ctrTitle" -> "left:8%;top:28%;width:84%;height:22%;text-align:center;display:flex;flex-direction:column;justify-content:flex-end;"
            "subTitle" -> "left:12%;top:53%;width:76%;height:18%;text-align:center;"
            "title" -> "left:5%;top:4%;width:90%;height:16%;"
            else -> "left:5%;top:24%;width:90%;height:70%;"
        })
        if (fill != null) style.append("background:#$fill;")
        when (txBody?.child("bodyPr")?.attr("anchor")) {
            "ctr" -> style.append("display:flex;flex-direction:column;justify-content:center;")
            "b" -> style.append("display:flex;flex-direction:column;justify-content:flex-end;")
        }
        style.append("padding:0.4cqw 0.8cqw;")
        sb.append("<div class=\"shape\" style=\"$style\">").append(text ?: "").append("</div>\n")
    }

    /** Converts a font size in points to container-relative units so text scales with the slide. */
    private fun fontCqw(pt: Double, ctx: Ctx): String {
        val slideWidthPt = ctx.cx / 12700.0
        return String.format(Locale.ROOT, "%.3fcqw", pt / slideWidthPt * 100)
    }

    private fun renderText(txBody: Element, ctx: Ctx, isTitle: Boolean): String {
        val sb = StringBuilder()
        for (p in txBody.childElements("p")) {
            val pPr = p.child("pPr")
            val align = when (pPr?.attr("algn")) {
                "ctr" -> "center"; "r" -> "right"; "just" -> "justify"; else -> null
            }
            val bullet = pPr?.child("buChar")?.attr("char")
            val level = pPr?.attr("lvl")?.toIntOrNull() ?: 0
            val defaultPt = if (isTitle) 36.0 else 20.0 - level * 2
            val runs = StringBuilder()
            var firstSize: Double? = null
            for (r in p.childElements()) {
                when (r.local) {
                    "r", "fld" -> {
                        val rPr = r.child("rPr")
                        val t = r.child("t")?.textContent ?: continue
                        val size = rPr?.attr("sz")?.toIntOrNull()?.div(100.0)
                        if (firstSize == null) firstSize = size
                        val css = StringBuilder()
                        if (size != null) css.append("font-size:${fontCqw(size, ctx)};")
                        if (rPr?.attr("b") == "1") css.append("font-weight:bold;")
                        if (rPr?.attr("i") == "1") css.append("font-style:italic;")
                        if (rPr?.attr("u")?.let { it != "none" } == true) css.append("text-decoration:underline;")
                        rPr?.child("solidFill")?.child("srgbClr")?.attr("val")?.let { css.append("color:#$it;") }
                        if (css.isEmpty()) runs.append(escapeHtml(t))
                        else runs.append("<span style=\"$css\">").append(escapeHtml(t)).append("</span>")
                    }
                    "br" -> runs.append("<br>")
                }
            }
            val pStyle = StringBuilder("font-size:${fontCqw(firstSize ?: defaultPt, ctx)};")
            if (align != null) pStyle.append("text-align:$align;")
            if (isTitle) pStyle.append("font-weight:bold;")
            if (level > 0) pStyle.append(String.format(Locale.ROOT, "margin-left:%.1fcqw;", level * 3.0))
            sb.append("<p style=\"$pStyle\">")
            if (bullet != null && runs.isNotEmpty()) sb.append(escapeHtml(bullet)).append("&nbsp;")
            sb.append(if (runs.isEmpty()) "&nbsp;" else runs).append("</p>")
        }
        return sb.toString()
    }

    private fun renderPicture(pic: Element, ctx: Ctx, sb: StringBuilder) {
        val embed = pic.descendants("blip").firstOrNull()?.relAttr("embed") ?: return
        val path = ctx.rels[embed] ?: return
        val uri = ctx.pkg.imageDataUri(path) ?: return
        val pos = box(pic, ctx) ?: "left:10%;top:10%;width:80%;height:80%;"
        sb.append("<div class=\"shape\" style=\"$pos\"><img src=\"$uri\"></div>\n")
    }

    private fun renderGraphicFrame(frame: Element, ctx: Ctx, sb: StringBuilder) {
        val tbl = frame.descendants("tbl").firstOrNull() ?: return
        val pos = box(frame, ctx) ?: return
        val small = fontCqw(14.0, ctx)
        sb.append("<div class=\"shape\" style=\"$pos\"><table style=\"width:100%;font-size:$small\">")
        for (tr in tbl.childElements("tr")) {
            sb.append("<tr>")
            for (tc in tr.childElements("tc")) {
                if (tc.attr("hMerge") == "1" || tc.attr("vMerge") == "1") continue
                val span = tc.attr("gridSpan")?.toIntOrNull() ?: 1
                val text = tc.descendants("t").joinToString(" ") { it.textContent }
                sb.append(if (span > 1) "<td colspan=\"$span\" style=\"font-size:inherit\">" else "<td style=\"font-size:inherit\">")
                    .append(escapeHtml(text)).append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</table></div>\n")
    }
}
