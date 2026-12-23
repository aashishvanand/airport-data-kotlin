package dev.airportdata

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.InputStreamReader
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.*

/**
 * A comprehensive library for retrieving airport information by IATA codes, ICAO codes,
 * and various other criteria. Provides easy access to a large dataset of airports worldwide.
 *
 * Thread-safe: uses lazy initialization for data loading and index building.
 *
 * Usage:
 * ```kotlin
 * val airportData = AirportData()
 * val airport = airportData.getAirportByIata("SIN")
 * ```
 */
class AirportData {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    // Lazy-loaded airport list and indexes
    private val airports: List<Airport> by lazy { loadAirports() }
    private val iataIndex: Map<String, List<Int>> by lazy { buildIataIndex() }
    private val icaoIndex: Map<String, List<Int>> by lazy { buildIcaoIndex() }
    private val countryIndex: Map<String, List<Int>> by lazy { buildCountryIndex() }
    private val continentIndex: Map<String, List<Int>> by lazy { buildContinentIndex() }
    private val typeIndex: Map<String, List<Int>> by lazy { buildTypeIndex() }
    private val timezoneIndex: Map<String, List<Int>> by lazy { buildTimezoneIndex() }
    private val searchIndex: SearchIndex by lazy { SearchIndex(airports) }

    companion object {
        private const val EARTH_RADIUS_KM = 6371.0
        private const val RESOURCE_PATH = "/airports.json.gz"
        private val IATA_REGEX = Regex("^[A-Z]{3}$")
        private val ICAO_REGEX = Regex("^[A-Z0-9]{4}$")
        private val COUNTRY_CODE_REGEX = Regex("^[A-Za-z]{2}$")
    }

    // ========================================================================
    // Data Loading
    // ========================================================================

    private fun loadAirports(): List<Airport> {
        val inputStream = this::class.java.getResourceAsStream(RESOURCE_PATH)
            ?: throw AirportDataException("Airport data resource not found: $RESOURCE_PATH")

        val gzipStream = GZIPInputStream(inputStream)
        val reader = InputStreamReader(gzipStream, Charsets.UTF_8)
        val jsonString = reader.use { it.readText() }

        return json.decodeFromString<List<Airport>>(jsonString)
    }

    // ========================================================================
    // Index Building
    // ========================================================================

    private fun buildIataIndex(): Map<String, List<Int>> {
        val index = mutableMapOf<String, MutableList<Int>>()
        airports.forEachIndexed { i, airport ->
            if (airport.iata.isNotEmpty()) {
                index.getOrPut(airport.iata.uppercase()) { mutableListOf() }.add(i)
            }
        }
        return index
    }

    private fun buildIcaoIndex(): Map<String, List<Int>> {
        val index = mutableMapOf<String, MutableList<Int>>()
        airports.forEachIndexed { i, airport ->
            if (airport.icao.isNotEmpty()) {
                index.getOrPut(airport.icao.uppercase()) { mutableListOf() }.add(i)
            }
        }
        return index
    }

    private fun buildCountryIndex(): Map<String, List<Int>> {
        val index = mutableMapOf<String, MutableList<Int>>()
        airports.forEachIndexed { i, airport ->
            if (airport.countryCode.isNotEmpty()) {
                index.getOrPut(airport.countryCode.uppercase()) { mutableListOf() }.add(i)
            }
        }
        return index
    }

    private fun buildContinentIndex(): Map<String, List<Int>> {
        val index = mutableMapOf<String, MutableList<Int>>()
        airports.forEachIndexed { i, airport ->
            if (airport.continent.isNotEmpty()) {
                index.getOrPut(airport.continent.uppercase()) { mutableListOf() }.add(i)
            }
        }
        return index
    }

    private fun buildTypeIndex(): Map<String, List<Int>> {
        val index = mutableMapOf<String, MutableList<Int>>()
        airports.forEachIndexed { i, airport ->
            if (airport.type.isNotEmpty()) {
                index.getOrPut(airport.type.lowercase()) { mutableListOf() }.add(i)
            }
        }
        return index
    }

    private fun buildTimezoneIndex(): Map<String, List<Int>> {
        val index = mutableMapOf<String, MutableList<Int>>()
        airports.forEachIndexed { i, airport ->
            if (airport.time.isNotEmpty()) {
                // Keyed by current name, so Europe/Kiev and Europe/Kyiv find the same airports.
                index.getOrPut(tzKey(airport.time)) { mutableListOf() }.add(i)
            }
        }
        return index
    }

    // ========================================================================
    // Core Search Functions
    // ========================================================================

