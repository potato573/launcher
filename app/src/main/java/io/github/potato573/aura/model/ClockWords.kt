package io.github.potato573.aura.model

/** Spells out the time for the "words" clock face, in Indonesian or English. */
object ClockWords {

    private val ID = listOf(
        "nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan", "sepuluh", "sebelas",
    )
    private val EN = listOf(
        "oh", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val EN_TENS = listOf("", "", "twenty", "thirty", "forty", "fifty")

    /** Two lines: the hour (12-hour) and the minutes. */
    fun lines(hour: Int, minute: Int, indonesian: Boolean): Pair<String, String> {
        val h = if (hour % 12 == 0) 12 else hour % 12
        val m = when {
            minute == 0 -> if (indonesian) "tepat" else "o\u2019clock"
            minute < 10 -> (if (indonesian) "nol " else "oh ") + number(minute, indonesian)
            else -> number(minute, indonesian)
        }
        return number(h, indonesian) to m
    }

    private fun number(n: Int, indonesian: Boolean): String = if (indonesian) {
        when {
            n < 12 -> ID[n]
            n < 20 -> ID[n - 10] + " belas"
            else -> ID[n / 10] + " puluh" + if (n % 10 == 0) "" else " " + ID[n % 10]
        }
    } else {
        if (n < 20) EN[n] else EN_TENS[n / 10] + if (n % 10 == 0) "" else "-" + EN[n % 10]
    }
}
