"""Episode data for the Guide from TVmaze (https://www.tvmaze.com/api, CC BY-SA 4.0).

TVmaze's schedule lists each country's first-run airings, day by day. A portal Programme
whose (normalised) title matches one of them and starts within MATCH_WINDOW of it is that
episode, airing new: it gets the season and episode number, the episode title and the
show's image. A channel that carries an Eastern network a few hours later (a Central,
Mountain or Pacific feed, or a delayed simulcast) is matched at that shift, but only at
the one shift most of its matches agree on, and only its first airing of each episode, so
a repeat later the same day is never "new".

Other titles the Guide shows often are looked up one by one (singlesearch), a few an hour,
for the show's image and genres only; those are never marked new.

Nothing here may slow or break the Guide: annotate() reads what is already in memory and
every download runs in a background thread. A failure just leaves the data as it was.
"""

import collections
import json
import os
import re
import threading
import time
import unicodedata
from datetime import datetime, timedelta, timezone

API = "https://api.tvmaze.com"
USER_AGENT = "STB-Proxy"

MATCH_WINDOW = 15 * 60
# A channel airing the Eastern schedule this much later: the same local time in Central,
# Mountain and Pacific. Never earlier: an hour before a new episode is usually the last one.
SHIFTS = (0, 3600, 7200, 10800)

SCHEDULE_MAX_AGE = 6 * 3600
RETRY_AFTER = 30 * 60
# TVmaze allows 20 calls every 10 seconds per address.
CALL_SPACING = 0.6
SHOW_LOOKUPS_PER_HOUR = 20
SHOW_LOOKUP_MIN_COUNT = 3
SHOW_HIT_MAX_AGE = 14 * 86400
SHOW_MISS_MAX_AGE = 3 * 86400
SHOW_CACHE_MAX = 2000

# Guide titles that are never a show.
PLACEHOLDERS = {
    "no details available",
    "no information",
    "no information available",
    "no program information",
    "no programme information",
    "this channel has no guide",
    "there is no event at the moment",
    "paid programming",
    "paid program",
    "to be announced",
    "tba",
    "off air",
    "sign off",
    "programming",
    "movie",
    "news",
    "sports",
    "hockey",
    "basketball",
    "football",
    "baseball",
    "soccer",
}
SPORTS_EVENT = re.compile(r"\b(vs|v)\b")
GENERIC_EPISODE = re.compile(r"^((episode|ep|capitulo|chapter|part) )?\d+$")
DATE_TITLE = re.compile(r"^\d{4}[-/.]\d{1,2}[-/.]\d{1,2}$")


def normaliseTitle(title):
    """A title as matching compares it: lower case ASCII words, no "The", no "(New)" or year."""
    t = unicodedata.normalize("NFKD", str(title)).encode("ascii", "ignore").decode().lower()
    t = t.replace("&", " and ")
    t = re.sub(r"\((new|\d{4})\)", " ", t)
    t = re.sub(r"[^a-z0-9]+", " ", t).strip()
    t = re.sub(r"^new ", "", t)
    t = re.sub(r" new$", "", t)
    t = re.sub(r"^the ", "", t)
    return t


def titleKeys(title):
    """The title's matching key, then (for "Show: Episode" or "Show - Episode") the show part."""
    key = normaliseTitle(title)
    keys = [key]
    for sep in (":", " - "):
        if sep in str(title):
            head = normaliseTitle(str(title).split(sep, 1)[0])
            if len(head) >= 4 and head not in keys:
                keys.append(head)
    return keys


def lookupWorthy(key):
    return len(key) >= 4 and key not in PLACEHOLDERS and not SPORTS_EVENT.search(key)


def _image(show):
    image = show.get("image") or {}
    url = image.get("medium") or image.get("original")
    if not url:
        return None
    return "https://" + url.split("://", 1)[1] if url.startswith("http://") else url


def showFields(show):
    """The Programme fields any airing of this show carries: its id, image and genres."""
    fields = {"tvmazeId": int(show["id"])}
    image = _image(show)
    if image:
        fields["showImage"] = image
    genres = [str(g) for g in (show.get("genres") or [])][:3]
    if genres:
        fields["genres"] = genres
    return fields


