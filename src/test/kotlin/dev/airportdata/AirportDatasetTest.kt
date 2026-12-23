package dev.airportdata

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.*

/** The shared dataset, and its indexes checked against full scans. */
class AirportDatasetTest {

    private val dataset = AirportDataset.shared
    private val airports = dataset.airports

    @Test
    fun `instances share one dataset`() {
        assertSame(AirportData().getAirportByIata("SIN").first(), AirportData().getAirportByIata("SIN").first())
    }

    @Test
    fun `concurrent first use loads once`() {
        val loads = AtomicInteger()
        val counted = AirportDataset {
            loads.incrementAndGet()
            airports.take(100)
        }
        val pool = Executors.newFixedThreadPool(8)
        try {
            val sizes = pool.invokeAll(List(32) { Callable { AirportData(counted).getAirportCount() } }).map { it.get() }
            assertEquals(setOf(100), sizes.toSet())
        } finally {
            pool.shutdown()
        }
        assertEquals(1, loads.get())
    }

    @Test
    fun `results are copies of the shared data`() {
        val data = AirportData()
        val before = data.getLargestAirportsByContinent("AN", 1000)
        for (result in listOf(
            data.findAirports(),
            data.findAirports(AirportFilters(countryCode = "SG")),
            data.getLargestAirportsByContinent("AN", 1000),
            data.getAirportByIata("SIN"),
            data.getAirportsByTimezone("Asia/Singapore")
        )) {
            (result as? MutableList<Airport>)?.runCatching { clear() }
        }
        assertEquals(before, data.getLargestAirportsByContinent("AN", 1000))
        assertEquals(airports.size, data.getAirportCount())
        assertEquals(1, data.getAirportByIata("SIN").size)
        assertTrue(data.getAirportsByTimezone("Asia/Singapore").isNotEmpty())
    }

    @Test
    fun `distance to the opposite point of the globe is a number`() {
        fun oppositeLongitude(lon: Double) = if (lon > 0) lon - 180 else lon + 180
        for (airport in airports) {
            val (lat, lon) = airport.latitude to airport.longitude
            val distance = AirportDataset.haversineKm(lat, lon, -lat, oppositeLongitude(lon))
            assertEquals(20015.09, distance, 0.01, "${airport.iata}/${airport.icao}")
        }
        val sydney = AirportData().getAirportByIata("SYD").first()
        val nearby = AirportData()
            .findNearbyAirports(-sydney.latitude, oppositeLongitude(sydney.longitude), 20_100.0)
        assertTrue(sydney in nearby)
    }

    private val points: List<Pair<Double, Double>> = Random(42).let { random ->
        val edges = listOf(-90.0, -89.9, -45.0, 0.0, 45.0, 89.9, 90.0)
            .flatMap { lat -> listOf(-180.0, -179.99, 0.0, 179.99, 180.0).map { lat to it } }
        edges + List(150) { random.nextDouble(-90.0, 90.0) to random.nextDouble(-180.0, 180.0) }
    }

    @Test
    fun `nearest matches a full scan`() {
        for ((lat, lon) in points) {
            val expected = airports.indices.minBy {
                AirportDataset.haversineKm(lat, lon, airports[it].latitude, airports[it].longitude)
            }
            assertEquals(expected, dataset.nearest(lat, lon)?.index, "$lat, $lon")
        }
        assertNull(AirportDataset { emptyList() }.nearest(0.0, 0.0))
    }

    @Test
    fun `nearby matches a full scan`() {
        for ((lat, lon) in points) {
            val distances = airports.map { AirportDataset.haversineKm(lat, lon, it.latitude, it.longitude) }
            for (radius in listOf(1.0, 150.0, 2500.0, 9990.0, 10010.0, 25000.0)) {
                val expected = airports.indices.filter { distances[it] <= radius }.sortedBy { distances[it] }
                assertEquals(expected, dataset.within(lat, lon, radius).map { it.index }, "$lat, $lon within $radius km")
            }
        }
    }

    @Test
    fun `indexed filters match a full scan`() {
        for (filters in listOf(
            AirportFilters(countryCode = "gb"),
            AirportFilters(countryCode = "GB", type = "airport"),
            AirportFilters(continent = "EU", type = "Large_Airport", hasScheduledService = true),
            AirportFilters(time = "Europe/Kiev"),
            AirportFilters(iata = "SIN"),
            AirportFilters(iata = ""),
            AirportFilters(icao = "", countryCode = "NL"),
            AirportFilters(type = ""),
            AirportFilters(countryCode = "ZZ"),
            AirportFilters(minRunwayFt = 12000),
            // Letters outside ASCII that match an ASCII one when case is ignored.
            AirportFilters(iata = "s\u0130n"),
            AirportFilters(icao = "\u212Ajfk"),
            AirportFilters(countryCode = "\u0130n"),
            AirportFilters(continent = "a\u017F"),
            AirportFilters(type = "large_a\u0131rport")
        )) {
            val compiled = AirportFilters.compile(filters)
            assertEquals(airports.filter(compiled::matches), dataset.matching(compiled).toList(), "$filters")
        }
        assertTrue(AirportData().findAirports(AirportFilters(iata = "")).isNotEmpty())
        assertEquals("SIN", AirportData().findAirports(AirportFilters(iata = "s\u0130n")).single().iata)
    }

    @Test
    fun `lite dataset has IATA airports without links`() {
        val lite = AirportData(AirportDataset { AirportDataset.decode(File(System.getProperty("airports.lite")).inputStream()) })
        assertEquals(airports.count { it.iata.isNotEmpty() }, lite.getAirportCount())
        for (airport in lite.findAirports()) {
            val full = airports[dataset.iataIndex.getValue(airport.iata).first()]
            assertEquals(full.latitude, airport.latitude, 0.000051, airport.iata)
            assertEquals(full.longitude, airport.longitude, 0.000051, airport.iata)
            assertEquals(
                full.copy(
                    latitude = airport.latitude, longitude = airport.longitude,
                    wikipedia = "", website = "", flightradar24Url = "", radarboxUrl = "", flightawareUrl = ""
                ),
                airport
            )
        }
        assertEquals(AirportLinks(null, null, null, null, null), lite.getAirportLinks("SIN"))
        assertEquals("ZRH", lite.search("zurich").first().airport.iata)
    }
}
