# Airport Data Kotlin

A comprehensive Kotlin/JVM library for retrieving airport information by IATA codes, ICAO codes, and various other criteria. This library provides easy access to a large dataset of airports worldwide with detailed information including coordinates, timezone, type, and external links.

It is the Kotlin port of [airport-data-js](https://github.com/aashishvanand/airport-data-js) and shares the same dataset and search behavior.

## Installation

The library is published to Maven Central as `dev.airportdata:airport-data`. It requires Java 21 or newer.

### Gradle (Kotlin DSL)

```kotlin
dependencies {
    implementation("dev.airportdata:airport-data:2.0.0")
}
```

### Gradle (Groovy)

```groovy
dependencies {
    implementation 'dev.airportdata:airport-data:2.0.0'
}
```

### Maven

```xml
<dependency>
    <groupId>dev.airportdata</groupId>
    <artifactId>airport-data</artifactId>
    <version>2.0.0</version>
</dependency>
```

The dataset (~18,800 airports) ships inside the JAR as a gzip-compressed resource; no network access is needed at runtime.

### Lite version

`dev.airportdata:airport-data-lite` has the same API in a JAR less than half the size (about 0.7 MB instead of 1.5 MB), which suits Android apps. Like `airport-data-js/lite`, it contains only airports with an IATA code (about 10,200), rounds coordinates to 4 decimals, and leaves out the website, Wikipedia and flight tracking links, so every link from `getAirportLinks` is `null`.

```kotlin
dependencies {
    implementation("dev.airportdata:airport-data-lite:2.0.0")
}
```

Use one of the two, not both: they contain the same classes. Gradle reports a conflict if both end up in a build; Maven does not.

## Features

- 🌍 Comprehensive airport database with worldwide coverage
- 🔍 Search by IATA codes, ICAO codes, city, country, continent, and more
- 🏙️ City-aware, ranked search: `search("New York")` returns JFK, EWR and LGA; metro codes like `NYC`/`LON`; accent-insensitive and typo-tolerant
- 🕰️ DST-aware local time and UTC offsets for any airport, using `java.time` (no extra dependencies)
- 📍 Geographic proximity search with customizable radius
- 🔗 External links to Wikipedia, airport websites, and flight tracking services
- 📏 Distance calculation between airports
- 🏷️ Filter by airport type (large_airport, medium_airport, small_airport, heliport, seaplane_base, closed)
- 🕒 Timezone-based airport lookup
- 💡 Autocomplete suggestions for search interfaces
- 🎯 Advanced multi-criteria filtering
- 📊 Statistical analysis by country and continent
- 🔢 Bulk operations for multiple airports
- ✅ Code validation utilities
- 🎚️ Airport ranking by runway length and elevation
- 🧵 Thread-safe, with lazy loading of the dataset and indexes on first use
- ☕ Java-friendly (`@JvmOverloads` on functions with optional parameters)

## Airport Data Structure

Each `Airport` has the following properties:

```kotlin
Airport(
    iata = "SIN",                       // 3-letter IATA code
    icao = "WSSS",                      // 4-letter ICAO code ("" when unknown)
    faaCode = "",                       // FAA/local identifier for airports without a 4-character ICAO code
    time = "Asia/Singapore",            // IANA timezone identifier
    utc = 8.0,                          // Deprecated: July snapshot of the UTC offset; use getUtcOffset(code, instant) instead
    countryCode = "SG",                 // 2-letter country code
    continent = "AS",                   // 2-letter continent code (AS, EU, NA, SA, AF, OC, AN)
    airport = "Singapore Changi Airport", // Airport name
    city = "Singapore",                 // City/municipality served ("" when unknown)
    cityCode = "SIN",                   // IATA city/metro code, e.g. "NYC" for JFK/LGA/EWR ("" when unknown)
    latitude = 1.361173,                // Latitude in decimal degrees
    longitude = 103.990201,             // Longitude in decimal degrees
    elevationFt = 22,                   // Elevation in feet, or null when unknown
    type = "large_airport",             // Airport type
    scheduledService = "TRUE",          // "TRUE" or "FALSE" (has scheduled commercial service)
    wikipedia = "https://en.wikipedia.org/wiki/Singapore_Changi_Airport",
    website = "https://www.changiairport.com",
    runwayLength = 13200,               // Longest runway in feet, or null when unknown
    flightradar24Url = "https://www.flightradar24.com/airport/SIN",
    radarboxUrl = "https://www.radarbox.com/airport/WSSS",
    flightawareUrl = "https://www.flightaware.com/live/airport/WSSS"
)

airport.hasScheduledService // true (convenience Boolean for scheduledService)
```

## Basic Usage

```kotlin
import dev.airportdata.AirportData

val airportData = AirportData()

// Get airport by IATA code
val airport = airportData.getAirportByIata("SIN").first()
println(airport.airport) // "Singapore Changi Airport"

// Get airport by ICAO code
val byIcao = airportData.getAirportByIcao("WSSS").first()
println(byIcao.countryCode) // "SG"

// Search airports by name
val airports = airportData.searchByName("Singapore")
println(airports.size) // Multiple airports matching "Singapore"

// Find nearby airports (within 50 km of coordinates)
val nearby = airportData.findNearbyAirports(1.35019, 103.994003, 50.0)
println(nearby) // Airports near Singapore Changi
```

The dataset is loaded and indexed on first use, then shared by every `AirportData` instance in the process, so creating more than one costs nothing. All functions are synchronous.

### Java

```java
import dev.airportdata.AirportData;
import dev.airportdata.Airport;

AirportData airportData = new AirportData();
Airport airport = airportData.getAirportByIata("SIN").get(0);
System.out.println(airport.getAirport()); // "Singapore Changi Airport"
```

## API Reference

Code arguments (IATA, ICAO, country, continent, city, and mixed code lookups) are trimmed and accepted in any case, so `"lhr"`, `" LHR "` and `"LHR"` are equivalent.

### Core Search Functions

#### `getAirportByIata(iataCode: String): List<Airport>`
Finds airports by their 3-letter IATA code.

```kotlin
val airports = airportData.getAirportByIata("LHR")
// Returns list of airports with IATA code "LHR"
```

#### `getAirportByIcao(icaoCode: String): List<Airport>`
Finds airports by their 4-character ICAO code.

```kotlin
val airports = airportData.getAirportByIcao("EGLL")
// Returns list of airports with ICAO code "EGLL"
```

#### `searchByName(query: String): List<Airport>`
Searches for airports by name (case- and accent-insensitive, minimum 2 Latin letters or digits). For city-aware, ranked results use [`search`](#city--ranked-search).

```kotlin
val airports = airportData.searchByName("Heathrow")
// Returns airports with "Heathrow" in their name
```

### City & Ranked Search

#### `search(query: String, options: SearchOptions = SearchOptions()): List<AirportSearchResult>`
Unified, ranked search across codes, cities and names. This is the best default for search boxes.

Ranking: exact IATA > exact ICAO > IATA metro code (`NYC`, `LON`) > exact city > city prefix > name prefix > name word prefix > substring > typo-tolerant match. Within each tier, large airports with scheduled service come first. An exact city match also pulls in the other airports of that city's metro area (EWR is in "Newark" but belongs to `NYC`). Common former names are recognized ("Bombay", "Peking", "Roma").

```kotlin
import dev.airportdata.SearchOptions

airportData.search("New York")   // JFK, EWR, LGA, ...
airportData.search("LON")        // LHR, LGW, STN, LTN, LCY, ...
airportData.search("zurich")     // ZRH ("Zürich" also works)
airportData.search("frankfrut")  // FRA (typo-tolerant, matchType = MatchType.FUZZY)
airportData.search("paris", SearchOptions(scheduledOnly = true, countryCode = "FR", limit = 3))

val best = airportData.search("heathrow").first()
println("${best.airport.iata} ${best.matchType}") // "LHR name"
```

Each `AirportSearchResult` has the `airport`, a relevance `score` (only meaningful for ordering), and a `matchType` (`IATA`, `ICAO`, `CITY_CODE`, `CITY`, `NAME`, `FUZZY`).

`SearchOptions`: `limit` (1-100, default 10), `scheduledOnly`, `types` (e.g. `listOf("large_airport")`), `countryCode`, `fuzzy` (default `true`).

Queries are matched against Latin-script, ASCII-folded names, so accented and non-decomposing letters work (`Zürich`, `Tromsø`). Non-Latin queries (e.g. `東京`) are not transliterated and return no results.

#### `getAirportsByCity(city: String): List<Airport>`
Airports whose city matches (case- and accent-insensitive, at most 100 characters), major airports first. Qualified municipalities match their base name ("Paris (Orly, Val-de-Marne)" matches "Paris").

```kotlin
val airports = airportData.getAirportsByCity("London")
println(airports.first().iata) // "LHR"
```

#### `getAirportsByCityCode(cityCode: String): List<Airport>`
All airports in an IATA city/metropolitan area code.

```kotlin
airportData.getAirportsByCityCode("NYC") // JFK, EWR, LGA, ...
airportData.getAirportsByCityCode("TYO") // NRT, HND, ...
```

### Time Zone & Local Time

The `utc` property is a fixed July snapshot, so it is wrong for about half the year in regions with daylight saving time (JFK reads `-4.0`, but it is `-5.0` in winter). These functions use the airport's IANA time zone with `java.time` instead. `instant` is a `java.time.Instant` and defaults to now. Each throws `AirportDataException` for an unknown airport.

#### `getUtcOffset(code: String, instant: Instant = Instant.now()): Double`

```kotlin
import java.time.Instant

airportData.getUtcOffset("JFK", Instant.parse("2026-07-01T12:00:00Z")) // -4.0
airportData.getUtcOffset("JFK", Instant.parse("2026-12-01T12:00:00Z")) // -5.0
airportData.getUtcOffset("DEL")                                         // 5.5
```

#### `getLocalTime(code: String, instant: Instant = Instant.now()): AirportLocalTime`

```kotlin
airportData.getLocalTime("LHR", Instant.parse("2026-07-01T12:00:00Z"))
// AirportLocalTime(
//   timeZone = "Europe/London",
//   iso = "2026-07-01T13:00:00+01:00",
//   date = "2026-07-01",
//   time = "13:00:00",
//   utcOffset = 1.0,
//   utcOffsetString = "+01:00",
//   isDst = true,
//   local = 2026-07-01T13:00+01:00[Europe/London]   // ZonedDateTime
// )
```

#### `formatAirportTime(code, instant, locale, dateStyle, timeStyle, pattern): String`
Formats an instant in the airport's local time. With no `pattern`, uses the localized `dateStyle` and `timeStyle` (`java.time.format.FormatStyle`, default `MEDIUM` date and `SHORT` time; pass `null` to omit either). With a `pattern` (a `DateTimeFormatter` pattern such as `"HH:mm z"`), the styles are ignored. `locale` defaults to `Locale.US`.

```kotlin
import java.time.format.FormatStyle
import java.util.Locale

airportData.formatAirportTime("NRT", Instant.parse("2026-11-10T00:00:00Z"))
// "Nov 10, 2026, 9:00 AM"
airportData.formatAirportTime(
    "CDG", Instant.parse("2026-07-01T12:05:00Z"),
    locale = Locale.FRANCE, dateStyle = null, timeStyle = FormatStyle.SHORT
)
// "14:05"
airportData.formatAirportTime("SIN", Instant.parse("2026-11-13T10:30:00Z"), pattern = "EEE HH:mm z")
// "Fri 18:30 SGT"
```

### Geographic Functions

#### `findNearbyAirports(lat: Double, lon: Double, radiusKm: Double = 100.0, limit: Int? = null): List<Airport>`
Finds airports within a specified radius of given coordinates, nearest first.

```kotlin
val nearby = airportData.findNearbyAirports(51.5074, -0.1278, 100.0)
// Returns airports within 100 km of London coordinates, sorted by distance

// Optional limit
val closest = airportData.findNearbyAirports(51.5074, -0.1278, 100.0, limit = 5)
```

#### `findNearbyAirportsWithDistance(lat, lon, radiusKm = 100.0, limit = null): List<NearestAirportResult>`
Same as `findNearbyAirports`, but each result also carries its `distance` in kilometers.

```kotlin
val nearby = airportData.findNearbyAirportsWithDistance(51.5074, -0.1278, 100.0)
println("${nearby[0].iata} ${nearby[0].distance}")
```

#### `calculateDistance(code1: String, code2: String): Double`
Calculates the great-circle distance between two airports using IATA or ICAO codes.

```kotlin
val distance = airportData.calculateDistance("LHR", "JFK")
// Returns distance in kilometers (approximately 5541)
```

### Filtering Functions

#### `getAirportByCountryCode(countryCode: String): List<Airport>`
Finds all airports in a specific country.

```kotlin
val usAirports = airportData.getAirportByCountryCode("US")
// Returns all airports in the United States
```

#### `getAirportByContinent(continentCode: String): List<Airport>`
Finds all airports on a specific continent.

```kotlin
val asianAirports = airportData.getAirportByContinent("AS")
// Returns all airports in Asia
// Continent codes: AS, EU, NA, SA, AF, OC, AN
```

#### `getAirportsByType(type: String, limit: Int? = null): List<Airport>`
Finds airports by their type.

```kotlin
val largeAirports = airportData.getAirportsByType("large_airport")
// Available types: large_airport, medium_airport, small_airport, heliport, seaplane_base, closed

// Optional limit
val firstTen = airportData.getAirportsByType("large_airport", 10)

// Convenience search for all airports
val allAirports = airportData.getAirportsByType("airport")
// Returns large_airport, medium_airport, and small_airport
```

#### `getAirportsByTimezone(timezone: String): List<Airport>`
Finds all airports within a specific timezone. Former and current zone names are interchangeable (`Europe/Kiev` and `Europe/Kyiv` return the same airports). An unknown zone returns an empty list.

```kotlin
val londonAirports = airportData.getAirportsByTimezone("Europe/London")
// Returns airports in London timezone
```

### Advanced Functions

#### `findAirports(filters: AirportFilters = AirportFilters()): List<Airport>`
Finds airports matching multiple criteria. Unknown keys and invalid value types fail at compile time.

```kotlin
// Find large airports in Great Britain with scheduled service
val airports = airportData.findAirports(
    AirportFilters(
        countryCode = "GB",
        type = "large_airport",
        hasScheduledService = true
    )
)

// Find airports with minimum runway length
val longRunwayAirports = airportData.findAirports(AirportFilters(minRunwayFt = 10000))
```

Supported `AirportFilters` fields mirror `airport-data-js`: `iata`, `icao`, `faaCode`, `time` (accepts retired spellings such as `"Europe/Kiev"`), `utc`, `countryCode`, `continent`, `airport`, `city`, `cityCode`, `latitude`, `longitude`, `elevationFt`, `type` (`"airport"` matches all airport types), `scheduledService`, `wikipedia`, `website`, `runwayLength`, `flightradar24Url`, `radarboxUrl`, `flightawareUrl`, `hasScheduledService`, and `minRunwayFt`. Codes and types are case-insensitive. Java callers can use `AirportFilters.builder()...build()`.

The previous `Map<String, Any?>` overload is deprecated and now rejects unrecognized keys and invalid value types (on that overload, `has_scheduled_service` requires a `Boolean`, while `scheduled_service` accepts a `Boolean` or `"true"`/`"false"`/`"yes"`/`"no"`).

#### `getAutocompleteSuggestions(query: String): List<Airport>`
Provides autocomplete suggestions for search interfaces (returns max 10 results). Uses the same ranking as `search` (without typo tolerance) and returns plain airports. Queries shorter than 2 or longer than 100 characters return an empty list.

```kotlin
val suggestions = airportData.getAutocompleteSuggestions("Lon")
// LHR, LGW, STN, LTN, LCY, ...
```

#### `getAirportLinks(code: String): AirportLinks`
Gets external links for an airport using IATA or ICAO code. Missing links are `null`.

```kotlin
val links = airportData.getAirportLinks("SIN")
// AirportLinks(
//   website = "https://www.changiairport.com",
//   wikipedia = "https://en.wikipedia.org/wiki/Singapore_Changi_Airport",
//   flightradar24 = "https://www.flightradar24.com/airport/SIN",
//   radarbox = "https://www.radarbox.com/airport/WSSS",
//   flightaware = "https://www.flightaware.com/live/airport/WSSS"
// )
```

### Statistical & Analytical Functions

#### `getAirportStatsByCountry(countryCode: String): CountryStats`
Gets comprehensive statistics about airports in a specific country.

```kotlin
val stats = airportData.getAirportStatsByCountry("US")
// CountryStats(
//   total = 4405,
//   byType = {small_airport=2795, large_airport=177, medium_airport=1363, seaplane_base=67, heliport=2, closed=1},
//   withScheduledService = 1333,
//   averageRunwayLength = 4958.0,   // rounded to whole feet; airports without a runway length are left out
//   averageElevation = 1284.0,
//   timezones = [America/Adak, America/Anchorage, America/Chicago, ...]
// )
```

#### `getAirportStatsByContinent(continentCode: String): ContinentStats`
Gets comprehensive statistics about airports on a specific continent.

```kotlin
val stats = airportData.getAirportStatsByContinent("AS")
// Returns statistics including count by type, by country (byCountry),
// scheduled service count, average runway length, elevation, and timezones
```

#### `getLargestAirportsByContinent(continentCode: String, limit: Int = 10, sortBy: String = "runway"): List<Airport>`
Gets the largest airports on a continent by runway length or elevation. `limit` is 1 to 1000 and `sortBy` is `"runway"` or `"elevation"`; anything else throws.

```kotlin
// Get top 5 airports in Asia by runway length
val airports = airportData.getLargestAirportsByContinent("AS", 5, "runway")

// Get top 10 airports in South America by elevation
val highAltitude = airportData.getLargestAirportsByContinent("SA", 10, "elevation")
```

### Bulk Operations

#### `getMultipleAirports(codes: List<String>): List<Airport?>`
Fetches multiple airports by their IATA or ICAO codes in one call (maximum 500 codes).

```kotlin
val airports = airportData.getMultipleAirports(listOf("SIN", "LHR", "JFK", "WSSS"))
// Returns list of airports in input order (null for codes not found)
```

#### `calculateDistanceMatrix(codes: List<String>): DistanceMatrix`
Calculates distances between all pairs of airports in a list (2 to 100 codes). If any codes are not found, it throws and the message lists them all.

```kotlin
val matrix = airportData.calculateDistanceMatrix(listOf("SIN", "LHR", "JFK"))
// DistanceMatrix(
//   airports = [
//     AirportInfo(code = "SIN", name = "Singapore Changi Airport", iata = "SIN", icao = "WSSS"),
//     AirportInfo(code = "LHR", name = "London Heathrow Airport", iata = "LHR", icao = "EGLL"),
//     AirportInfo(code = "JFK", name = "John F. Kennedy International Airport", iata = "JFK", icao = "KJFK")
//   ],
//   distances = {
//     SIN = {SIN = 0.0, LHR = 10882.0, JFK = 15339.0},
//     LHR = {SIN = 10882.0, LHR = 0.0, JFK = 5541.0},
//     JFK = {SIN = 15339.0, LHR = 5541.0, JFK = 0.0}
//   }
// )
```

#### `findNearestAirport(lat: Double, lon: Double, filters: AirportFilters = AirportFilters()): NearestAirportResult?`
Finds the single nearest airport to given coordinates, optionally with filters (see `AirportFilters`). The distance is rounded to 2 decimals. Returns `null` if no airports match.

```kotlin
// Find nearest airport to coordinates
val nearest = airportData.findNearestAirport(1.35019, 103.994003)
// Returns a NearestAirportResult with the airport and its distance in km, or null if none match

// Find nearest large airport with scheduled service
val nearestHub = airportData.findNearestAirport(
    1.35019, 103.994003,
    AirportFilters(type = "large_airport", hasScheduledService = true)
)
```

`NearestAirportResult` exposes the wrapped `airport`, the `distance`, and shortcut properties such as `iata`, `icao`, `airportName`, `city`, `countryCode` and `latitude`/`longitude`.

### Validation & Utilities

#### `validateIataCode(code: String): Boolean`
Validates if an IATA code exists in the database.

```kotlin
airportData.validateIataCode("SIN")  // true
airportData.validateIataCode("XYZ")  // false
airportData.validateIataCode("ABCD") // false
```

#### `validateIcaoCode(code: String): Boolean`
Validates if an ICAO code exists in the database.

```kotlin
airportData.validateIcaoCode("WSSS") // true
airportData.validateIcaoCode("XXXX") // false
```

#### `getAirportCount(filters: AirportFilters = AirportFilters()): Int`
Gets the count of airports matching the given filters without building a result list.

```kotlin
// Get total airport count
val total = airportData.getAirportCount()

// Get count of large airports in the US
val count = airportData.getAirportCount(AirportFilters(countryCode = "US", type = "large_airport"))
```

#### `isAirportOperational(code: String): Boolean`
Checks if an airport has scheduled commercial service.

```kotlin
airportData.isAirportOperational("SIN") // true
```

### LLM Tools

#### `airportTools: List<ToolDefinition>`
JSON Schema definitions of 28 library functions for OpenAI function calling, Anthropic tool use, LangChain and similar. Each has a `name`, a `description` and `parameters` (a kotlinx.serialization `JsonObject`). They match `airport-data-js/tools`.

#### `executeTool(name: String, args: Map<String, Any?> = emptyMap()): Any?`
Runs a tool call by name and returns the result of the matching function. `args` can also be a `JsonObject`.

```kotlin
val airports = airportData.executeTool("search", mapOf("query" to "New York", "limit" to 3))
val offset = airportData.executeTool("getUtcOffset", mapOf("code" to "LHR", "date" to "2026-07-01")) // 1.0
```

Unknown tool names and arguments that don't match the schema throw `AirportDataException`. Optional arguments may be `null`. Undeclared arguments are not rejected, as in airport-data-js. Dates are ISO 8601; without an offset they are read as UTC, and a date alone means midnight.

## Error Handling

Functions throw `AirportDataException` for invalid input. Lookups by code, country or continent also throw it when nothing is found; `search`, city, type, time zone and filter lookups return an empty list instead, and `findNearestAirport` returns `null`.

```kotlin
import dev.airportdata.AirportDataException

try {
    val airport = airportData.getAirportByIata("XYZ")
} catch (e: AirportDataException) {
    println(e.message) // "No data found for IATA code: XYZ"
}
```

## Examples

### Find airports near a city
```kotlin
// Find airports within 100 km of Paris
val parisAirports = airportData.findNearbyAirports(48.8566, 2.3522, 100.0)
println("Found ${parisAirports.size} airports near Paris")
```

### Get flight distance
```kotlin
// Calculate distance between Singapore and London
val distance = airportData.calculateDistance("SIN", "LHR")
println("Distance: ${distance.roundToInt()} km")
```

### Build an airport search interface
```kotlin
val results = airportData.search("New York", SearchOptions(scheduledOnly = true))
results.forEach { (airport) ->
    println("${airport.iata} - ${airport.airport} (${airport.city})")
}
// JFK - John F. Kennedy International Airport (New York)
// EWR - Newark Liberty International Airport (Newark)
// LGA - LaGuardia Airport (New York)
```

### Show local departure time
```kotlin
val departure = Instant.parse("2026-12-24T15:30:00Z")
val local = airportData.getLocalTime("JFK", departure)
println("Departs ${local.time} local (UTC${local.utcOffsetString})") // Departs 10:30:00 local (UTC-05:00)
```

### Filter airports by multiple criteria
```kotlin
// Find large airports in Asia with scheduled service
val asianHubs = airportData.findAirports(
    AirportFilters(
        continent = "AS",
        type = "large_airport",
        hasScheduledService = true
    )
)
```

### Get airport statistics
```kotlin
// Get comprehensive statistics for US airports
val usStats = airportData.getAirportStatsByCountry("US")
println("Total airports: ${usStats.total}")
println("Large airports: ${usStats.byType["large_airport"]}")
println("Average runway length: ${usStats.averageRunwayLength} ft")

// Get statistics for Asian airports
val asiaStats = airportData.getAirportStatsByContinent("AS")
println("Countries with airports: ${asiaStats.byCountry.size}")
```

### Bulk operations
```kotlin
// Fetch multiple airports at once
val airports = airportData.getMultipleAirports(listOf("SIN", "LHR", "JFK", "NRT"))
airports.filterNotNull().forEach { println("${it.iata}: ${it.airport}") }

// Calculate distance matrix for route planning
val matrix = airportData.calculateDistanceMatrix(listOf("SIN", "LHR", "JFK"))
println("Distance from SIN to LHR: ${matrix.distances["SIN"]?.get("LHR")} km")
println("Distance from LHR to JFK: ${matrix.distances["LHR"]?.get("JFK")} km")
```

### Validation utilities
```kotlin
// Validate airport codes before processing
val codes = listOf("SIN", "XYZ", "LHR", "ABCD")
for (code in codes) {
    val isValid = airportData.validateIataCode(code)
    println("$code: ${if (isValid) "Valid" else "Invalid"}")
}

// Check if airport is operational
val operational = airportData.isAirportOperational("SIN")
println("Singapore Changi is operational: $operational")
```

### Find nearest airport
```kotlin
// Find nearest airport to current location
val nearest = airportData.findNearestAirport(1.35019, 103.994003)
if (nearest != null) {
    println("Nearest airport: ${nearest.airportName} (${nearest.distance} km away)")
}

// Find nearest large airport with scheduled service
val nearestHub = airportData.findNearestAirport(
    1.35019, 103.994003,
    AirportFilters(type = "large_airport", hasScheduledService = true)
)
```

## Data Source

This library uses the same worldwide airport dataset as [airport-data-js](https://github.com/aashishvanand/airport-data-js), updated regularly to ensure accuracy and completeness.

## License

This project is licensed under the Creative Commons Attribution 4.0 International (CC BY 4.0) - see the [LICENSE](LICENSE) file for details.

## Contributing

Contributions, issues, and feature requests are welcome! Feel free to check the [issues page](https://github.com/aashishvanand/airport-data-kotlin/issues).

### Getting Started

Requires any JDK from 17 to 27 to run Gradle. The library is compiled for JDK 21, and that toolchain is downloaded automatically if it isn't installed.

```bash
# Clone the repository
git clone https://github.com/aashishvanand/airport-data-kotlin.git
cd airport-data-kotlin

# Build (also compresses the dataset into the JAR resources)
./gradlew build

# Run the test suite
./gradlew test

# Run the suite on a specific JDK
./gradlew test -PtestJdk=27
```

### Project Structure

```
airport-data-kotlin/
├── src/main/kotlin/dev/airportdata/
│   ├── AirportData.kt            # Main library API
│   ├── AirportDataset.kt         # Shared dataset, indexes and distance search
│   ├── Airport.kt                # Airport data class and serializers
│   ├── AirportFilters.kt         # Typed filters
│   ├── AirportTools.kt           # LLM tool definitions and dispatcher
│   ├── AirportSearch.kt          # Ranked search, text normalization, SearchOptions
│   ├── AirportLocalTime.kt       # Local time result class
│   ├── AirportLinks.kt           # External links data class
│   ├── AirportStats.kt           # Statistics and distance matrix data classes
│   ├── AirportDataException.kt   # Custom exception class
│   └── TzData.kt                 # Time zone rename data
├── src/main/resources/
│   └── airports.json.gz          # Compressed dataset (generated)
├── src/test/kotlin/dev/airportdata/
│   ├── DatasetValidationTest.kt  # Checks every record in data/airports.json
│   ├── JsParityTest.kt           # Parity tests against airport-data-js
│   └── ...
├── api/
│   └── airport-data.api          # Public API dump, checked by the build
├── scripts/                      # Data sync check and release notes
└── data/
    └── airports.json             # Source dataset (synced from airport-data-js)
```

`data/airports.json` is gzip-compressed by the `compressAirportData` Gradle task into `src/main/resources/airports.json.gz` and embedded in the JAR. `compressLiteAirportData` writes the smaller dataset of `airport-data-lite`.

### Development Workflow

1. **Create a branch** from `main` for your changes
2. **Make your changes** in `src/main/kotlin/dev/airportdata/` or `data/airports.json`
3. **Add or update tests** in `src/test/kotlin/dev/airportdata/`
4. **Run the build** to make sure everything passes: `./gradlew build` (tests, lint, API check and coverage; `./gradlew ktlintFormat` fixes most lint errors)
5. **Submit a pull request** against `main`

### Updating Airport Data

The dataset is maintained in [airport-data-js](https://github.com/aashishvanand/airport-data-js). To update it here, copy that repo's `data/airports.json` into `data/`, run `./gradlew build` to regenerate the compressed resources, validate every record and run the tests, then submit a pull request.

`scripts/check-data-drift.sh` shows whether the two copies differ. A [weekly workflow](.github/workflows/data-sync-check.yml) runs it and opens an issue when they do.

## Publishing a New Version

Releases are published to Maven Central and GitHub Packages by the [publish workflow](.github/workflows/publish.yml) when a version tag (`v*`) is pushed to the `release` branch. See [CONTRIBUTING.md](CONTRIBUTING.md#releasing-a-new-version) for the full steps.

### Version Policy

- **Patch** (e.g., 1.2.0 -> 1.2.1): Data updates, bug fixes, performance improvements, dependency bumps
- **Minor** (e.g., 1.2.x -> 1.3.0): New functions or non-breaking feature additions
- **Major** (e.g., 1.x.x -> 2.0.0): Breaking API changes or data format changes
