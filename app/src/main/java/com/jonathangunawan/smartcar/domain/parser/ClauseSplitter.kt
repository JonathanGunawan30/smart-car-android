package com.jonathangunawan.smartcar.domain.parser

/**
 * Fallback clause splitter untuk classifier berbasis klausa tunggal (mis. test stub).
 * Model utama v2 (`TfliteIntentClassifier`) melakukan BIO sequence tagging langsung tanpa bergantung splitter ini.
 */
object ClauseSplitter {
    private val decimalCommaRegex = Regex("""(\d),(\d)""")
    private val conjunctionSplitRegex = Regex(
        """\s*(?:,|\b(?:kemudian|lalu|terus|trs|trus|habis itu|abis itu|abis tu|setelah itu|sesudah itu|selanjutnya|and then|after that|then|dan)\b)\s*"""
    )
    private val idiomProtectRegex = Regex("""\bmaju\s+terus\s+pantang\s+mundur\b""")
    private val majuTerusRegex = Regex("""\b(maju|jalan|mundur)\s+terus\b""")
    private val terusLurusRegex = Regex("""\bterus\s+lurus\b""")

    private const val IDIOM_PLACEHOLDER = "maju_terus_pantang_mundur"
    private const val TERUS_PLACEHOLDER = "_terus_"

    fun split(text: String): List<String> {
        val normalized = text.lowercase().trim()
        if (normalized.isEmpty()) return emptyList()

        var protected = decimalCommaRegex.replace(normalized, "$1.$2")
        protected = idiomProtectRegex.replace(protected, IDIOM_PLACEHOLDER)
        protected = majuTerusRegex.replace(protected) { "${it.groupValues[1]}${TERUS_PLACEHOLDER}" }
        protected = terusLurusRegex.replace(protected, "${TERUS_PLACEHOLDER}lurus")

        return conjunctionSplitRegex.split(protected)
            .map { part ->
                part.trim()
                    .replace(IDIOM_PLACEHOLDER, "maju terus pantang mundur")
                    .replace(TERUS_PLACEHOLDER, " terus ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
            }
            .filter { it.isNotEmpty() }
    }
}
