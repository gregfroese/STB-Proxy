package cc.selfhosters.stbproxy.data.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive

/*
 * The viewer On Demand API (`/api/ondemand/...`, ADR 0005/0006). Ids are opaque: the
 * server may send a portal's ids as strings or numbers, and they are kept as text.
 */

/** An id the server may send as a string or a number, kept as text. */
object IdSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("OnDemandId", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String =
        if (decoder is JsonDecoder) decoder.decodeJsonElement().jsonPrimitive.content
        else decoder.decodeString()

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

typealias Id = @Serializable(with = IdSerializer::class) String

/**
 * A yes/no the portal may send as `true`, `1` or `"1"` (and the opposites), passed through
 * by the server as it stored it; null when absent or unreadable.
 */
object LenientFlagSerializer : KSerializer<Boolean?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientFlag", PrimitiveKind.BOOLEAN).nullable

    override fun deserialize(decoder: Decoder): Boolean? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeBoolean()
        if (element is JsonNull) return null
        return when (element.jsonPrimitive.content.trim().lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no", "" -> false
            else -> null
        }
    }

    override fun serialize(encoder: Encoder, value: Boolean?) {
        if (value == null) encoder.encodeNull() else encoder.encodeBoolean(value)
    }
}

/** A count the portal may send as a number or as text ("12,345"); null when absent or unreadable. */
object LenientCountSerializer : KSerializer<Int?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientCount", PrimitiveKind.INT).nullable

    override fun deserialize(decoder: Decoder): Int? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeInt()
        if (element is JsonNull) return null
        val text = element.jsonPrimitive.content.trim().replace(",", "").replace(" ", "")
        return (text.toIntOrNull() ?: text.toDoubleOrNull()?.toInt())?.takeIf { it >= 0 }
    }

    override fun serialize(encoder: Encoder, value: Int?) {
        if (value == null) encoder.encodeNull() else encoder.encodeInt(value)
    }
}

/** `GET /api/ondemand/categories`. */
@Serializable
data class OnDemandCategories(
    val categories: List<OnDemandCategory> = emptyList(),
    val portals: List<OnDemandPortalStatus> = emptyList(),
)

/** A merged On Demand category; [id] is opaque and goes back as `category=`. */
@Serializable
data class OnDemandCategory(
    val id: Id,
    val name: String,
    val count: Int = 0,
    /** The names of the portals with titles in it (empty from STB-Proxy before 1.24.0). */
    val portals: List<String> = emptyList(),
)

/** One enabled portal's index status: ready, indexing, stale, partial or failed. */
@Serializable
data class OnDemandPortalStatus(
    val portal: Id,
    val name: String = "",
    val status: String = "ready",
    val progress: Int? = null,
    /** Epoch seconds. */
    val lastRefresh: Long? = null,
)

/** `GET /api/ondemand/items`: one page, with the exact [total]. */
@Serializable
data class OnDemandPage(
    val items: List<OnDemandItem> = emptyList(),
    val total: Int = 0,
)

/** A Movie or Series as a list row (also Continue watching's rows). */
@Serializable
data class OnDemandItem(
    val portal: Id,
    val id: Id,
    val kind: String = MOVIE,
    val name: String = "",
    val portalName: String = "",
    val year: Int? = null,
    val rating: Double? = null,
    val added: String? = null,
    /** Server-relative `/api/ondemand/poster/...`, or null for none. */
    val poster: String? = null,
    /** A Movie's viewer state (08); null for none and for a Series. */
    val progress: OnDemandProgress? = null,
    /** A Series' Up next (08); null for none and for a Movie. */
    val upNext: OnDemandUpNext? = null,
    /** The portal marks it HD (STB-Proxy 1.35.0 on; null from older servers or when it doesn't say). */
    @Serializable(with = LenientFlagSerializer::class) val hd: Boolean? = null,
    /** How many votes [rating] comes from, when the portal says (STB-Proxy 1.35.0 on). */
    @Serializable(with = LenientCountSerializer::class) val votes: Int? = null,
) {
    val isSeries: Boolean get() = kind == SERIES

    companion object {
        const val MOVIE = "movie"
        const val SERIES = "series"
    }
}

@Serializable
data class OnDemandProgress(
    val positionSec: Int? = null,
    val durationSec: Int? = null,
    val watched: Boolean = false,
    val updatedAt: Long? = null,
)

@Serializable
data class OnDemandUpNext(
    val seasonId: Id,
    val seasonNumber: Int? = null,
    val episodeId: Id,
    val episodeNumber: Int? = null,
    val name: String? = null,
    val positionSec: Int? = null,
    val durationSec: Int? = null,
)

/** `GET /api/ondemand/item/<portal>/<id>`: the list item plus the portal's facts. */
@Serializable
data class OnDemandDetail(
    val portal: Id,
    val id: Id,
    val kind: String = OnDemandItem.MOVIE,
    val name: String = "",
    val portalName: String = "",
    val year: Int? = null,
    val rating: Double? = null,
    val added: String? = null,
    val poster: String? = null,
    val originalName: String? = null,
    val description: String? = null,
    val genres: String? = null,
    val director: String? = null,
    val actors: String? = null,
    val country: String? = null,
    val durationMin: Int? = null,
    val ageRating: String? = null,
    val categories: List<String> = emptyList(),
    val progress: OnDemandProgress? = null,
    val upNext: OnDemandUpNext? = null,
    /** A Series' Seasons, ascending. */
    val seasons: List<OnDemandSeason> = emptyList(),
    /** Downloads are on for this Account and the server has a downloads folder. */
    val canDownload: Boolean = false,
    /** A Movie's download; null when never asked for (and for a Series). */
    val download: OnDemandDownloadBrief? = null,
    /** As [OnDemandItem.hd]. */
    @Serializable(with = LenientFlagSerializer::class) val hd: Boolean? = null,
    /** As [OnDemandItem.votes]. */
    @Serializable(with = LenientCountSerializer::class) val votes: Int? = null,
) {
    val isSeries: Boolean get() = kind == OnDemandItem.SERIES
}

