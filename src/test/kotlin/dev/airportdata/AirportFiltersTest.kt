package dev.airportdata

import kotlin.test.*

class AirportFiltersTest {

    private val airportData = AirportData()

    @Test
    fun `typed AirportFilters matches time including retired spellings`() {
        val kyiv = airportData.getAirportsByTimezone("Europe/Kyiv")
        val byCurrent = airportData.findAirports(AirportFilters(time = "Europe/Kyiv"))
        val byRetired = airportData.findAirports(AirportFilters(time = " Europe/Kiev "))

        assertTrue(kyiv.isNotEmpty())
        assertEquals(kyiv.map { it.icao }, byCurrent.map { it.icao })
        assertEquals(kyiv.map { it.icao }, byRetired.map { it.icao })
        assertEquals(kyiv.size, airportData.getAirportCount(AirportFilters(time = "Europe/Kiev")))

        val nearest = airportData.findNearestAirport(50.4501, 30.5234, AirportFilters(time = "Europe/Kiev"))
        assertNotNull(nearest)
        assertEquals("Europe/Kyiv", nearest.time)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `typed AirportFilters supports all airport fields`() {
        val lhr = airportData.getAirportByIata("LHR").first()

        assertEquals(listOf("LHR"), airportData.findAirports(AirportFilters(iata = " lhr ")).map { it.iata })
        assertEquals(listOf("LHR"), airportData.findAirports(AirportFilters(icao = " egll ")).map { it.iata })
        assertEquals(listOf("LHR"), airportData.findAirports(AirportFilters(airport = lhr.airport)).map { it.iata })
        assertEquals(
            listOf("LHR"),
            airportData.findAirports(
                AirportFilters(
                    countryCode = " gb ",
                    continent = " eu ",
                    city = lhr.city,
                    cityCode = " lon ",
                    type = " LARGE_AIRPORT ",
                    latitude = lhr.latitude,
                    longitude = lhr.longitude,
                    elevationFt = lhr.elevationFt,
                    runwayLength = lhr.runwayLength,
                    utc = lhr.utc,
                    scheduledService = true,
                    hasScheduledService = true,
                    wikipedia = lhr.wikipedia,
                    website = lhr.website,
                    flightradar24Url = lhr.flightradar24Url,
                    radarboxUrl = lhr.radarboxUrl,
                    flightawareUrl = lhr.flightawareUrl,
                    minRunwayFt = 10000
                )
            ).map { it.iata }
        )
        assertEquals(
            listOf("ATE"),
            airportData.findAirports(AirportFilters(faaCode = " 80f ")).map { it.iata }
        )
    }

    @Test
    fun `builder builds equivalent AirportFilters`() {
        val built = AirportFilters.builder()
            .countryCode("GB")
            .type("large_airport")
            .hasScheduledService(true)
            .minRunwayFt(10000)
            .build()
        val expected = AirportFilters(
            countryCode = "GB",
            type = "large_airport",
            hasScheduledService = true,
            minRunwayFt = 10000
        )
        assertEquals(expected, built)
        assertEquals(
            airportData.findAirports(expected).map { it.iata },
            airportData.findAirports(built).map { it.iata }
        )
    }

    @Test
    fun `typed AirportFilters rejects non-finite numbers`() {
        assertFailsWith<AirportDataException> {
            airportData.findAirports(AirportFilters(utc = Double.NaN))
        }
        assertFailsWith<AirportDataException> {
            airportData.findAirports(AirportFilters(latitude = Double.POSITIVE_INFINITY))
        }
        assertFailsWith<AirportDataException> {
            airportData.findAirports(AirportFilters(longitude = Double.NEGATIVE_INFINITY))
        }
    }

    @Test
    fun `findNearestAirport rejects non-finite coordinates`() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFailsWith<AirportDataException> {
                airportData.findNearestAirport(bad, 0.0)
            }
            assertFailsWith<AirportDataException> {
                airportData.findNearestAirport(0.0, bad)
            }
        }
    }

    @Test
    fun `findNearestAirport returns null when nothing matches`() {
        assertNull(airportData.findNearestAirport(0.0, 0.0, AirportFilters(countryCode = "ZZ")))
        @Suppress("DEPRECATION")
        assertNull(airportData.findNearestAirport(0.0, 0.0, mapOf("country_code" to "ZZ")))
    }

    @Test
    fun `no-arg and null overloads resolve unambiguously`() {
        val total = airportData.getAirportCount()
        assertEquals(total, airportData.getAirportCount(AirportFilters()))
        assertEquals(total, airportData.findAirports().size)
        assertNotNull(airportData.findNearestAirport(1.35019, 103.994003))

        val nullMap: Map<String, Any>? = null
        @Suppress("DEPRECATION")
        assertEquals(total, airportData.getAirportCount(null))
        @Suppress("DEPRECATION")
        assertEquals(total, airportData.getAirportCount(nullMap))
        @Suppress("DEPRECATION")
        assertNotNull(airportData.findNearestAirport(1.35019, 103.994003, null))
        @Suppress("DEPRECATION")
        assertNotNull(airportData.findNearestAirport(1.35019, 103.994003, nullMap))
    }

    @Test
    @Suppress("DEPRECATION")
    fun `deprecated map overloads reject unknown keys and wrong value types`() {
        val unknownErr = assertFailsWith<AirportDataException> {
            airportData.findAirports(mapOf("contry_code" to "US"))
        }
        assertTrue(unknownErr.message!!.contains("Unrecognized filter key"))

        assertFailsWith<AirportDataException> {
            airportData.getAirportCount(mapOf("contry_code" to "US"))
        }
        assertFailsWith<AirportDataException> {
            airportData.findNearestAirport(0.0, 0.0, mapOf("contry_code" to "US"))
        }

        val badValues = listOf(
            "min_runway_ft" to "abc",
            "min_runway_ft" to Double.NaN,
            "min_runway_ft" to Double.POSITIVE_INFINITY,
            "min_runway_ft" to true,
            "min_runway_ft" to null,
            "has_scheduled_service" to 1,
            "has_scheduled_service" to "yes",
            "has_scheduled_service" to null,
            "scheduled_service" to 1,
            "scheduled_service" to "maybe",
            "scheduled_service" to null,
            "country_code" to 42,
            "country_code" to null,
            "time" to 123,
            "utc" to "0",
            "elevation_ft" to "100",
            "runway_length" to "5000"
        )
        for ((key, value) in badValues) {
            val err = assertFailsWith<AirportDataException>("Expected failure for $key=$value") {
                airportData.findAirports(mapOf(key to value))
            }
            assertTrue(err.message!!.contains("Invalid value for filter '$key'"), "Unexpected message: ${err.message}")
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun `deprecated map overloads support time, scheduled_service strings, and nullable numbers`() {
        val byRetired = airportData.findAirports(mapOf("time" to "Europe/Kiev"))
        val byCurrent = airportData.getAirportsByTimezone("Europe/Kyiv")
        assertEquals(byCurrent.map { it.icao }, byRetired.map { it.icao })

        val scheduledTrue = airportData.getAirportCount(mapOf("has_scheduled_service" to true))
        assertEquals(scheduledTrue, airportData.getAirportCount(mapOf("scheduled_service" to true)))
        assertEquals(scheduledTrue, airportData.getAirportCount(mapOf("scheduled_service" to "yes")))
        assertEquals(scheduledTrue, airportData.getAirportCount(mapOf("scheduled_service" to "TRUE")))

        val scheduledFalse = airportData.getAirportCount(mapOf("has_scheduled_service" to false))
        assertEquals(scheduledFalse, airportData.getAirportCount(mapOf("scheduled_service" to "no")))
        assertEquals(scheduledFalse, airportData.getAirportCount(mapOf("scheduled_service" to "FALSE")))

        val missingElev = airportData.findAirports(mapOf("elevation_ft" to null))
        assertTrue(missingElev.isNotEmpty())
        assertTrue(missingElev.all { it.elevationFt == null })

        val missingRunway = airportData.findAirports(mapOf("runway_length" to null))
        assertTrue(missingRunway.isNotEmpty())
        assertTrue(missingRunway.all { it.runwayLength == null })
    }

    @Test
    fun `mutating an unfiltered result does not affect the dataset`() {
        val data = AirportData()
        val total = data.getAirportCount()

        @Suppress("UNCHECKED_CAST")
        (data.findAirports() as MutableList<Airport>).clear()

        assertEquals(total, data.getAirportCount())
        assertEquals("LHR", data.getAirportByIata("LHR").single().iata)
    }
}
