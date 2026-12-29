package jab.gitlife

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan

object MarkdownRenderer {
    fun render(markdown: String, accentColor: Int, codeBgTextColor: Int): CharSequence {
        val out = SpannableStringBuilder()
        val lines = markdown.replace("\r\n", "\n").split("\n")
        for ((index, rawLine) in lines.withIndex()) {
            val line = rawLine.trimEnd()
            val start = out.length
            when {
                line.startsWith("### ") -> {
                    appendInline(out, line.removePrefix("### "), accentColor, codeBgTextColor)
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(RelativeSizeSpan(1.06f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                line.startsWith("## ") -> {
                    appendInline(out, line.removePrefix("## "), accentColor, codeBgTextColor)
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(RelativeSizeSpan(1.14f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                line.startsWith("# ") -> {
                    appendInline(out, line.removePrefix("# "), accentColor, codeBgTextColor)
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(RelativeSizeSpan(1.22f), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                    out.append("• ")
                    out.setSpan(ForegroundColorSpan(accentColor), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val body = line.trimStart().substring(2)
                    appendInline(out, body, accentColor, codeBgTextColor)
                }
                else -> {
                    appendInline(out, line, accentColor, codeBgTextColor)
                }
            }
            if (index < lines.lastIndex) out.append("\n")
        }
        return out
    }

    private fun appendInline(out: SpannableStringBuilder, text: String, accentColor: Int, codeColor: Int) {
        var i = 0
        while (i < text.length) {
            if (text.startsWith("**", i)) {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    val s = out.length
                    out.append(text.substring(i + 2, end))
                    out.setSpan(StyleSpan(Typeface.BOLD), s, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 2
                    continue
                }
            }
            if (text[i] == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    val s = out.length
                    out.append(text.substring(i + 1, end))
                    out.setSpan(TypefaceSpan("monospace"), s, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(codeColor), s, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 1
                    continue
                }
            }
            if (text[i] == '[') {
                val close = text.indexOf("](", i + 1)
                val end = if (close > i) text.indexOf(')', close + 2) else -1
                if (close > i && end > close) {
                    val s = out.length
                    out.append(text.substring(i + 1, close))
                    out.setSpan(ForegroundColorSpan(accentColor), s, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 1
                    continue
                }
            }
            out.append(text[i])
            i += 1
        }
    }
}