    /**
     * Finds airports by their 3-letter IATA code.
     *
     * @param iataCode The IATA code to search for (case-insensitive)
     * @return List of airports matching the IATA code
     * @throws AirportDataException if the code format is invalid or no airport is found
     */
    fun getAirportByIata(iataCode: String): List<Airport> {
        val code = iataCode.trim().uppercase()
        if (code.length != 3) {
            throw AirportDataException("Invalid IATA code format: $iataCode. Must be 3 characters.")
        }

        val indices = iataIndex[code]
            ?: throw AirportDataException("No data found for IATA code: $iataCode")

        return indices.map { airports[it] }
    }

    /**
     * Finds airports by their 4-character ICAO code.
     *
     * @param icaoCode The ICAO code to search for (case-insensitive)
     * @return List of airports matching the ICAO code
     * @throws AirportDataException if the code format is invalid or no airport is found
     */
    fun getAirportByIcao(icaoCode: String): List<Airport> {
        val code = icaoCode.trim().uppercase()
        if (code.length != 4) {
            throw AirportDataException("Invalid ICAO code format: $icaoCode. Must be 4 characters.")
        }

        val indices = icaoIndex[code]
            ?: throw AirportDataException("No data found for ICAO code: $icaoCode")

        return indices.map { airports[it] }
    }

    /**
     * Searches for airports by name. Partial, case- and accent-insensitive matching
     * ("Zurich" matches "Zürich"). For city-aware, ranked results use [search].
     *
     * @param query The search query (at least 2 Latin letters or digits)
     * @return List of airports whose names contain the query string
     * @throws AirportDataException if the query has fewer than 2 Latin letters or digits
     */
    fun searchByName(query: String): List<Airport> {
        val normalized = TextNormalizer.normalize(query)
        if (normalized.length < 2) {
            throw AirportDataException("Search query must contain at least 2 Latin letters or digits.")
        }
        val index = searchIndex
        return airports.filterIndexed { i, _ -> index.normalizedName(i).contains(normalized) }
    }

    /**
     * Unified, ranked airport search across codes, cities and names.
     *
     * Ranking: exact IATA > exact ICAO > IATA city/metro code ("NYC", "LON") > exact city >
     * city prefix > name prefix > name word prefix > substring > typo-tolerant match.
     * Within each tier, large airports with scheduled service rank first. Matching is case-
     * and accent-insensitive ("zurich" finds "Zürich"), an exact city match pulls in the rest
     * of the metro area, and common former names are recognized ("Bombay", "Peking", "Roma").
     *
     * ```kotlin
     * airportData.search("New York").map { it.airport.iata }  // [JFK, EWR, LGA, ...]
     * airportData.search("frankfrut").first().airport.iata    // FRA
     * airportData.search("paris", SearchOptions(limit = 3, scheduledOnly = true))
     * ```
     *
     * @param query Search text (at most 100 characters, with at least 2 Latin letters or digits)
     * @param options Limit and filters
     * @return Ranked results, each with a score and match type
     * @throws AirportDataException if the query or options are invalid
     */
    @JvmOverloads
    fun search(query: String, options: SearchOptions = SearchOptions()): List<AirportSearchResult> {
        if (query.codePointCount(0, query.length) > 100) {
            throw AirportDataException("Search query must not exceed 100 characters.")
        }
        if (TextNormalizer.normalize(query).length < 2) {
            throw AirportDataException("Search query must contain at least 2 Latin letters or digits.")
        }
        if (options.limit !in 1..100) {
            throw AirportDataException("Invalid limit. Must be an integer between 1 and 100.")
        }
        if (options.types != null && (options.types.isEmpty() || options.types.any { it.isBlank() })) {
            throw AirportDataException("Invalid types. Expected a non-empty list of airport type strings.")
        }
        val countryCode = options.countryCode?.trim()?.let { cc ->
            if (!COUNTRY_CODE_REGEX.matches(cc)) {
                throw AirportDataException("Invalid countryCode. Expected a 2-letter country code, e.g. 'GB'.")
            }
            cc.uppercase()
        }
        return searchIndex.rank(query, options, countryCode).map {
            AirportSearchResult(airports[it.index], Math.round(it.score * 100) / 100.0, it.matchType)
        }
    }

    /**
     * Finds airports serving a city: a case- and accent-insensitive exact match on the city name,
     * major scheduled-service airports first. Common former and alternative names are recognized
     * ("Bombay", "Bangalore", "Peking", "Athens", "Roma").
     *
     * Some airports list the municipality they are in rather than the metro area they serve
     * (EWR is "Newark"); use [getAirportsByCityCode] for metro areas.
     *
     * @param city City name (e.g. "London", "São Paulo", "sao paulo")
     * @return Matching airports (empty if none)
     * @throws AirportDataException if the city is blank
     */
    fun getAirportsByCity(city: String): List<Airport> {
        val key = TextNormalizer.normalize(city)
        if (key.isEmpty()) throw AirportDataException("City must be a non-empty string.")
        return searchIndex.byCity(key)
    }

