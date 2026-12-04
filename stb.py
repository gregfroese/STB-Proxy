import requests
from requests.adapters import HTTPAdapter, Retry
from urllib.parse import urlparse
import re
import json
import logging
import os
import threading
import time
from datetime import datetime
from zoneinfo import ZoneInfo

logger = logging.getLogger("STB-Proxy")

s = requests.Session()
# Portal lookups and tests are small calls made while someone waits on the form.
# Without a timeout an unresponsive host leaves Add/Save spinning indefinitely.
TIMEOUT = 15
retries = Retry(total=3, backoff_factor=0.1, status_forcelist=[500, 502, 503, 504])
s.mount("http://", HTTPAdapter(max_retries=retries))

# Reuse portal sessions instead of handshaking on every request: some portals
# refuse handshakes after a few in quick succession. Sessions are dropped early
# if the portal answers "Authorization failed".
TOKEN_TTL = 300
sessions = {}
sessionsLock = threading.RLock()


def dropRejectedToken(response, *args, **kwargs):
    if len(response.content) < 64 and response.text.startswith("Authorization failed"):
        auth = response.request.headers.get("Authorization", "")
        with sessionsLock:
            for key, session in list(sessions.items()):
                if auth == "Bearer " + session["token"]:
                    sessions.pop(key, None)


s.hooks["response"].append(dropRejectedToken)


def cachedSession(url, mac):
    session = sessions.get((url, mac))
    if session and time.time() - session["time"] < TOKEN_TTL:
        return session


# Optional per-MAC device profiles, for portals that lock a MAC to the device
# that registered it. Keys: "cookies", "headers", "handshake" and "profile"
# (extra query params for those two calls). MACs not listed behave as before.
devicesFile = os.getenv(
    "DEVICES",
    os.path.join(os.path.dirname(os.getenv("CONFIG", "config.json")), "devices.json"),
)


def loadDevices():
    try:
        with open(devicesFile) as f:
            return json.load(f)
    except (OSError, ValueError):
        return {}


def device(mac):
    return loadDevices().get(mac, {})


devicesLock = threading.Lock()


def writeDevices(devices):
    # Swap in a complete file, as with config.json: a crash mid-write leaves the old one.
    tmp = devicesFile + ".tmp"
    with open(tmp, "w") as f:
        json.dump(devices, f, indent=4)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, devicesFile)


def saveDevice(mac, details):
    with devicesLock:
        devices = loadDevices()
        devices[mac] = details
        writeDevices(devices)
    dropSession(mac)


def removeDevice(mac):
    with devicesLock:
        devices = loadDevices()
        if mac in devices:
            del devices[mac]
            writeDevices(devices)
    dropSession(mac)


def dropSession(mac):
    # A session opened with the old device details may not suit the new ones.
    with sessionsLock:
        for key in [k for k in sessions if k[1] == mac]:
            sessions.pop(key, None)


def deviceCookies(mac):
    cookies = {"mac": mac, "stb_lang": "en", "timezone": "Europe/London"}
    cookies.update(device(mac).get("cookies", {}))
    return cookies


def deviceHeaders(mac, token=None):
    headers = {"User-Agent": "Mozilla/5.0 (QtEmbedded; U; Linux; C)"}
    headers.update(device(mac).get("headers", {}))
    if token:
        headers["Authorization"] = "Bearer " + token
    return headers