def episodeFields(episode, show):
    """The Programme fields of a matched first-run airing: the show's, plus S/E, title and New.

    Daily shows number seasons by year (2026) and name episodes "Episode 231" or by date;
    neither says anything, so they are left out.
    """
    fields = dict(showFields(show), isNew=True)
    season, number = episode.get("season"), episode.get("number")
    if isinstance(season, int) and isinstance(number, int) and 0 < season < 1000:
        fields["season"] = season
        fields["number"] = number
    name = str(episode.get("name") or "").strip()
    key = normaliseTitle(name)
    if name and not GENERIC_EPISODE.match(key) and not DATE_TITLE.match(name) and key != normaliseTitle(show["name"]):
        fields["episodeTitle"] = name[:200]
    return fields


def parseAirstamp(value):
    try:
        return int(datetime.fromisoformat(str(value).replace("Z", "+00:00")).timestamp())
    except (TypeError, ValueError):
        return None


def scheduleDates(now):
    """The UTC dates whose schedules cover the Guide: from 12 hours ago to a day ahead.

    A country's schedule is by its own local date, so yesterday's (UTC) still holds tonight's
    late airings in the Americas.
    """
    dates = []
    for offset in (-12 * 3600, 0, 24 * 3600):
        d = datetime.fromtimestamp(now + offset, timezone.utc).strftime("%Y-%m-%d")
        if d not in dates:
            dates.append(d)
    return dates


def parseCountries(text):
    return tuple(sorted({c.strip().upper() for c in str(text or "").split(",") if re.fullmatch(r"\s*[A-Za-z]{2}\s*", c)}))


class FetchError(Exception):
    pass


class TooManyRequests(FetchError):
    pass


def fetchJson(url):
    """GET a TVmaze URL as JSON. None for a 404 (singlesearch's "no such show")."""
    import requests

    r = requests.get(url, headers={"User-Agent": USER_AGENT}, timeout=10)
    if r.status_code == 404:
        return None
    if r.status_code == 429:
        raise TooManyRequests(url)
    if r.status_code != 200:
        raise FetchError("{} {}".format(r.status_code, url))
    return r.json()