    /**
     * Finds all airports sharing an IATA city/metro code ("NYC" -> JFK, EWR, LGA, ...;
     * "LON" -> LHR, LGW, STN, ...), major airports first. Case-insensitive.
     *
     * @param cityCode 3-letter IATA city code
     * @return Matching airports (empty if none)
     * @throws AirportDataException if the code is not 3 letters
     */
    fun getAirportsByCityCode(cityCode: String): List<Airport> {
        val code = cityCode.trim().uppercase()
        if (!IATA_REGEX.matches(code)) {
            throw AirportDataException("Invalid city code format. Please provide a 3-letter code, e.g. 'NYC'.")
        }
        return searchIndex.byCityCode(code)
    }

    // ========================================================================
    // Geographic Functions
    // ========================================================================

    /**
     * Finds airports within a specified radius of given coordinates using the Haversine formula.
     *
     * @param lat Latitude of the center point
     * @param lon Longitude of the center point
     * @param radiusKm Radius in kilometers
     * @param limit Optional maximum number of results (the nearest ones)
     * @return Airports within the radius, nearest first. Use [findNearbyAirportsWithDistance] for distances.
     * @throws AirportDataException if coordinates, radius or limit are invalid
     */
    @JvmOverloads
    fun findNearbyAirports(lat: Double, lon: Double, radiusKm: Double, limit: Int? = null): List<Airport> =
        findNearbyAirportsWithDistance(lat, lon, radiusKm, limit).map { it.airport }

    /**
     * Like [findNearbyAirports], returning each airport with its distance in kilometers, nearest first.
     */
    @JvmOverloads
    fun findNearbyAirportsWithDistance(
        lat: Double,
        lon: Double,
        radiusKm: Double,
        limit: Int? = null
    ): List<NearestAirportResult> {
        if (lat < -90 || lat > 90) {
            throw AirportDataException("Latitude must be between -90 and 90.")
        }
        if (lon < -180 || lon > 180) {
            throw AirportDataException("Longitude must be between -180 and 180.")
        }
        if (radiusKm <= 0) {
            throw AirportDataException("Radius must be positive.")
        }
        if (limit != null && limit < 1) {
            throw AirportDataException("Invalid limit. Must be a positive integer.")
        }

        val results = airports.mapNotNull { airport ->
            val distance = haversineDistance(lat, lon, airport.latitude, airport.longitude)
            if (distance <= radiusKm) NearestAirportResult(airport, distance) else null
        }.sortedBy { it.distance }
        return if (limit != null) results.take(limit) else results
    }

    /**
     * Calculates the great-circle distance between two airports using IATA or ICAO codes.
     *
     * @param code1 IATA or ICAO code of the first airport
     * @param code2 IATA or ICAO code of the second airport
     * @return Distance in kilometers
     * @throws AirportDataException if either airport code is not found
     */
    fun calculateDistance(code1: String, code2: String): Double {
        val airport1 = resolveAirport(code1)
            ?: throw AirportDataException("Airport not found for code: $code1")
        val airport2 = resolveAirport(code2)
            ?: throw AirportDataException("Airport not found for code: $code2")

        return haversineDistance(
            airport1.latitude, airport1.longitude,
            airport2.latitude, airport2.longitude
        )
    }

    /**
     * Finds the single nearest airport to given coordinates, optionally with filters.
     *
     * @param lat Latitude
     * @param lon Longitude
     * @param filters Optional filter criteria (see [AirportFilters])
     * @return The nearest airport with a distance field, or null if no airports match
     * @throws AirportDataException if coordinates or filters are invalid
     */
    @JvmOverloads
    fun findNearestAirport(
        lat: Double,
        lon: Double,
        filters: AirportFilters = AirportFilters()
    ): NearestAirportResult? = findNearestAirportCompiled(lat, lon, AirportFilters.compile(filters))

    /**
     * Finds the single nearest airport to given coordinates using a filter map.
     * Passing `null` runs without filters.
     *
     * @throws AirportDataException if coordinates or filter keys/values are invalid
     */
    @Deprecated("Use findNearestAirport(lat, lon, AirportFilters) for compile-time safety.")
    fun findNearestAirport(
        lat: Double,
        lon: Double,
        filters: Map<String, Any?>?
    ): NearestAirportResult? =
        findNearestAirportCompiled(lat, lon, filters?.let { AirportFilters.compileMap(it) })