def getUrl(url, proxy=None):
    def parseResponse(url, data):
        java = data.text.replace(" ", "").replace("'", "").replace("+", "")
        pattern = re.search(r"varpattern.*\/(\(http.*)\/;", java).group(1)
        result = re.search(pattern, url)
        protocolIndex = re.search(r"this\.portal_protocol.*(\d).*;", java).group(1)
        ipIndex = re.search(r"this\.portal_ip.*(\d).*;", java).group(1)
        pathIndex = re.search(r"this\.portal_path.*(\d).*;", java).group(1)
        protocol = result.group(int(protocolIndex))
        ip = result.group(int(ipIndex))
        path = result.group(int(pathIndex))
        portalPatern = re.search(r"this\.ajax_loader=(.*\.php);", java).group(1)
        portal = (
            portalPatern.replace("this.portal_protocol", protocol)
            .replace("this.portal_ip", ip)
            .replace("this.portal_path", path)
        )
        return portal

    url = urlparse(url).scheme + "://" + urlparse(url).netloc
    urls = [
        "/c/xpcom.common.js",
        "/client/xpcom.common.js",
        "/c_/xpcom.common.js",
        "/stalker_portal/c/xpcom.common.js",
        "/stalker_portal/c_/xpcom.common.js",
    ]

    proxies = {"http": proxy, "https": proxy}
    headers = {"User-Agent": "Mozilla/5.0 (QtEmbedded; U; Linux; C)"}

    try:
        for i in urls:
            try:
                response = s.get(url + i, headers=headers, proxies=proxies, timeout=TIMEOUT)
            except:
                response = None
            if response:
                return parseResponse(url + i, response)
    except:
        pass

    # sometimes these pages dont like proxies!
    try:
        for i in urls:
            try:
                response = s.get(url + i, headers=headers, timeout=TIMEOUT)
            except:
                response = None
            if response:
                return parseResponse(url + i, response)
    except:
        pass


def portalUrlCandidates(url):
    """Where a portal's API might be, given whatever address was typed for it.

    People copy the address their box or STB Emulator uses (often ending in /c/),
    the bare server, or the API address itself (ending in .php).
    """
    if "://" not in url:
        url = "http://" + url
    parsed = urlparse(url.strip())
    base = parsed.scheme + "://" + parsed.netloc
    path = parsed.path.rstrip("/")
    candidates = []
    if path.endswith(".php"):
        candidates.append(base + path)
    # The folder typed, without a file name, the /c folder the box's web app lives in,
    # or the /server folder the API lives in.
    folder = re.sub(r"/[^/]*\.(php|html?)$", "", path)
    folder = re.sub(r"/(c|c_|client|server)$", "", folder)
    for prefix in (folder, "/stalker_portal", ""):
        for api in ("/server/load.php", "/portal.php"):
            candidates.append(base + prefix + api)
    unique = []
    for c in candidates:
        if c not in unique:
            unique.append(c)
    return unique


def resolveRedirects(url, proxy=None):
    """Where the address ends up once its redirects are followed, or the address itself.

    A portal that moved can forward its old address to the new one, but the forward drops
    the API call's query, so the API has to be looked for at the new address.
    """
    proxies = {"http": proxy, "https": proxy}
    headers = {"User-Agent": "Mozilla/5.0 (QtEmbedded; U; Linux; C)"}
    try:
        response = s.get(url, headers=headers, proxies=proxies, timeout=TIMEOUT, stream=True)
        response.close()
        if response.history:
            return response.url
    except Exception:
        pass
    return url


def findPortal(url, macs, proxy=None):
    """The first likely API address where one of the MACs can log in.

    Returns (address or None, every address tried, in order).
    """
    typed = url.strip() if "://" in url else "http://" + url.strip()
    full = resolveRedirects(typed, proxy)
    candidates = portalUrlCandidates(full)
    if full != typed:  # still try where it was typed, after where it leads
        candidates += [c for c in portalUrlCandidates(typed) if c not in candidates]
    tried = []

    def works(candidate):
        if not candidate or candidate in tried:
            return False
        tried.append(candidate)
        return any(getToken(candidate, mac, proxy) for mac in macs)

    if urlparse(full).path.rstrip("/").endswith(".php") and works(candidates[0]):
        return candidates[0], tried
    # The portal's own web app says where its API is.
    advertised = getUrl(full, proxy)
    if works(advertised):
        return advertised, tried
    for candidate in candidates:
        if works(candidate):
            return candidate, tried
    return None, tried


def getToken(url, mac, proxy=None):
    with sessionsLock:
        session = cachedSession(url, mac)
        if session:
            return session["token"]
        token = handshake(url, mac, proxy)
        if token:
            sessions[(url, mac)] = {"token": token, "time": time.time()}
        return token


