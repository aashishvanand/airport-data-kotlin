# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
Changes follow [airport-data-js](https://github.com/aashishvanand/airport-data-js/blob/main/CHANGELOG.md), which this library ports.

## [Unreleased]

## [2.0.0] - 2026-12-23

Matches the input validation and limits of airport-data-js, on the airport-data-js 4.2.0 dataset (18,766 airports).

### ⚠️ Breaking Changes

- `findNearestAirport` returns `null` instead of throwing when no airport matches, so its return type is now `NearestAirportResult?`. Its distance is rounded to 2 decimals.
- `getAirportsByTimezone` returns an empty list for an unknown zone instead of throwing. A blank name still throws.
- Map filters are deprecated and now reject unknown keys and invalid value types, which used to be ignored or coerced.
- Input that used to be accepted now throws `AirportDataException`:
  - `getLargestAirportsByContinent`: a `limit` outside 1 to 1000, or a `sortBy` other than `"runway"` and `"elevation"` (which silently meant runway).
  - `getMultipleAirports` with more than 500 codes and `calculateDistanceMatrix` with more than 100.
  - `getAirportsByCity` with more than 100 characters, and `getAirportsByType` with a blank type.
  - `NaN` or infinite coordinates and radius.
- `getAirportByIata` takes 3 letters and `getAirportByIcao` 4 letters or digits. Country and continent codes in the statistics functions must be 2 letters. Malformed codes already threw, now with a message about the format. The one exception is `getAirportByIata("YR6")`, which returned a record whose code is not a valid IATA code: use `getAirportByIcao("CYR6")`.
- Average runway length and elevation are rounded to whole feet, and runway lengths of 0 or less are left out.
- Kotlin code compiled against 1.2.0 that omits the `filters` argument of `findNearestAirport` or `getAirportCount` must be recompiled.

### 🆕 New Features

- **Typed `AirportFilters`** (with a Java builder) for `findAirports`, `findNearestAirport` and `getAirportCount`, covering every airport-data-js filter, including `time` with retired time zone spellings.
- **LLM tools**: `airportTools` has JSON Schema definitions of 28 functions, the same as airport-data-js, and `executeTool` validates and runs a tool call by name.
- **`airport-data-lite`**: a second artifact with the same API and a JAR less than half the size, for Android apps. Like `airport-data-js/lite`, it has only airports with an IATA code and no links.
- `findNearbyAirports` and `findNearbyAirportsWithDistance` default to a radius of 100 km.
- `NearestAirportResult` has `city`, `cityCode`, `faaCode` and `utc`.
- Java callers can leave out the optional arguments of `getLargestAirportsByContinent`.
- The JARs declare the module name `dev.airportdata` (`Automatic-Module-Name`).

### 🚀 Performance

- **The dataset is loaded once per process.** Every `AirportData()` used to parse the 12 MB JSON and build its own indexes; now all instances share them. The JSON is decoded as it is read instead of being held in memory as text.
- `findNearbyAirports` and `findNearestAirport` without filters only look at nearby latitudes instead of all airports.
- `findAirports`, `getAirportCount` and filtered `findNearestAirport` start from the smallest matching index (code, country, continent, type or time zone).
- `getLargestAirportsByContinent` sorts each continent once.

### 🐛 Fixes

- `calculateDistanceMatrix` lists every code that was not found, not only the first.
- Distances between opposite points of the globe are no longer `NaN` in rare cases, which also left the airport out of nearby searches.

### 🗃️ Data

- **Runway lengths corrected** for about 7,250 airports: 3,340 fixed and 3,905 filled in, mostly from OurAirports (Istanbul IST had 4,100 ft; it is 13,451). Results that use runway length change, including `minRunwayFt` filters, `getLargestAirportsByContinent` and the order of some searches: `search("Paris")` now starts with CDG instead of ORY.
- Added Zaozhuang Yiyun Airport (`ZZH`/`ZSZF`).
- Removed ICAO codes of other airports from 13 Dutch rail and bus stations, and updated 11 city names, 10 elevations and the city code of Bishkek (BSZ).

### ⚠️ Deprecations

- `Airport.utc` is a July snapshot that ignores daylight saving time. Use `getUtcOffset`.

### 🔧 Tooling

- The build validates every record of the dataset, runs ktlint, compares the public API with `api/airport-data.api` and requires 85% line coverage.
- CodeQL, OpenSSF Scorecard and dependency review run on GitHub. A weekly check opens an issue when airport-data-js has newer data.
- Releases stop before publishing if the tag is not on `release`, does not match the version or has no changelog entry, and create a GitHub Release.

## [1.2.0] - 2026-12-04

Brings the library in line with airport-data-js 4.1.0, 4.1.1 and the fixes after them, on the same dataset (18,765 airports).

### 🆕 New Features

- **`search`**: ranked, accent-insensitive, typo-tolerant search across codes, cities and names, with metro-area expansion and former city names.
- **City lookups**: `getAirportsByCity` by city name and `getAirportsByCityCode` by IATA metro code (e.g. `NYC`).
- **Time helpers**: `getUtcOffset`, `getLocalTime` and `formatAirportTime` give an airport's DST-aware UTC offset and local time.
- **New fields**: `city`, `cityCode` and `faaCode` on every airport, and matching `findAirports` filters.
- Optional limits for nearby and by-type lookups; nearby results come back nearest first with their distance.

### 🔄 Changes

- **Codes are trimmed and case-insensitive**: IATA, ICAO, country, continent and city codes, validation included (`'lhr'`, `' LHR '` and `'LHR'` are the same).
- `getAutocompleteSuggestions` uses the search ranking; `searchByName` is accent-insensitive.
- Search queries need at least 2 letters or digits after normalization.

### 🐛 Fixes

- **Dataset synced with airport-data-js**: duplicate airports merged, HBE is now ALY (Alexandria), continent, coordinate and city corrections, HTTPS links.
- **Elevations corrected for about 9,600 airports**, from OurAirports where a record with the airport's code lies within 10 km (Key West EYW had 19,371 ft; it is 3). Seven airports where OurAirports is wrong too are overridden: DYG 712 ft, MIG 1,703 ft, HXD 9,380 ft, CQW 5,730 ft, HTT 9,662 ft, PZI 6,483 ft and CML 780 ft. No airport is above 14,600 ft.
- **Fuzzy search matches typos in multi-word names**: `John F Kenedy` and `Charles de Gaule` now find JFK and CDG. Every query word must match a different word of the name, as a prefix or within its own typo budget (1 edit from 4 letters, 2 from 8), so `john john kenedy` does not match JFK.
- **A closer name match decides the fuzzy score**: `sa josee` ranks San Jose SJC first.
- **Time zones**: `America/Godthab` (56 airports) is now `America/Nuuk` and `Europe/Kiev` (3) `Europe/Kyiv`. Zones IANA merged into others, such as `America/Yellowknife`, keep their own name. `getAirportsByTimezone` also accepts the retired spellings, ignores surrounding whitespace and rejects a blank name. Zones load even where the system lacks the old names.
- **`isDst` is false after a permanent offset change** (Moscow after October 2014, Turkey after September 2016, Morocco after October 2026). Real summer time is unchanged, including Morocco's Ramadan shift.
- **City names**: Cam Ranh CXR is in Nha Trang and Enugu ENU in Enugu; `Izmir` finds both ADB and IGL.
- The `types` search filter ignores surrounding whitespace.
- The new `Airport` constructor parameters (`faaCode`, `city`, `cityCode`) come last, so existing positional calls keep compiling.

### 🔧 Tooling

- CodeRabbit reviews and CI run on pull requests into `release` as well as `main`.

## [1.1.0] - 2026-10-02

### 🔧 Tooling

- Built with Kotlin 2.4.20 and Gradle 9.8, and tested on JDK 21, 25 and 27. The library still targets JDK 21, and its API and data are the same as in 1.0.1.

## [1.0.1] - 2026-10-02

### 🗃️ Data

- Dataset synced with airport-data-js.

## [1.0.0] - 2026-03-13

Initial release.
