package com.agmmtoo.sartenhto.export

/** [shortSide] is the smaller of the output's width and height, or null to keep the video's own size. */
enum class ExportQuality(val shortSide: Int?) {
    Original(null),
    FullHd(1080),
    Hd(720),

    /** Adds the subtitles as a separate track instead of drawing them. */
    Quick(null);

    companion object {
        /** Leaves out sizes that would only enlarge the video. */
        fun availableFor(width: Int, height: Int) =
            entries.filter { it.shortSide == null || it.shortSide < minOf(width, height) }
    }
}