def handshake(url, mac, proxy=None):
    proxies = {"http": proxy, "https": proxy}
    cookies = deviceCookies(mac)
    headers = deviceHeaders(mac)
    params = {"type": "stb", "action": "handshake", "JsHttpRequest": "1-xml"}
    params.update(device(mac).get("handshake", {}))
    try:
        response = s.get(
            url,
            params=params,
            cookies=cookies,
            headers=headers,
            proxies=proxies,
            timeout=TIMEOUT,
        )
        token = response.json()["js"]["token"]
        if token:
            return token
    except:
        pass


# Each profile request also says when the account's previous one was, by anyone, and what
# a real box last did (only boxes and emulators check in or report what they play). Kept
# per (url, mac) to spot other devices or apps using the same MAC.
PROFILE_FIELDS = ("keep_alive", "last_start", "last_watchdog", "watchdog_timeout", "last_active",
                  "now_playing_content", "now_playing_start", "now_playing_type")
OWN_REQUEST_SLACK = 3
profileLog = {}
profileLogLock = threading.Lock()


def portalTime(value, timezone):
    """A portal timestamp (local to the time zone we announce in our cookie) as epoch seconds."""
    try:
        return datetime.strptime(str(value), "%Y-%m-%d %H:%M:%S").replace(tzinfo=ZoneInfo(timezone)).timestamp()
    except (ValueError, KeyError, OSError):
        return None


def recordProfile(url, mac, sentAt, profile):
    timezone = deviceCookies(mac)["timezone"]
    with profileLogLock:
        log = profileLog.setdefault((url, mac), {"ours": [], "others": [], "profile": {}, "timezone": timezone})
        previous = portalTime(profile.get("keep_alive") or profile.get("last_start"), timezone)
        # Someone else's request, if it came after we started watching and isn't one of ours.
        if (previous and log["ours"] and log["ours"][0] - OWN_REQUEST_SLACK < previous < sentAt - OWN_REQUEST_SLACK
                and not any(abs(previous - t) <= OWN_REQUEST_SLACK for t in log["ours"])
                and previous not in log["others"]):
            log["others"] = (log["others"] + [previous])[-50:]
        log["ours"] = (log["ours"] + [sentAt])[-200:]
        log["profile"] = {k: profile.get(k) for k in PROFILE_FIELDS}
        log["timezone"] = timezone
        log["checked"] = sentAt


def getProfile(url, mac, token, proxy=None, refresh=False):
    session = cachedSession(url, mac)
    if not refresh and session and session["token"] == token and session.get("profile"):
        return session["profile"]
    proxies = {"http": proxy, "https": proxy}
    cookies = deviceCookies(mac)
    headers = deviceHeaders(mac, token)
    params = {"type": "stb", "action": "get_profile", "JsHttpRequest": "1-xml"}
    params.update(device(mac).get("profile", {}))
    if "timestamp" in params:
        params["timestamp"] = str(int(time.time()))
    try:
        sentAt = time.time()
        response = s.get(
            url,
            params=params,
            cookies=cookies,
            headers=headers,
            proxies=proxies,
            timeout=TIMEOUT,
        )
        profile = response.json()["js"]
        if profile:
            recordProfile(url, mac, sentAt, profile)
            if session and session["token"] == token:
                session["profile"] = profile
            return profile
    except:
        pass


def getExpires(url, mac, token, proxy=None):
    proxies = {"http": proxy, "https": proxy}
    cookies = deviceCookies(mac)
    headers = deviceHeaders(mac, token)
    try:
        response = s.get(
            url + "?type=account_info&action=get_main_info&JsHttpRequest=1-xml",
            cookies=cookies,
            headers=headers,
            proxies=proxies,
            timeout=TIMEOUT,
        )
        info = response.json()["js"]
        # Some portals leave "phone" empty and put the expiry in "end_date".
        expires = info.get("phone") or info.get("end_date")
        if expires:
            return expires
    except:
        pass


