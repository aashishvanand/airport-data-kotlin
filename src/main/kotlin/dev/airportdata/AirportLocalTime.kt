package dev.airportdata

import java.time.ZonedDateTime

/**
 * The local time at an airport for a given instant.
 *
 * @property timeZone IANA time zone of the airport (e.g. "America/New_York")
 * @property iso Local date-time with offset in ISO 8601 form, e.g. "2026-11-10T07:00:00-05:00"
 * @property date Local calendar date, "YYYY-MM-DD"
 * @property time Local wall-clock time, "HH:mm:ss" (24-hour)
 * @property utcOffset UTC offset in hours at that instant (e.g. -5.0, 5.5)
 * @property utcOffsetString UTC offset as "+HH:MM" / "-HH:MM"
 * @property isDst Whether daylight saving time is in effect at that instant
 * @property local The instant in the airport's time zone
 */
data class AirportLocalTime(
    val timeZone: String,
    val iso: String,
    val date: String,
    val time: String,
    val utcOffset: Double,
    val utcOffsetString: String,
    val isDst: Boolean,
    val local: ZonedDateTime
)
