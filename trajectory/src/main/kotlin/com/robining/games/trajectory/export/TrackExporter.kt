package com.robining.games.trajectory.export

import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.roundToLong

public data class TrackExportPoint(
    public val latitude: Double,
    public val longitude: Double,
    public val altitudeMeters: Double? = null,
    public val speedMetersPerSecond: Double? = null,
    public val courseDegrees: Double? = null,
    public val pressureKpa: Double? = null,
    public val timestampMillis: Long = 0L,
    public val startsSegment: Boolean = false,
)

public data class TrackExportMarker(
    public val name: String,
    public val latitude: Double,
    public val longitude: Double,
    public val altitudeMeters: Double? = null,
    public val description: String = "",
    public val timestampMillis: Long = 0L,
)

public data class TrackExportTrack(
    public val name: String,
    public val description: String = "",
    public val points: List<TrackExportPoint>,
)

public data class CsvExportOptions(
    /** true 时缺失值输出空串；false 时按固定小数补 0（对齐 MyTracks 传统口径）。 */
    public val emptyForMissing: Boolean = true,
    /** 是否把标记点也作为追加行输出。 */
    public val includeMarkers: Boolean = true,
)

public data class NmeaExportOptions(
    public val includeChecksum: Boolean = true,
    public val crlf: Boolean = true,
    public val includeMarkers: Boolean = true,
)

public data class GpxExportOptions(
    public val creator: String = "Miaozhi",
    public val utcTime: Boolean = true,
    public val garminSpeedExtension: Boolean = false,
    public val includeTrackDescription: Boolean = true,
    public val includeMarkerDescription: Boolean = true,
    public val normalizeAntimeridian: Boolean = false,
)

public data class KmlExportOptions(
    public val documentName: String? = null,
    /** true 时始终包一层 `<MultiGeometry>`；false 时单段直出 `<LineString>` / `<Point>`。 */
    public val alwaysMultiGeometry: Boolean = false,
    public val includeAltitudeMode: Boolean = false,
    public val includeEndpoints: Boolean = false,
    public val includeDescriptions: Boolean = true,
)

/**
 * 跨 App 通用轨迹序列化器（CSV / NMEA $GPRMC / GPX 1.1 / KML 2.2 / KMZ），
 * 仅依赖标准 `java.text` / `java.util`（兼容 Android minSdk 24 无需 desugaring），
 * 对齐鸿蒙 `@miaozhi/trajectory` `TrackExporter` 并支持多轨、多段 `<trkseg>` / `<MultiGeometry>`、
 * `<wpt>` 标记点与 Garmin `gpxtpx:speed` 扩展。
 */
public object TrackExporter {
    private val GPX_NS: String = "http" + "://www.topografix.com/GPX/1/1"
    private val GARMIN_TPX_NS: String = "http" + "://www.garmin.com/xmlschemas/TrackPointExtension/v1"
    private val KML_NS: String = "http" + "://www.opengis.net/kml/2.2"
    private val UTC_TZ: TimeZone = TimeZone.getTimeZone("UTC")

    public fun csv(
        tracks: List<TrackExportTrack>,
        markers: List<TrackExportMarker> = emptyList(),
        options: CsvExportOptions = CsvExportOptions(),
    ): String = buildString {
        val utcSecFmt = utcIsoFormatter(withMillis = false)
        val utcMillisFmt = utcIsoFormatter(withMillis = true)
        append("longitude\tlatitude\taltitude\tspeed\tpressure\ttimestamp\n")
        for (track in tracks) {
            for (p in validPoints(track.points)) {
                appendCsvRow(
                    longitude = p.longitude,
                    latitude = p.latitude,
                    altitude = p.altitudeMeters,
                    speedMps = p.speedMetersPerSecond,
                    pressureKpa = p.pressureKpa,
                    timestampMillis = p.timestampMillis,
                    utcSecFmt = utcSecFmt,
                    utcMillisFmt = utcMillisFmt,
                    options = options,
                )
            }
        }
        if (options.includeMarkers) {
            for (m in validMarkers(markers)) {
                appendCsvRow(
                    longitude = m.longitude,
                    latitude = m.latitude,
                    altitude = m.altitudeMeters,
                    speedMps = 0.0,
                    pressureKpa = 0.0,
                    timestampMillis = m.timestampMillis,
                    utcSecFmt = utcSecFmt,
                    utcMillisFmt = utcMillisFmt,
                    options = options,
                )
            }
        }
    }

    public fun nmea(
        tracks: List<TrackExportTrack>,
        markers: List<TrackExportMarker> = emptyList(),
        options: NmeaExportOptions = NmeaExportOptions(),
    ): String = buildString {
        val timeFmt = SimpleDateFormat("HHmmss.SSS", Locale.US).apply { timeZone = UTC_TZ }
        val dateFmt = SimpleDateFormat("ddMMyy", Locale.US).apply { timeZone = UTC_TZ }
        for (track in tracks) {
            for (p in validPoints(track.points)) {
                append(nmeaSentence(p.latitude, p.longitude, p.speedMetersPerSecond, p.courseDegrees, p.timestampMillis, timeFmt, dateFmt, options))
            }
        }
        if (options.includeMarkers) {
            for (m in validMarkers(markers)) {
                append(nmeaSentence(m.latitude, m.longitude, 0.0, 0.0, m.timestampMillis, timeFmt, dateFmt, options))
            }
        }
    }

