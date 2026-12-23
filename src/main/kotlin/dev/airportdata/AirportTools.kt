package dev.airportdata

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.floor

/**
 * JSON Schema definition for an [AirportData] function, compatible with OpenAI function
 * calling, Anthropic tool use, Vercel AI SDK, LangChain, and Kotlin/Java LLM SDKs.
 *
 * The schema mirrors `airport-data-js/tools` and sets `additionalProperties: false` on
 * every tool's [parameters] object.
 */
@Serializable
data class ToolDefinition(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

/**
 * Pre-built JSON Schema tool definitions for every public [AirportData] lookup function,
 * loaded from `airport-tools.json` (synced with `airport-data-js/tools`).
 */
val airportTools: List<ToolDefinition> by lazy { loadAirportTools() }

private const val TOOLS_RESOURCE_PATH = "/airport-tools.json"

private val toolJson = Json { ignoreUnknownKeys = true }

private fun loadAirportTools(): List<ToolDefinition> {
    val stream = ToolDefinition::class.java.getResourceAsStream(TOOLS_RESOURCE_PATH)
        ?: throw AirportDataException("Tool definitions resource not found: $TOOLS_RESOURCE_PATH")
    val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    return toolJson.decodeFromString<List<ToolDefinition>>(text)
}

internal fun JsonObject.toPlainMap(): Map<String, Any?> = entries.associate { (k, v) -> k to v.toPlainValue() }

private fun JsonElement.toPlainValue(): Any? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> when {
        isString -> content
        booleanOrNull != null -> booleanOrNull
        longOrNull != null -> longOrNull
        doubleOrNull != null -> doubleOrNull
        else -> content
    }
    is JsonArray -> map { it.toPlainValue() }
    is JsonObject -> toPlainMap()
}

internal object AirportToolExecutor {
    private const val MAX_STRING_LENGTH = 1000

    private val DATE_FORMAT: DateTimeFormatter =
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .append(DateTimeFormatter.ISO_LOCAL_DATE)
            .optionalStart()
            .appendLiteral('T')
            .append(DateTimeFormatter.ISO_LOCAL_TIME)
            .optionalStart()
            .appendOffsetId()
            .toFormatter(Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)

    private val schemasByName: Map<String, ToolDefinition> by lazy {
        airportTools.associateBy { it.name }
    }

    private val patternCache = java.util.concurrent.ConcurrentHashMap<String, Regex>()

