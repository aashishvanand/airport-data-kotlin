package dev.airportdata

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.*

class AirportToolsTest {

    private val airportData = AirportData()

    @Test
    fun `airportTools defines all 28 tools with additionalProperties false`() {
        assertEquals(28, airportTools.size)
        for (tool in airportTools) {
            assertEquals("object", tool.parameters["type"]?.jsonPrimitive?.content, tool.name)
            assertEquals(false, tool.parameters["additionalProperties"]?.jsonPrimitive?.boolean, tool.name)
            assertTrue(tool.parameters["properties"]?.jsonObject != null, tool.name)
        }
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `every tool name resolves and executes`() {
        val sampleArgs: Map<String, Map<String, Any?>> = mapOf(
            "getAirportByIata" to mapOf("iataCode" to " lhr "),
            "getAirportByIcao" to mapOf("icaoCode" to "egll"),
            "getAirportByCountryCode" to mapOf("countryCode" to "SG"),
            "getAirportByContinent" to mapOf("continentCode" to " eu "),
            "searchByName" to mapOf("query" to "Heathrow"),
            "findNearbyAirports" to mapOf("lat" to 51.5074, "lon" to -0.1278), // default radiusKm = 100
            "getAirportsByType" to mapOf("type" to " LARGE_AIRPORT ", "limit" to 3),
            "getAutocompleteSuggestions" to mapOf("query" to "Lon"),
            "calculateDistance" to mapOf("code1" to "LHR", "code2" to "JFK"),
            "getAirportLinks" to mapOf("code" to "LHR"),
            "getAirportsByTimezone" to mapOf("timezone" to "Europe/London"),
            "findAirports" to mapOf("country_code" to "GB", "time" to "Europe/London", "type" to "large_airport"),
            "getAirportStatsByCountry" to mapOf("countryCode" to "SG"),
            "getAirportStatsByContinent" to mapOf("continentCode" to "EU"),
            "getLargestAirportsByContinent" to mapOf("continentCode" to "AS", "limit" to 3, "sortBy" to " runway "),
            "getMultipleAirports" to mapOf("codes" to listOf("SIN", "EGLL")),
            "calculateDistanceMatrix" to mapOf("codes" to listOf("SIN", "LHR", "JFK")),
            "findNearestAirport" to mapOf("lat" to 50.4501, "lon" to 30.5234, "time" to "Europe/Kiev"),
            "validateIataCode" to mapOf("code" to "sin"),
            "validateIcaoCode" to mapOf("code" to "wsss"),
            "getAirportCount" to mapOf("city_code" to "NYC"),
            "isAirportOperational" to mapOf("code" to "JFK"),
            "search" to mapOf("query" to "New York", "limit" to 3, "types" to listOf(" LARGE_AIRPORT ")),
            "getAirportsByCity" to mapOf("city" to "London"),
            "getAirportsByCityCode" to mapOf("cityCode" to "NYC"),
            "getUtcOffset" to mapOf("code" to "JFK", "date" to "2026-07-01T12:00:00Z"),
            "getLocalTime" to mapOf("code" to "LHR", "date" to "2026-07-01T12:00:00Z"),
            "formatAirportTime" to mapOf("code" to "NRT", "date" to "2026-11-10T00:00:00Z")
        )

        assertEquals(airportTools.map { it.name }.toSet(), sampleArgs.keys)
        for ((name, args) in sampleArgs) {
            val result = airportData.executeTool(name, args)
            assertNotNull(result, "Tool $name returned null")
        }

        assertEquals(18766, airportData.executeTool("getAirportCount"))
        assertEquals(11, airportData.executeTool("getAirportCount", mapOf("city_code" to "nyc")))
        assertEquals(true, airportData.executeTool("validateIataCode", mapOf("code" to "lhr")))
        assertEquals(true, airportData.executeTool("isAirportOperational", mapOf("code" to "SIN")))
        assertEquals(-4.0, airportData.executeTool("getUtcOffset", mapOf("code" to "JFK", "date" to "2026-07-01T12:00:00Z")))
        assertEquals(
            "Europe/Kyiv",
            airportData.executeTool("findNearestAirport", mapOf("lat" to 50.4501, "lon" to 30.5234, "time" to "Europe/Kiev"))
                .let { (it as NearestAirportResult).time }
        )
        val nearby = airportData.executeTool("findNearbyAirports", mapOf("lat" to 51.5074, "lon" to -0.1278)) as List<Airport>
        assertTrue(nearby.any { it.iata == "LHR" })

        val ate = airportData.executeTool("findAirports", mapOf("faa_code" to "80f")) as List<Airport>
        assertEquals(listOf("ATE"), ate.map { it.iata })

        val dateOnly = airportData.executeTool(
            "formatAirportTime",
            mapOf("code" to "NRT", "date" to "2026-11-10T00:00:00Z", "locale" to "en-GB", "dateStyle" to "short")
        ) as String
        assertEquals("10/11/2026", dateOnly)

        val dateWithTime = airportData.executeTool(
            "formatAirportTime",
            mapOf("code" to "NRT", "date" to "2026-11-10T00:00:00Z")
        ) as String
        assertEquals("Nov 10, 2026, 9:00 AM", dateWithTime.replace('\u202F', ' '))

        val offsetDate = airportData.executeTool(
            "getUtcOffset",
            mapOf("code" to "JFK", "date" to "2026-12-01T12:00:00+02:00")
        ) as Double
        assertEquals(-5.0, offsetDate)
    }

    @Test
    fun `executeTool supports JsonObject arguments without coercing quoted numbers`() {
        val searchArgs = buildJsonObject {
            put("query", "New York")
            put("limit", 3)
        }

        @Suppress("UNCHECKED_CAST")
        val results = airportData.executeTool("search", searchArgs) as List<AirportSearchResult>
        assertEquals(listOf("JFK", "EWR", "LGA"), results.map { it.airport.iata })

        val badArgs = Json.parseToJsonElement("""{"query":"New York","limit":"3"}""").jsonObject
        val err = assertFailsWith<AirportDataException> {
            airportData.executeTool("search", badArgs)
        }
        assertTrue(err.message!!.contains("Invalid arguments for search"))
    }

    @Test
    fun `unknown and inherited object property tool names fail`() {
        for (badName in listOf("doesNotExist", "constructor", "toString", "__proto__", "equals", "hashCode")) {
            val err = assertFailsWith<AirportDataException>("Expected failure for $badName") {
                airportData.executeTool(badName)
            }
            assertTrue(err.message!!.contains("Unknown tool:"), "Unexpected message: ${err.message}")
        }
    }

    @Test
    fun `out-of-range and malformed arguments fail validation`() {
        val cases = listOf(
            Triple("search", mapOf("query" to "a"), "at least 2"),
            Triple("findNearbyAirports", mapOf("lat" to 91, "lon" to 0), "<= 90"),
            Triple("findNearbyAirports", mapOf("lat" to 0, "lon" to Double.NaN), "finite number"),
            Triple("findNearbyAirports", mapOf("lat" to 0, "lon" to 0, "radiusKm" to 0), ">= 1"),
            Triple("search", mapOf("query" to "New York", "limit" to 1.5), "integer"),
            Triple("getAirportsByType", mapOf("type" to "spaceport"), "must be one of"),
            Triple("getAirportByIata", emptyMap(), "iataCode is required"),
            Triple("getAirportByIata", mapOf("iataCode" to "LH"), "does not match"),
            Triple("getAirportByIata", mapOf("iataCode" to null), "must be a string"),
            Triple("calculateDistanceMatrix", mapOf("codes" to listOf("SIN")), "at least 2 item"),
            Triple("findAirports", mapOf("country_code" to "USA"), "does not match"),
            Triple("search", mapOf("query" to "a".repeat(1001)), "longer than 1000"),
            Triple("getLargestAirportsByContinent", mapOf("continentCode" to "EU", "limit" to 1001), "<= 1000")
        )
        for ((tool, args, expectedSnippet) in cases) {
            val err = assertFailsWith<AirportDataException>("Expected failure for $tool($args)") {
                airportData.executeTool(tool, args)
            }
            assertTrue(
                err.message!!.contains("Invalid arguments for $tool") && err.message!!.contains(expectedSnippet),
                "Unexpected message for $tool($args): ${err.message}"
            )
        }
    }

    @Test
    fun `invalid ISO date throws AirportDataException`() {
        val err = assertFailsWith<AirportDataException> {
            airportData.executeTool("getLocalTime", mapOf("code" to "JFK", "date" to "not-a-date"))
        }
        assertTrue(err.message!!.contains("Invalid date"))
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `explicit null on optional arguments is treated as omitted`() {
        assertNotNull(airportData.executeTool("getLocalTime", mapOf("code" to "JFK", "date" to null)))
        assertEquals(
            "Nov 10, 2026, 9:00 AM",
            (
                airportData.executeTool(
                    "formatAirportTime",
                    mapOf("code" to "NRT", "date" to "2026-11-10T00:00:00Z", "dateStyle" to null, "timeStyle" to null, "locale" to null)
                ) as String
                ).replace('\u202F', ' ')
        )
        val nearby = airportData.executeTool(
            "findNearbyAirports",
            mapOf("lat" to 51.5074, "lon" to -0.1278, "radiusKm" to null, "limit" to null)
        ) as List<Airport>
        assertTrue(nearby.any { it.iata == "LHR" })

        val searchResults = airportData.executeTool(
            "search",
            mapOf("query" to "New York", "limit" to null, "types" to null, "country_code" to null, "fuzzy" to null)
        ) as List<AirportSearchResult>
        assertEquals("JFK", searchResults.first().airport.iata)

        // Declared optional filter passed as null is treated as unset...
        assertEquals(18766, airportData.executeTool("getAirportCount", mapOf("country_code" to null)))
        assertNotNull(airportData.executeTool("findNearestAirport", mapOf("lat" to 1.35019, "lon" to 103.994003, "country_code" to null)))
        // ...while undeclared nullable filter keys still match missing values.
        val missingElev = airportData.executeTool("findAirports", mapOf("elevation_ft" to null)) as List<Airport>
        assertTrue(missingElev.isNotEmpty())
        assertTrue(missingElev.all { it.elevationFt == null })

        // JsonObject explicit null on optional argument works too.
        val jsonArgs = Json.parseToJsonElement("""{"code":"JFK","date":null}""").jsonObject
        assertNotNull(airportData.executeTool("getUtcOffset", jsonArgs))
    }

    @Test
    fun `dates without a time or offset are read as UTC`() {
        fun format(date: String) =
            airportData.executeTool("formatAirportTime", mapOf("code" to "NRT", "date" to date))

        val midnightUtc = format("2026-07-01T00:00:00Z")
        for (date in listOf("2026-07-01", "2026-07-01T00:00:00", "2026-07-01T00:00", " 2026-07-01 ", "2026-07-01T02:00:00+02:00")) {
            assertEquals(midnightUtc, format(date), date)
        }
        for (date in listOf("2026-02-30", "2026-07-01T25:00:00", "2026-07-01Z", "")) {
            assertFailsWith<AirportDataException>(date) { format(date) }
        }
    }
}