    internal fun findNearestAirportCompiled(
        lat: Double,
        lon: Double,
        filters: CompiledFilters?
    ): NearestAirportResult? {
        if (!lat.isFinite() || lat < -90 || lat > 90) {
            throw AirportDataException("Latitude must be between -90 and 90.")
        }
        if (!lon.isFinite() || lon < -180 || lon > 180) {
            throw AirportDataException("Longitude must be between -180 and 180.")
        }

        val candidates = if (filters != null && !filters.isEmpty) {
            airports.asSequence().filter { filters.matches(it) }
        } else {
            airports.asSequence()
        }

        var nearestAirport: Airport? = null
        var nearestDistance = Double.MAX_VALUE

        for (airport in candidates) {
            val dist = haversineDistance(lat, lon, airport.latitude, airport.longitude)
            if (dist < nearestDistance) {
                nearestDistance = dist
                nearestAirport = airport
            }
        }

        return nearestAirport?.let { NearestAirportResult(it, nearestDistance) }
    }

    // ========================================================================
    // Filtering Functions
    // ========================================================================

    /**
     * Finds all airports in a specific country.
     *
     * @param countryCode 2-letter ISO country code
     * @return List of airports in the country
     * @throws AirportDataException if no airports are found
     */
    fun getAirportByCountryCode(countryCode: String): List<Airport> {
        val code = countryCode.trim().uppercase()
        val indices = countryIndex[code]
            ?: throw AirportDataException("No airports found for country code: $countryCode")

        return indices.map { airports[it] }
    }

    /**
     * Finds all airports on a specific continent.
     *
     * @param continentCode 2-letter continent code (AS, EU, NA, SA, AF, OC, AN)
     * @return List of airports on the continent
     * @throws AirportDataException if no airports are found
     */
    fun getAirportByContinent(continentCode: String): List<Airport> {
        val code = continentCode.trim().uppercase()
        val indices = continentIndex[code]
            ?: throw AirportDataException("No airports found for continent code: $continentCode")

        return indices.map { airports[it] }
    }

    /**
     * Finds airports by their type.
     *
     * When type is "airport", returns large_airport, medium_airport, and small_airport combined.
     *
     * @param type Airport type (large_airport, medium_airport, small_airport, heliport, seaplane_base, or "airport" for all)
     * @param limit Optional maximum number of results
     * @return List of airports matching the type
     * @throws AirportDataException if the limit is not positive
     */
    @JvmOverloads
    fun getAirportsByType(type: String, limit: Int? = null): List<Airport> {
        if (limit != null && limit < 1) {
            throw AirportDataException("Invalid limit. Must be a positive integer.")
        }
        val normalizedType = type.trim().lowercase()
        val types = if (normalizedType == "airport") {
            listOf("large_airport", "medium_airport", "small_airport")
        } else {
            listOf(normalizedType)
        }
        val result = types.asSequence()
            .flatMap { typeIndex[it].orEmpty().asSequence() }
            .map { airports[it] }
        return (if (limit != null) result.take(limit) else result).toList()
    }

    /**
     * Finds all airports within a specific timezone.
     *
     * @param timezone IANA timezone identifier (e.g., "Europe/London")
     * @return List of airports in the timezone
     * @throws AirportDataException if no airports are found
     */
    fun getAirportsByTimezone(timezone: String): List<Airport> {
        val tz = timezone.trim()
        val indices = timezoneIndex[tzKey(tz)]
            ?: throw AirportDataException("No airports found for timezone: $timezone")

        return indices.map { airports[it] }
    }

    /**
     * Finds airports matching multiple criteria.
     *
     * @param filters Filter criteria (see [AirportFilters]); defaults to matching all airports
     * @return List of matching airports
     * @throws AirportDataException if any filter value is invalid (e.g. non-finite number)
     */
    @JvmOverloads
    fun findAirports(filters: AirportFilters = AirportFilters()): List<Airport> =
        findAirportsCompiled(AirportFilters.compile(filters))

    /**
     * Finds airports matching criteria supplied as a map.
     *
     * @throws AirportDataException if any filter key is unrecognized or any value has an invalid type
     */
    @Deprecated("Use findAirports(AirportFilters) for compile-time safety.")
    fun findAirports(filters: Map<String, Any?>): List<Airport> =
        findAirportsCompiled(AirportFilters.compileMap(filters))

    internal fun findAirportsCompiled(filters: CompiledFilters): List<Airport> =
        // Copy: the decoded dataset is a mutable list, and the indexes rely on its positions.
        if (filters.isEmpty) airports.toList() else airports.filter { filters.matches(it) }

    // ========================================================================
    // Advanced Functions
    // ========================================================================

    /**
     * Provides up to 10 autocomplete suggestions for search interfaces, ranked like [search]
     * without typo tolerance: IATA/ICAO codes (including partial ICAO codes), cities, metro codes
     * and names, major airports first.
     *
     * @param query Search query (2-100 characters; anything else returns an empty list)
     * @return Up to 10 matching airports
     */
    fun getAutocompleteSuggestions(query: String): List<Airport> {
        if (query.length < 2 || query.length > 100) return emptyList()
        return searchIndex.rank(query, SearchOptions(limit = 10, fuzzy = false), null).map { airports[it.index] }
    }