    private val dispatch: Map<String, (AirportData, Map<String, Any?>) -> Any?> = linkedMapOf(
        "getAirportByIata" { api, args ->
            api.getAirportByIata(args["iataCode"] as String)
        },
        "getAirportByIcao" { api, args ->
            api.getAirportByIcao(args["icaoCode"] as String)
        },
        "getAirportByCountryCode" { api, args ->
            api.getAirportByCountryCode(args["countryCode"] as String)
        },
        "getAirportByContinent" { api, args ->
            api.getAirportByContinent(args["continentCode"] as String)
        },
        "searchByName" { api, args ->
            api.searchByName(args["query"] as String)
        },
        "findNearbyAirports" { api, args ->
            api.findNearbyAirports(
                lat = args.requiredDouble("lat"),
                lon = args.requiredDouble("lon"),
                radiusKm = args.optionalDouble("radiusKm") ?: 100.0,
                limit = args.optionalInt("limit")
            )
        },
        "getAirportsByType" { api, args ->
            api.getAirportsByType(
                type = args["type"] as String,
                limit = args.optionalInt("limit")
            )
        },
        "getAutocompleteSuggestions" { api, args ->
            api.getAutocompleteSuggestions(args["query"] as String)
        },
        "calculateDistance" { api, args ->
            api.calculateDistance(args["code1"] as String, args["code2"] as String)
        },
        "getAirportLinks" { api, args ->
            api.getAirportLinks(args["code"] as String)
        },
        "getAirportsByTimezone" { api, args ->
            api.getAirportsByTimezone(args["timezone"] as String)
        },
        "findAirports" { api, args ->
            api.findAirportsCompiled(AirportFilters.compileMap(pickFilters("findAirports", args)))
        },
        "getAirportStatsByCountry" { api, args ->
            api.getAirportStatsByCountry(args["countryCode"] as String)
        },
        "getAirportStatsByContinent" { api, args ->
            api.getAirportStatsByContinent(args["continentCode"] as String)
        },
        "getLargestAirportsByContinent" { api, args ->
            api.getLargestAirportsByContinent(
                continentCode = args["continentCode"] as String,
                limit = args.optionalInt("limit") ?: 10,
                sortBy = args["sortBy"] as String? ?: "runway"
            )
        },
        "getMultipleAirports" { api, args ->
            @Suppress("UNCHECKED_CAST")
            api.getMultipleAirports(args["codes"] as List<String>)
        },
        "calculateDistanceMatrix" { api, args ->
            @Suppress("UNCHECKED_CAST")
            api.calculateDistanceMatrix(args["codes"] as List<String>)
        },
        "findNearestAirport" { api, args ->
            api.findNearestAirportCompiled(
                lat = args.requiredDouble("lat"),
                lon = args.requiredDouble("lon"),
                filters = AirportFilters.compileMap(pickFilters("findNearestAirport", args))
            )
        },
        "validateIataCode" { api, args ->
            api.validateIataCode(args["code"] as String)
        },
        "validateIcaoCode" { api, args ->
            api.validateIcaoCode(args["code"] as String)
        },
        "getAirportCount" { api, args ->
            api.getAirportCountCompiled(AirportFilters.compileMap(pickFilters("getAirportCount", args)))
        },
        "isAirportOperational" { api, args ->
            api.isAirportOperational(args["code"] as String)
        },
        "search" { api, args ->
            @Suppress("UNCHECKED_CAST")
            api.search(
                query = args["query"] as String,
                options = SearchOptions(
                    limit = args.optionalInt("limit") ?: 10,
                    scheduledOnly = args["scheduledOnly"] as Boolean? ?: false,
                    types = args["types"] as List<String>?,
                    countryCode = args["country_code"] as String?,
                    fuzzy = args["fuzzy"] as Boolean? ?: true
                )
            )
        },
        "getAirportsByCity" { api, args ->
            api.getAirportsByCity(args["city"] as String)
        },
        "getAirportsByCityCode" { api, args ->
            api.getAirportsByCityCode(args["cityCode"] as String)
        },
        "getUtcOffset" { api, args ->
            api.getUtcOffset(args["code"] as String, parseInstant(args["date"] as String?))
        },
        "getLocalTime" { api, args ->
            api.getLocalTime(args["code"] as String, parseInstant(args["date"] as String?))
        },
        "formatAirportTime" { api, args ->
            val hasDateStyle = args["dateStyle"] != null
            val hasTimeStyle = args["timeStyle"] != null
            val dateStyle = (args["dateStyle"] as String?)?.let { FormatStyle.valueOf(it.uppercase(Locale.ROOT)) }
                ?: if (hasTimeStyle) null else FormatStyle.MEDIUM
            val timeStyle = (args["timeStyle"] as String?)?.let { FormatStyle.valueOf(it.uppercase(Locale.ROOT)) }
                ?: if (hasDateStyle) null else FormatStyle.SHORT
            val locale = (args["locale"] as String?)?.let { Locale.forLanguageTag(it) } ?: Locale.US
            api.formatAirportTime(
                code = args["code"] as String,
                instant = parseInstant(args["date"] as String?),
                locale = locale,
                dateStyle = dateStyle,
                timeStyle = timeStyle
            )
        }
    )

    private operator fun String.invoke(handler: (AirportData, Map<String, Any?>) -> Any?): Pair<String, (AirportData, Map<String, Any?>) -> Any?> =
        this to handler

