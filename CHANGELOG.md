# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
Changes follow [airport-data-js](https://github.com/aashishvanand/airport-data-js/blob/main/CHANGELOG.md), which this library ports.

## [Unreleased]

### 🆕 New Features

- **Typed `AirportFilters`** (with a Java builder) for `findAirports`, `findNearestAirport` and `getAirportCount`, covering every airport-data-js filter, including `time` with retired time zone spellings.
- **LLM tools**: `airportTools` has JSON Schema definitions of 28 functions, the same as airport-data-js, and `executeTool` validates and runs a tool call by name.

### ⚠️ Breaking Changes

- `findNearestAirport` returns `null` instead of throwing when no airport matches, so its return type is now `NearestAirportResult?`.
- Map filters are deprecated and now reject unknown keys and invalid value types, which used to be ignored or coerced.
- Kotlin code compiled against 1.2.0 that omits the `filters` argument of `findNearestAirport` or `getAirportCount` must be recompiled.

### 🐛 Fixes

- `findNearestAirport` rejects `NaN` coordinates.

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

## [1.1.0]

Earlier releases are listed on the [releases page](https://github.com/aashishvanand/airport-data-kotlin/releases).
