package dev.airportdata

import kotlin.test.*

/** Limits, validation and rounding that airport-data-js applies. Expected values come from 4.2.0. */
class ParityValidationTest {

    private val airportData = AirportData()

    private fun assertRejected(messagePart: String, block: () -> Unit) {
        val error = assertFailsWith<AirportDataException> { block() }
        assertContains(error.message.orEmpty(), messagePart, ignoreCase = true)
    }

    @Test
    fun `nearest airport distance is rounded to 2 decimals`() {
        for ((point, expected) in listOf(
            (1.35019 to 103.994003) to ("SIN" to 1.29),
            (40.7128 to -74.006) to ("NBP" to 0.97),
            (-16.8 to -179.99) to ("TVU" to 19.4),
            (89.9 to 10.0) to ("YLT" to 828.79),
            (-90.0 to 0.0) to ("UGL" to 1136.66),
            (0.0 to -140.0) to ("NHV" to 978.29)
        )) {
            val nearest = assertNotNull(airportData.findNearestAirport(point.first, point.second))
            assertEquals(expected, nearest.iata to nearest.distance)
        }
        val filtered = airportData.findNearestAirport(1.35019, 103.994003, AirportFilters(type = "large_airport"))
        assertEquals(1.29, filtered?.distance)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `nearest result delegates every airport property`() {
        val result = assertNotNull(airportData.findNearestAirport(40.6413, -73.7781))
        assertEquals("JFK", result.iata)
        assertEquals(listOf("New York", "NYC", ""), listOf(result.city, result.cityCode, result.faaCode))
        assertEquals(result.airport.utc, result.utc)
    }

    @Test
    fun `coordinates and radius must be finite`() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertRejected("latitude") { airportData.findNearbyAirports(bad, 0.0) }
            assertRejected("longitude") { airportData.findNearbyAirports(0.0, bad) }
            assertRejected("radius") { airportData.findNearbyAirports(0.0, 0.0, bad) }
            assertRejected("latitude") { airportData.findNearestAirport(bad, 0.0) }
            assertRejected("longitude") { airportData.findNearestAirport(0.0, bad) }
        }
        assertRejected("latitude") { airportData.findNearestAirport(90.1, 0.0) }
        assertRejected("longitude") { airportData.findNearbyAirports(0.0, -180.1) }
        assertRejected("radius") { airportData.findNearbyAirports(0.0, 0.0, 0.0) }
    }

    @Test
    fun `nearby radius defaults to 100 km`() {
        val expected = airportData.findNearbyAirports(51.5074, -0.1278, 100.0)
        assertTrue(expected.isNotEmpty())
        assertEquals(expected, airportData.findNearbyAirports(51.5074, -0.1278))
        assertEquals(expected, airportData.findNearbyAirportsWithDistance(51.5074, -0.1278).map { it.airport })
    }

    @Test
    fun `largest airports validates its arguments`() {
        fun codes(airports: List<Airport>) = airports.map { it.iata.ifEmpty { it.icao } }
        assertEquals(listOf("RKZ", "DOH", "EBL", "GOQ", "KWI"), codes(airportData.getLargestAirportsByContinent("AS", 5)))
        assertEquals(
            listOf("SPRF", "LPB", "SPNP", "POI", "SLCC"),
            codes(airportData.getLargestAirportsByContinent("sa", 5, " Elevation "))
        )
        assertEquals(10, airportData.getLargestAirportsByContinent("EU").size)
        assertEquals(1000, airportData.getLargestAirportsByContinent("EU", 1000).size)
        for (limit in listOf(-1, 0, 1001)) {
            assertRejected("limit") { airportData.getLargestAirportsByContinent("EU", limit) }
        }
        assertRejected("sortBy") { airportData.getLargestAirportsByContinent("EU", 5, "passengers") }
        assertRejected("format") { airportData.getLargestAirportsByContinent("EUR") }
        assertRejected("No airports") { airportData.getLargestAirportsByContinent("ZZ") }
    }

    @Test
    fun `codes types and time zones are validated`() {
        for (bad in listOf("", "LH", "L1R", "LHRX", "L-R")) {
            assertRejected("Invalid IATA") { airportData.getAirportByIata(bad) }
        }
        for (bad in listOf("", "EGL", "EG-L", "EGLLX")) {
            assertRejected("Invalid ICAO") { airportData.getAirportByIcao(bad) }
        }
        assertRejected("type") { airportData.getAirportsByType("") }
        assertRejected("type") { airportData.getAirportsByType("  ") }
        assertRejected("timezone") { airportData.getAirportsByTimezone(" ") }
        assertEquals(emptyList(), airportData.getAirportsByTimezone("Mars/Olympus_Mons"))
    }

    @Test
    fun `city names are limited to 100 characters`() {
        assertEquals(emptyList(), airportData.getAirportsByCity("a".repeat(100)))
        assertRejected("100 characters") { airportData.getAirportsByCity("a".repeat(101)) }
    }

    @Test
    fun `bulk operations are capped`() {
        assertEquals(500, airportData.getMultipleAirports(List(500) { "SIN" }).size)
        assertRejected("500") { airportData.getMultipleAirports(List(501) { "SIN" }) }

        val codes = airportData.findAirports(AirportFilters(type = "large_airport")).map { it.iata }
            .filter { it.isNotEmpty() }.distinct()
        assertEquals(100, airportData.calculateDistanceMatrix(codes.take(100)).distances.size)
        assertRejected("100") { airportData.calculateDistanceMatrix(codes.take(101)) }
        assertRejected("QQQQ, 12") { airportData.calculateDistanceMatrix(listOf("SIN", "QQQQ", "LHR", "12")) }
    }

    @Test
    fun `stats are rounded and validate codes`() {
        val us = airportData.getAirportStatsByCountry("us")
        assertEquals(listOf(4405, 1333), listOf(us.total, us.withScheduledService))
        assertEquals(listOf(4958.0, 1284.0), listOf(us.averageRunwayLength, us.averageElevation))
        val asia = airportData.getAirportStatsByContinent("AS")
        assertEquals(listOf(2448, 1519), listOf(asia.total, asia.withScheduledService))
        assertEquals(listOf(7761.0, 1316.0), listOf(asia.averageRunwayLength, asia.averageElevation))

        assertRejected("format") { airportData.getAirportStatsByCountry("USA") }
        assertRejected("format") { airportData.getAirportStatsByContinent("A1") }
        assertRejected("No airports") { airportData.getAirportStatsByCountry("ZZ") }
    }

    @Test
    fun `runway average leaves out non-positive lengths`() {
        fun airport(runway: Int?) = Airport(iata = "AAA", countryCode = "XX", continent = "EU", runwayLength = runway)
        val data = AirportData(AirportDataset { listOf(airport(1000), airport(2001), airport(-5), airport(0), airport(null)) })
        assertEquals(1501.0, data.getAirportStatsByCountry("XX").averageRunwayLength)
        assertEquals(1501.0, data.getAirportStatsByContinent("EU").averageRunwayLength)
        assertEquals(0.0, data.getAirportStatsByCountry("XX").averageElevation)
    }
}
