package cc.selfhosters.stbproxy.data

import cc.selfhosters.stbproxy.data.model.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How many recent channels the Recent chip and the player's strip show. */
const val RECENT_SHOWN = 5

/** Kept: the shown ones plus the channel playing now, which the player leaves out. */
const val RECENT_KEPT = RECENT_SHOWN + 1

/** A channel's identity in the history: `portal/channelId`, as aspect overrides use. */
fun recentKey(channel: Channel): String = "${channel.portal}/${channel.channelId}"

/** [key] becomes the newest entry; an earlier visit to it is dropped. */
fun pushRecent(keys: List<String>, key: String): List<String> =
    (listOf(key) + keys.filter { it != key }).take(RECENT_KEPT)

/** [key] taken out of the history; the rest keep their order. */
fun removeRecent(keys: List<String>, key: String): List<String> = keys.filter { it != key }

/**
 * The history as channels still in [lineup], newest first, leaving out [current]
 * (the one playing), at most [RECENT_SHOWN]. Channels gone from the lineup are skipped.
 */
fun recentChannels(keys: List<String>, lineup: List<Channel>, current: Channel? = null): List<Channel> {
    val byKey = lineup.associateBy(::recentKey)
    val skip = current?.let(::recentKey)
    return keys.asSequence()
        .filter { it != skip }
        .mapNotNull { byKey[it] }
        .take(RECENT_SHOWN)
        .toList()
}

internal fun encodeRecent(keys: List<String>): String = keys.joinToString("\n")

internal fun decodeRecent(stored: String?): List<String> =
    stored.orEmpty().lineSequence().filter { it.isNotBlank() }.toList().take(RECENT_KEPT)

/**
 * The channels each Account last watched on this device (not shared with other
 * devices), newest first. The operator login (no username) has its own list.
 */
class RecentChannels(
    private val storage: AccountStorage,
) {
    private val _byAccount = MutableStateFlow(
        (storage.readUsernames() + NO_ACCOUNT).associateWith { decodeRecent(storage.readRecentChannels(it)) },
    )

    /** Every loaded Account's history, keyed by [accountKey]. */
    val byAccount: StateFlow<Map<String, List<String>>> = _byAccount.asStateFlow()

    fun keys(account: String?): List<String> = loaded(accountKey(account))

    /** [channel] started playing for [account]. */
    fun record(account: String?, channel: Channel) = set(account, pushRecent(keys(account), recentKey(channel)))

    /** Puts back an earlier history (a channel zapped past too quickly to count). */
    fun restore(account: String?, keys: List<String>) = set(account, keys.take(RECENT_KEPT))

    /** Takes [channel] out of [account]'s history (a long press on it). */
    fun remove(account: String?, channel: Channel) = set(account, removeRecent(keys(account), recentKey(channel)))

    fun clear(account: String?) = set(account, emptyList())

    private fun set(account: String?, keys: List<String>) {
        val key = accountKey(account)
        storage.writeRecentChannels(key, encodeRecent(keys).ifEmpty { null })
        _byAccount.update { it + (key to keys) }
    }

    private fun loaded(key: String): List<String> =
        _byAccount.value[key] ?: decodeRecent(storage.readRecentChannels(key)).also { keys ->
            _byAccount.update { it + (key to keys) }
        }

    companion object {
        const val NO_ACCOUNT = ""

        fun accountKey(account: String?): String = account ?: NO_ACCOUNT
    }
}
