package dev.airportdata

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.min

/** Which field produced a [AirportSearchResult] match. */
enum class MatchType(val value: String) {
    IATA("iata"),
    ICAO("icao"),
    CITY_CODE("city_code"),
    CITY("city"),
    NAME("name"),
    FUZZY("fuzzy");

    override fun toString(): String = value
}

/**
 * Options for [AirportData.search].
 *
 * @property limit Maximum number of results (1-100, default 10)
 * @property scheduledOnly Only return airports with scheduled commercial service
 * @property types Restrict to these airport types (e.g. "large_airport"); null means all types.
 *   An empty list, or a blank type, is rejected with [AirportDataException]
 * @property countryCode Restrict to a 2-letter country code (case-insensitive)
 * @property fuzzy Allow typo-tolerant matching (default true)
 */
data class SearchOptions(
    val limit: Int = 10,
    val scheduledOnly: Boolean = false,
    val types: List<String>? = null,
    val countryCode: String? = null,
    val fuzzy: Boolean = true
)

/**
 * An airport returned by [AirportData.search], with ranking details.
 *
 * @property score Relevance score (higher is better). Only meaningful for ordering.
 * @property matchType The field that produced the match.
 */
data class AirportSearchResult(
    val airport: Airport,
    val score: Double,
    val matchType: MatchType
)

/** Text normalization shared by search and city lookups (matches airport-data-js). */
internal object TextNormalizer {
    private val TRANSLITERATIONS = mapOf(
        'ø' to "o", 'ł' to "l", 'ß' to "ss", 'đ' to "d", 'æ' to "ae",
        'œ' to "oe", 'ð' to "d", 'þ' to "th", 'ı' to "i"
    )
    private val TRANSLITERATION_REGEX = Regex("[øłßđæœðþı]")
    private val COMBINING_MARKS = Regex("[\\u0300-\\u036f]")
    private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")

    /**
     * Lowercases, strips diacritics ("Zürich" -> "zurich"), folds letters that do not
     * decompose ("Tromsø" -> "tromso"), and collapses punctuation and whitespace.
     */
    fun normalize(value: String): String {
        val folded = TRANSLITERATION_REGEX.replace(value.lowercase()) { TRANSLITERATIONS.getValue(it.value[0]) }
        val stripped = COMBINING_MARKS.replace(Normalizer.normalize(folded, Normalizer.Form.NFD), "")
        return NON_ALPHANUMERIC.replace(stripped, " ").trim()
    }

    /** Strips qualifiers from a municipality: "Paris (Orly, Val-de-Marne)" -> "Paris". */
    fun cityBase(city: String): String = city.split('(', ',')[0].trim()
}

/**
 * Former, English and local city names that differ from the stored municipality,
 * mapped to IATA city codes. Keys are normalized.
 */
internal val CITY_ALIASES: Map<String, List<String>> = mapOf(
    // Former names
    "bangalore" to listOf("BLR"), "bombay" to listOf("BOM"), "madras" to listOf("MAA"),
    "calcutta" to listOf("CCU"), "poona" to listOf("PNQ"), "trivandrum" to listOf("TRV"),
    "cochin" to listOf("COK"), "peking" to listOf("BJS"), "canton" to listOf("CAN"),
    "saigon" to listOf("SGN"), "rangoon" to listOf("RGN"), "kiev" to listOf("IEV"),
    "leningrad" to listOf("LED"),
    // English names where the data uses a local or district name
    "delhi" to listOf("DEL"), "goa" to listOf("GOI", "GOX"), "athens" to listOf("ATH"),
    "brussels" to listOf("BRU"), "taipei" to listOf("TPE"), "nagoya" to listOf("NGO"),
    "macau" to listOf("MFM"), "macao" to listOf("MFM"), "florence" to listOf("FLR"),
    "venice" to listOf("VCE"), "naples" to listOf("NAP"), "cologne" to listOf("CGN"),
    "saint petersburg" to listOf("LED"), "st petersburg" to listOf("LED"), "rio" to listOf("RIO"), "izmir" to listOf("IZM"),
    // Local names where the data uses the English name
    "roma" to listOf("ROM"), "milano" to listOf("MIL"), "moskva" to listOf("MOW"),
    "wien" to listOf("VIE"), "praha" to listOf("PRG"), "lisboa" to listOf("LIS"),
    "geneve" to listOf("GVA"), "bruxelles" to listOf("BRU"), "munchen" to listOf("MUC"),
    "koln" to listOf("CGN")
)

