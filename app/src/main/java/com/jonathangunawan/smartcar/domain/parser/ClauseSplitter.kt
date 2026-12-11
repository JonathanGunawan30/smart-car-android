package com.jonathangunawan.smartcar.domain.parser

object ClauseSplitter {
    private val decimalCommaRegex = Regex("""(\d),(\d)""")
    private val conjunctionSplitRegex =
        Regex("""\s*(?:,|\b(?:kemudian|lalu|terus|habis itu|abis itu|setelah itu|selanjutnya|dan)\b)\s*""")
    private val idiomProtectRegex = Regex("""\bmaju\s+terus\s+pantang\s+mundur\b""")
    private const val IDIOM_PLACEHOLDER = "maju_terus_pantang_mundur"

    fun split(text: String): List<String> {
        val normalized = text.lowercase().trim()
        if (normalized.isEmpty()) return emptyList()

        val withDecimalProtected = decimalCommaRegex.replace(normalized, "$1.$2")
        val withIdiomProtected = idiomProtectRegex.replace(withDecimalProtected, IDIOM_PLACEHOLDER)

        return conjunctionSplitRegex.split(withIdiomProtected)
            .map { it.trim().replace(IDIOM_PLACEHOLDER, "maju terus pantang mundur") }
            .filter { it.isNotEmpty() }
    }
}
