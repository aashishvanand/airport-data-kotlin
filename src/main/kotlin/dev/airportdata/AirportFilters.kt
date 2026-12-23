package dev.airportdata

/**
 * Filter criteria shared by [AirportData.findAirports], [AirportData.findNearestAirport],
 * and [AirportData.getAirportCount]. All fields are optional; non-null fields are combined
 * with AND logic.
 *
 * Unknown keys and invalid value types fail at compile time. For Java callers, use
 * [builder] or the overloaded constructor.
 */
data class AirportFilters @JvmOverloads constructor(
    val iata: String? = null,
    val icao: String? = null,
    val faaCode: String? = null,
    val time: String? = null,
    val utc: Double? = null,
    val countryCode: String? = null,
    val continent: String? = null,
    val airport: String? = null,
    val city: String? = null,
    val cityCode: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val elevationFt: Int? = null,
    val type: String? = null,
    val scheduledService: Boolean? = null,
    val wikipedia: String? = null,
    val website: String? = null,
    val runwayLength: Int? = null,
    val flightradar24Url: String? = null,
    val radarboxUrl: String? = null,
    val flightawareUrl: String? = null,
    val hasScheduledService: Boolean? = null,
    val minRunwayFt: Int? = null
) {
    /** Whether no filter field is set. */
    val isEmpty: Boolean
        get() = iata == null &&
            icao == null &&
            faaCode == null &&
            time == null &&
            utc == null &&
            countryCode == null &&
            continent == null &&
            airport == null &&
            city == null &&
            cityCode == null &&
            latitude == null &&
            longitude == null &&
            elevationFt == null &&
            type == null &&
            scheduledService == null &&
            wikipedia == null &&
            website == null &&
            runwayLength == null &&
            flightradar24Url == null &&
            radarboxUrl == null &&
            flightawareUrl == null &&
            hasScheduledService == null &&
            minRunwayFt == null

    /** Fluent builder for Java callers. */
    class Builder {
        private var iata: String? = null
        private var icao: String? = null
        private var faaCode: String? = null
        private var time: String? = null
        private var utc: Double? = null
        private var countryCode: String? = null
        private var continent: String? = null
        private var airport: String? = null
        private var city: String? = null
        private var cityCode: String? = null
        private var latitude: Double? = null
        private var longitude: Double? = null
        private var elevationFt: Int? = null
        private var type: String? = null
        private var scheduledService: Boolean? = null
        private var wikipedia: String? = null
        private var website: String? = null
        private var runwayLength: Int? = null
        private var flightradar24Url: String? = null
        private var radarboxUrl: String? = null
        private var flightawareUrl: String? = null
        private var hasScheduledService: Boolean? = null
        private var minRunwayFt: Int? = null

        fun iata(value: String?) = apply { iata = value }
        fun icao(value: String?) = apply { icao = value }
        fun faaCode(value: String?) = apply { faaCode = value }
        fun time(value: String?) = apply { time = value }
        fun utc(value: Double?) = apply { utc = value }
        fun countryCode(value: String?) = apply { countryCode = value }
        fun continent(value: String?) = apply { continent = value }
        fun airport(value: String?) = apply { airport = value }
        fun city(value: String?) = apply { city = value }
        fun cityCode(value: String?) = apply { cityCode = value }
        fun latitude(value: Double?) = apply { latitude = value }
        fun longitude(value: Double?) = apply { longitude = value }
        fun elevationFt(value: Int?) = apply { elevationFt = value }
        fun type(value: String?) = apply { type = value }
        fun scheduledService(value: Boolean?) = apply { scheduledService = value }
        fun wikipedia(value: String?) = apply { wikipedia = value }
        fun website(value: String?) = apply { website = value }
        fun runwayLength(value: Int?) = apply { runwayLength = value }
        fun flightradar24Url(value: String?) = apply { flightradar24Url = value }
        fun radarboxUrl(value: String?) = apply { radarboxUrl = value }
        fun flightawareUrl(value: String?) = apply { flightawareUrl = value }
        fun hasScheduledService(value: Boolean?) = apply { hasScheduledService = value }
        fun minRunwayFt(value: Int?) = apply { minRunwayFt = value }

        fun build(): AirportFilters = AirportFilters(
            iata = iata,
            icao = icao,
            faaCode = faaCode,
            time = time,
            utc = utc,
            countryCode = countryCode,
            continent = continent,
            airport = airport,
            city = city,
            cityCode = cityCode,
            latitude = latitude,
            longitude = longitude,
            elevationFt = elevationFt,
            type = type,
            scheduledService = scheduledService,
            wikipedia = wikipedia,
            website = website,
            runwayLength = runwayLength,
            flightradar24Url = flightradar24Url,
            radarboxUrl = radarboxUrl,
            flightawareUrl = flightawareUrl,
            hasScheduledService = hasScheduledService,
            minRunwayFt = minRunwayFt
        )
    }

    companion object {
        /** Returns a new [Builder] for constructing [AirportFilters] fluently from Java. */
        @JvmStatic
        fun builder(): Builder = Builder()

        /** Allowed filter keys for the deprecated map-based overloads (matches airport-data-js). */
        internal val ALLOWED_KEYS: Set<String> = linkedSetOf(
            "iata", "icao", "faa_code", "time", "utc", "country_code", "continent",
            "airport", "city", "city_code", "latitude", "longitude", "elevation_ft",
            "type", "scheduled_service", "wikipedia", "website",
            "runway_length", "flightradar24_url", "radarbox_url", "flightaware_url",
            "has_scheduled_service", "min_runway_ft"
        )

        private val NUMBER_KEYS = setOf("utc", "latitude", "longitude", "min_runway_ft")
        private val NULLABLE_NUMBER_KEYS = setOf("elevation_ft", "runway_length")
        private val UPPERCASE_KEYS = setOf("country_code", "continent", "iata", "icao", "city_code", "faa_code")

        internal fun compile(filters: AirportFilters): CompiledFilters {
            filters.utc?.let { requireFinite("utc", it) }
            filters.latitude?.let { requireFinite("latitude", it) }
            filters.longitude?.let { requireFinite("longitude", it) }
            return CompiledFilters(
                iata = filters.iata?.trim()?.uppercase(),
                icao = filters.icao?.trim()?.uppercase(),
                faaCode = filters.faaCode?.trim()?.uppercase(),
                time = filters.time?.let { tzKey(it.trim()) },
                utc = filters.utc,
                countryCode = filters.countryCode?.trim()?.uppercase(),
                continent = filters.continent?.trim()?.uppercase(),
                airport = filters.airport,
                city = filters.city,
                cityCode = filters.cityCode?.trim()?.uppercase(),
                latitude = filters.latitude,
                longitude = filters.longitude,
                elevationFt = filters.elevationFt?.toDouble(),
                matchNullElevation = false,
                type = filters.type?.trim()?.lowercase(),
                scheduledService = filters.scheduledService,
                wikipedia = filters.wikipedia,
                website = filters.website,
                runwayLength = filters.runwayLength?.toDouble(),
                matchNullRunway = false,
                flightradar24Url = filters.flightradar24Url,
                radarboxUrl = filters.radarboxUrl,
                flightawareUrl = filters.flightawareUrl,
                hasScheduledService = filters.hasScheduledService,
                minRunwayFt = filters.minRunwayFt?.toDouble()
            )
        }

        internal fun compileMap(filters: Map<String, Any?>): CompiledFilters {
            val normalized = mutableMapOf<String, Any?>()
            for ((key, value) in filters) {
                if (key !in ALLOWED_KEYS) {
                    throw AirportDataException(
                        "Unrecognized filter key: '$key'. Allowed keys: ${ALLOWED_KEYS.joinToString(", ")}"
                    )
                }
                normalized[key] = normalizeMapValue(key, value)
            }
            return CompiledFilters(
                iata = normalized["iata"] as String?,
                icao = normalized["icao"] as String?,
                faaCode = normalized["faa_code"] as String?,
                time = (normalized["time"] as String?)?.let { tzKey(it.trim()) },
                utc = normalized["utc"] as Double?,
                countryCode = normalized["country_code"] as String?,
                continent = normalized["continent"] as String?,
                airport = normalized["airport"] as String?,
                city = normalized["city"] as String?,
                cityCode = normalized["city_code"] as String?,
                latitude = normalized["latitude"] as Double?,
                longitude = normalized["longitude"] as Double?,
                elevationFt = normalized["elevation_ft"] as Double?,
                matchNullElevation = "elevation_ft" in normalized && normalized["elevation_ft"] == null,
                type = normalized["type"] as String?,
                scheduledService = normalized["scheduled_service"] as Boolean?,
                wikipedia = normalized["wikipedia"] as String?,
                website = normalized["website"] as String?,
                runwayLength = normalized["runway_length"] as Double?,
                matchNullRunway = "runway_length" in normalized && normalized["runway_length"] == null,
                flightradar24Url = normalized["flightradar24_url"] as String?,
                radarboxUrl = normalized["radarbox_url"] as String?,
                flightawareUrl = normalized["flightaware_url"] as String?,
                hasScheduledService = normalized["has_scheduled_service"] as Boolean?,
                minRunwayFt = normalized["min_runway_ft"] as Double?
            )
        }

        private fun normalizeMapValue(key: String, value: Any?): Any? {
            if (key == "scheduled_service") {
                if (value is Boolean) return value
                if (value is String) {
                    when (value.lowercase()) {
                        "true", "yes" -> return true
                        "false", "no" -> return false
                    }
                }
                throw AirportDataException(
                    "Invalid value for filter 'scheduled_service'. Expected a boolean or \"TRUE\"/\"FALSE\"."
                )
            }
            if (key == "has_scheduled_service") {
                return value as? Boolean
                    ?: throw AirportDataException(
                        "Invalid value for filter 'has_scheduled_service'. Expected a boolean."
                    )
            }
            if (key in NUMBER_KEYS) {
                val number = (value as? Number)?.toDouble()
                if (number == null || !number.isFinite()) {
                    throw AirportDataException("Invalid value for filter '$key'. Expected a finite number.")
                }
                return number
            }
            if (key in NULLABLE_NUMBER_KEYS) {
                if (value == null) return null
                val number = (value as? Number)?.toDouble()
                if (number == null || !number.isFinite()) {
                    throw AirportDataException("Invalid value for filter '$key'. Expected a finite number or null.")
                }
                return number
            }
            val str = value as? String
                ?: throw AirportDataException("Invalid value for filter '$key'. Expected a string.")
            if (key in UPPERCASE_KEYS) return str.trim().uppercase()
            if (key == "type") return str.trim().lowercase()
            return str
        }

        private fun requireFinite(key: String, value: Double) {
            if (!value.isFinite()) {
                throw AirportDataException("Invalid value for filter '$key'. Expected a finite number.")
            }
        }
    }
}