/** Precomputed search keys, importance scores and city indexes for a dataset. */
internal class SearchIndex(private val airports: List<Airport>) {

    private class Key(val name: String, val nameTokens: List<String>, val city: String, val cityBase: String)

    internal class Scored(val index: Int, var score: Double, var matchType: MatchType)

    private val keys: List<Key> = airports.map { airport ->
        val name = TextNormalizer.normalize(airport.airport)
        Key(
            name = name,
            nameTokens = name.split(' ').filter { it.isNotEmpty() },
            city = TextNormalizer.normalize(airport.city),
            cityBase = TextNormalizer.normalize(TextNormalizer.cityBase(airport.city))
        )
    }

    private val importance: DoubleArray = DoubleArray(airports.size) { importanceScore(airports[it]) }

    private val byCity: Map<String, List<Int>>
    private val byCityCode: Map<String, List<Int>>

    init {
        val cities = HashMap<String, MutableList<Int>>()
        val cityCodes = HashMap<String, MutableList<Int>>()
        airports.forEachIndexed { i, airport ->
            if (airport.city.isNotEmpty()) {
                val key = keys[i]
                if (key.city.isNotEmpty()) cities.getOrPut(key.city) { mutableListOf() }.add(i)
                if (key.cityBase.isNotEmpty() && key.cityBase != key.city) {
                    cities.getOrPut(key.cityBase) { mutableListOf() }.add(i)
                }
            }
            if (airport.cityCode.isNotEmpty()) cityCodes.getOrPut(airport.cityCode) { mutableListOf() }.add(i)
        }
        byCity = cities
        byCityCode = cityCodes
    }

    fun normalizedName(index: Int): String = keys[index].name

    /** Airports for a normalized city key (plus aliases), major airports first. */
    fun byCity(key: String): List<Airport> {
        val indices = LinkedHashSet<Int>()
        byCity[key]?.let { indices.addAll(it) }
        CITY_ALIASES[key]?.forEach { code -> byCityCode[code]?.let { indices.addAll(it) } }
        return sortedByImportance(indices.toList())
    }

    /** Airports for an uppercase IATA city code, major airports first. */
    fun byCityCode(code: String): List<Airport> = sortedByImportance(byCityCode[code] ?: emptyList())

    private fun sortedByImportance(indices: List<Int>): List<Airport> =
        indices.sortedByDescending { importance[it] }.map { airports[it] }

