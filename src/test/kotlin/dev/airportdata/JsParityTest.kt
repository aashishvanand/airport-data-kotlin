package dev.airportdata

import java.time.Instant
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.test.*

/** Expected values come from airport-data-js 4.1.1 on the same dataset. */
class JsParityTest {

    private val airportData = AirportData()

    private fun code(a: Airport) = a.iata.ifEmpty { a.icao }
    private fun codes(airports: List<Airport>) = airports.map(::code)
    private fun search(query: String, options: SearchOptions = SearchOptions(limit = 6)) =
        airportData.search(query, options).map { code(it.airport) }

    @Test
    fun `normalizes text like airport-data-js`() {
        mapOf(
            "Zürich" to "zurich", "Tromsø" to "tromso", "Łódź" to "lodz", "Straße" to "strasse",
            "São Paulo" to "sao paulo", "  New-York!" to "new york", "e\u0301te" to "ete",
            "Hồ Chí Minh" to "ho chi minh"
        ).forEach { (input, expected) -> assertEquals(expected, TextNormalizer.normalize(input), input) }
    }

    @Test
    fun `search ranking matches airport-data-js`() {
        val cases = mapOf(
            "New York" to listOf("JFK", "EWR", "LGA", "JRE", "NBP", "NES"),
            "LON" to listOf("LHR", "LGW", "STN", "LTN", "LCY", "SEN"),
            "heathrow" to listOf("LHR"),
            "frankfrut" to listOf("FRA", "HHN", "KFKR", "FFT", "QEF", "K6B4"),
            "paris" to listOf("ORY", "CDG", "BVA", "XCR", "JDP", "JPU"),
            "zurich" to listOf("ZRH", "LSMD"),
            "Bombay" to listOf("BOM", "HLBU"),
            "lhr" to listOf("LHR"),
            "EGL" to listOf("EGL", "LFDE", "KZ01", "EGLB", "KEG", "YABG"),
            "Tromsø" to listOf("TOS"),
            "san fran" to listOf("SFO", "SPTE", "SPSF", "SEFM", "PEG", "SI79"),
            "munchen" to listOf("MUC", "AGB", "EDNS"),
            "sao paulo" to listOf("GRU", "VCP", "CGH", "JHF", "RTE", "OLC"),
            "KJFK" to listOf("JFK"),
            "tokyo" to listOf("NRT", "HND", "OKO", "TYQ", "RJTI"),
            "kiev" to listOf("KBP", "IEV", "GML", "KEL"),
        )
        cases.forEach { (query, expected) -> assertEquals(expected, search(query), "search($query)") }

        val ny = airportData.search("New York")
        assertEquals(8129.57, ny[0].score)
        assertEquals(MatchType.CITY, ny[0].matchType)
        assertEquals(MatchType.CITY_CODE, ny[1].matchType)
        assertEquals(MatchType.ICAO, airportData.search("KJFK")[0].matchType)
        assertEquals(MatchType.FUZZY, airportData.search("frankfrut")[0].matchType)
        assertEquals("city_code", MatchType.CITY_CODE.toString())
    }

    @Test
    fun `search options and validation`() {
        assertEquals(listOf("ORY", "CDG", "BVA"), search("paris", SearchOptions(limit = 3, scheduledOnly = true)))
        assertEquals(
            listOf("LHR", "LGW", "STN", "LTN", "LCY"),
            search("london", SearchOptions(countryCode = "gb", types = listOf("large_airport")))
        )
        assertTrue(search("frankfrut", SearchOptions(fuzzy = false)).isEmpty())

        assertFailsWith<AirportDataException> { airportData.search("!!") }
        assertFailsWith<AirportDataException> { airportData.search("a".repeat(101)) }
        assertFailsWith<AirportDataException> { airportData.search("paris", SearchOptions(limit = 0)) }
        assertFailsWith<AirportDataException> { airportData.search("paris", SearchOptions(limit = 101)) }
        assertFailsWith<AirportDataException> { airportData.search("paris", SearchOptions(countryCode = "GBR")) }
        assertFailsWith<AirportDataException> { airportData.search("paris", SearchOptions(types = listOf(" "))) }
    }