    fun execute(api: AirportData, name: String, args: Map<String, Any?>): Any? {
        val handler = dispatch[name]
        val schema = schemasByName[name]
        if (handler == null || schema == null) {
            throw AirportDataException(
                "Unknown tool: ${name.take(64)}. Available tools: ${dispatch.keys.joinToString(", ")}"
            )
        }

        val problems = validateToolArgs(schema, args)
        if (problems.isNotEmpty()) {
            throw AirportDataException("Invalid arguments for $name: ${problems.joinToString("; ")}")
        }

        return handler(api, canonicalToolArgs(schema, args))
    }

    private fun pickFilters(toolName: String, args: Map<String, Any?>): Map<String, Any?> {
        val declared = schemasByName[toolName]?.parameters?.get("properties")?.jsonObject?.keys.orEmpty()
        val picked = mutableMapOf<String, Any?>()
        for (key in AirportFilters.ALLOWED_KEYS) {
            if (!args.containsKey(key)) continue
            val value = args[key]
            if (value == null && key in declared) continue
            picked[key] = value
        }
        return picked
    }

    /**
     * Parses an ISO 8601 date-time, or a date alone (midnight). Values without an offset are
     * read as UTC, so the result does not depend on the machine's time zone.
     */
    private fun parseInstant(value: String?): Instant {
        if (value == null) return Instant.now()
        val parsed = try {
            DATE_FORMAT.parseBest(value.trim(), OffsetDateTime::from, LocalDateTime::from, LocalDate::from)
        } catch (e: DateTimeParseException) {
            throw AirportDataException("Invalid date: '$value'. Expected an ISO 8601 date or date-time.")
        }
        return when (parsed) {
            is OffsetDateTime -> parsed.toInstant()
            is LocalDateTime -> parsed.toInstant(ZoneOffset.UTC)
            else -> (parsed as LocalDate).atStartOfDay(ZoneOffset.UTC).toInstant()
        }
    }

    private fun Map<String, Any?>.requiredDouble(key: String): Double = (this[key] as Number).toDouble()

    private fun Map<String, Any?>.optionalDouble(key: String): Double? = (this[key] as Number?)?.toDouble()

    private fun Map<String, Any?>.optionalInt(key: String): Int? = (this[key] as Number?)?.toInt()

    private fun compiledPattern(pattern: String): Regex =
        patternCache.computeIfAbsent(pattern) { Regex(it) }

    private fun normalized(name: String, value: String): String = when (name) {
        "continent", "continentCode" -> value.trim().uppercase(Locale.ROOT)
        "type", "types" -> value.trim().lowercase(Locale.ROOT)
        else -> value.trim()
    }

    private fun describe(value: Any?): String = when (value) {
        null -> "null"
        is List<*> -> "array"
        is Boolean -> "boolean"
        is Number -> "number"
        is String -> "string"
        is Map<*, *> -> "object"
        else -> value::class.simpleName ?: "unknown"
    }

    private fun isNormalized(schema: JsonObject): Boolean =
        schema["type"]?.jsonPrimitive?.content == "string" &&
            (schema.containsKey("enum") || schema.containsKey("pattern"))