    /** Shared ranking for search and autocomplete. [countryCode] must be uppercase. */
    fun rank(query: String, options: SearchOptions, countryCode: String?): List<Scored> {
        val q = TextNormalizer.normalize(query)
        if (q.length < 2) return emptyList()
        val upper = query.trim().uppercase()
        val qTokens = q.split(' ')
        val maxEdits = when {
            q.length >= 8 -> 2
            q.length >= 4 -> 1
            else -> 0
        }
        val typeFilter = options.types?.takeIf { it.isNotEmpty() }?.map { it.trim().lowercase() }?.toSet()
        fun passes(a: Airport): Boolean =
            !(options.scheduledOnly && !a.hasScheduledService) &&
                !(typeFilter != null && a.type.lowercase() !in typeFilter) &&
                !(countryCode != null && a.countryCode != countryCode)

        val matchedCityCodes = LinkedHashSet<String>(CITY_ALIASES[q] ?: emptyList())
        val scored = ArrayList<Scored>()

        // Multi-word typos ("john f kenedy"): every query word must match some name word,
        // as a prefix (0 edits) or within the word's own typo budget, and the summed edits
        // must stay within the whole query's budget.
        val tokenDistances = HashMap<Pair<String, String>, Int>()
        fun tokenDistance(token: String, target: String): Int = tokenDistances.getOrPut(token to target) {
            if (target.startsWith(token)) {
                0
            } else {
                val budget = when {
                    token.length >= 8 -> 2
                    token.length >= 4 -> 1
                    else -> 0
                }
                val d = boundedEditDistance(token, target, budget)
                if (d > budget) maxEdits + 1 else d
            }
        }

        // Every query word must match a different name word; the edits add up and the total
        // must stay within the query's budget ("john f kenedy" -> John F. Kennedy, but not
        // "john john kenedy", which has one "john" too many). The cheapest assignment wins.
        fun multiTokenDistance(nameTokens: List<String>): Int {
            if (qTokens.size > nameTokens.size) return maxEdits + 1
            val candidates = qTokens.map { t ->
                val options = nameTokens.indices
                    .map { j -> tokenDistance(t, nameTokens[j]) to j }
                    .filter { it.first <= maxEdits }
                    .sortedWith(compareBy({ it.first }, { it.second }))
                if (options.isEmpty()) return maxEdits + 1
                options
            }
            // Words with the fewest options first, so dead ends are found early.
            val order = candidates.indices.sortedBy { candidates[it].size }
            var best = maxEdits + 1
            val used = BooleanArray(nameTokens.size)
            fun assign(pos: Int, total: Int) {
                if (total >= best) return
                if (pos == order.size) { best = total; return }
                for ((d, j) in candidates[order[pos]]) {
                    if (total + d >= best) break
                    if (used[j]) continue
                    used[j] = true
                    assign(pos + 1, total + d)
                    used[j] = false
                }
            }
            assign(0, 0)
            return best
        }

        for (i in airports.indices) {
            val a = airports[i]
            if (!passes(a)) continue
            val key = keys[i]
            val hasCity = key.city.isNotEmpty()
            var score = -1.0
            var matchType = MatchType.NAME

            when {
                a.iata.isNotEmpty() && a.iata == upper -> { score = 10000.0; matchType = MatchType.IATA }
                a.icao.isNotEmpty() && a.icao == upper -> { score = 9500.0; matchType = MatchType.ICAO }
                a.cityCode.isNotEmpty() && a.cityCode == upper && upper.length == 3 -> {
                    score = 9000.0; matchType = MatchType.CITY_CODE
                }
                hasCity && (key.city == q || key.cityBase == q) -> {
                    score = 8000.0; matchType = MatchType.CITY
                    if (a.cityCode.isNotEmpty() && a.type != "closed") matchedCityCodes.add(a.cityCode)
                }
                hasCity && key.city.startsWith(q) -> { score = 7000.0; matchType = MatchType.CITY }
                key.name.startsWith(q) -> { score = 6500.0; matchType = MatchType.NAME }
                qTokens.all { t -> key.nameTokens.any { it.startsWith(t) } } &&
                    (qTokens.size == 1 || prefixesDistinctWords(qTokens, key.nameTokens)) -> {
                    score = 5000.0; matchType = MatchType.NAME
                }
                key.name.contains(q) -> { score = 4000.0; matchType = MatchType.NAME }
                hasCity && key.city.contains(q) -> { score = 4000.0; matchType = MatchType.CITY }
                a.iata.isNotEmpty() && q.length == 2 && a.iata.startsWith(upper) -> {
                    score = 3000.0; matchType = MatchType.IATA
                }
                a.icao.isNotEmpty() && upper.length >= 3 && a.icao.startsWith(upper) -> {
                    score = 3000.0; matchType = MatchType.ICAO
                }
                options.fuzzy && maxEdits > 0 -> {
                    var best = maxEdits + 1
                    if (hasCity) best = boundedEditDistance(q, key.city, maxEdits)
                    if (best > 0) {
                        if (qTokens.size == 1) {
                            for (token in key.nameTokens) {
                                best = min(best, boundedEditDistance(q, token, maxEdits))
                                if (best <= 1) break
                            }
                        } else {
                            best = min(best, multiTokenDistance(key.nameTokens))
                        }
                    }
                    if (best <= maxEdits) {
                        score = 1000.0 - best * 200.0; matchType = MatchType.FUZZY
                    }
                }
            }

            if (score < 0) continue
            scored.add(Scored(i, score + importance[i], matchType))
        }

        // Metro expansion: an exact city match ("new york") also pulls in the other airports
        // of that city's IATA metro code (EWR is listed under "Newark" but belongs to NYC).
        if (matchedCityCodes.isNotEmpty()) {
            val byIndex = scored.associateByTo(HashMap()) { it.index }
            for (code in matchedCityCodes) {
                for (i in byCityCode[code] ?: emptyList()) {
                    if (!passes(airports[i])) continue
                    val score = 8000.0 + importance[i]
                    val existing = byIndex[i]
                    if (existing != null) {
                        if (existing.score < score) {
                            existing.score = score
                            existing.matchType = MatchType.CITY_CODE
                        }
                        continue
                    }
                    val entry = Scored(i, score, MatchType.CITY_CODE)
                    scored.add(entry)
                    byIndex[i] = entry
                }
            }
        }

        scored.sortWith(compareByDescending<Scored> { it.score }.thenBy { it.index })
        return scored.take(options.limit)
    }