# The full channel list is large (about 50 MB to parse for ~10k channels) and
# only changes when the portal adds or drops channels, so keep it for a day.
# Its stream addresses are placeholders resolved by getLink on every play.
CHANNELS_TTL = 24 * 3600
channelLists = {}
channelListsLock = threading.Lock()
# get_all_channels can be tens of MB from a big portal; this caps a stall, not the download.
CHANNELS_TIMEOUT = 60
genreLists = {}
genreListsLock = threading.Lock()


def getAllChannels(url, mac, token, proxy=None, refresh=False):
    # One lock for all portals: fetching lists one at a time also caps the memory they take.
    with channelListsLock:
        cached = channelLists.get((url, mac))
        if cached and not refresh and time.time() - cached["time"] < CHANNELS_TTL:
            return cached["channels"]
        channels = fetchAllChannels(url, mac, token, proxy)
        if channels:
            channelLists[(url, mac)] = {"channels": channels, "time": time.time()}
        return channels


def fetchAllChannels(url, mac, token, proxy=None):
    proxies = {"http": proxy, "https": proxy}
    cookies = deviceCookies(mac)
    headers = deviceHeaders(mac, token)
    try:
        response = s.get(
            url
            + "?type=itv&action=get_all_channels&force_ch_link_check=&JsHttpRequest=1-xml",
            cookies=cookies,
            headers=headers,
            proxies=proxies,
            timeout=CHANNELS_TIMEOUT,
        )
        channels = response.json()["js"]["data"]
        if channels:
            return channels
    except:
        pass


def getGenres(url, mac, token, proxy=None):
    proxies = {"http": proxy, "https": proxy}
    cookies = deviceCookies(mac)
    headers = deviceHeaders(mac, token)
    try:
        response = s.get(
            url + "?action=get_genres&type=itv&JsHttpRequest=1-xml",
            cookies=cookies,
            headers=headers,
            proxies=proxies,
            timeout=TIMEOUT,
        )
        genreData = response.json()["js"]
        if genreData:
            return genreData
    except:
        pass


def getGenreNames(url, mac, token, proxy=None, refresh=False):
    """The portal's genres as {id: title}, kept a day like the channel list.

    Genres rarely change, and a lineup without them is shown as a failed portal, so one
    refused request (a busy portal, a dropped token) mustn't hide its channels: when a
    fetch fails, the last good copy is used, however old.
    """
    with genreListsLock:
        cached = genreLists.get((url, mac))
        if cached and not refresh and time.time() - cached["time"] < CHANNELS_TTL:
            return cached["genres"]
        genres = fetchGenreNames(url, mac, token, proxy)
        if genres:
            genreLists[(url, mac)] = {"genres": genres, "time": time.time()}
            return genres
        if cached:
            logger.warning("Couldn't load the genres from {}, using the last ones".format(urlparse(url).netloc))
            return cached["genres"]
        logger.error("Couldn't load the genres from {}".format(urlparse(url).netloc))


def fetchGenreNames(url, mac, token, proxy=None):
    try:
        genreData = getGenres(url, mac, token, proxy)
        genres = {}
        for i in genreData:
            gid = i["id"]
            name = i["title"]
            genres[gid] = name
        if genres:
            return genres
    except:
        pass


def getLink(url, mac, token, cmd, proxy=None):
    proxies = {"http": proxy, "https": proxy}
    cookies = deviceCookies(mac)
    headers = deviceHeaders(mac, token)
    try:
        response = s.get(
            url
            + "?type=itv&action=create_link&cmd="
            + cmd
            + "&series=0&forced_storage=false&disable_ad=false&download=false&force_ch_link_check=false&JsHttpRequest=1-xml",
            cookies=cookies,
            headers=headers,
            proxies=proxies,
        )
        data = response.json()
        link = data["js"]["cmd"].split()[-1]
        if link:
            return link
    except:
        pass


def getEpg(url, mac, token, period, proxy=None):
    proxies = {"http": proxy, "https": proxy}
    cookies = deviceCookies(mac)
    headers = deviceHeaders(mac, token)
    try:
        response = s.get(
            url
            + "?type=itv&action=get_epg_info&period="
            + str(period)
            + "&JsHttpRequest=1-xml",
            cookies=cookies,
            headers=headers,
            proxies=proxies,
        )
        data = response.json()["js"]["data"]
        if data:
            return data
    except:
        pass


