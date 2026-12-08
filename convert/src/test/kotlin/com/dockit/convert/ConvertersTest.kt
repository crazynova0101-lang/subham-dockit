package com.dockit.convert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ConvertersTest {

    private fun zip(vararg files: Pair<String, String>, binary: Map<String, ByteArray> = emptyMap()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, content) in files) {
                z.putNextEntry(ZipEntry(name)); z.write(content.toByteArray()); z.closeEntry()
            }
            for ((name, content) in binary) {
                z.putNextEntry(ZipEntry(name)); z.write(content); z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val W = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
        "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
        "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
        "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)

    @Test
    fun docx_headings_formatting_lists_tables_images() {
        val doc = """<?xml version="1.0" encoding="UTF-8"?>
<w:document $W><w:body>
  <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Mera Title</w:t></w:r></w:p>
  <w:p><w:pPr><w:jc w:val="center"/></w:pPr>
     <w:r><w:rPr><w:b/></w:rPr><w:t>Bold</w:t></w:r>
     <w:r><w:rPr><w:i/><w:color w:val="FF0000"/></w:rPr><w:t xml:space="preserve"> red italic &amp; &lt;tag&gt;</w:t></w:r>
     <w:r><w:rPr><w:b w:val="0"/></w:rPr><w:t>notbold</w:t></w:r></w:p>
  <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr><w:r><w:t>Item one</w:t></w:r></w:p>
  <w:p><w:r><w:t>हिंदी टेक्स्ट</w:t></w:r></w:p>
  <w:p><w:pPr><w:pStyle w:val="ListBullet"/></w:pPr><w:r><w:t>Styled bullet</w:t></w:r></w:p>
  <w:tbl><w:tr><w:tc><w:tcPr><w:gridSpan w:val="2"/></w:tcPr><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc></w:tr>
         <w:tr><w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>B2</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
  <w:p><w:r><w:drawing><wp:inline><wp:extent cx="1270000" cy="1270000"/><a:graphic><a:graphicData><a:blip r:embed="rId5"/></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>
</w:body></w:document>"""
        val rels = """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId5" Type="image" Target="media/image1.png"/></Relationships>"""
        val styles = """<?xml version="1.0"?><w:styles $W>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/></w:style>
<w:style w:type="paragraph" w:styleId="ListBullet"><w:name w:val="List Bullet"/><w:pPr><w:numPr><w:numId w:val="1"/></w:numPr></w:pPr></w:style>
</w:styles>"""
        val bytes = zip("word/document.xml" to doc, "word/_rels/document.xml.rels" to rels, "word/styles.xml" to styles,
            binary = mapOf("word/media/image1.png" to PNG))

        val html = DocxToHtml.convert(bytes.inputStream(), "t")
        assertTrue(html, html.contains("<h1>Mera Title</h1>"))
        assertTrue(html.contains("text-align:center"))
        assertTrue(html.contains("<b>Bold</b>"))
        assertTrue(html.contains("color:#FF0000"))
        assertTrue(html.contains("&amp; &lt;tag&gt;"))
        assertFalse(html.contains("<b>notbold"))
        assertTrue(html.contains("•&nbsp;Item one"))
        assertTrue(html.contains("हिंदी टेक्स्ट"))
        assertTrue(html.contains("•&nbsp;Styled bullet"))
        assertTrue(html.contains("colspan=\"2\""))
        assertTrue(html.contains("<td><p>B2</p>"))
        assertTrue(html.contains("data:image/png;base64,"))
        assertTrue(html.contains("width:100.0pt"))
    }

    @Test
    fun xlsx_sheets_shared_strings_and_numbers() {
        val wb = """<?xml version="1.0"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="Hisab" sheetId="1" r:id="rId1"/><sheet name="Hidden" sheetId="2" state="hidden" r:id="rId2"/></sheets></workbook>"""
        val rels = """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="ws" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="ws" Target="/xl/worksheets/sheet2.xml"/></Relationships>"""
        val ss = """<?xml version="1.0"?><sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<si><t>Naam</t></si><si><r><t>Ra</t></r><r><t>hul</t></r></si></sst>"""
        val sheet = """<?xml version="1.0"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
<row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="inlineStr"><is><t>Amount</t></is></c></row>
<row r="2"><c r="A2" t="s"><v>1</v></c><c r="C2"><v>1500</v></c></row>
<row r="3"><c r="C3"><v>0.25</v></c><c r="B3" t="b"><v>1</v></c></row>
</sheetData></worksheet>"""
        val bytes = zip("xl/workbook.xml" to wb, "xl/_rels/workbook.xml.rels" to rels,
            "xl/sharedStrings.xml" to ss, "xl/worksheets/sheet1.xml" to sheet,
            "xl/worksheets/sheet2.xml" to sheet)
        val html = XlsxToHtml.convert(bytes.inputStream())
        assertTrue(html.contains("<h2>Hisab</h2>"))
        assertFalse(html.contains("Hidden"))
        assertTrue(html.contains("<td>Naam</td><td></td><td>Amount</td>"))
        assertTrue(html.contains("<td>Rahul</td>"))
        assertTrue(html.contains("<td class=\"n\">1500</td>"))
        assertTrue(html.contains("<td class=\"n\">0.25</td>"))
        assertTrue(html.contains("<td>TRUE</td>"))
    }

    @Test
    fun xlsx_column_index() {
        assertEquals(0, XlsxToHtml.columnIndex("A1"))
        assertEquals(25, XlsxToHtml.columnIndex("Z9"))
        assertEquals(26, XlsxToHtml.columnIndex("AA1"))
        assertEquals(54, XlsxToHtml.columnIndex("BC12"))
    }

    @Test
    fun pptx_slides_text_and_pictures() {
        val P = "xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" " +
            "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
        val pres = """<?xml version="1.0"?><p:presentation $P>
<p:sldIdLst><p:sldId id="256" r:id="rId2"/><p:sldId id="257" r:id="rId3"/></p:sldIdLst>
<p:sldSz cx="12192000" cy="6858000"/></p:presentation>"""
        val presRels = """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId2" Type="slide" Target="slides/slide1.xml"/><Relationship Id="rId3" Type="slide" Target="slides/slide2.xml"/></Relationships>"""
        val slide1 = """<?xml version="1.0"?><p:sld $P><p:cSld><p:spTree>
<p:sp><p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
<p:spPr><a:xfrm><a:off x="609600" y="0"/><a:ext cx="6096000" cy="685800"/></a:xfrm></p:spPr>
<p:txBody><a:bodyPr anchor="ctr"/><a:p><a:pPr algn="ctr"/><a:r><a:rPr sz="4000" b="1"/><a:t>Namaste Slide</a:t></a:r></a:p></p:txBody></p:sp>
<p:pic><p:blipFill><a:blip r:embed="rId9"/></p:blipFill><p:spPr><a:xfrm><a:off x="0" y="3429000"/><a:ext cx="6096000" cy="3429000"/></a:xfrm></p:spPr></p:pic>
</p:spTree></p:cSld></p:sld>"""
        val slide1Rels = """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId9" Type="image" Target="../media/image1.png"/></Relationships>"""
        val slide2 = """<?xml version="1.0"?><p:sld $P><p:cSld><p:spTree>
<p:sp><p:nvSpPr><p:cNvPr id="3" name="Body"/><p:cNvSpPr/><p:nvPr><p:ph idx="1"/></p:nvPr></p:nvSpPr><p:spPr/>
<p:txBody><a:bodyPr/><a:p><a:pPr><a:buChar char="•"/></a:pPr><a:r><a:t>Point A</a:t></a:r></a:p></p:txBody></p:sp>
</p:spTree></p:cSld></p:sld>"""
        val bytes = zip("ppt/presentation.xml" to pres, "ppt/_rels/presentation.xml.rels" to presRels,
            "ppt/slides/slide1.xml" to slide1, "ppt/slides/_rels/slide1.xml.rels" to slide1Rels,
            "ppt/slides/slide2.xml" to slide2, binary = mapOf("ppt/media/image1.png" to PNG))
        val r = PptxToHtml.convert(bytes.inputStream())
        assertEquals(2, r.slideCount)
        assertTrue(r.landscape)
        assertEquals(2, Regex("class=\"slide\"").findAll(r.html).count())
        assertTrue(r.html.contains("Namaste Slide"))
        assertTrue(r.html.contains("left:5.000%;top:0.000%;width:50.000%;height:10.000%;"))
        assertTrue(r.html.contains("data:image/png;base64,"))
        assertTrue(r.html.contains("•&nbsp;Point A"))
        assertTrue(r.html.contains("aspect-ratio: 1.7778"))
    }

    @Test
    fun invalid_file_throws() {
        try {
            DocxToHtml.convert("not a zip".byteInputStream())
            throw AssertionError("expected exception")
        } catch (e: ConversionException) { /* ok */ }
    }

    @Test
    fun resolve_relative_paths() {
        assertEquals("ppt/media/a.png", OoxmlPackage.resolve("ppt/slides", "../media/a.png"))
        assertEquals("xl/worksheets/s.xml", OoxmlPackage.resolve("xl", "/xl/worksheets/s.xml"))
        assertEquals("word/media/i.png", OoxmlPackage.resolve("word", "media/i.png"))
    }
}
