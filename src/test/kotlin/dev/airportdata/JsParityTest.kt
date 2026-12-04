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
        // Validation accepts padded types, so the filter must too.
        assertEquals(
            listOf("LHR", "LGW", "STN", "LTN", "LCY"),
            search("london", SearchOptions(countryCode = "gb", types = listOf(" LARGE_AIRPORT ")))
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
            // Morocco's Ramadan shift is a negative DST. 2025, because tzdb 2026f makes UTC+0
            // permanent from October 2026, which turns the 2026 shift into the coming standard.
            Case("CMN", "2025-03-15T12:00:00Z", "Africa/Casablanca", "2025-03-15T12:00:00+00:00", 0.0, true),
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
        // A name match closer than the city match decides the score: "sa josee" is
        // 2 edits from the city "San Jose" but 1 from the name words "San" + "Jose".
        assertEquals("SJC", code(airportData.search("sa josee").first().airport))
    }

    @Test
    fun searchNeedsADistinctNameWordPerQueryWord() {
        // JFK's name has one "john": a second one must not reuse it, typo or not.
        for (q in listOf("john john kenedy", "john john kennedy")) {
            assertFalse("JFK" in search(q, SearchOptions(limit = 50)), q)
        }
        assertEquals("JFK", search("john kennedy").first())
        assertEquals("JFK", search("kenedy john").first())
    }

    @Test
    fun timeZoneNames() {
        // Retired spellings of the same location are renamed in the data...
        assertEquals(emptyList(), airportData.findAirports(emptyMap()).filter { it.time in TZ_RENAMES }.map(::code))
        val at = Instant.parse("2026-07-01T12:00:00Z")
        val goh = airportData.getLocalTime("GOH", at)
        assertEquals("America/Nuuk", goh.timeZone)
        assertEquals("2026-07-01T11:00:00-01:00", goh.iso)
        assertEquals("Europe/Kyiv", airportData.getLocalTime("KBP", at).timeZone)
        // ...but a zone IANA merged into another is still the airport's own zone.
        val yzf = airportData.getLocalTime("YZF", Instant.parse("2026-01-15T12:00:00Z"))
        assertEquals("America/Yellowknife", yzf.timeZone)
        assertEquals(-7.0, yzf.utcOffset)
        assertEquals("America/Thunder_Bay", airportData.getAirportByIata("YQT").first().time)
        assertTrue("YZF" in codes(airportData.getAirportsByTimezone("America/Yellowknife")))
    }

    @Test
    fun airportsByRetiredTimeZone() {
        for ((retired, current, member) in listOf(
            Triple("Europe/Kiev", "Europe/Kyiv", "KBP"),
            Triple(" America/Godthab ", "America/Nuuk", "GOH"),
        )) {
            val want = codes(airportData.getAirportsByTimezone(current))
            assertTrue(member in want)
            assertEquals(want, codes(airportData.getAirportsByTimezone(retired)))
        }
    }

    @Test
    fun isoKeepsOffsetSeconds() {
        // Liberia kept UTC-0:44:30 until 1972; iso must name the same instant as local.
        val t = airportData.getLocalTime("ROB", Instant.parse("1970-06-01T12:00:00Z"))
        assertEquals("1970-06-01T11:15:30-00:44:30", t.iso)
        assertEquals(t.local.toOffsetDateTime(), java.time.OffsetDateTime.parse(t.iso))
    }

    @Test
    fun permanentOffsetChangeIsNotDst() {
        for ((code, at, want) in listOf(
            // Moscow: summer time until 2010, permanent UTC+4 from March 2011, UTC+3 from October 2014.
            Triple("SVO", "2010-07-01T12:00:00Z", true),
            Triple("SVO", "2011-06-01T12:00:00Z", false),
            Triple("SVO", "2014-12-01T12:00:00Z", false),
            // Turkey: summer time in July 2016, made permanent in September 2016.
            Triple("IST", "2016-07-01T12:00:00Z", true),
            Triple("IST", "2016-11-01T12:00:00Z", false),
            // Morocco: back to UTC+1 after Ramadan 2026, so its UTC+0 is DST even where tzdb 2026f
            // makes UTC+0 permanent from October; after October it is the standard.
            Triple("CMN", "2026-03-15T12:00:00Z", true),
            Triple("CMN", "2026-12-01T12:00:00Z", false),
            // Seasonal zones are unchanged, in both hemispheres.
            Triple("DUB", "2026-07-01T12:00:00Z", true),
            Triple("DUB", "2026-01-15T12:00:00Z", false),
            Triple("SYD", "2026-01-15T12:00:00Z", true),
            Triple("SYD", "2026-07-01T12:00:00Z", false),
        )) {
            assertEquals(want, airportData.getLocalTime(code, Instant.parse(at)).isDst, "$code $at")
        }
    }

    @Test
    fun zoneCandidatesOrder() {
        assertEquals(listOf("Europe/Kyiv", "Europe/Kiev"), zoneCandidates("Europe/Kyiv"))
        assertEquals(listOf("America/Yellowknife", "America/Edmonton"), zoneCandidates("America/Yellowknife"))
    }

    @Test
    fun reviewDataFixes() {
        assertEquals(listOf("ADB", "IGL"), codes(airportData.getAirportsByCity("Izmir")).sorted())
        for ((iata, elevation, city) in listOf(
            Triple("CQW", 5730, "Wulong"), // OurAirports has metres: 1747
            Triple("HTT", 9662, "Mengnai"),
            Triple("PZI", 6483, "Panzhihua (Renhe)"),
            Triple("CXR", 40, "Nha Trang"),
            Triple("ENU", 466, "Enugu"),
        )) {
            val a = airportData.getAirportByIata(iata).first()
            assertEquals(elevation to city, a.elevationFt to a.city, iata)
        }
    }

    @Test
    fun isoOffsetUsesAsciiDigitsInAnyLocale() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            assertEquals("2026-07-01T17:30:00+05:30", airportData.getLocalTime("DEL", Instant.parse("2026-07-01T12:00:00Z")).iso)
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test
    fun positionalConstructorKeepsItsOrder() {
        // Properties added in 1.2.0 come last, so the third argument is still the time zone.
        assertEquals("America/New_York", Airport("JFK", "KJFK", "America/New_York").time)
    }
}