    @Test
    fun `autocomplete uses search ranking`() {
        assertEquals(
            listOf("LHR", "LGW", "STN", "LTN", "LCY", "SEN", "QQW", "BQH", "QQS", "QQK"),
            codes(airportData.getAutocompleteSuggestions("Lon"))
        )
        assertEquals(
            listOf("EGL", "LFDE", "KZ01", "EGLB", "KEG", "YABG", "WIHI", "LHR", "LCY", "EGLJ"),
            codes(airportData.getAutocompleteSuggestions("EGL"))
        )
        assertEquals(
            listOf("ZRH", "LSMD", "NCE", "ERZ", "SZY", "SLSU", "EPRD", "RKZ"),
            codes(airportData.getAutocompleteSuggestions("zur"))
        )
        assertTrue(airportData.getAutocompleteSuggestions("L").isEmpty())
    }

    @Test
    fun `airports by city`() {
        fun top6(city: String) = codes(airportData.getAirportsByCity(city)).take(6)
        assertEquals(listOf("LHR", "LGW", "STN", "LCY", "YXU", "KUYF"), top6("London"))
        assertEquals(listOf("GRU", "CGH", "RTE"), top6("sao paulo"))
        assertEquals(listOf("BOM"), top6("Bombay"))
        assertEquals(listOf("JFK", "LGA", "TSS", "JRA", "NYS", "JRB"), top6("New York"))
        assertEquals(listOf("ORY", "CDG", "KPRG", "LBG", "PRX", "PHT"), top6("Paris"))
        assertTrue(top6("Nowhere").isEmpty())
        assertEquals(10, airportData.getAirportsByCity("London").size)
        assertFailsWith<AirportDataException> { airportData.getAirportsByCity(" - ") }
    }

    @Test
    fun `airports by city code`() {
        assertEquals(
            listOf("JFK", "EWR", "LGA", "JRE", "NBP", "NES", "NWS", "TSS", "JRA", "NYS", "JRB"),
            codes(airportData.getAirportsByCityCode("NYC"))
        )
        assertEquals(
            listOf("LHR", "LGW", "STN", "LTN", "LCY", "SEN", "QQW", "BQH", "QQS", "QQK", "QQP", "QQU"),
            codes(airportData.getAirportsByCityCode("lon"))
        )
        assertEquals(listOf("NRT", "HND", "OKO", "TYQ"), codes(airportData.getAirportsByCityCode("TYO")))
        assertTrue(airportData.getAirportsByCityCode("ZZZ").isEmpty())
        assertFailsWith<AirportDataException> { airportData.getAirportsByCityCode("NY") }
    }

    @Test
    fun `searchByName is accent-insensitive`() {
        assertEquals(listOf("ZRH"), codes(airportData.searchByName("Zurich")))
        assertFailsWith<AirportDataException> { airportData.searchByName("!!") }
    }

    @Test
    fun `nearby airports are sorted and limited`() {
        assertEquals(26, airportData.findNearbyAirports(51.5074, -0.1278, 50.0).size)
        assertEquals(listOf("QQW", "QQU", "QQS"), codes(airportData.findNearbyAirports(51.5074, -0.1278, 50.0, 3)))
        val withDistance = airportData.findNearbyAirportsWithDistance(51.5074, -0.1278, 50.0)
        assertEquals(1.025, withDistance[0].distance, 0.001)
        assertEquals("TVU", airportData.findNearbyAirports(-16.8, -179.99, 100.0)[0].iata)
        assertFailsWith<AirportDataException> { airportData.findNearbyAirports(0.0, 0.0, 10.0, 0) }
    }

    @Test
    fun `airports by type with limit`() {
        assertEquals(listOf("AAL", "ABE", "ABQ"), codes(airportData.getAirportsByType("large_airport", 3)))
        assertEquals(5, airportData.getAirportsByType("airport", 5).size)
    }

