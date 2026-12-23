package dev.airportdata

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The decoded airports and every index over them. Each part is built on first use.
 *
 * [shared] holds the bundled dataset for the whole process, so any number of [AirportData]
 * instances parse and index it once.
 */
internal class AirportDataset(load: () -> List<Airport>) {

    /** An airport and its distance in kilometers, by position in [airports]. */
    class Hit(val index: Int, val distance: Double)

    val airports: List<Airport> by lazy(load)

    val iataIndex: Map<String, List<Int>> by lazy { indexBy { it.iata.uppercase() } }
    val icaoIndex: Map<String, List<Int>> by lazy { indexBy { it.icao.uppercase() } }
    val countryIndex: Map<String, List<Int>> by lazy { indexBy { it.countryCode.uppercase() } }
    val continentIndex: Map<String, List<Int>> by lazy { indexBy { it.continent.uppercase() } }
    val typeIndex: Map<String, List<Int>> by lazy { indexBy { it.type.lowercase() } }

    /** Keyed by current name, so Europe/Kiev and Europe/Kyiv find the same airports. */
    val timezoneIndex: Map<String, List<Int>> by lazy { indexBy { tzKey(it.time) } }

    val searchIndex: SearchIndex by lazy { SearchIndex(airports) }

    /** Positions in [airports], south to north. */
    private val byLatitude: IntArray by lazy {
        airports.indices.sortedBy { airports[it].latitude }.toIntArray()
    }

    private val largestByContinent = ConcurrentHashMap<Pair<String, Boolean>, List<Airport>>()

    private fun indexBy(key: (Airport) -> String): Map<String, List<Int>> {
        val index = HashMap<String, MutableList<Int>>()
        airports.forEachIndexed { i, airport ->
            val k = key(airport)
            if (k.isNotEmpty()) index.getOrPut(k) { mutableListOf() }.add(i)
        }
        return index
    }

    /** Matching airports in dataset order, checking only the smallest index that applies. */
    fun matching(filters: CompiledFilters): Sequence<Airport> {
        if (filters.isEmpty) return airports.asSequence()
        // An empty value matches airports without the field, which the indexes leave out. Some letters
        // outside ASCII equal an ASCII one when case is ignored, which an exact lookup would miss.
        fun lookup(index: Map<String, List<Int>>, key: String?): List<Int>? =
            if (key.isNullOrEmpty() || key.any { it > '\u007F' }) null else index[key].orEmpty()

        val candidates = listOfNotNull(
            lookup(iataIndex, filters.iata),
            lookup(icaoIndex, filters.icao),
            lookup(countryIndex, filters.countryCode),
            lookup(continentIndex, filters.continent),
            lookup(timezoneIndex, filters.time),
            // "airport" stands for several types.
            lookup(typeIndex, filters.type?.takeIf { it != "airport" })
        ).minByOrNull { it.size }
        val rows = candidates?.asSequence()?.map { airports[it] } ?: airports.asSequence()
        return rows.filter { filters.matches(it) }
    }

    /** A continent's airports, longest runway or highest elevation first. Sorted once, then reused. */
    fun largestOnContinent(continent: String, byElevation: Boolean): List<Airport>? {
        val indices = continentIndex[continent] ?: return null
        return largestByContinent.computeIfAbsent(continent to byElevation) {
            indices.map { airports[it] }
                .sortedByDescending { (if (byElevation) it.elevationFt else it.runwayLength) ?: 0 }
        }
    }

    /** First position in [byLatitude] at or north of [latitude]. */
    private fun firstAtOrAbove(latitude: Double): Int {
        var low = 0
        var high = byLatitude.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (airports[byLatitude[mid]].latitude < latitude) low = mid + 1 else high = mid
        }
        return low
    }

    /** Airports within [radiusKm], nearest first. Only visits the latitude band of the circle. */
    fun within(lat: Double, lon: Double, radiusKm: Double): List<Hit> {
        // A degree of latitude is 111.19 km; 111 makes the box slightly too big, never too small.
        val latDelta = radiusKm / 111
        val cosLat = cos(Math.toRadians(lat))
        val sinLatDelta = sin(Math.toRadians(latDelta))
        // Half-width of the circle in longitude. A circle that holds a pole covers every longitude.
        val checkLon = latDelta < 90 && sinLatDelta < cosLat
        val lonDelta = if (checkLon) Math.toDegrees(asin(sinLatDelta / cosLat)) else 360.0

        val hits = ArrayList<Hit>()
        for (i in firstAtOrAbove(lat - latDelta) until byLatitude.size) {
            val index = byLatitude[i]
            val airport = airports[index]
            if (airport.latitude > lat + latDelta) break
            // The wrapped difference lets the box span the antimeridian.
            if (checkLon && abs((airport.longitude - lon + 540) % 360 - 180) > lonDelta) continue
            val distance = haversineKm(lat, lon, airport.latitude, airport.longitude)
            if (distance <= radiusKm) hits.add(Hit(index, distance))
        }
        hits.sortWith(compareBy<Hit> { it.distance }.thenBy { it.index })
        return hits
    }

    /** The nearest airport, walking away from [lat] until no latitude left can be closer. */
    fun nearest(lat: Double, lon: Double): Hit? {
        var above = firstAtOrAbove(lat)
        var below = above - 1
        var best: Hit? = null
        while (below >= 0 || above < byLatitude.size) {
            val belowDelta = if (below >= 0) lat - airports[byLatitude[below]].latitude else Double.MAX_VALUE
            val aboveDelta = if (above < byLatitude.size) airports[byLatitude[above]].latitude - lat else Double.MAX_VALUE
            val current = best
            if (current != null && min(belowDelta, aboveDelta) * KM_PER_DEGREE > current.distance + 1e-6) break

            val index = if (belowDelta <= aboveDelta) byLatitude[below--] else byLatitude[above++]
            val airport = airports[index]
            val distance = haversineKm(lat, lon, airport.latitude, airport.longitude)
            // On a tie the first airport in the dataset wins, as in a full scan.
            if (current == null || distance < current.distance ||
                (distance == current.distance && index < current.index)
            ) {
                best = Hit(index, distance)
            }
        }
        return best
    }

    companion object {
        private const val EARTH_RADIUS_KM = 6371.0
        private const val KM_PER_DEGREE = EARTH_RADIUS_KM * PI / 180
        private const val RESOURCE_PATH = "/airports.json.gz"

        /** Strict on purpose: the build validates the dataset, so odd values should fail loudly. */
        private val json = Json { ignoreUnknownKeys = true }

        val shared = AirportDataset {
            val stream = AirportDataset::class.java.getResourceAsStream(RESOURCE_PATH)
                ?: throw AirportDataException("Airport data resource not found: $RESOURCE_PATH")
            decode(stream)
        }

        /** Decodes gzipped JSON as it is read, without holding the whole text in memory. */
        @OptIn(ExperimentalSerializationApi::class)
        fun decode(gzipped: InputStream): List<Airport> =
            gzipped.use { raw -> GZIPInputStream(raw).use { json.decodeFromStream<List<Airport>>(it) } }

        /** Great-circle distance between two points, by the haversine formula. */
        fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            // Rounding can push `a` just above 1 for opposite points, which would make the distance NaN.
            return EARTH_RADIUS_KM * 2 * atan2(sqrt(a), sqrt((1 - a).coerceAtLeast(0.0)))
        }
    }
}