    internal fun validateToolArgs(tool: ToolDefinition, args: Map<String, Any?>): List<String> {
        val properties = tool.parameters["properties"]?.jsonObject ?: JsonObject(emptyMap())
        val required = tool.parameters["required"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
        val problems = mutableListOf<String>()

        for (key in required) {
            if (!args.containsKey(key)) {
                problems.add("$key is required")
            }
        }

        // Check every declared property. Optional null values are treated as omitted
        // (common in LLM tool calls). Undeclared arguments pass through unchecked so
        // extra filter keys like `city` or `faa_code` still work.
        for ((key, propElement) in properties) {
            if (!args.containsKey(key)) continue
            val value = args[key]
            if (value == null && key !in required) continue
            val problem = checkProperty(key, value, propElement.jsonObject)
            if (problem != null) problems.add(problem)
        }

        return problems
    }

    private fun checkProperty(name: String, value: Any?, schema: JsonObject): String? {
        val type = schema["type"]?.jsonPrimitive?.content ?: return "$name has missing schema type"
        if (type != "array") return checkScalar(name, name, value, schema)

        if (value !is List<*>) return "$name must be an array, got ${describe(value)}"
        schema["minItems"]?.jsonPrimitive?.intOrNull?.let { minItems ->
            if (value.size < minItems) return "$name must have at least $minItems item(s)"
        }
        schema["maxItems"]?.jsonPrimitive?.intOrNull?.let { maxItems ->
            if (value.size > maxItems) return "$name must have at most $maxItems item(s)"
        }
        val itemSchema = schema["items"]?.jsonObject
        if (itemSchema != null) {
            for (i in value.indices) {
                val problem = checkScalar(name, "$name[$i]", value[i], itemSchema)
                if (problem != null) return problem
            }
        }
        return null
    }

    private fun checkScalar(name: String, path: String, value: Any?, schema: JsonObject): String? {
        val type = schema["type"]?.jsonPrimitive?.content ?: return "$path has missing schema type"
        when (type) {
            "string" -> {
                if (value !is String) return "$path must be a string, got ${describe(value)}"
                if (value.length > MAX_STRING_LENGTH) return "$path is longer than $MAX_STRING_LENGTH characters"
                schema["minLength"]?.jsonPrimitive?.intOrNull?.let { minLength ->
                    if (value.length < minLength) return "$path must have at least $minLength characters"
                }
                schema["maxLength"]?.jsonPrimitive?.intOrNull?.let { maxLength ->
                    if (value.length > maxLength) return "$path must have at most $maxLength characters"
                }
                val norm = normalized(name, value)
                schema["pattern"]?.jsonPrimitive?.content?.let { pattern ->
                    if (!compiledPattern(pattern).containsMatchIn(norm)) return "$path does not match $pattern"
                }
                schema["enum"]?.jsonArray?.map { it.jsonPrimitive.content }?.let { allowed ->
                    if (norm !in allowed) return "$path must be one of ${allowed.joinToString(", ")}"
                }
            }
            "number", "integer" -> {
                if (value !is Number) return "$path must be a finite number, got ${describe(value)}"
                val d = value.toDouble()
                if (!d.isFinite()) return "$path must be a finite number, got ${describe(value)}"
                if (type == "integer" && d != floor(d)) return "$path must be an integer"
                schema["minimum"]?.jsonPrimitive?.doubleOrNull?.let { min ->
                    if (d < min) return "$path must be >= $min"
                }
                schema["maximum"]?.jsonPrimitive?.doubleOrNull?.let { max ->
                    if (d > max) return "$path must be <= $max"
                }
            }
            "boolean" -> {
                if (value !is Boolean) return "$path must be a boolean, got ${describe(value)}"
            }
            else -> return "$path has unsupported schema type $type"
        }
        return null
    }

    private fun canonicalToolArgs(tool: ToolDefinition, args: Map<String, Any?>): Map<String, Any?> {
        val properties = tool.parameters["properties"]?.jsonObject ?: return args
        val out = args.toMutableMap()
        for ((key, propElement) in properties) {
            if (!args.containsKey(key)) continue
            val value = args[key]
            val schema = propElement.jsonObject
            if (value is String && isNormalized(schema)) {
                out[key] = normalized(key, value)
            } else if (value is List<*>) {
                val itemSchema = schema["items"]?.jsonObject
                if (itemSchema != null && isNormalized(itemSchema)) {
                    out[key] = value.map { item -> if (item is String) normalized(key, item) else item }
                }
            }
        }
        return out
    }
}