    /**
     * Gets external links for an airport using IATA or ICAO code.
     *
     * @param code IATA or ICAO code
     * @return AirportLinks with available external links
     * @throws AirportDataException if the airport is not found
     */
    fun getAirportLinks(code: String): AirportLinks {
        val airport = resolveAirport(code)
            ?: throw AirportDataException("Airport not found for code: $code")

        return AirportLinks(
            website = airport.website.ifEmpty { null },
            wikipedia = airport.wikipedia.ifEmpty { null },
            flightradar24 = airport.flightradar24Url.ifEmpty { null },
            radarbox = airport.radarboxUrl.ifEmpty { null },
            flightaware = airport.flightawareUrl.ifEmpty { null }
        )
    }

    // ========================================================================
    // Statistical & Analytical Functions
    // ========================================================================

    /**
     * Gets comprehensive statistics about airports in a specific country.
     *
     * @param countryCode 2-letter ISO country code
     * @return CountryStats with total, byType, withScheduledService, averageRunwayLength, averageElevation, timezones
     * @throws AirportDataException if no airports are found for the country
     */
    fun getAirportStatsByCountry(countryCode: String): CountryStats {
        val code = countryCode.trim().uppercase()
        val indices = countryIndex[code]
            ?: throw AirportDataException("No airports found for country code: $countryCode")

        val countryAirports = indices.map { airports[it] }
        return computeCountryStats(countryAirports)
    }

    /**
     * Gets comprehensive statistics about airports on a specific continent.
     *
     * @param continentCode 2-letter continent code
     * @return ContinentStats with total, byType, byCountry, withScheduledService, averageRunwayLength, averageElevation, timezones
     * @throws AirportDataException if no airports are found for the continent
     */
    fun getAirportStatsByContinent(continentCode: String): ContinentStats {
        val code = continentCode.trim().uppercase()
        val indices = continentIndex[code]
            ?: throw AirportDataException("No airports found for continent code: $continentCode")

        val continentAirports = indices.map { airports[it] }
        return computeContinentStats(continentAirports)
    }

    /**
     * Gets the largest airports on a continent sorted by runway length or elevation.
     *
     * @param continentCode 2-letter continent code
     * @param limit Maximum number of airports to return (default 10)
     * @param sortBy Sort criteria: "runway" or "elevation" (default "runway")
     * @return List of airports sorted by the specified criteria
     */
    fun getLargestAirportsByContinent(
        continentCode: String,
        limit: Int = 10,
        sortBy: String = "runway"
    ): List<Airport> {
        val code = continentCode.trim().uppercase()
        val indices = continentIndex[code]
            ?: throw AirportDataException("No airports found for continent code: $continentCode")

        val continentAirports = indices.map { airports[it] }

        return when (sortBy.lowercase()) {
            "elevation" -> continentAirports
                .sortedByDescending { it.elevationFt ?: 0 }
                .take(limit)
            else -> continentAirports
                .sortedByDescending { it.runwayLength ?: 0 }
                .take(limit)
        }
    }

    // ========================================================================
    // Bulk Operations
    // ========================================================================

    /**
     * Fetches multiple airports by their IATA or ICAO codes in one call.
     *
     * @param codes List of IATA or ICAO codes
     * @return List of Airport objects (null for codes not found), maintaining input order
     */
    fun getMultipleAirports(codes: List<String>): List<Airport?> {
        return codes.map { code -> resolveAirport(code) }
    }

    /**
     * Calculates distances between all pairs of airports in a list.
     *
     * @param codes List of IATA or ICAO codes (minimum 2)
     * @return DistanceMatrix with airport info and distance pairs
     * @throws AirportDataException if less than 2 codes provided or any code is invalid
     */
    fun calculateDistanceMatrix(codes: List<String>): DistanceMatrix {
        if (codes.size < 2) {
            throw AirportDataException("At least 2 airport codes are required for a distance matrix.")
        }

        val resolvedAirports = codes.map { code ->
            resolveAirport(code)
                ?: throw AirportDataException("Airport not found for code: $code")
        }

        val airportInfos = resolvedAirports.mapIndexed { i, airport ->
            AirportInfo(
                code = codes[i].trim().uppercase(),
                name = airport.airport,
                iata = airport.iata,
                icao = airport.icao
            )
        }

        val distances = mutableMapOf<String, MutableMap<String, Double>>()
        for (i in resolvedAirports.indices) {
            val codeI = codes[i].trim().uppercase()
            distances[codeI] = mutableMapOf()

            for (j in resolvedAirports.indices) {
                val codeJ = codes[j].trim().uppercase()
                if (i == j) {
                    distances[codeI]!![codeJ] = 0.0
                } else {
                    val dist = haversineDistance(
                        resolvedAirports[i].latitude, resolvedAirports[i].longitude,
                        resolvedAirports[j].latitude, resolvedAirports[j].longitude
                    )
                    distances[codeI]!![codeJ] = Math.round(dist).toDouble()
                }
            }
        }

        return DistanceMatrix(airports = airportInfos, distances = distances)
    }

