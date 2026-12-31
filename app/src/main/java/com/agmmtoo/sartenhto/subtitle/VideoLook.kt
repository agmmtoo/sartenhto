package com.agmmtoo.sartenhto.subtitle

/** What is drawn behind the letters so that they stand out from the video. */
enum class TextBacking { None, Outline, Box }

/** Everything drawn over the video except the words themselves. Sizes are fractions of the frame's shorter side. */
data class VideoLook(
    val subtitles: SubtitleStyle = SubtitleStyle(),
    val watermark: Watermark = Watermark(),
)

/** How letters look, whatever they say and wherever they are. Colors are ARGB. */
data class Lettering(
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val backing: TextBacking = TextBacking.Outline,
    val backingColor: Int = 0xFF000000.toInt(),
    /** Only for [TextBacking.Box]. */
    val boxOpacity: Float = 0.6f,
)

data class SubtitleStyle(
    val lettering: Lettering = Lettering(),
    val size: Float = 0.06f,
    /** From 0 at the top of the video to 1 at the bottom. */
    val position: Float = 1f,
) {
    companion object {
        val SIZES = 0.03f..0.12f
    }
}

/** Text shown for the whole video; nothing if [text] is blank. */
data class Watermark(
    val text: String = "",
    /** 0 left, 1 center, 2 right. */
    val column: Int = 2,
    /** 0 top, 1 middle, 2 bottom. */
    val row: Int = 0,
    val lettering: Lettering = Lettering(),
    val size: Float = 0.04f,
    /** Of everything together, including what is behind the text. */
    val opacity: Float = 0.6f,
) {
    companion object {
        val SIZES = 0.02f..0.1f
        val OPACITIES = 0.1f..1f
    }
}
