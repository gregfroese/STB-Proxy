package cc.selfhosters.stbproxy.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How many recent searches the Search screen keeps (and lists under an empty field). */
const val RECENT_SEARCHES_KEPT = 8

/**
 * [query] becomes the newest search; an earlier one differing only in case or spaces is
 * dropped. Blank queries change nothing.
 */
fun pushRecentSearch(searches: List<String>, query: String): List<String> {
    val text = query.trim().replace(Regex("\\s+"), " ")
    if (text.isEmpty()) return searches
    return (listOf(text) + searches.filterNot { it.equals(text, ignoreCase = true) }).take(RECENT_SEARCHES_KEPT)
}

internal fun encodeRecentSearches(searches: List<String>): String = searches.joinToString("\n")

internal fun decodeRecentSearches(stored: String?): List<String> =
    stored.orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList().take(RECENT_SEARCHES_KEPT)

/**
 * What each Account searched for last on this device (not shared with other devices or
 * Accounts), newest first. The operator login (no username) has its own list.
 */
class RecentSearches(
    private val storage: AccountStorage,
) {
    private val _byAccount = MutableStateFlow<Map<String, List<String>>>(emptyMap())

    /** Every loaded Account's searches, keyed by [RecentChannels.accountKey]. */
    val byAccount: StateFlow<Map<String, List<String>>> = _byAccount.asStateFlow()

    fun searches(account: String?): List<String> {
        val key = RecentChannels.accountKey(account)
        return _byAccount.value[key] ?: decodeRecentSearches(storage.readRecentSearches(key)).also { list ->
            _byAccount.update { it + (key to list) }
        }
    }

    /** [account] searched for [query] (and opened a result, or pressed Search). */
    fun record(account: String?, query: String) = set(account, pushRecentSearch(searches(account), query))

    /** Takes one search out of [account]'s list. */
    fun remove(account: String?, query: String) = set(account, searches(account).filterNot { it == query })

    fun clear(account: String?) = set(account, emptyList())

    private fun set(account: String?, searches: List<String>) {
        val key = RecentChannels.accountKey(account)
        storage.writeRecentSearches(key, encodeRecentSearches(searches).ifEmpty { null })
        _byAccount.update { it + (key to searches) }
    }
}