    // ========================================================================
    // Validation & Utilities
    // ========================================================================

    /**
     * Validates if an IATA code exists in the database.
     *
     * @param code The IATA code to validate (case-insensitive)
     * @return true if valid and exists, false otherwise
     */
    fun validateIataCode(code: String): Boolean {
        val normalized = code.trim().uppercase()
        if (!IATA_REGEX.matches(normalized)) return false
        return iataIndex.containsKey(normalized)
    }

    /**
     * Validates if an ICAO code exists in the database.
     *
     * @param code The ICAO code to validate (case-insensitive)
     * @return true if valid and exists, false otherwise
     */
    fun validateIcaoCode(code: String): Boolean {
        val normalized = code.trim().uppercase()
        if (!ICAO_REGEX.matches(normalized)) return false
        return icaoIndex.containsKey(normalized)
    }

    /**
     * Gets the count of airports matching the given filters without fetching all data.
     *
     * @param filters Optional filter criteria (see [AirportFilters])
     * @return Count of matching airports
     * @throws AirportDataException if any filter value is invalid
     */
    @JvmOverloads
    fun getAirportCount(filters: AirportFilters = AirportFilters()): Int =
        getAirportCountCompiled(AirportFilters.compile(filters))

    /**
     * Gets the count of airports matching criteria supplied as a map.
     * Passing `null` returns the total number of airports.
     *
     * @throws AirportDataException if any filter key is unrecognized or any value has an invalid type
     */
    @Deprecated("Use getAirportCount(AirportFilters) for compile-time safety.")
    fun getAirportCount(filters: Map<String, Any?>?): Int =
        if (filters == null) airports.size else getAirportCountCompiled(AirportFilters.compileMap(filters))

    internal fun getAirportCountCompiled(filters: CompiledFilters): Int =
        if (filters.isEmpty) airports.size else airports.count { filters.matches(it) }

    /**
     * Checks if an airport has scheduled commercial service.
     *
     * @param code IATA or ICAO code
     * @return true if the airport has scheduled service
     * @throws AirportDataException if the airport is not found
     */
    fun isAirportOperational(code: String): Boolean {
        val airport = resolveAirport(code)
            ?: throw AirportDataException("Airport not found for code: $code")

        return airport.hasScheduledService
    }

    // ========================================================================
    // Time Zone & Local Time
    // ========================================================================

    /** The airport's stored zone name and a [ZoneId] for it. */
    private fun airportZoneNamed(code: String): Pair<String, ZoneId> {
        val airport = resolveAirport(code)
            ?: throw AirportDataException("Airport not found for code: $code")
        for (name in zoneCandidates(airport.time)) {
            try {
                return airport.time to ZoneId.of(name)
            } catch (e: DateTimeException) {
                continue
            }
        }
        throw AirportDataException("Unknown time zone '${airport.time}' for airport $code")
    }

    private fun airportZone(code: String): ZoneId = airportZoneNamed(code).second

    /**
     * Whether [instant] is shifted from its zone's standard offset.
     *
     * The standard offset is the lower of the January/July offsets, which works in both
     * hemispheres and counts a temporary backward shift (Morocco's Ramadan change, a
     * negative DST) as DST.
     *
     * A permanent change of the standard offset is not DST. When the new offset holds from
     * the instant through all of the next year (checked on the 1st and 15th of each
     * remaining month, which a temporary shift such as Morocco's Ramadan change fails): a backward change is the new standard (Moscow, October 2014;
     * Morocco, October 2026); a forward one asks the zone's DST flag, which tells a DST
     * period later made permanent (Turkey, summer 2016) from a new standard (Turkey after
     * September 2016). The flag is only read for forward shifts because zones with negative
     * DST set it differently depending on how the tz database was compiled.
     * Same rule as airport-data-js and airport-data-python.
     */
    private fun isDaylightSaving(zone: ZoneId, instant: Instant, year: Int, offset: Int): Boolean {
        fun offsets(y: Int): Pair<Int, Int> {
            fun at(month: Int) = zone.rules
                .getOffset(LocalDateTime.of(y, month, 1, 0, 0).toInstant(ZoneOffset.UTC)).totalSeconds
            return at(1) to at(7)
        }
        val (jan, jul) = offsets(year)
        val standard = min(jan, jul)
        if (offset == standard) return false
        // A temporary shift (Morocco's Ramadan change, about a month) ends before 1 January.
        fun holdsUntilNextYear() = (1..12).all { month ->
            listOf(1, 15).all { day ->
                val d = LocalDateTime.of(year, month, day, 0, 0).toInstant(ZoneOffset.UTC)
                !d.isAfter(instant) || zone.rules.getOffset(d).totalSeconds == offset
            }
        }
        if (year < 9999 && offsets(year + 1) == offset to offset && holdsUntilNextYear()) {
            return offset > standard && zone.rules.isDaylightSavings(instant)
        }
        return true
    }