@Serializable
data class OnDemandSeason(
    val id: Id,
    val number: Int? = null,
    val name: String? = null,
    val episodeCount: Int? = null,
)

/** One of `GET /api/ondemand/series/<p>/<s>/season/<id>`'s Episodes, ascending. */
@Serializable
data class OnDemandEpisode(
    val id: Id,
    val seasonId: Id,
    val number: Int? = null,
    val name: String? = null,
    val progress: OnDemandProgress? = null,
    /** This Episode's download; null when never asked for. */
    val download: OnDemandDownloadBrief? = null,
)

/**
 * A server download of a Movie or Episode (into STB-Proxy's downloads folder, for
 * Plex/Jellyfin; nothing is stored on the device). [status] is one of [QUEUED],
 * [DOWNLOADING], [DONE] or [FAILED]; queued with [progress] > 0 is paused (it gave way
 * to a viewer and goes on once nobody watches from that portal).
 */
@Serializable
data class OnDemandDownloadBrief(
    val id: Id,
    val status: String = QUEUED,
    /** 0..100. */
    val progress: Int = 0,
    val error: String? = null,
    /** This Account asked for it (so it may cancel it while unfinished). */
    val mine: Boolean = false,
) {
    companion object {
        const val QUEUED = "queued"
        const val DOWNLOADING = "downloading"
        const val DONE = "done"
        const val FAILED = "failed"
    }
}

/** One entry of `GET /api/ondemand/downloads` (and of a `POST`'s 202), oldest first. */
@Serializable
data class OnDemandDownload(
    val id: Id,
    /** `movie` or `episode`. */
    val kind: String = OnDemandItem.MOVIE,
    val item: OnDemandDownloadItem,
    val title: String = "",
    /** Server-relative poster path. */
    val poster: String? = null,
    val status: String = OnDemandDownloadBrief.QUEUED,
    val progress: Int = 0,
    val error: String? = null,
    val sizeBytes: Long? = null,
    val mine: Boolean = false,
    /** Epoch seconds. */
    val createdAt: Double? = null,
    val finishedAt: Double? = null,
    /** Why a queued one hasn't started; null unless [status] is queued (or from an older server). */
    val waiting: OnDemandDownloadWaiting? = null,
    /** Its portal's name, when the server sends it. */
    val portalName: String? = null,
) {
    val brief: OnDemandDownloadBrief
        get() = OnDemandDownloadBrief(id = id, status = status, progress = progress, error = error, mine = mine)
}

/**
 * Why a queued download waits: [reason] is [WATCHING] (someone is watching on its portal),
 * [TURN] (another download runs there), [RETRY] (it broke off; tried again at [retryAt],
 * epoch seconds) or [NO_FOLDER] (no downloads folder for its kind).
 */
@Serializable
data class OnDemandDownloadWaiting(
    val reason: String = "",
    val retryAt: Double? = null,
) {
    companion object {
        const val WATCHING = "watching"
        const val TURN = "turn"
        const val RETRY = "retry"
        const val NO_FOLDER = "no_folder"
    }
}

/** What a download names: a Movie's `{portal, id}` or an Episode's `{portal, seriesId, seasonId, episodeId}`. */
@Serializable
data class OnDemandDownloadItem(
    val portal: Id,
    val id: Id? = null,
    val seriesId: Id? = null,
    val seasonId: Id? = null,
    val episodeId: Id? = null,
) {
    /** The Movie or Episode it names, or null for a shape this app doesn't know. */
    val key: OnDemandKey?
        get() = when {
            id != null -> OnDemandKey.Movie(portal, id)
            seriesId != null && seasonId != null && episodeId != null ->
                OnDemandKey.Episode(portal, seriesId, seasonId, episodeId)
            else -> null
        }
}

/** `GET /api/ondemand/downloads`. */
@Serializable
data class OnDemandDownloads(
    val canDownload: Boolean = false,
    val items: List<OnDemandDownload> = emptyList(),
)

@Serializable
internal data class OnDemandDownloadList(val items: List<OnDemandDownload> = emptyList())

/** `POST /api/ondemand/play`: an On Demand session. */
@Serializable
data class OnDemandPlayback(
    val session: String,
    val type: String = "hls",
    /** Server-relative master playlist URL. */
    val url: String,
    val durationSec: Int? = null,
    /** [url] joined onto the server's base URL by the client. */
    @Transient val absoluteUrl: String = url,
)

@Serializable
internal data class OnDemandItemList(val items: List<OnDemandItem> = emptyList())

/** What `/play` and `/progress` name: a Movie, or one Episode of a Series. */
sealed interface OnDemandKey {
    val portal: String

    data class Movie(override val portal: String, val id: String) : OnDemandKey

    data class Episode(
        override val portal: String,
        val seriesId: String,
        val seasonId: String,
        val episodeId: String,
    ) : OnDemandKey
}
