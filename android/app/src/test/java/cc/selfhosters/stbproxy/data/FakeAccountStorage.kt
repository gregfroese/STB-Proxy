package cc.selfhosters.stbproxy.data

/** In-memory [AccountStorage] for JVM tests — no Android framework. */
class FakeAccountStorage(
    private var baseUrl: String? = null,
    private var usernames: List<String> = emptyList(),
    private var activeUsername: String? = null,
    private var groupMode: String? = null,
    private var aspectModes: String? = null,
) : AccountStorage {

    private val passwords = mutableMapOf<String, String>()

    override fun readBaseUrl(): String? = baseUrl
    override fun writeBaseUrl(url: String?) { baseUrl = url }

    override fun readUsernames(): List<String> = usernames
    override fun writeUsernames(usernames: List<String>) { this.usernames = usernames }

    override fun readActiveUsername(): String? = activeUsername
    override fun writeActiveUsername(username: String?) { activeUsername = username }

    override fun readPassword(username: String): String? = passwords[username]
    override fun writePassword(username: String, password: String) { passwords[username] = password }
    override fun removePassword(username: String) { passwords.remove(username) }

    override fun readGroupMode(): String? = groupMode
    override fun writeGroupMode(mode: String?) { groupMode = mode }

    override fun readAspectModes(): String? = aspectModes
    override fun writeAspectModes(encoded: String?) { aspectModes = encoded }

    private val recent = mutableMapOf<String, String>()

    override fun readRecentChannels(account: String): String? = recent[account]
    override fun writeRecentChannels(account: String, encoded: String?) {
        if (encoded == null) recent.remove(account) else recent[account] = encoded
    }

    private val portalFilters = mutableMapOf<String, String>()

    override fun readPortalFilter(screen: String): String? = portalFilters[screen]
    override fun writePortalFilter(screen: String, portal: String?) {
        if (portal == null) portalFilters.remove(screen) else portalFilters[screen] = portal
    }

    private val trackPreferences = mutableMapOf<String, String>()

    override fun readTrackPreference(kind: String): String? = trackPreferences[kind]
    override fun writeTrackPreference(kind: String, encoded: String?) {
        if (encoded == null) trackPreferences.remove(kind) else trackPreferences[kind] = encoded
    }

    private val searches = mutableMapOf<String, String>()

    override fun readRecentSearches(account: String): String? = searches[account]
    override fun writeRecentSearches(account: String, encoded: String?) {
        if (encoded == null) searches.remove(account) else searches[account] = encoded
    }

    fun passwordCount(): Int = passwords.size
}
