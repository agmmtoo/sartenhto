package com.agmmtoo.sartenhto

import android.graphics.text.PositionedGlyphs
import android.graphics.text.TextRunShaper
import android.text.TextPaint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.agmmtoo.sartenhto.subtitle.subtitleTypeface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A missing letter is drawn as a square, which is glyph 0 of a font. */
@RunWith(AndroidJUnit4::class)
class BurmeseTextTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val paint = TextPaint().apply { typeface = subtitleTypeface(context) }

    private fun shape(text: String): PositionedGlyphs =
        TextRunShaper.shapeTextRun(text, 0, text.length, 0, text.length, 0f, 0f, false, paint)

    private fun PositionedGlyphs.hasSquares() = (0 until glyphCount()).any { getGlyphId(it) == 0 }

    @Test
    fun everyBurmeseLetterComesFromTheBundledFont() {
        val fontSize = context.resources.openRawResource(R.font.noto_sans_myanmar_bold).use { it.readBytes().size }
        val letters = (0x1000..0x109F) + (0xA9E0..0xA9FE) + (0xAA60..0xAA7F)
        for (letter in letters) {
            val name = "U+%04X".format(letter)
            val glyphs = shape(String(Character.toChars(letter)))
            assertTrue(name, glyphs.glyphCount() > 0 && !glyphs.hasSquares())
            for (i in 0 until glyphs.glyphCount()) assertEquals(name, fontSize, glyphs.getFont(i).buffer.capacity())
        }
    }

    @Test
    fun combinesStackedLetters() {
        // Shaped correctly, each of these takes fewer glyphs than it has characters.
        for (word in listOf("မင်္ဂလာပါ", "ဥက္ကဋ္ဌ", "သမ္မတ", "ကျွန်ုပ်", "ဗုဒ္ဓ")) {
            val glyphs = shape(word)
            assertTrue(word, !glyphs.hasSquares() && glyphs.glyphCount() < word.length)
        }
    }

    @Test
    fun otherLanguagesFallBackToThePhonesFonts() {
        for (text in listOf("Hello, World! 123", "Café – “naïve”…", "Tiếng Việt ổn định", "ไทย", "中文", "日本語", "한국어", "😀", "♪")) {
            assertTrue(text, !shape(text).hasSquares())
        }
    }
}
