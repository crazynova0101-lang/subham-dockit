package com.dockit.convert

import org.w3c.dom.Element
import java.io.InputStream

/** Offline XLSX -> HTML: every sheet becomes a heading + table of cell values. */
object XlsxToHtml {
    private const val MAX_ROWS = 5000
    private const val MAX_COLS = 60

    fun convert(input: InputStream, title: String = "Workbook"): String =
        convert(OoxmlPackage.read(input), title)

    fun convert(pkg: OoxmlPackage, title: String = "Workbook"): String {
        val wbPath = "xl/workbook.xml"
        val wb = pkg.xml(wbPath) ?: throw ConversionException("Not an Excel (.xlsx) file")
        val rels = pkg.relationships(wbPath)
        val shared = sharedStrings(pkg)
        val sheets = wb.documentElement.child("sheets")?.childElements("sheet").orEmpty()
        val sb = StringBuilder()
        for (sheet in sheets) {
            if (sheet.attr("state") == "hidden" || sheet.attr("state") == "veryHidden") continue
            val name = sheet.attr("name") ?: "Sheet"
            val path = sheet.relAttr("id")?.let { rels[it] } ?: continue
            val doc = pkg.xml(path) ?: continue
            sb.append("<h2>").append(escapeHtml(name)).append("</h2>\n")
            sb.append(renderSheet(doc.documentElement, shared))
        }
        if (sb.isEmpty()) throw ConversionException("Workbook has no visible sheets")
        return HtmlTemplate.wrap(title, sb.toString(), "h2 { page-break-before: auto; } td.n { text-align: right; }")
    }

    private fun sharedStrings(pkg: OoxmlPackage): List<String> {
        val doc = pkg.xml("xl/sharedStrings.xml") ?: return emptyList()
        return doc.documentElement.childElements("si").map { si ->
            // plain <t> or rich text runs <r><t>
            si.descendants("t").filter { (it.parentNode as? Element)?.local != "rPh" }
                .joinToString("") { it.textContent }
        }
    }

    /** "BC12" -> 0-based column index of "BC". */
    internal fun columnIndex(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (!ch.isLetter()) break
            col = col * 26 + (ch.uppercaseChar() - 'A' + 1)
        }
        return col - 1
    }

    private fun renderSheet(ws: Element, shared: List<String>): String {
        val data = ws.child("sheetData") ?: return "<p></p>"
        val rows = ArrayList<Pair<Int, Map<Int, Pair<String, Boolean>>>>() // rowIdx -> (col -> (text, numeric))
        var maxCol = -1
        var nextRow = 1
        for (row in data.childElements("row")) {
            if (rows.size >= MAX_ROWS) break
            val rIdx = row.attr("r")?.toIntOrNull() ?: nextRow
            nextRow = rIdx + 1
            val cells = HashMap<Int, Pair<String, Boolean>>()
            var nextCol = 0
            for (c in row.childElements("c")) {
                val col = c.attr("r")?.let { columnIndex(it) }?.takeIf { it >= 0 } ?: nextCol
                nextCol = col + 1
                if (col >= MAX_COLS) continue
                val type = c.attr("t")
                val v = c.child("v")?.textContent
                val (text, numeric) = when (type) {
                    "s" -> (v?.toIntOrNull()?.let { shared.getOrNull(it) } ?: "") to false
                    "inlineStr" -> (c.child("is")?.descendants("t")?.joinToString("") { it.textContent } ?: "") to false
                    "b" -> (if (v == "1") "TRUE" else "FALSE") to false
                    "e", "str" -> (v ?: "") to false
                    else -> formatNumber(v) to true
                }
                if (text.isNotEmpty()) {
                    cells[col] = text to numeric
                    if (col > maxCol) maxCol = col
                }
            }
            if (cells.isNotEmpty()) rows.add(rIdx to cells)
        }
        if (rows.isEmpty()) return "<p><i>(empty)</i></p>\n"
        val sb = StringBuilder("<table>\n")
        for ((_, cells) in rows) {
            sb.append("<tr>")
            for (col in 0..maxCol) {
                val cell = cells[col]
                if (cell == null) sb.append("<td></td>")
                else sb.append(if (cell.second) "<td class=\"n\">" else "<td>")
                    .append(escapeHtml(cell.first)).append("</td>")
            }
            sb.append("</tr>\n")
        }
        sb.append("</table>\n")
        return sb.toString()
    }

    private fun formatNumber(v: String?): String {
        if (v == null) return ""
        val d = v.toDoubleOrNull() ?: return v
        if (d == Math.floor(d) && kotlin.math.abs(d) < 1e15) return d.toLong().toString()
        return String.format(java.util.Locale.ROOT, "%.10g", d).trimEnd('0').trimEnd('.').let { if (it.contains('e')) v else it }
    }
}