    public fun gpx(
        tracks: List<TrackExportTrack>,
        markers: List<TrackExportMarker> = emptyList(),
        options: GpxExportOptions = GpxExportOptions(),
    ): String = buildString {
        val fmt = if (options.utcTime) {
            utcIsoFormatter(withMillis = false)
        } else {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        }
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"${escapeXml(options.creator)}\" xmlns=\"$GPX_NS\"")
        if (options.garminSpeedExtension) {
            append(" xmlns:gpxtpx=\"$GARMIN_TPX_NS\"")
        }
        append(">\n")

        for (m in validMarkers(markers)) {
            append("<wpt lat=\"${m.latitude}\" lon=\"${m.longitude}\">")
            m.altitudeMeters?.takeIf { it.isFinite() }?.let { append("<ele>$it</ele>") }
            if (m.timestampMillis > 0L) append("<time>${fmt.format(Date(m.timestampMillis))}</time>")
            append("<name>${escapeXml(m.name)}</name>")
            if (options.includeMarkerDescription && m.description.isNotBlank()) {
                append("<desc>${escapeXml(m.description)}</desc>")
            }
            append("</wpt>\n")
        }

        for (track in tracks) {
            append("<trk><name>${escapeXml(track.name)}</name>")
            if (options.includeTrackDescription && track.description.isNotBlank()) {
                append("<desc>${escapeXml(track.description)}</desc>")
            }
            val segments = splitSegments(validPoints(track.points))
            for (segment in segments) {
                append("<trkseg>")
                for (p in segment) {
                    val lon = if (options.normalizeAntimeridian && p.longitude == 180.0) -180.0 else p.longitude
                    append("<trkpt lat=\"${p.latitude}\" lon=\"$lon\">")
                    p.altitudeMeters?.takeIf { it.isFinite() }?.let { append("<ele>$it</ele>") }
                    if (p.timestampMillis > 0L) append("<time>${fmt.format(Date(p.timestampMillis))}</time>")
                    if (options.garminSpeedExtension) {
                        val spd = p.speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                        append("<extensions><gpxtpx:TrackPointExtension><gpxtpx:speed>")
                        append(String.format(Locale.US, "%.2f", spd))
                        append("</gpxtpx:speed></gpxtpx:TrackPointExtension></extensions>")
                    }
                    append("</trkpt>")
                }
                append("</trkseg>")
            }
            append("</trk>\n")
        }
        append("</gpx>\n")
    }

    public fun kml(
        tracks: List<TrackExportTrack>,
        markers: List<TrackExportMarker> = emptyList(),
        options: KmlExportOptions = KmlExportOptions(),
    ): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"$KML_NS\"><Document>")
        if (!options.documentName.isNullOrBlank()) {
            append("<name>${escapeXml(options.documentName)}</name>")
        }
        append('\n')

        for (m in validMarkers(markers)) {
            append("<Placemark><name>${escapeXml(m.name)}</name>")
            if (options.includeDescriptions) {
                append("<description>${escapeXml(m.description)}</description>")
            }
            append("<Point><coordinates>${kmlCoord(m.longitude, m.latitude, m.altitudeMeters)}</coordinates></Point></Placemark>\n")
        }

        for (track in tracks) {
            val valid = validPoints(track.points)
            val segments = splitSegments(valid)
            append("<Placemark><name>${escapeXml(track.name)}</name>")
            if (options.includeDescriptions) {
                append("<description>${escapeXml(track.description)}</description>")
            }
            val useMulti = options.alwaysMultiGeometry || segments.size > 1
            if (useMulti) append("<MultiGeometry>")
            for (segment in segments) {
                val geometry = if (!useMulti && segment.size == 1) "Point" else "LineString"
                append("<$geometry>")
                if (options.includeAltitudeMode) append("<altitudeMode>absolute</altitudeMode>")
                append("<coordinates>")
                segment.forEachIndexed { idx, p ->
                    if (idx > 0) append(' ')
                    append(kmlCoord(p.longitude, p.latitude, p.altitudeMeters))
                }
                append("</coordinates></$geometry>")
            }
            if (useMulti) append("</MultiGeometry>")
            append("</Placemark>\n")

            if (options.includeEndpoints && valid.isNotEmpty()) {
                val first = valid.first()
                val last = valid.last()
                append("<Placemark><name>S</name><Point><coordinates>${kmlCoord(first.longitude, first.latitude, first.altitudeMeters)}</coordinates></Point></Placemark>\n")
                append("<Placemark><name>E</name><Point><coordinates>${kmlCoord(last.longitude, last.latitude, last.altitudeMeters)}</coordinates></Point></Placemark>\n")
            }
        }
        append("</Document></kml>\n")
    }

    /** 将 KML 文本打包为标准 KMZ（内部入口固定为 `doc.kml`）。 */
    public fun kmz(kmlText: String): ByteArray {
        val kmlBytes = kmlText.toByteArray(Charsets.UTF_8)
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("doc.kml"))
                zip.write(kmlBytes)
                zip.closeEntry()
            }
        }.toByteArray()
    }

    public fun escapeXml(value: String): String =
        value.filter { it == '\n' || it == '\r' || it == '\t' || it >= ' ' }
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private fun StringBuilder.appendCsvRow(
        longitude: Double,
        latitude: Double,
        altitude: Double?,
        speedMps: Double?,
        pressureKpa: Double?,
        timestampMillis: Long,
        utcSecFmt: SimpleDateFormat,
        utcMillisFmt: SimpleDateFormat,
        options: CsvExportOptions,
    ) {
        val timeStr = if (timestampMillis > 0L) {
            val fmt = if (options.emptyForMissing && timestampMillis % 1000L != 0L) utcMillisFmt else utcSecFmt
            fmt.format(Date(timestampMillis))
        } else {
            ""
        }
        if (options.emptyForMissing) {
            val altStr = altitude?.takeIf { it.isFinite() }?.toString().orEmpty()
            val spdStr = speedMps?.takeIf { it.isFinite() && it >= 0.0 }?.toString().orEmpty()
            val presStr = pressureKpa?.takeIf { it.isFinite() }?.toString().orEmpty()
            append("$longitude\t$latitude\t$altStr\t$spdStr\t$presStr\t$timeStr\n")
        } else {
            append(
                String.format(
                    Locale.US,
                    "%f\t%f\t%f\t%f\t%f\t%s\n",
                    longitude,
                    latitude,
                    altitude?.takeIf { it.isFinite() } ?: 0.0,
                    speedMps?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                    pressureKpa?.takeIf { it.isFinite() } ?: 0.0,
                    timeStr,
                ),
            )
        }
    }

    private fun nmeaSentence(
        latitude: Double,
        longitude: Double,
        speedMps: Double?,
        courseDegrees: Double?,
        timestampMillis: Long,
        timeFmt: SimpleDateFormat,
        dateFmt: SimpleDateFormat,
        options: NmeaExportOptions,
    ): String {
        val date = timestampMillis.takeIf { it > 0L }?.let(::Date)
        val speedKnots = speedMps?.takeIf { it.isFinite() && it >= 0.0 }?.let {
            String.format(Locale.US, "%.1f", it * 1.9438444924406)
        }.orEmpty()
        val course = courseDegrees?.takeIf { it.isFinite() && it in 0.0..360.0 }?.let {
            String.format(Locale.US, "%.1f", it % 360.0)
        }.orEmpty()
        val payload = listOf(
            "GPRMC",
            date?.let(timeFmt::format).orEmpty(),
            "A",
            nmeaCoordinate(latitude, 2),
            if (latitude >= 0.0) "N" else "S",
            nmeaCoordinate(longitude, 3),
            if (longitude >= 0.0) "E" else "W",
            speedKnots,
            course,
            date?.let(dateFmt::format).orEmpty(),
            "",
            "",
            "A",
        ).joinToString(",")
        val lineEnd = if (options.crlf) "\r\n" else "\n"
        if (!options.includeChecksum) return "$$payload$lineEnd"
        val checksum = payload.fold(0) { acc, ch -> acc xor ch.code }
        return "$$payload${String.format(Locale.US, "*%02X", checksum)}$lineEnd"
    }

    private fun nmeaCoordinate(coordinate: Double, degreeDigits: Int): String {
        val minutes = (abs(coordinate) * 60.0 * 10_000.0).roundToLong()
        val degrees = minutes / 600_000L
        val degreeMinutes = minutes % 600_000L
        return String.format(
            Locale.US,
            "%0${degreeDigits}d%02d.%04d",
            degrees,
            degreeMinutes / 10_000L,
            degreeMinutes % 10_000L,
        )
    }

    private fun kmlCoord(longitude: Double, latitude: Double, altitude: Double?): String =
        if (altitude != null && altitude.isFinite()) "$longitude,$latitude,$altitude" else "$longitude,$latitude"

    private fun validPoints(points: List<TrackExportPoint>): List<TrackExportPoint> =
        points.filter {
            it.latitude.isFinite() && it.longitude.isFinite() &&
                it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
        }

    private fun validMarkers(markers: List<TrackExportMarker>): List<TrackExportMarker> =
        markers.filter {
            it.latitude.isFinite() && it.longitude.isFinite() &&
                it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
        }

    private fun splitSegments(points: List<TrackExportPoint>): List<List<TrackExportPoint>> {
        if (points.isEmpty()) return emptyList()
        val segments = mutableListOf<MutableList<TrackExportPoint>>()
        for (p in points) {
            if (segments.isEmpty() || p.startsSegment) {
                segments.add(mutableListOf())
            }
            segments.last().add(p)
        }
        return segments
    }

    private fun utcIsoFormatter(withMillis: Boolean): SimpleDateFormat =
        SimpleDateFormat(
            if (withMillis) "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'" else "yyyy-MM-dd'T'HH:mm:ss'Z'",
            Locale.US,
        ).apply { timeZone = UTC_TZ }
}