    private companion object {
        /** Tie-breaker: large scheduled airports first, then IATA-coded, then longer runways. */
        fun importanceScore(a: Airport): Double {
            var score = if (a.iata.isNotEmpty()) 15.0 else 0.0
            val runway = a.runwayLength
            if (runway != null && runway > 0) score += min(runway, 16000) / 1000.0
            score += when (a.type) {
                "large_airport" -> 60.0
                "medium_airport" -> 30.0
                "small_airport" -> 10.0
                "closed" -> -100.0
                else -> -10.0
            }
            if (a.hasScheduledService) score += 40.0
            return score
        }

        /** Levenshtein distance with an early exit once it exceeds [max]. */
        fun boundedEditDistance(a: String, b: String, max: Int): Int {
            if (abs(a.length - b.length) > max) return max + 1
            var prev = IntArray(b.length + 1) { it }
            var curr = IntArray(b.length + 1)
            for (i in 1..a.length) {
                curr[0] = i
                var rowMin = curr[0]
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
                    if (curr[j] < rowMin) rowMin = curr[j]
                }
                if (rowMin > max) return max + 1
                val tmp = prev; prev = curr; curr = tmp
            }
            return prev[b.length]
        }
    }
}

/**
 * Whether each query word starts a different name word ("john john" needs two "john"s).
 * A small bipartite match: a word takes a free name word, or moves its owner elsewhere.
 */
internal fun prefixesDistinctWords(qTokens: List<String>, nameTokens: List<String>): Boolean {
    if (qTokens.size > nameTokens.size) return false
    val owner = IntArray(nameTokens.size) { -1 } // name word -> query word
    fun place(qi: Int, seen: BooleanArray): Boolean {
        for (ni in nameTokens.indices) {
            if (seen[ni] || !nameTokens[ni].startsWith(qTokens[qi])) continue
            seen[ni] = true
            if (owner[ni] < 0 || place(owner[ni], seen)) {
                owner[ni] = qi
                return true
            }
        }
        return false
    }
    return qTokens.indices.all { place(it, BooleanArray(nameTokens.size)) }
}

/** One key per location: the current name for a retired spelling (Europe/Kiev -> Europe/Kyiv). */
internal fun tzKey(name: String): String = TZ_RENAMES[name] ?: name

private val TZ_RETIRED_NAMES: Map<String, List<String>> =
    TZ_RENAMES.entries.groupBy({ it.value }, { it.key }).mapValues { (_, names) -> names.sorted() }

/**
 * Names to try for a stored zone, best first: the current name, its retired spellings, the
 * stored name, then the zone each of those links to in 'backward'. The JDK's tz data knows
 * every name, so the first normally wins; the rest keep the lookup the same as in
 * airport-data-python and the other ports.
 */
internal fun zoneCandidates(name: String): List<String> {
    val current = tzKey(name)
    val names = mutableListOf(current)
    names += TZ_RETIRED_NAMES[current].orEmpty()
    names += name
    names += names.mapNotNull { TZ_BACKWARD_LINKS[it] }
    return names.distinct()
}
