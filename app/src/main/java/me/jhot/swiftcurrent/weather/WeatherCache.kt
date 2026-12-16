@file:UseSerializers(InstantIsoSerializer::class, LocalDateIsoSerializer::class, ZoneIdIsoSerializer::class)

package me.jhot.swiftcurrent.weather

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object InstantIsoSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}

object LocalDateIsoSerializer : KSerializer<LocalDate> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

object ZoneIdIsoSerializer : KSerializer<ZoneId> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ZoneId", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ZoneId) = encoder.encodeString(value.id)

    override fun deserialize(decoder: Decoder): ZoneId = ZoneId.of(decoder.decodeString())
}

@Serializable
data class CacheEntry(
    val providerId: String,
    val lat: Double,
    val lon: Double,
    val forecast: Forecast?,
    val outOfCoverage: Boolean,
    val storedAt: Instant,
)

interface WeatherCache {
    suspend fun read(): CacheEntry?

    suspend fun write(entry: CacheEntry, series: ForecastSeries?)

    suspend fun readSeries(fetchedAt: Instant): ForecastSeries?
}

class FileWeatherCache(private val file: File, private val seriesFile: File) : WeatherCache {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun read(): CacheEntry? {
        if (!file.exists()) return null
        return try {
            json.decodeFromString(CacheEntry.serializer(), file.readText())
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun readSeries(fetchedAt: Instant): ForecastSeries? {
        if (!seriesFile.exists()) return null
        return try {
            json.decodeFromString(ForecastSeries.serializer(), seriesFile.readText())
                .takeIf { it.version == SERIES_VERSION && it.fetchedAt == fetchedAt }
        } catch (_: Exception) {
            null
        }
    }

    // The series goes first: if the rows write then fails, the old rows' fetchedAt no longer matches it.
    // A series that cannot be written (a full disk) must not cost the rows: they are saved without a graph.
    override suspend fun write(entry: CacheEntry, series: ForecastSeries?) {
        if (series == null) {
            seriesFile.delete()
        } else {
            try {
                writeAtomically(seriesFile, json.encodeToString(ForecastSeries.serializer(), series))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never leave an older series that could be mistaken for this forecast's.
                seriesFile.delete()
            }
        }
        writeAtomically(file, json.encodeToString(CacheEntry.serializer(), entry))
    }

    private fun writeAtomically(target: File, text: String) {
        val dir = target.absoluteFile.parentFile
        dir?.mkdirs()
        val temp = File(dir, "${target.name}.tmp")
        try {
            temp.writeText(text)
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }
}