internal data class CompiledFilters(
    val iata: String? = null,
    val icao: String? = null,
    val faaCode: String? = null,
    val time: String? = null,
    val utc: Double? = null,
    val countryCode: String? = null,
    val continent: String? = null,
    val airport: String? = null,
    val city: String? = null,
    val cityCode: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val elevationFt: Double? = null,
    val matchNullElevation: Boolean = false,
    val type: String? = null,
    val scheduledService: Boolean? = null,
    val wikipedia: String? = null,
    val website: String? = null,
    val runwayLength: Double? = null,
    val matchNullRunway: Boolean = false,
    val flightradar24Url: String? = null,
    val radarboxUrl: String? = null,
    val flightawareUrl: String? = null,
    val hasScheduledService: Boolean? = null,
    val minRunwayFt: Double? = null
) {
    val isEmpty: Boolean
        get() = iata == null &&
            icao == null &&
            faaCode == null &&
            time == null &&
            utc == null &&
            countryCode == null &&
            continent == null &&
            airport == null &&
            city == null &&
            cityCode == null &&
            latitude == null &&
            longitude == null &&
            elevationFt == null &&
            !matchNullElevation &&
            type == null &&
            scheduledService == null &&
            wikipedia == null &&
            website == null &&
            runwayLength == null &&
            !matchNullRunway &&
            flightradar24Url == null &&
            radarboxUrl == null &&
            flightawareUrl == null &&
            hasScheduledService == null &&
            minRunwayFt == null

    fun matches(candidate: Airport): Boolean {
        if (iata != null && !candidate.iata.equals(iata, ignoreCase = true)) return false
        if (icao != null && !candidate.icao.equals(icao, ignoreCase = true)) return false
        if (faaCode != null && !candidate.faaCode.equals(faaCode, ignoreCase = true)) return false
        if (time != null && tzKey(candidate.time) != time) return false
        @Suppress("DEPRECATION")
        if (utc != null && candidate.utc != utc) return false
        if (countryCode != null && !candidate.countryCode.equals(countryCode, ignoreCase = true)) return false
        if (continent != null && !candidate.continent.equals(continent, ignoreCase = true)) return false
        if (airport != null && candidate.airport != airport) return false
        if (city != null && candidate.city != city) return false
        if (cityCode != null && !candidate.cityCode.equals(cityCode, ignoreCase = true)) return false
        if (latitude != null && candidate.latitude != latitude) return false
        if (longitude != null && candidate.longitude != longitude) return false
        if (matchNullElevation && candidate.elevationFt != null) return false
        if (elevationFt != null && candidate.elevationFt?.toDouble() != elevationFt) return false
        if (type != null) {
            if (type == "airport") {
                if (!candidate.type.contains("airport", ignoreCase = true)) return false
            } else if (!candidate.type.equals(type, ignoreCase = true)) {
                return false
            }
        }
        if (scheduledService != null && candidate.hasScheduledService != scheduledService) return false
        if (wikipedia != null && candidate.wikipedia != wikipedia) return false
        if (website != null && candidate.website != website) return false
        if (matchNullRunway && candidate.runwayLength != null) return false
        if (runwayLength != null && candidate.runwayLength?.toDouble() != runwayLength) return false
        if (flightradar24Url != null && candidate.flightradar24Url != flightradar24Url) return false
        if (radarboxUrl != null && candidate.radarboxUrl != radarboxUrl) return false
        if (flightawareUrl != null && candidate.flightawareUrl != flightawareUrl) return false
        if (hasScheduledService != null && candidate.hasScheduledService != hasScheduledService) return false
        if (minRunwayFt != null && (candidate.runwayLength ?: 0) < minRunwayFt) return false
        return true
    }
}