    @Test
    fun `new fields filters and case-insensitive codes`() {
        assertEquals(18765, airportData.getAirportCount())
        val faa = airportData.findAirports(mapOf("faa_code" to "80f"))
        assertEquals(1, faa.size)
        assertEquals(Triple("ATE", "", "80F"), Triple(faa[0].iata, faa[0].icao, faa[0].faaCode))
        assertEquals(11, airportData.getAirportCount(mapOf("city_code" to "nyc")))
        val lhr = airportData.getAirportByIata(" lhr ").first()
        assertEquals(Triple("EGLL", "London", "LON"), Triple(lhr.icao, lhr.city, lhr.cityCode))
        assertTrue(airportData.validateIataCode("sin"))
        assertTrue(airportData.validateIcaoCode("wsss"))
        assertFalse(airportData.validateIataCode("HBE"))
        val aly = airportData.getAirportByIata("ALY").first()
        assertEquals(Triple("HEAX", 171, "ALY"), Triple(aly.icao, aly.elevationFt, aly.cityCode))
    }

    @Test
    fun `time helpers follow daylight saving time`() {
        assertEquals(-4.0, airportData.getUtcOffset("JFK", Instant.parse("2026-07-01T12:00:00Z")))
        assertEquals(-5.0, airportData.getUtcOffset("jfk", Instant.parse("2026-12-01T12:00:00Z")))
        assertEquals(5.5, airportData.getUtcOffset("DEL", Instant.parse("2026-01-01T00:00:00Z")))
        assertFailsWith<AirportDataException> { airportData.getUtcOffset("ZZZ") }

        data class Case(val code: String, val at: String, val tz: String, val iso: String, val offset: Double, val dst: Boolean)
        listOf(
            Case("LHR", "2026-07-01T12:00:00Z", "Europe/London", "2026-07-01T13:00:00+01:00", 1.0, true),
            Case("KJFK", "2026-11-10T12:00:00Z", "America/New_York", "2026-11-10T07:00:00-05:00", -5.0, false),
            Case("SYD", "2026-01-15T00:00:00Z", "Australia/Sydney", "2026-01-15T11:00:00+11:00", 11.0, true),
            Case("CMN", "2026-03-01T12:00:00Z", "Africa/Casablanca", "2026-03-01T12:00:00+00:00", 0.0, true),
        ).forEach { c ->
            val t = airportData.getLocalTime(c.code, Instant.parse(c.at))
            assertEquals(c.tz, t.timeZone)
            assertEquals(c.iso, t.iso)
            assertEquals(c.iso.substring(0, 10), t.date)
            assertEquals(c.iso.substring(11, 19), t.time)
            assertEquals(c.offset, t.utcOffset)
            assertEquals(c.iso.substring(19), t.utcOffsetString)
            assertEquals(c.dst, t.isDst, c.code)
        }

        val nrt = Instant.parse("2026-11-10T00:00:00Z")
        // CLDR puts a narrow no-break space before AM/PM.
        assertEquals("Nov 10, 2026, 9:00 AM", airportData.formatAirportTime("NRT", nrt).replace('\u202F', ' '))
        assertEquals("09:00 JST", airportData.formatAirportTime("NRT", nrt, pattern = "HH:mm z"))
        assertEquals("10/11/2026", airportData.formatAirportTime("NRT", nrt, Locale.UK, FormatStyle.SHORT, null))
    }

    @Test
    fun searchMatchesMultiWordTypos() {
        for ((query, want, score) in listOf(
            Triple("John F Kenedy", "JFK", 929.57),
            Triple("Charles de Gaule", "CDG", 926.81),
            Triple("Kenedy Internatonal", "JFK", 729.57),
            Triple("heathrow airprt", "LHR", 927.8),
        )) {
            val top = airportData.search(query)[0]
            assertEquals(want, code(top.airport), query)
            assertEquals(score, top.score, query)
            assertEquals(MatchType.FUZZY, top.matchType, query)
        }
        assertFalse("JFK" in airportData.search("Kenedy zzzzzz").map { code(it.airport) })
        assertTrue(airportData.search("John F Kenedy", SearchOptions(fuzzy = false)).isEmpty())
    }

    @Test
    fun currentTimeZoneNames() {
        val retired = LEGACY_TIMEZONES.keys
        assertEquals(emptyList(), airportData.findAirports(emptyMap()).filter { it.time in retired }.map(::code))
        val at = Instant.parse("2026-07-01T12:00:00Z")
        val goh = airportData.getLocalTime("GOH", at)
        assertEquals("America/Nuuk", goh.timeZone)
        assertEquals("2026-07-01T11:00:00-01:00", goh.iso)
        assertEquals("Europe/Kyiv", airportData.getLocalTime("KBP", at).timeZone)
    }
}