# Seconds between per-channel EPG requests, so a whole lineup's guide never goes out as
# one rapid burst a provider might take for abuse (about 25 s more for 100 channels).
SHORT_EPG_PAUSE = 0.25


# Per-channel EPG, for portals whose get_epg_info comes back empty (e.g. very large lineups).
def getShortEpg(url, mac, token, channelIds, proxy=None, pause=SHORT_EPG_PAUSE, sleep=time.sleep):
    proxies = {"http": proxy, "https": proxy}
    cookies = deviceCookies(mac)
    headers = deviceHeaders(mac, token)
    epg = {}
    for position, channelId in enumerate(channelIds):
        if position > 0 and pause > 0:
            sleep(pause)
        try:
            response = s.get(
                url
                + "?type=itv&action=get_short_epg&ch_id="
                + str(channelId)
                + "&size=200&JsHttpRequest=1-xml",
                cookies=cookies,
                headers=headers,
                proxies=proxies,
            )
            data = response.json()["js"]
            if data:
                epg[str(channelId)] = data
        except:
            pass
    if epg:
        return epg


# On Demand (the portal's type=vod catalogue). Catalogue calls take no stream slot, and
# go through the session already held (getToken), so a crawl needs no extra login.
def onDemandRequest(url, mac, token, params, proxy=None):
    proxies = {"http": proxy, "https": proxy}
    query = {"type": "vod", "JsHttpRequest": "1-xml"}
    query.update(params)
    response = s.get(
        url,
        params=query,
        cookies=deviceCookies(mac),
        headers=deviceHeaders(mac, token),
        proxies=proxies,
        timeout=TIMEOUT,
    )
    return response.json()["js"]


def getOnDemandCategories(url, mac, token, proxy=None, source="vod"):
    """The portal's On Demand categories, [{id, title, alias, censored}], or None.

    `source` is the listing's type=: "vod", or "series" (Xtream-family portals only).
    """
    try:
        categories = onDemandRequest(url, mac, token, {"type": source, "action": "get_categories"}, proxy)
        if isinstance(categories, list):
            return categories
    except Exception:
        pass


def getOnDemandPage(url, mac, token, page, proxy=None, source="vod", category="*"):
    """One page (1-based) of the type=`source` listing ("vod", or "series" on Xtream-family
    portals), newest added first, or None: every item (`category` "*"), or one category's.

    Returns {"total", "pageSize", "items"}. The page size is fixed by the portal (14 on
    Infomir), and total_items comes back as a string on some portals.
    """
    return getOnDemandList(url, mac, token, {"category": category, "sortby": "added"}, page, proxy, source)


def getOnDemandLink(url, mac, token, cmd, series=0, proxy=None):
    """The `js` of a type=vod create_link for `cmd` (Episode `series`, or 0), or None if
    the portal didn't answer. ondemandsession.linkFrom reads the link out of it. The link
    is short-lived and bound to this MAC's session: mint it at play time, server-side."""
    try:
        return onDemandRequest(url, mac, token, {
            "action": "create_link", "cmd": cmd, "series": series,
            "forced_storage": "", "disable_ad": "0", "download": "0",
        }, proxy)
    except Exception:
        return None


def getOnDemandList(url, mac, token, params, page, proxy=None, source="vod"):
    """One page (1-based) of a type=`source` get_ordered_list with these extra `params`,
    such as a Series' Seasons (movie_id) or a Season's Episodes (movie_id, season_id), or
    None. Returns {"total", "pageSize", "items"}, as getOnDemandPage does.
    """
    try:
        query = dict(params, type=source, action="get_ordered_list", p=page)
        js = onDemandRequest(url, mac, token, query, proxy)
        return {
            "total": int(js.get("total_items") or 0),
            "pageSize": int(js.get("max_page_items") or 0),
            "items": list(js.get("data") or []),
        }
    except Exception:
        pass