    /**
     * Gets an airport's real UTC offset at a given moment, accounting for daylight saving time.
     * Prefer this over [Airport.utc], which is a July snapshot.
     *
     * ```kotlin
     * airportData.getUtcOffset("JFK", Instant.parse("2026-07-01T12:00:00Z")) // -4.0 (EDT)
     * airportData.getUtcOffset("JFK", Instant.parse("2026-12-01T12:00:00Z")) // -5.0 (EST)
     * ```
     *
     * @param code IATA or ICAO code
     * @param instant The instant to evaluate (default: now)
     * @return Offset in hours (e.g. -5.0, 5.5)
     * @throws AirportDataException if the airport is not found
     */
    @JvmOverloads
    fun getUtcOffset(code: String, instant: Instant = Instant.now()): Double {
        val zone = airportZone(code)
        return zone.rules.getOffset(instant).totalSeconds / 3600.0
    }

    /**
     * Gets the local date and time at an airport, accounting for daylight saving time.
     *
     * @param code IATA or ICAO code
     * @param instant The instant to convert (default: now)
     * @return Local time details
     * @throws AirportDataException if the airport is not found
     */
    @JvmOverloads
    fun getLocalTime(code: String, instant: Instant = Instant.now()): AirportLocalTime {
        val (zoneName, zone) = airportZoneNamed(code)
        val local = instant.atZone(zone).withNano(0)
        val offset = local.offset.totalSeconds

        val minutes = abs(offset) / 60
        // Locale.ROOT: an ISO offset needs ASCII digits whatever the default locale.
        val offsetString = "%s%02d:%02d".format(Locale.ROOT, if (offset < 0) "-" else "+", minutes / 60, minutes % 60)
        val date = local.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val time = local.format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT))
        return AirportLocalTime(
            timeZone = zoneName,
            // A historical offset can have seconds (LMT); keep them so iso names the same instant.
            iso = "${date}T$time$offsetString" + if (abs(offset) % 60 != 0) ":%02d".format(Locale.ROOT, abs(offset) % 60) else "",
            date = date,
            time = time,
            utcOffset = offset / 3600.0,
            utcOffsetString = offsetString,
            isDst = isDaylightSaving(zone, instant, local.year, offset),
            local = local
        )
    }

    /**
     * Formats an instant in an airport's local time.
     *
     * With no [pattern], uses the localized [dateStyle] and [timeStyle] (default medium date,
     * short time: "Nov 10, 2026, 9:00 AM" in [Locale.US]). Pass null for either style to omit it.
     * With a [pattern] (a [DateTimeFormatter] pattern such as "HH:mm z"), the styles are ignored.
     *
     * @param code IATA or ICAO code
     * @param instant The instant to format (default: now)
     * @param locale Locale for month/day names and localized styles (default: [Locale.US])
     * @throws AirportDataException if the airport is not found or the format is invalid
     */
    @JvmOverloads
    fun formatAirportTime(
        code: String,
        instant: Instant = Instant.now(),
        locale: Locale = Locale.US,
        dateStyle: FormatStyle? = FormatStyle.MEDIUM,
        timeStyle: FormatStyle? = FormatStyle.SHORT,
        pattern: String? = null
    ): String {
        val zone = airportZone(code)
        val formatter = try {
            when {
                pattern != null -> DateTimeFormatter.ofPattern(pattern, locale)
                dateStyle != null && timeStyle != null -> DateTimeFormatter.ofLocalizedDateTime(dateStyle, timeStyle)
                dateStyle != null -> DateTimeFormatter.ofLocalizedDate(dateStyle)
                timeStyle != null -> DateTimeFormatter.ofLocalizedTime(timeStyle)
                else -> throw AirportDataException("Provide a pattern, a dateStyle or a timeStyle.")
            }.withLocale(locale)
        } catch (e: IllegalArgumentException) {
            throw AirportDataException("Invalid date/time pattern: ${e.message}")
        }
        return try {
            instant.atZone(zone).format(formatter)
        } catch (e: DateTimeException) {
            throw AirportDataException("Invalid date/time format: ${e.message}")
        }
    }

    // ========================================================================
    // LLM Tool Execution
    // ========================================================================

    /**
     * Executes an LLM tool call by name using the JSON Schema definitions in [airportTools].
     *
     * Validates arguments against the tool's schema (required fields, types, ranges, lengths,
     * patterns, enums, and array bounds) before dispatching to the corresponding method.
     *
     * @param name One of the tool names in [airportTools]
     * @param args Argument map shaped like the tool's JSON Schema
     * @return The return value of the underlying [AirportData] method
     * @throws AirportDataException if the tool name is unknown or arguments fail validation
     */
    @JvmOverloads
    fun executeTool(name: String, args: Map<String, Any?> = emptyMap()): Any? =
        AirportToolExecutor.execute(this, name, args)

    /**
     * Executes an LLM tool call by name using a kotlinx.serialization [JsonObject] of arguments.
     *
     * @throws AirportDataException if the tool name is unknown or arguments fail validation
     */
    fun executeTool(name: String, args: JsonObject): Any? =
        AirportToolExecutor.execute(this, name, args.toPlainMap())

    // ========================================================================
    // Internal Helpers
    // ========================================================================

    /**
     * Resolves an airport by either IATA or ICAO code.
     */
    private fun resolveAirport(code: String): Airport? {
        val trimmed = code.trim().uppercase()
        return when (trimmed.length) {
            3 -> iataIndex[trimmed]?.firstOrNull()?.let { airports[it] }
            4 -> icaoIndex[trimmed]?.firstOrNull()?.let { airports[it] }
            else -> null
        }
    }

    /**
     * Haversine formula to calculate the great-circle distance between two points.
     */
    private fun haversineDistance(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_KM * c
    }

    /**
     * Computes country-level statistics.
     */
    private fun computeCountryStats(countryAirports: List<Airport>): CountryStats {
        val byType = countryAirports.groupBy { it.type }
            .mapValues { it.value.size }

        val withScheduledService = countryAirports.count { it.hasScheduledService }

        val runwayLengths = countryAirports.mapNotNull { it.runwayLength }
        val averageRunwayLength = if (runwayLengths.isNotEmpty()) {
            runwayLengths.average()
        } else 0.0

        val elevations = countryAirports.mapNotNull { it.elevationFt }
        val averageElevation = if (elevations.isNotEmpty()) {
            elevations.average()
        } else 0.0

        val timezones = countryAirports.map { it.time }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()

        return CountryStats(
            total = countryAirports.size,
            byType = byType,
            withScheduledService = withScheduledService,
            averageRunwayLength = averageRunwayLength,
            averageElevation = averageElevation,
            timezones = timezones
        )
    }

    /**
     * Computes continent-level statistics.
     */
    private fun computeContinentStats(continentAirports: List<Airport>): ContinentStats {
        val byType = continentAirports.groupBy { it.type }
            .mapValues { it.value.size }

        val byCountry = continentAirports.groupBy { it.countryCode }
            .mapValues { it.value.size }
            .filter { it.key.isNotEmpty() }

        val withScheduledService = continentAirports.count { it.hasScheduledService }

        val runwayLengths = continentAirports.mapNotNull { it.runwayLength }
        val averageRunwayLength = if (runwayLengths.isNotEmpty()) {
            runwayLengths.average()
        } else 0.0

        val elevations = continentAirports.mapNotNull { it.elevationFt }
        val averageElevation = if (elevations.isNotEmpty()) {
            elevations.average()
        } else 0.0

        val timezones = continentAirports.map { it.time }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()

        return ContinentStats(
            total = continentAirports.size,
            byType = byType,
            byCountry = byCountry,
            withScheduledService = withScheduledService,
            averageRunwayLength = averageRunwayLength,
            averageElevation = averageElevation,
            timezones = timezones
        )
    }
}

/**
 * Result of findNearestAirport, wrapping an Airport with its distance.
 */
data class NearestAirportResult(
    val airport: Airport,
    val distance: Double
) {
    // Delegate all Airport properties for convenience
    val iata: String get() = airport.iata
    val icao: String get() = airport.icao
    val time: String get() = airport.time
    val countryCode: String get() = airport.countryCode
    val continent: String get() = airport.continent
    val airportName: String get() = airport.airport
    val latitude: Double get() = airport.latitude
    val longitude: Double get() = airport.longitude
    val elevationFt: Int? get() = airport.elevationFt
    val type: String get() = airport.type
    val scheduledService: String get() = airport.scheduledService
    val hasScheduledService: Boolean get() = airport.hasScheduledService
    val wikipedia: String get() = airport.wikipedia
    val website: String get() = airport.website
    val runwayLength: Int? get() = airport.runwayLength
    val flightradar24Url: String get() = airport.flightradar24Url
    val radarboxUrl: String get() = airport.radarboxUrl
    val flightawareUrl: String get() = airport.flightawareUrl
}
