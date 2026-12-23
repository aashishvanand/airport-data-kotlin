package dev.airportdata

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import java.time.ZoneId
import kotlin.test.*

/**
 * Validates data/airports.json with the rules of airport-data-js (`npm run check:duplicates`).
 * Reads the raw JSON, so a value of the wrong type is seen before the decoder handles it.
 */
class DatasetValidationTest {

    private val records: List<JsonObject> by lazy {
        val text = File(System.getProperty("airports.source")).readText()
        (Json.parseToJsonElement(text) as JsonArray).map { it as JsonObject }
    }

    private fun JsonObject.text(field: String): String? = (this[field] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.number(field: String): Double? =
        (this[field] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

    private fun JsonObject.isMissing(field: String) = this[field] == null || this[field] is JsonNull

    private fun label(record: JsonObject): String =
        listOf("iata", "icao", "faa_code", "airport").firstNotNullOfOrNull { f -> record.text(f)?.takeIf { it.isNotEmpty() } } ?: "?"

    private fun check(rule: String, vararg fields: String, valid: (JsonObject) -> Boolean) {
        val bad = records.filterNot(valid)
        if (bad.isNotEmpty()) {
            val sample = bad.take(10).joinToString("\n") { r -> "  ${label(r)}: " + fields.joinToString { "$it=${r[it]}" } }
            fail("${bad.size} records break the rule: $rule\n$sample")
        }
    }

    private fun checkUnique(what: String, key: (JsonObject) -> String?) {
        val shared = records.groupBy(key).filter { (k, rows) -> !k.isNullOrEmpty() && rows.size > 1 }
        assertTrue(shared.isEmpty(), "Shared $what: " + shared.entries.take(10).joinToString { (k, r) -> "$k (${r.map(::label)})" })
    }

    @Test
    fun `codes are well formed and unique`() {
        // YR6 is not an IATA code, but airport-data-js stores it as one. Drop it here once it is fixed there.
        check("iata is empty or 3 letters", "iata") { it.text("iata")?.matches(Regex("|[A-Z]{3}|YR6")) == true }
        check("icao is empty or 4 letters or digits", "icao") { it.text("icao")?.matches(Regex("|[A-Z0-9]{4}")) == true }
        check("faa_code is absent or 3 letters or digits", "faa_code") {
            it.isMissing("faa_code") || it.text("faa_code")?.matches(Regex("[A-Z0-9]{3}")) == true
        }
        check("Dutch ICAO codes start with EH", "country_code", "icao") {
            it.text("country_code") != "NL" || it.text("icao").isNullOrEmpty() || it.text("icao")!!.startsWith("EH")
        }
        checkUnique("IATA codes") { it.text("iata") }
        checkUnique("ICAO codes") { it.text("icao") }
    }

    @Test
    fun `coordinates are in range and unique`() {
        check("latitude is -90 to 90", "latitude") { r -> r.number("latitude")?.let { it in -90.0..90.0 } == true }
        check("longitude is -180 to 180", "longitude") { r -> r.number("longitude")?.let { it in -180.0..180.0 } == true }
        // Two records in one spot are almost always one airport stored twice.
        checkUnique("coordinates") { "${it.number("latitude")},${it.number("longitude")}" }
    }

    @Test
    fun `elevations and runways are plausible`() {
        check("elevation_ft is null or -1,500 to 14,600", "elevation_ft") { r ->
            r.isMissing("elevation_ft") || r.number("elevation_ft")?.let { it in -1500.0..14600.0 } == true
        }
        check("runway_length is null or 300 to 16,500 (heliports can be shorter)", "type", "runway_length") { r ->
            r.isMissing("runway_length") ||
                r.number("runway_length")?.let { it > 0 && it <= 16500 && (it >= 300 || r.text("type") == "heliport") } == true
        }
    }

    @Test
    fun `places and types use known values`() {
        val types = setOf("large_airport", "medium_airport", "small_airport", "heliport", "seaplane_base", "closed")
        check("known type", "type") { it.text("type") in types }
        check("known continent", "continent") { it.text("continent") in setOf("AF", "AN", "AS", "EU", "NA", "OC", "SA") }
        check("country_code is 2 letters", "country_code") { it.text("country_code")?.matches(Regex("[A-Z]{2}")) == true }
        check("scheduled_service is TRUE or FALSE", "scheduled_service") { it.text("scheduled_service") in setOf("TRUE", "FALSE") }
        check("city is a string", "city") { it.text("city") != null }
        check("city_code is empty or 3 letters", "city_code") { it.text("city_code")?.matches(Regex("|[A-Z]{3}")) == true }
        for (field in listOf("wikipedia", "website")) {
            check("$field is empty or an http(s) URL", field) { r ->
                r.isMissing(field) || r.text(field)?.matches(Regex("|https?://\\S+", RegexOption.IGNORE_CASE)) == true
            }
        }
    }

    @Test
    fun `time zones are current and known to the JDK`() {
        val available = ZoneId.getAvailableZoneIds()
        check("time is not a retired spelling", "time") { it.text("time") !in TZ_RENAMES }
        check("time is a known zone", "time") { r -> r.text("time")?.let { zoneCandidates(it).any(available::contains) } == true }
        check("utc is a number", "utc") { it.number("utc") != null }
    }

    @Test
    fun `known corrections are in the data`() {
        val airportData = AirportData()
        val elevations = mapOf("EYW" to 3, "DYG" to 712, "MIG" to 1703, "HXD" to 9380, "CML" to 780)
        assertEquals(elevations, elevations.mapValues { airportData.getAirportByIata(it.key).first().elevationFt })
        val runways = mapOf("IST" to 13451, "BUF" to 8829, "VLC" to 10548, "MLA" to 11627)
        assertEquals(runways, runways.mapValues { airportData.getAirportByIata(it.key).first().runwayLength })
        assertEquals("ZSZF", airportData.getAirportByIata("ZZH").first().icao)
    }
}
