package com.dockit.convert

object HtmlTemplate {
    /** Wraps body HTML in a printable document with sane default styles. */
    fun wrap(title: String, body: String, extraCss: String = ""): String = """
<!DOCTYPE html>
<html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escapeHtml(title)}</title>
<style>
  html, body { margin: 0; padding: 0; background: #fff; color: #111; }
  body { font-family: "Noto Sans", "Noto Sans Devanagari", Roboto, Arial, sans-serif; font-size: 11pt; line-height: 1.4; padding: 32px 40px; word-wrap: break-word; }
  p { margin: 0 0 6pt 0; min-height: 1em; }
  h1, h2, h3, h4, h5, h6 { margin: 12pt 0 6pt 0; line-height: 1.2; }
  img { max-width: 100%; height: auto; }
  table { border-collapse: collapse; margin: 6pt 0; max-width: 100%; }
  td, th { border: 1px solid #999; padding: 3px 6px; vertical-align: top; font-size: 10pt; }
  td p { margin: 0; }
  .li { padding-left: 1.4em; text-indent: -1.0em; }
  $extraCss
</style></head>
<body>
$body
</body></html>
""".trimIndent()

    fun fromPlainText(title: String, text: String): String {
        val body = "<pre style=\"white-space:pre-wrap;font-family:inherit;margin:0\">" + escapeHtml(text) + "</pre>"
        return wrap(title, body)
    }
}