class TvMaze:
    """The schedule index and show lookups, shared by every Guide request.

    `fetch(url)` returns parsed JSON (None for not found) or raises; `onChange()` runs after
    new data arrives (the app re-annotates its guide then). `background=False` runs refreshes
    in the calling thread, for tests.
    """

    def __init__(self, fetch=None, cachePath=None, clock=time.time, background=True, sleep=time.sleep, log=None):
        self.fetch = fetch or fetchJson
        self.cachePath = cachePath
        self.clock = clock
        self.background = background
        self.sleep = sleep
        self.log = log
        self.onChange = None
        self.lock = threading.Lock()
        self.worker = None
        # normalised title -> [(airstamp, network name, fields)]
        self.airings = {}
        # normalised title -> fields, for every show in the schedules (any airing, not new)
        self.scheduleShows = {}
        self.countries = ()
        self.loadedAt = 0
        self.failedAt = 0
        # normalised title -> (fetched at, fields or None)
        self.lookups = collections.OrderedDict()
        self.lookupQueue = []
        self.lookupTimes = collections.deque()
        self.lastCall = 0
        self.loadLookups()

    # ---- reading (never blocks on the network) ----

    def annotate(self, programmes, channelName=None):
        """{(portal, channelId, start): fields} for the Programmes TVmaze knows.

        `programmes` are guide.py tuples (start, stop, title, desc, portal, channelId). Shared
        fields dicts: one per airing or show, however many Programmes carry it.
        """
        airings, scheduleShows, lookups = self.airings, self.scheduleShows, self.lookups
        candidates = collections.defaultdict(list)
        keysOf = {}
        for p in programmes:
            start, title, portal, channelId = p[0], p[2], p[4], p[5]
            keys = keysOf.get(title)
            if keys is None:
                keys = keysOf[title] = titleKeys(title)
            for key in keys:
                found = airings.get(key)
                if not found:
                    continue
                best = None
                for airstamp, network, fields in found:
                    for shift in SHIFTS:
                        if abs(start - airstamp - shift) <= MATCH_WINDOW:
                            rank = (shift, not _networkIn(network, channelName, portal, channelId))
                            if best is None or rank < best[0]:
                                best = (rank, airstamp, fields)
                            break
                if best:
                    candidates[(portal, channelId)].append((best[0][0], start, best[1], best[2]))
                    break

        out = {}
        for (portal, channelId), found in candidates.items():
            shifts = collections.Counter(c[0] for c in found)
            shift = max(shifts.items(), key=lambda kv: (kv[1], -kv[0]))[0]
            first = {}
            for s, start, airstamp, fields in found:
                airing = (airstamp, id(fields))
                if s == shift and (airing not in first or start < first[airing][0]):
                    first[airing] = (start, fields)
            for start, fields in first.values():
                out[(portal, channelId, start)] = fields

        unknown = collections.Counter()
        for p in programmes:
            key3 = (p[4], p[5], p[0])
            if key3 in out:
                continue
            fields = None
            for key in keysOf[p[2]]:
                fields = scheduleShows.get(key)
                if fields is None:
                    hit = lookups.get(key)
                    fields = hit[1] if hit else None
                if fields:
                    break
            if fields:
                out[key3] = fields
            elif keysOf[p[2]][0] not in lookups:
                unknown[keysOf[p[2]][0]] += 1
        self.queueLookups(unknown)
        return out

    def queueLookups(self, counts):
        wanted = [k for k, n in counts.most_common() if n >= SHOW_LOOKUP_MIN_COUNT and lookupWorthy(k)]
        with self.lock:
            self.lookupQueue = wanted[:SHOW_LOOKUPS_PER_HOUR * 6]

    # ---- refreshing (in the background) ----

    def refreshIfDue(self, countries):
        """Start a background refresh if the schedules are old or the countries changed, or
        show lookups are waiting and the hourly budget allows. Returns at once."""
        countries = parseCountries(countries)
        now = self.clock()
        with self.lock:
            if self.worker is not None:
                return
            if not (self.scheduleDue(countries, now) or self.lookupsDue(countries, now)):
                return
            if self.background:
                self.worker = threading.Thread(target=self.refresh, args=(countries,), daemon=True)
                self.worker.start()
                return
            self.worker = True
        self.refresh(countries)

    def scheduleDue(self, countries, now):
        if not countries or now - self.failedAt < RETRY_AFTER:
            return False
        return countries != self.countries or now - self.loadedAt >= SCHEDULE_MAX_AGE

    def lookupsDue(self, countries, now):
        return bool(countries and self.lookupQueue and now - self.failedAt >= RETRY_AFTER and self.lookupBudget(now) > 0)

    def lookupBudget(self, now):
        while self.lookupTimes and now - self.lookupTimes[0] >= 3600:
            self.lookupTimes.popleft()
        return SHOW_LOOKUPS_PER_HOUR - len(self.lookupTimes)

    def refresh(self, countries):
        changed = False
        try:
            if self.scheduleDue(countries, self.clock()):
                changed = self.refreshSchedules(countries) or changed
            if self.lookupsDue(countries, self.clock()):
                changed = self.runLookups(countries) or changed
        except Exception as e:  # never let a refresh take anything down
            self.warn("TVmaze: {}".format(e))
        finally:
            with self.lock:
                self.worker = None
        if changed and self.onChange:
            try:
                self.onChange()
            except Exception as e:
                self.warn("TVmaze: re-annotating the guide failed ({})".format(e))

    def call(self, url):
        wait = self.lastCall + CALL_SPACING - self.clock()
        if wait > 0:
            self.sleep(wait)
        self.lastCall = self.clock()
        return self.fetch(url)

    def refreshSchedules(self, countries):
        now = self.clock()
        airings = collections.defaultdict(list)
        scheduleShows = {}
        failures = 0
        days = [(country, date) for country in countries for date in scheduleDates(now)]
        for i, (country, date) in enumerate(days):
            try:
                entries = self.call("{}/schedule?country={}&date={}".format(API, country, date)) or []
            except TooManyRequests:
                failures += len(days) - i
                self.warn("TVmaze asked us to slow down")
                break
            except Exception as e:
                self.warn("TVmaze schedule {} {} failed ({})".format(country, date, e))
                failures += 1
                continue
            for entry in entries if isinstance(entries, list) else []:
                self.addAiring(entry, airings, scheduleShows)
        if failures and not airings:
            self.failedAt = now
            self.warn("TVmaze schedules unavailable; trying again in {} min".format(RETRY_AFTER // 60))
            return False
        self.airings = dict(airings)
        self.scheduleShows = scheduleShows
        self.countries = countries
        # A day that failed is tried again soon; the rest of the data is kept meanwhile.
        self.loadedAt = now - SCHEDULE_MAX_AGE + RETRY_AFTER if failures else now
        self.failedAt = 0
        self.info("TVmaze: {} airings of {} shows ({})".format(
            sum(len(v) for v in airings.values()), len(scheduleShows), ",".join(countries)))
        return True

    @staticmethod
    def addAiring(entry, airings, scheduleShows):
        try:
            show = entry.get("show") or {}
            key = normaliseTitle(show.get("name") or "")
            airstamp = parseAirstamp(entry.get("airstamp"))
            if not key or airstamp is None or show.get("id") is None:
                return
            if key not in scheduleShows:
                scheduleShows[key] = showFields(show)
            network = ((show.get("network") or show.get("webChannel") or {}).get("name")) or ""
            airings[key].append((airstamp, normaliseTitle(network), episodeFields(entry, show)))
        except (AttributeError, TypeError, ValueError, KeyError):
            pass

    def runLookups(self, countries):
        self.expireLookups()
        changed = False
        looked = 0
        while True:
            now = self.clock()
            with self.lock:
                if not self.lookupQueue or self.lookupBudget(now) <= 0:
                    break
                key = self.lookupQueue.pop(0)
                if key in self.lookups:
                    continue
                self.lookupTimes.append(now)
            try:
                show = self.call("{}/singlesearch/shows?q={}".format(API, _quote(key)))
            except Exception as e:
                # Down, or asked to slow down: leave the rest for later.
                self.warn("TVmaze show lookup failed ({}); trying again in {} min".format(e, RETRY_AFTER // 60))
                self.failedAt = now
                with self.lock:
                    self.lookupQueue.insert(0, key)
                break
            looked += 1
            fields = None
            if isinstance(show, dict) and show.get("id") is not None and normaliseTitle(show.get("name") or "") == key \
                    and _country(show) in countries and _image(show):
                try:
                    fields = showFields(show)
                except (TypeError, ValueError):
                    fields = None
            self.remember(key, fields, now)
            changed = changed or fields is not None
        if looked:
            self.saveLookups()
        return changed

    def remember(self, key, fields, now):
        with self.lock:
            self.lookups[key] = (now, fields)
            self.lookups.move_to_end(key)
            while len(self.lookups) > SHOW_CACHE_MAX:
                self.lookups.popitem(last=False)

    # ---- the show lookups survive a restart ----

    def loadLookups(self):
        if not self.cachePath:
            return
        try:
            with open(self.cachePath) as f:
                data = json.load(f)
        except (OSError, ValueError):
            return
        now = self.clock()
        for key, (at, fields) in sorted(data.items(), key=lambda kv: kv[1][0]):
            maxAge = SHOW_HIT_MAX_AGE if fields else SHOW_MISS_MAX_AGE
            if now - at < maxAge:
                self.lookups[key] = (at, fields)

    def saveLookups(self):
        if not self.cachePath:
            return
        now = self.clock()
        with self.lock:
            data = {
                k: [at, fields] for k, (at, fields) in self.lookups.items()
                if now - at < (SHOW_HIT_MAX_AGE if fields else SHOW_MISS_MAX_AGE)
            }
        try:
            tmp = self.cachePath + ".tmp"
            with open(tmp, "w") as f:
                json.dump(data, f)
            os.replace(tmp, self.cachePath)
        except OSError as e:
            self.warn("TVmaze: couldn't save show lookups ({})".format(e))

    def expireLookups(self):
        now = self.clock()
        with self.lock:
            for k in [k for k, (at, f) in self.lookups.items()
                      if now - at >= (SHOW_HIT_MAX_AGE if f else SHOW_MISS_MAX_AGE)]:
                del self.lookups[k]

    def info(self, message):
        if self.log:
            self.log.info(message)

    def warn(self, message):
        if self.log:
            self.log.warning(message)


def _networkIn(network, channelName, portal, channelId):
    if not network or not channelName:
        return False
    return network in normaliseTitle(channelName(portal, channelId) or "")


def _country(show):
    for source in (show.get("network"), show.get("webChannel")):
        code = ((source or {}).get("country") or {}).get("code")
        if code:
            return str(code).upper()
    return None


def _quote(text):
    from urllib.parse import quote

    return quote(text, safe="")
