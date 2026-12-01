"""The On Demand index: each enabled portal's catalogue, crawled into SQLite (ADR 0003).

The index lives in `ondemand.sqlite` beside `config.json`. It is a disposable cache: a
missing, corrupt or outdated file is recreated empty and crawled again. Resume points and
Watched markers must never live in it (ADR 0006).

Two parts:

- `Index`: the SQLite file. One row per (portal, item id) holding the portal's raw JSON
  plus the indexed columns, the portals' On Demand categories, and each portal's index
  status. `categories()` answers the merged category list with exact counts.
- `Crawler`: one background thread that indexes portals one at a time, at one request a
  second (one every 3 s for the weekly full re-crawl), newest first, committing each page
  as it goes. It only runs while some Account
  has On Demand switched on. After the first crawl it keeps each portal fresh: an
  incremental pull every 2 h, a full re-crawl weekly at about 04:00 local that drops what
  the portal no longer lists, and a retry 5 min after a failure (the portal reads stale
  and keeps its last good index meanwhile).
- `SeriesCache`: a Series' Seasons and a Season's Episodes, not crawled but fetched when a
  viewer opens them and kept in the index for about 6 h, the same for all three Series
  shapes.

Portal access is behind a small "catalogue" object, so tests use a fake portal:

    catalogue.portals()          -> {portal id: portal name}, the enabled portals
    catalogue.wanted()           -> True while any Account has On Demand on
    catalogue.categories(portal, source="vod") -> [{id, title, alias, censored}] or None
    catalogue.page(portal, p, source="vod", category="*")
                                 -> {"total", "pageSize", "items"} or None

`p` is 1-based. `category` is "*" (All) or one category's id: the crawler asks for each
censored (adult) category on its own, since portals leave those items out of All.
`source` is the portal's `type=`: "vod" (every portal), or "series", which only
Xtream-family portals answer (research 01). Series from `type=series` are indexed with
their ids, and their category ids, prefixed `series:` (SERIES), because Xtream numbers them
apart from the Movies: the Series 7 of a portal is the item "series:7". Its raw row keeps
the portal's own ids.
"""
import base64
import collections
import datetime
import json
import logging
import os
import re
import sqlite3
import threading
import time

logger = logging.getLogger("STB-Proxy")

# Bump to make every existing index file be thrown away and crawled again.
SCHEMA_VERSION = 3
# SQLite's page cache, in KiB (a negative cache_size is KiB): about 8 MB of RAM.
CACHE_KIB = 8192
# Category ids that are not real categories: the portal's "All", and Infomir's synthetic
# "Coming soon" whose items can't be played (research 01).
NOT_CATEGORIES = ("*", "coming_soon")
# The id prefix of what an Xtream portal lists under type=series, items and categories.
SERIES = "series:"
# Seconds between portal requests while crawling.
CRAWL_INTERVAL = 1.0
# Seconds between requests during the weekly full re-crawl: slower, so a whole catalogue
# (about 7,000 pages on a big portal, some 6 h at this pace) never comes as one burst a
# provider may take for abuse. A first crawl keeps CRAWL_INTERVAL: viewers are waiting.
FULL_CRAWL_INTERVAL = 3.0
# The viewer sorts (ADR 0003): Recently added, A-Z, Year and Rating, newest first, with
# unknown years and ratings last. Ties go to the most recently added.
NEWEST = "i.added DESC, i.name COLLATE NOCASE, i.portal, i.id"
SORTS = {
    "added": NEWEST,
    "name": "i.name COLLATE NOCASE, " + NEWEST,
    "year": "i.year IS NULL, i.year DESC, " + NEWEST,
    "rating": "i.rating IS NULL, i.rating DESC, " + NEWEST,
}
# What a viewer's list can keep to: Movies or Series.
KINDS = ("movie", "series")

# An incremental pull (newest first, up to the first page with nothing new) this often.
REFRESH_AGE = 2 * 3600
# After a failed crawl or refresh, try again this much later (as the Guide does).
RETRY_AGE = 300
# A full re-crawl, which drops what the portal no longer lists, at the first FULL_HOUR
# (local time) at least FULL_AGE after the last one ended: weekly, at about 04:00 (6.5 days
# on, so a crawl ending just after 04:00 still waits a week, not six days).
FULL_AGE = int(6.5 * 24 * 3600)
FULL_HOUR = 4

# A Series' Seasons and a Season's Episodes are fetched when a viewer opens them, and kept
# this long before the portal is asked again (ADR 0003).
SERIES_AGE = 6 * 3600
# A Season or Episode list is read at most this many portal pages deep.
MAX_LIST_PAGES = 50
# Viewer state (ADR 0006). A Resume point needs at least RESUME_MIN seconds; Watched comes
# at WATCHED_SHARE of the duration the player reports. Resume points (and Up next) untouched
# for RESUME_AGE are dropped, and an Account keeps at most WATCHED_MAX Watched markers. The
# pruning runs at most every PRUNE_EVERY, on a write.
RESUME_MIN = 60
WATCHED_SHARE = 0.9
RESUME_AGE = 180 * 24 * 3600
WATCHED_MAX = 10000
PRUNE_EVERY = 24 * 3600
# Continue watching lists at most this many items.
CONTINUE_MAX = 20

SCHEMA = """
CREATE TABLE items (
    portal TEXT NOT NULL,
    id TEXT NOT NULL,
    kind TEXT NOT NULL,              -- "movie" or "series"
    name TEXT NOT NULL,
    original_name TEXT NOT NULL,
    year INTEGER,
    added TEXT NOT NULL,             -- the portal's "Y-m-d H:i:s", sorts as text
    rating REAL,
    category_0 TEXT NOT NULL,        -- the portal's category_id, category_id_1, category_id_2
    category_1 TEXT NOT NULL,        -- ("0" when unused)
    category_2 TEXT NOT NULL,
    adult INTEGER NOT NULL,          -- the item is flagged censored or lock
    json TEXT NOT NULL,              -- the portal's row as it came
    PRIMARY KEY (portal, id)
);
CREATE INDEX items_added ON items (portal, added);
CREATE INDEX items_category_0 ON items (portal, category_0);
CREATE INDEX items_category_1 ON items (portal, category_1);
CREATE INDEX items_category_2 ON items (portal, category_2);

-- Title search (name and original name only), kept in step with items by triggers.
CREATE VIRTUAL TABLE items_search USING fts5 (
    name, original_name,
    content = 'items',
    tokenize = 'unicode61 remove_diacritics 2'
);
CREATE TRIGGER items_search_insert AFTER INSERT ON items BEGIN
    INSERT INTO items_search (rowid, name, original_name)
    VALUES (new.rowid, new.name, new.original_name);
END;
CREATE TRIGGER items_search_delete AFTER DELETE ON items BEGIN
    INSERT INTO items_search (items_search, rowid, name, original_name)
    VALUES ('delete', old.rowid, old.name, old.original_name);
END;
CREATE TRIGGER items_search_update AFTER UPDATE ON items BEGIN
    INSERT INTO items_search (items_search, rowid, name, original_name)
    VALUES ('delete', old.rowid, old.name, old.original_name);
    INSERT INTO items_search (rowid, name, original_name)
    VALUES (new.rowid, new.name, new.original_name);
END;

CREATE TABLE categories (
    portal TEXT NOT NULL,
    id TEXT NOT NULL,
    title TEXT NOT NULL,
    merged TEXT NOT NULL,            -- normalisedName(title): same-named categories are one
    censored INTEGER NOT NULL,
    position INTEGER NOT NULL,       -- the portal's order
    PRIMARY KEY (portal, id)
);
CREATE INDEX categories_merged ON categories (merged);

CREATE TABLE portals (
    portal TEXT PRIMARY KEY,
    status TEXT NOT NULL,            -- "indexing", "ready", "stale", "partial" or "failed"
    pages_done INTEGER NOT NULL DEFAULT 0,
    pages_total INTEGER,
    last_refresh INTEGER,            -- epoch seconds of the last good refresh of any kind
    last_full INTEGER,               -- epoch seconds of the last complete full crawl
    partial INTEGER NOT NULL DEFAULT 0  -- the Xtream type=series paging bug cut the index short
);

-- Seasons and Episodes, fetched when a viewer opens a Series (SeriesCache), not crawled.
CREATE TABLE seasons (
    portal TEXT NOT NULL,
    series TEXT NOT NULL,            -- the Series' item id
    id TEXT NOT NULL,                -- the portal's Season id (on Xtream, the Season number)
    number INTEGER,
    name TEXT,
    episode_count INTEGER,
    PRIMARY KEY (portal, series, id)
);
CREATE TABLE episodes (
    portal TEXT NOT NULL,
    series TEXT NOT NULL,
    season TEXT NOT NULL,
    id TEXT NOT NULL,                -- the portal's Episode id (Xtream and legacy: its number)
    number INTEGER,
    name TEXT,
    play TEXT NOT NULL,              -- JSON: what minting the Episode's link takes (seriesShape)
    PRIMARY KEY (portal, series, season, id)
);
CREATE TABLE fetched (               -- when each Season list ("" season) or Episode list was fetched
    portal TEXT NOT NULL,
    series TEXT NOT NULL,
    season TEXT NOT NULL,
    at INTEGER NOT NULL,
    PRIMARY KEY (portal, series, season)
);
"""

# The durable viewer-state file (ADR 0006), ATTACHed to the index connection as `progress`.
# It is never rebuilt, so its tables only ever grow by IF NOT EXISTS.
PROGRESS_SCHEMA = """
CREATE TABLE IF NOT EXISTS progress.viewed (
    account TEXT NOT NULL,           -- the Account's username
    portal TEXT NOT NULL,
    item TEXT NOT NULL,              -- the Movie's id, or the Episode's Series id
    season TEXT NOT NULL,            -- the Episode's Season id, '' for a Movie
    episode TEXT NOT NULL,           -- the Episode's id, '' for a Movie
    position INTEGER,                -- the Resume point in seconds, NULL when there is none
    duration INTEGER,                -- as the player last reported it, NULL when unknown
    watched INTEGER NOT NULL,
    updated INTEGER NOT NULL,        -- epoch seconds of the last report or mark
    season_number INTEGER,           -- an Episode's label as it was when reported
    episode_number INTEGER,          -- (Episodes aren't in the index)
    episode_name TEXT,
    PRIMARY KEY (account, portal, item, season, episode)
);
CREATE INDEX IF NOT EXISTS progress.viewed_updated ON viewed (account, updated);
CREATE TABLE IF NOT EXISTS progress.up_next (   -- one per (Account, Series); none = null
    account TEXT NOT NULL,
    portal TEXT NOT NULL,
    series TEXT NOT NULL,
    season TEXT NOT NULL,
    episode TEXT NOT NULL,
    season_number INTEGER,
    episode_number INTEGER,
    episode_name TEXT,
    updated INTEGER NOT NULL,
    PRIMARY KEY (account, portal, series)
);
CREATE INDEX IF NOT EXISTS progress.up_next_updated ON up_next (account, updated);
"""


def nextFull(lastFull):
    """When the full re-crawl after one at `lastFull` (epoch seconds) is due."""
    after = datetime.datetime.fromtimestamp(lastFull + FULL_AGE)
    due = after.replace(hour=FULL_HOUR, minute=0, second=0, microsecond=0)
    if due < after:
        due += datetime.timedelta(days=1)
    return due.timestamp()


def damaged(error):
    """Whether a sqlite3 error means the file itself is bad (not busy, locked or a
    constraint): a plain DatabaseError, as "database disk image is malformed" is."""
    return type(error) is sqlite3.DatabaseError or isinstance(error, sqlite3.InternalError)


def normalisedName(title):
    """The merged key of an On Demand category: case-folded, whitespace collapsed."""
    return " ".join(str(title).split()).casefold()


def isSeries(row):
    # Infomir flags Series inside the Movie catalogue (Shape 2); accept 1, "1" and true. A
    # legacy item (Shape 1) is a Series by its array of Episode numbers alone.
    return str(row.get("is_series", "")).strip().lower() in ("1", "true") or bool(
        episodeNumbers(row.get("series")))


def episodeNumbers(value):
    """The Episode numbers of a row's `series` array (Shape 1 items, Xtream Season rows)."""
    if not isinstance(value, list):
        return []
    return [n for n in (number(v, int) for v in value) if n is not None]


def number(value, kind):
    try:
        result = kind(str(value).strip())
    except (TypeError, ValueError):
        return None
    return result if result else None


def flag(value):
    return str(value or "").strip().lower() in ("1", "true")


def indexId(id, source):
    """The id an item or category of the portal's `type=source` listing is indexed by."""
    return SERIES + str(id) if source == "series" else str(id)


def itemRow(portal, row, source="vod"):
    name = str(row.get("name") or "").strip()
    year = re.match(r"\d{4}", str(row.get("year") or ""))

    def slot(key):
        value = str(row.get(key) or "0")
        return value if value == "0" else indexId(value, source)

    return (
        portal,
        indexId(row["id"], source),
        "series" if source == "series" or isSeries(row) else "movie",
        name,
        str(row.get("o_name") or "").strip() or name,
        int(year.group(0)) if year else None,
        str(row.get("added") or ""),
        number(row.get("rating_kinopoisk"), float),
        slot("category_id"),
        slot("category_id_1"),
        slot("category_id_2"),
        1 if flag(row.get("censored")) or flag(row.get("lock")) else 0,
        json.dumps(row, separators=(",", ":")),
    )


def filed(row, category):
    """A row listed under `category`, with that category in one of its 3 slots: a portal
    may leave a censored item's category_id empty, and it must still count there."""
    slots = ("category_id", "category_id_1", "category_id_2")
    if category in (str(row.get(key) or "0") for key in slots):
        return row
    for key in slots:
        if str(row.get(key) or "0") == "0":
            return dict(row, **{key: category})
    return row


# What portals send for "nothing here" (research 01): Xtream's "N/A"/"N/a", a dash.
PLACEHOLDERS = ("", "n/a", "-")


def present(value):
    """A portal field as text, or None for a placeholder (or a missing or false one)."""
    if value is None or value is False:
        return None
    text = str(value).strip()
    return None if text.lower() in PLACEHOLDERS else text


def searchQuery(text):
    """A viewer's search as an FTS5 query: every word, as a prefix. "" when it has no words."""
    return " ".join('"{}"*'.format(word) for word in re.findall(r"\w+", text))


class Filter(collections.namedtuple("Filter", "hidden adult")):
    """What one viewer may see of the catalogue (ADR 0004).

    - `hidden`: merged category names (normalisedName) no viewer sees.
    - `adult`: whether adult content is allowed. When it isn't, categories the portal flags
      censored and items flagged censored or lock are removed too.

    Hiding is strict: an item with a removed category in any of its 3 slots is gone.
    Filter() removes nothing (the operator's view).
    """

    def __new__(cls, hidden=(), adult=True):
        return super().__new__(cls, frozenset(normalisedName(name) for name in hidden), bool(adult))

    def where(self, alias="i"):
        """(SQL condition on the items row `alias`, args): true for an item this viewer may
        see, or None when nothing is removed. The one place the filter is applied."""
        removed, args = [], []
        if self.hidden:
            removed.append("hc.merged IN ({})".format(",".join("?" * len(self.hidden))))
            args.extend(sorted(self.hidden))
        if not self.adult:
            removed.append("hc.censored = 1")
        if not removed:
            return None
        sql = ("NOT EXISTS (SELECT 1 FROM categories hc WHERE hc.portal = {0}.portal "
               "AND hc.id IN ({0}.category_0, {0}.category_1, {0}.category_2) AND ({1}))").format(
            alias, " OR ".join(removed))
        if not self.adult:
            sql = "{}.adult = 0 AND {}".format(alias, sql)
        return sql, args


def visibleWhere(where, args, visible, alias="i"):
    """A list of SQL conditions and their args, joined with AND, plus the Filter's."""
    extra = visible.where(alias)
    if extra is not None:
        where = list(where) + [extra[0]]
        args = list(args) + extra[1]
    return " AND ".join(where), args


def listItem(portal, id, kind, name, year, rating, added, raw):
    """A list item for the viewer API, placeholders read None. `poster` is the portal's
    own poster URL here; the caller adds `portalName` and swaps in its proxied poster.

    From the portal's row as it came: `hd` (its HD flag), `votes` (how many votes the
    Kinopoisk `rating` is from) and the IMDb `imdbRating` and `imdbVotes`, each None
    when the portal has none (it sends 0)."""
    imdbRating = number(raw.get("rating_imdb"), float)
    return {
        "portal": portal, "id": id, "kind": kind, "name": name, "year": year,
        "rating": rating, "added": present(added),
        "poster": present(raw.get("screenshot_uri")),
        "hd": flag(raw.get("hd")),
        "votes": number(raw.get("rating_count_kinopoisk"), int) if rating is not None else None,
        "imdbRating": imdbRating,
        "imdbVotes": number(raw.get("rating_count_imdb"), int) if imdbRating is not None else None,
    }


class Index:
    """The SQLite index file. Safe to share across threads: one connection, one lock.

    With `progressPath`, the durable viewer-state file (ADR 0006) is ATTACHed to the same
    connection as `progress` (see Progress). Recreating the index never touches it.
    """

    def __init__(self, path, progressPath=None):
        self.path = path
        self.progressPath = progressPath
        self.lock = threading.RLock()
        self.db = None
        try:
            self.open()
        except sqlite3.DatabaseError as e:
            logger.warning("On Demand index {} unreadable ({}), starting it again".format(path, e))
            self.recreate()

    def open(self):
        self.db = sqlite3.connect(self.path, check_same_thread=False, isolation_level=None)
        self.db.execute("PRAGMA cache_size = -{}".format(CACHE_KIB))
        self.db.execute("PRAGMA journal_mode = WAL")
        self.db.execute("PRAGMA synchronous = NORMAL")
        version = self.db.execute("PRAGMA user_version").fetchone()[0]
        if version != SCHEMA_VERSION:
            if version != 0 or self.db.execute(
                    "SELECT count(*) FROM sqlite_master").fetchone()[0]:
                raise sqlite3.DatabaseError("schema version {}".format(version))
            self.db.executescript("BEGIN;" + SCHEMA + "PRAGMA user_version = {};COMMIT;".format(
                SCHEMA_VERSION))
        # A file that is not a database, or a damaged one, fails here (DatabaseError).
        self.db.execute("SELECT count(*) FROM portals").fetchone()
        if self.progressPath is not None:
            self.attachProgress()

    def attachProgress(self):
        """ATTACH the viewer-state file as `progress`. It is never rebuilt: one that can't be
        read is moved aside to `<file>.bad`, for a person to look at, and a new one started."""
        try:
            self.openProgress()
        except sqlite3.DatabaseError as e:
            logger.error("On Demand progress file {} unreadable ({}), moved aside to .bad".format(
                self.progressPath, e))
            try:
                self.db.execute("DETACH DATABASE progress")
            except sqlite3.Error:
                pass
            os.replace(self.progressPath, self.progressPath + ".bad")
            for suffix in ("-wal", "-shm", "-journal"):
                try:
                    os.remove(self.progressPath + suffix)
                except FileNotFoundError:
                    pass
            self.openProgress()

    def openProgress(self):
        self.db.execute("ATTACH DATABASE ? AS progress", (self.progressPath,))
        self.db.execute("PRAGMA progress.journal_mode = WAL")
        self.db.executescript(PROGRESS_SCHEMA)

    def recreate(self):
        with self.lock:
            if self.db is not None:
                try:
                    self.db.close()
                except sqlite3.Error:
                    pass
            for suffix in ("", "-wal", "-shm", "-journal"):
                try:
                    os.remove(self.path + suffix)
                except FileNotFoundError:
                    pass
            self.open()

    def close(self):
        with self.lock:
            if self.db is not None:
                self.db.close()
                self.db = None

    def transaction(self):
        return Transaction(self)

    # Writes (the crawler's).

    def setCategories(self, portal, categories, source="vod"):
        """Replace the portal's categories of its `type=source` listing."""
        offset = 1000000 if source == "series" else 0  # after the Movies' in portal order
        rows = [
            (portal, indexId(c["id"], source), str(c.get("title") or ""), normalisedName(c.get("title") or ""),
             1 if flag(c.get("censored")) else 0, offset + position)
            for position, c in enumerate(categories)
            if str(c.get("id")) not in NOT_CATEGORIES and str(c.get("title") or "").strip()
        ]
        with self.transaction() as db:
            db.execute("DELETE FROM categories WHERE portal = ? AND (substr(id, 1, ?) = ?) = ?",
                       (portal, len(SERIES), SERIES, source == "series"))
            db.executemany("INSERT INTO categories VALUES (?, ?, ?, ?, ?, ?)", rows)

    def addItems(self, portal, items, source="vod"):
        """Insert or update items, given as the portal's rows of its `type=source` listing."""
        rows = [itemRow(portal, row, source) for row in items if row.get("id") not in (None, "")]
        with self.transaction() as db:
            db.executemany(
                "INSERT INTO items VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                "ON CONFLICT (portal, id) DO UPDATE SET kind = excluded.kind, "
                "name = excluded.name, original_name = excluded.original_name, "
                "year = excluded.year, added = excluded.added, rating = excluded.rating, "
                "category_0 = excluded.category_0, category_1 = excluded.category_1, "
                "category_2 = excluded.category_2, adult = excluded.adult, json = excluded.json",
                rows,
            )

    def keepOnly(self, portal, ids, source="vod"):
        """Drop this portal's items of its `type=source` listing whose (indexed) ids aren't
        in `ids`: what a full crawl no longer found."""
        with self.transaction() as db:
            gone = [(portal, id) for (id,) in db.execute(
                "SELECT id FROM items WHERE portal = ? AND (substr(id, 1, ?) = ?) = ?",
                (portal, len(SERIES), SERIES, source == "series"),
            ) if id not in ids]
            db.executemany("DELETE FROM items WHERE portal = ? AND id = ?", gone)
            for table in ("seasons", "episodes", "fetched"):
                db.executemany("DELETE FROM {} WHERE portal = ? AND series = ?".format(table), gone)
        return len(gone)

    def purge(self, portal):
        """Forget a deleted portal: its items, categories, Seasons, Episodes and status."""
        with self.transaction() as db:
            for table in ("items", "categories", "seasons", "episodes", "fetched", "portals"):
                db.execute("DELETE FROM {} WHERE portal = ?".format(table), (portal,))

    def setStatus(self, portal, status, pagesDone=None, pagesTotal=None, lastRefresh=None, lastFull=None,
                  partial=None):
        """Set a portal's status. Every other value left as None keeps what it was."""
        partial = None if partial is None else int(bool(partial))
        with self.transaction() as db:
            db.execute(
                "INSERT INTO portals (portal, status, pages_done, pages_total, last_refresh, last_full, partial) "
                "VALUES (?, ?, coalesce(?, 0), ?, ?, ?, coalesce(?, 0)) "
                "ON CONFLICT (portal) DO UPDATE SET status = excluded.status, "
                "pages_done = coalesce(?, pages_done), pages_total = coalesce(?, pages_total), "
                "last_refresh = coalesce(?, last_refresh), last_full = coalesce(?, last_full), "
                "partial = coalesce(?, partial)",
                (portal, status, pagesDone, pagesTotal, lastRefresh, lastFull, partial,
                 pagesDone, pagesTotal, lastRefresh, lastFull, partial),
            )

    # Reads.

    def addedOf(self, portal, ids):
        """{id: added} of those of these item ids already indexed."""
        ids = list(ids)
        if not ids:
            return {}
        with self.lock:
            return dict(self.db.execute(
                "SELECT id, added FROM items WHERE portal = ? AND id IN ({})".format(",".join("?" * len(ids))),
                [portal, *ids],
            ).fetchall())

    def refreshState(self, portal):
        """What the crawler needs to know to schedule a portal, or None if never crawled."""
        with self.lock:
            row = self.db.execute(
                "SELECT status, last_refresh, last_full, partial, pages_done FROM portals WHERE portal = ?",
                (portal,),
            ).fetchone()
        if row is None:
            return None
        status, lastRefresh, lastFull, partial, pagesDone = row
        return {"status": status, "lastRefresh": lastRefresh, "lastFull": lastFull, "partial": bool(partial),
                "pagesDone": pagesDone}

    def status(self, portal):
        """{status, progress, lastRefresh} for one portal. A portal never crawled reads
        "failed" (it has no index), as does one whose first crawl failed."""
        with self.lock:
            row = self.db.execute(
                "SELECT status, pages_done, pages_total, last_refresh FROM portals WHERE portal = ?",
                (portal,),
            ).fetchone()
        if row is None:
            return {"status": "failed", "progress": None, "lastRefresh": None}
        status, done, total, lastRefresh = row
        progress = None
        if status == "indexing":
            progress = min(99, int(100 * done / total)) if total else 0
        return {"status": status, "progress": progress, "lastRefresh": lastRefresh}

    def item(self, portal, id, visible=Filter()):
        """One indexed item `visible` (a Filter) lets through, or None: its indexed columns
        plus the portal's row as `raw`."""
        where, args = visibleWhere(["i.portal = ?", "i.id = ?"], [portal, str(id)], visible)
        with self.lock:
            row = self.db.execute(
                "SELECT kind, name, original_name, year, added, rating, category_0, category_1, "
                "category_2, adult, json FROM items i WHERE " + where, args,
            ).fetchone()
        if row is None:
            return None
        kind, name, originalName, year, added, rating, c0, c1, c2, adult, raw = row
        return {
            "portal": portal, "id": str(id), "kind": kind, "name": name,
            "originalName": originalName, "year": year, "added": added, "rating": rating,
            "categories": [c for c in (c0, c1, c2) if c != "0"], "adult": bool(adult),
            "raw": json.loads(raw),
        }

    def detail(self, portal, id, visible=Filter()):
        """A Movie's or Series' detail for the viewer API, or None (also when `visible`, a
        Filter, removes it): its list item plus the portal's facts, placeholders None,
        `categories` as merged ids."""
        item = self.item(portal, id, visible)
        if item is None:
            return None
        raw = item["raw"]
        with self.lock:
            merged = dict(self.db.execute(
                "SELECT id, merged FROM categories WHERE portal = ? AND id IN ({})".format(
                    ",".join("?" * len(item["categories"]))), [portal] + item["categories"],
            ).fetchall())
        detail = listItem(portal, item["id"], item["kind"], item["name"], item["year"],
                          item["rating"], item["added"], raw)
        if item["originalName"] != item["name"]:
            detail["originalName"] = item["originalName"]
        detail.update(
            description=present(raw.get("description")),
            genres=present(raw.get("genres_str")),
            director=present(raw.get("director")),
            actors=present(raw.get("actors")),
            country=present(raw.get("country")),
            durationMin=number(raw.get("time"), int),
            ageRating=present(raw.get("rating_mpaa")),
            categories=list(dict.fromkeys(merged[c] for c in item["categories"] if c in merged)),
        )
        return detail

    def items(self, portals, category=None, q=None, sort=None, offset=0, limit=60, visible=Filter(),
              kind=None):
        """A page of the items of these portals that `visible` (a Filter) lets through:
        (exact total, [list item]).

        - `category` is a merged category id; None is "All", where an item in several
          categories is still one item.
        - `q` searches titles (name and original name, not actors): each word is a prefix,
          accents and case are ignored. Results rank by relevance, then Recently added.
        - `sort` is one of SORTS. It defaults to Recently added, or relevance for a search.
        - `kind` is one of KINDS to list only Movies or only Series; None lists both.
        """
        portals = list(portals)
        match = searchQuery(q) if q is not None else None
        if not portals or match == "":
            return 0, []
        tables = "items i"
        where = ["i.portal IN ({})".format(",".join("?" * len(portals)))]
        args = portals
        if match is not None:
            # CROSS JOIN keeps the search the outer loop; else SQLite may re-run it per row.
            tables = "items_search CROSS JOIN items i ON i.rowid = items_search.rowid"
            where.insert(0, "items_search MATCH ?")
            args = [match] + args
        if category is not None:
            where.append("EXISTS (SELECT 1 FROM categories c WHERE c.portal = i.portal "
                         "AND c.merged = ? AND c.id IN (i.category_0, i.category_1, i.category_2))")
            args = args + [category]
        if kind is not None:
            where.append("i.kind = ?")
            args = args + [kind]
        where, args = visibleWhere(where, args, visible)
        if sort:
            order = SORTS[sort]
        else:
            order = "bm25(items_search), " + NEWEST if match else NEWEST
        with self.lock:
            total = self.db.execute(
                "SELECT count(*) FROM {} WHERE {}".format(tables, where), args).fetchone()[0]
            rows = self.db.execute(
                "SELECT i.portal, i.id, i.kind, i.name, i.year, i.rating, i.added, i.json "
                "FROM {} WHERE {} ORDER BY {} LIMIT ? OFFSET ?".format(tables, where, order),
                args + [limit, offset]).fetchall()
        return total, [listItem(*row[:-1], json.loads(row[-1])) for row in rows]

    def categories(self, portals, visible=Filter()):
        """The On Demand categories of these portals, merged by normalised name, counting
        only the items `visible` (a Filter) lets through.

        [{id, name, count, portals}] in name order. `id` is the merged name, `name` takes
        its casing from the first of `portals` that has the category, `count` is the exact
        number of items in it (an item counts once however many of its slots match), and
        `portals` lists the portals with items in it, in the order given. Categories with
        no items are left out.
        """
        portals = list(portals)
        if not portals:
            return []
        marks = ",".join("?" * len(portals))
        where, args = visibleWhere(["i.portal IN ({})".format(marks)], portals, visible)
        with self.lock:
            # Per portal: an item belongs to one portal, so the portals' counts add up exactly.
            perPortal = self.db.execute(
                "SELECT c.merged, i.portal, count(DISTINCT i.rowid) FROM items i JOIN categories c "
                "ON c.portal = i.portal AND c.id IN (i.category_0, i.category_1, i.category_2) "
                "WHERE {} GROUP BY c.merged, i.portal".format(where), args
            ).fetchall()
            titles = self.db.execute(
                "SELECT portal, merged, title FROM categories WHERE portal IN ({}) "
                "ORDER BY position".format(marks), portals
            ).fetchall()
        names = {}
        for portal in portals:
            for owner, merged, title in titles:
                if owner == portal:
                    names.setdefault(merged, title)
        counts, carriers = collections.Counter(), collections.defaultdict(set)
        for merged, portal, count in perPortal:
            if count:
                counts[merged] += count
                carriers[merged].add(portal)
        return sorted(
            ({"id": merged, "name": names[merged], "count": count,
              "portals": [p for p in portals if p in carriers[merged]]}
             for merged, count in counts.items() if count and merged in names),
            key=lambda c: c["id"],
        )

    def catalogue(self, portals):
        """The operator's view of the merged categories of these portals, nothing filtered:
        [{id, name, portals, count, adult}] by id, empty categories included. `portals` lists
        the portals carrying the category (in the order given) and `adult` is whether any of
        them flags it censored.
        """
        portals = list(portals)
        if not portals:
            return []
        marks = ",".join("?" * len(portals))
        with self.lock:
            counts = dict(self.db.execute(
                "SELECT c.merged, count(DISTINCT i.rowid) FROM items i JOIN categories c "
                "ON c.portal = i.portal AND c.id IN (i.category_0, i.category_1, i.category_2) "
                "WHERE i.portal IN ({}) GROUP BY c.merged".format(marks), portals
            ).fetchall())
            rows = self.db.execute(
                "SELECT portal, merged, title, censored FROM categories WHERE portal IN ({}) "
                "ORDER BY position".format(marks), portals
            ).fetchall()
        merged = {}
        for portal in portals:
            for owner, id, title, censored in rows:
                if owner != portal:
                    continue
                category = merged.setdefault(
                    id, {"id": id, "name": title, "portals": [], "count": counts.get(id, 0), "adult": False})
                if portal not in category["portals"]:
                    category["portals"].append(portal)
                category["adult"] = category["adult"] or bool(censored)
        return sorted(merged.values(), key=lambda c: c["id"])

    def itemCounts(self, portals):
        """{portal: number of indexed items} for these portals, nothing filtered."""
        portals = list(portals)
        if not portals:
            return {}
        with self.lock:
            counts = dict(self.db.execute(
                "SELECT portal, count(*) FROM items WHERE portal IN ({}) GROUP BY portal".format(
                    ",".join("?" * len(portals))), portals).fetchall())
        return {portal: counts.get(portal, 0) for portal in portals}

    # A Series' Seasons and Episodes (SeriesCache).

    def fetchedAt(self, portal, series, season=""):
        """When the Season list (season "") or a Season's Episodes were stored, or None."""
        with self.lock:
            row = self.db.execute("SELECT at FROM fetched WHERE portal = ? AND series = ? AND season = ?",
                                  (portal, series, season)).fetchone()
        return row and row[0]

    def seasonList(self, portal, series):
        """The stored Seasons of a Series, [{id, number, name, episodeCount}], ascending."""
        with self.lock:
            rows = self.db.execute(
                "SELECT id, number, name, episode_count FROM seasons WHERE portal = ? AND series = ? "
                "ORDER BY number IS NULL, number, id", (portal, series)).fetchall()
        return [{"id": id, "number": n, "name": name, "episodeCount": count} for id, n, name, count in rows]

    def episodeList(self, portal, series, season):
        """The stored Episodes of a Season, [{id, seasonId, number, name, play}], ascending."""
        with self.lock:
            rows = self.db.execute(
                "SELECT id, number, name, play FROM episodes WHERE portal = ? AND series = ? AND season = ? "
                "ORDER BY number IS NULL, number, id", (portal, series, season)).fetchall()
        return [{"id": id, "seasonId": season, "number": n, "name": name, "play": json.loads(play)}
                for id, n, name, play in rows]

    def setSeasons(self, portal, series, seasons, at):
        """Replace a Series' Seasons, fetched at `at`. `seasons` is [(season, episodes)],
        where episodes is None when the portal lists them separately (Shape 2)."""
        kept = [s["id"] for s, _ in seasons]
        with self.transaction() as db:
            db.execute("DELETE FROM seasons WHERE portal = ? AND series = ?", (portal, series))
            db.executemany("INSERT OR REPLACE INTO seasons VALUES (?, ?, ?, ?, ?, ?)", [
                (portal, series, s["id"], s["number"], s["name"], s["episodeCount"]) for s, _ in seasons])
            for table in ("episodes", "fetched"):
                db.execute("DELETE FROM {} WHERE portal = ? AND series = ? AND season != '' "
                           "AND season NOT IN ({})".format(table, ",".join("?" * len(kept))),
                           [portal, series] + kept)
            self.storeFetched(db, portal, series, "", at)
            for season, episodes in seasons:
                if episodes is not None:
                    self.storeEpisodes(db, portal, series, season["id"], episodes, at)

    def setEpisodes(self, portal, series, season, episodes, at):
        """Replace a Season's Episodes, fetched at `at`."""
        with self.transaction() as db:
            self.storeEpisodes(db, portal, series, season, episodes, at)

    def storeEpisodes(self, db, portal, series, season, episodes, at):
        db.execute("DELETE FROM episodes WHERE portal = ? AND series = ? AND season = ?", (portal, series, season))
        db.executemany("INSERT OR REPLACE INTO episodes VALUES (?, ?, ?, ?, ?, ?, ?)", [
            (portal, series, season, e["id"], e["number"], e["name"], json.dumps(e["play"])) for e in episodes])
        self.storeFetched(db, portal, series, season, at)

    @staticmethod
    def storeFetched(db, portal, series, season, at):
        db.execute("INSERT OR REPLACE INTO fetched VALUES (?, ?, ?, ?)", (portal, series, season, int(at)))


class Transaction:
    def __init__(self, index):
        self.index = index

    def __enter__(self):
        self.index.lock.acquire()
        self.index.db.execute("BEGIN")
        return self.index.db

    def __exit__(self, kind, value, traceback):
        try:
            self.index.db.execute("COMMIT" if kind is None else "ROLLBACK")
        finally:
            self.index.lock.release()


class Crawler:
    """Keeps every enabled portal's index fresh, one portal at a time, in one background
    thread: a first crawl for a portal never indexed, then an incremental pull every
    REFRESH_AGE and a full re-crawl weekly (nextFull)."""

    def __init__(self, index, catalogue, sleep=time.sleep, interval=CRAWL_INTERVAL, clock=time.time,
                 background=True, timer=threading.Timer, fullInterval=FULL_CRAWL_INTERVAL):
        self.index = index
        self.catalogue = catalogue
        self.sleep = sleep
        self.interval = interval
        self.fullInterval = fullInterval
        # The pause before each request of the refresh under way.
        self.pace = interval
        self.clock = clock
        # False runs wake()'s crawl in the caller, for tests of what uses the crawler.
        self.background = background
        self.thread = None
        self.lock = threading.Lock()
        self.again = False
        self.requests = 0
        # {portal: epoch seconds}: after a failure, nothing is tried before then.
        self.retryAt = {}
        # The background thread's wake-up for the next refresh due (a threading.Timer).
        self.timer = timer
        self.armed = None

    def wake(self):
        """Start crawling in the background if some Account wants On Demand and no crawl is
        running. Safe to call often: on boot and whenever a switch is turned on."""
        with self.lock:
            if self.thread is not None and self.thread.is_alive():
                self.again = True
                return self.thread
            if not self.catalogue.wanted():
                return None
            self.again = False
            if not self.background:
                self.crawl()
                return None
            self.thread = threading.Thread(target=self.run, name="On Demand crawl", daemon=True)
            self.thread.start()
            return self.thread

    def run(self):
        while True:
            crashed = False
            try:
                self.crawl()
            except Exception:
                logger.exception("On Demand crawl stopped")
                crashed = True
            with self.lock:
                if not self.again or not self.catalogue.wanted():
                    self.thread = None
                    # After a crash, don't come straight back to whatever broke.
                    self.schedule(RETRY_AGE if crashed else 0)
                    return
                self.again = False

    def schedule(self, atLeast=0):
        """Arm one wake() for when the next refresh is due. Nothing is armed while every
        Account is off: refreshes pause until a switch is turned on again."""
        if self.armed is not None:
            self.armed.cancel()
            self.armed = None
        if not self.catalogue.wanted():
            return
        self.armed = self.timer(max(atLeast, self.nextDue()), self.wake)
        self.armed.daemon = True
        self.armed.start()

    def nextDue(self):
        """Seconds until some enabled portal is due a crawl or refresh (at least 1)."""
        now = self.clock()
        waits = [REFRESH_AGE]
        for portal in self.catalogue.portals():
            if now < self.retryAt.get(portal, 0):
                waits.append(self.retryAt[portal] - now)
                continue
            state = self.index.refreshState(portal)
            if state is None or state["lastRefresh"] is None:
                waits.append(0)
            else:
                waits.append(state["lastRefresh"] + REFRESH_AGE - now)
                waits.append(nextFull(state["lastFull"] or state["lastRefresh"]) - now)
        return max(1, min(waits))

    def due(self, portal):
        """What a portal needs now: "first" (never indexed), "full", "incremental", or None."""
        if self.clock() < self.retryAt.get(portal, 0):
            return None
        state = self.index.refreshState(portal)
        if state is None or state["lastRefresh"] is None:
            return "first"
        if self.clock() >= nextFull(state["lastFull"] or state["lastRefresh"]):
            return "full"
        if self.clock() - state["lastRefresh"] >= REFRESH_AGE:
            return "incremental"
        return None

    def crawl(self):
        """Do whatever each enabled portal is due, one portal at a time. Stops early
        (keeping what it has) when every Account's On Demand is switched off."""
        self.requests = 0
        if not self.catalogue.wanted():
            return
        jobs = {}
        for portal, name in self.catalogue.portals().items():
            job = self.due(portal)
            if job:
                jobs[portal] = (name, job)
        # A portal waiting its turn for its first crawl is indexing too, not failed. A first
        # crawl that was paused (every Account off, or a restart) keeps its place.
        for portal, (name, job) in jobs.items():
            if job == "first":
                state = self.index.refreshState(portal)
                paused = state is not None and state["status"] == "indexing"
                self.index.setStatus(portal, "indexing", pagesDone=None if paused else 0)
        for portal, (name, job) in jobs.items():
            if not self.catalogue.wanted():
                return
            try:
                self.refresh(portal, name, job)
            except sqlite3.DatabaseError as e:
                if not damaged(e):
                    raise
                # The file is a disposable cache: start it again, and crawl it afresh.
                logger.error("On Demand index damaged ({}), starting it again".format(e))
                self.index.recreate()
                self.retryAt.clear()
                return

    def request(self, call, *args):
        if self.requests:
            self.sleep(self.pace)
        self.requests += 1
        return call(*args)

    def refresh(self, portal, name, job):
        first, full = job == "first", job != "incremental"
        self.pace = self.fullInterval if job == "full" else self.interval
        logger.info("On Demand: {} {}".format("indexing" if first else "refreshing", name))
        state = self.index.refreshState(portal)
        # A paused first crawl goes on from its last page (again: new items push pages down).
        start = max(1, state["pagesDone"]) if first and state is not None else 1
        movies = self.listing(portal, "vod", first, full, start)
        if movies in ("failed", "paused", "gone"):
            return self.stopped(portal, name, movies, "the Movie listing failed")
        # Only Xtream-family portals answer type=series; on Infomir it's no categories.
        series = self.listing(portal, "series", False, full)
        if series in ("failed", "paused", "gone"):
            return self.stopped(portal, name, series, "the Series listing failed")
        # The Xtream paging bug (type=series page 2 repeats page 1) leaves the index short.
        # A full crawl finds out afresh; an incremental pull rarely reaches page 2.
        partial = series == "repeated" or (not full and state is not None and state["partial"])
        now = int(self.clock())
        self.retryAt.pop(portal, None)
        self.index.setStatus(portal, "partial" if partial else "ready", lastRefresh=now,
                             lastFull=now if full else None, partial=partial)
        logger.info("On Demand: {} {}{}".format(name, "indexed" if first else "refreshed",
                                                 " (Series cut short by the portal)" if partial else ""))

    def stopped(self, portal, name, why, failure):
        if why == "failed":
            self.fail(portal, name, failure)
        elif why == "paused":
            logger.info("On Demand: {} paused, no Account has On Demand on".format(name))
        else:
            logger.info("On Demand: {} stopped, the portal is gone or switched off".format(name))

    def listing(self, portal, source, first, full, start=1):
        """Pull one of the portal's listings (type=source), newest first, into the index.

        A full pull walks every page, then drops what it no longer lists; an incremental
        one ends at the first page with nothing new or changed. A pull from a `start` past
        page 1 (a paused first crawl going on) drops nothing. Returns "done",
        "repeated" (a page repeated the last, so the walk stopped there), "skipped"
        (type=series not answered), "paused", "gone" (the portal was deleted or switched
        off meanwhile: nothing more is written for it) or "failed".
        """
        categories = self.request(self.catalogue.categories, portal, source)
        if portal not in self.catalogue.portals():
            return "gone"
        if categories is None:
            return "skipped" if source == "series" else "failed"
        self.index.setCategories(portal, categories, source)
        seen = set()
        end = self.walk(portal, source, first, full, start, seen)
        if end in ("failed", "paused", "gone"):
            return end
        # Portals leave the items of categories they flag censored (adult) out of "All": a
        # box asks for each one after the parental PIN. Ask for them one by one too.
        complete = True
        for category in categories:
            id = str(category.get("id"))
            if id in NOT_CATEGORIES or not flag(category.get("censored")):
                continue
            walked = self.walk(portal, source, False, full, 1, seen, category=id)
            if walked in ("paused", "gone"):
                return walked
            if walked == "failed":
                complete = False
                logger.info("On Demand: {} didn't list its censored category {}".format(
                    portal, category.get("title")))
        if full and end == "done" and start == 1 and complete:
            dropped = self.index.keepOnly(portal, seen, source)
            if dropped:
                logger.info("On Demand: {} no longer lists {} items".format(portal, dropped))
        return end

    def walk(self, portal, source, first, full, start, seen, category="*"):
        """Walk one category's pages (`category`, "*" for All) into the index, adding the
        index ids met to `seen`. Returns "done", "repeated", "paused", "gone" or "failed"."""
        page, pages, previous = start, None, None
        while True:
            if not self.catalogue.wanted():
                return "paused"
            if category == "*":
                result = self.request(self.catalogue.page, portal, page, source)
            else:
                result = self.request(self.catalogue.page, portal, page, source, category)
            if portal not in self.catalogue.portals():
                return "gone"
            if result is None:
                return "failed"
            ids = [str(row.get("id")) for row in result["items"]]
            if not ids:
                return "done"
            # A repeat of the last page is a portal ignoring p=: stop there.
            if ids == previous:
                return "repeated"
            if result["pageSize"] and result["total"]:
                pages = -(-result["total"] // result["pageSize"])
            rows = result["items"] if category == "*" else [filed(row, category) for row in result["items"]]
            indexIds = [indexId(id, source) for id in ids]
            seen.update(indexIds)
            known = {} if full else self.index.addedOf(portal, indexIds)
            fresh = [row for id, row in zip(indexIds, rows)
                     if known.get(id) != str(row.get("added") or "")]
            self.index.addItems(portal, rows, source)
            if first:
                self.index.setStatus(portal, "indexing", pagesDone=page, pagesTotal=pages)
            # A Series' added moves when it gains an Episode, so it counts as changed.
            if not full and not fresh:
                return "done"
            if pages is not None and page >= pages:
                return "done"
            page, previous = page + 1, ids

    def fail(self, portal, name, why):
        """A portal never indexed reads failed; one indexed before keeps its last good index
        and reads stale. Either way it is tried again after RETRY_AGE."""
        state = self.index.refreshState(portal)
        stale = state is not None and state["lastRefresh"] is not None
        logger.error("On Demand: couldn't {} {} ({}), retrying in {} s".format(
            "refresh" if stale else "index", name, why, RETRY_AGE))
        self.index.setStatus(portal, "stale" if stale else "failed")
        self.retryAt[portal] = self.clock() + RETRY_AGE


class PortalError(Exception):
    """The portal didn't answer a Season or Episode list, and there is no copy to serve."""


def seriesShape(item):
    """Which of research 01's three Series shapes an indexed Series has:

    - "legacy" (Shape 1): the item's own `series` array of Episode numbers, no Seasons.
    - "ministra" (Shape 2, Infomir 5.x): `movie_id` lists the Seasons, then `movie_id` and
      `season_id` a Season's Episodes, all with DB ids.
    - "xtream" (Shape 3): type=series `movie_id` lists one row per Season, whose `series`
      array holds the Episode positions and whose `cmd` plays any of them.
    """
    if item["id"].startswith(SERIES):
        return "xtream"
    if episodeNumbers(item["raw"].get("series")):
        return "legacy"
    return "ministra"


def xtreamSeasonNumber(row, position):
    """An Xtream Season's number. Its row id isn't unique (XC_VM gives every Season the
    Series id), so read the number from the cmd, the id pattern or the name (research 01)."""
    try:
        return int(json.loads(base64.b64decode(str(row.get("cmd") or ""), validate=True))["season_num"])
    except Exception:
        pass
    id, name = str(row.get("id") or ""), str(row.get("name") or "").strip()
    for pattern, text in ((r"season(\d+)$", id), (r"\d+:(\d+)$", id), (r"season\s*(\d+)", name.lower())):
        found = re.match(pattern, text)
        if found:
            return int(found.group(1))
    return 0 if name.lower() == "specials" else position + 1


def numbered(episodes, season):
    """Episodes known only by number (Shapes 1 and 3): they have no titles, so names are None."""
    return [{"id": str(n), "seasonId": season, "number": n, "name": None, "play": play}
            for n, play in episodes]


class SeriesCache:
    """A Series' Seasons and a Season's Episodes, fetched from the portal when a viewer opens
    them and kept in the index for SERIES_AGE. If the portal fails, the stale copy is served;
    with no copy, PortalError. Every shape answers the same:

        seasons(portal, id)            -> [{id, number, name, episodeCount}] ascending
        episodes(portal, id, seasonId) -> [{id, seasonId, number, name, play}] ascending

    Each returns None for what isn't there (not a Series, or not one of its Seasons). An
    Episode's `play` is what minting its link takes: {"cmd", "series"} for create_link, or
    {"movie_id", "season_id", "episode_id"} for Shape 2's Files step first.

    The catalogue answers `list(portal, params, p, source="vod")` with one page (1-based) of
    a get_ordered_list, {"total", "pageSize", "items"}, or None when the portal fails.
    """

    def __init__(self, index, catalogue, clock=time.time):
        self.index = index
        self.catalogue = catalogue
        self.clock = clock

    def fresh(self, at):
        return at is not None and self.clock() - at < SERIES_AGE

    def seasons(self, portal, id):
        item = self.index.item(portal, id)
        if item is None or item["kind"] != "series":
            return None
        at = self.index.fetchedAt(portal, item["id"])
        if not self.fresh(at):
            try:
                self.index.setSeasons(portal, item["id"], self.fetchSeasons(item), self.clock())
            except PortalError:
                if at is None:
                    raise
                logger.info("On Demand Seasons of {} {}: the portal failed, serving the copy from {}".format(
                    portal, item["id"], at))
        return self.index.seasonList(portal, item["id"])

    def episodes(self, portal, id, seasonId):
        item = self.index.item(portal, id)
        if item is None or item["kind"] != "series":
            return None
        # The Season list the viewer chose from (any age; opening the Series refreshes it).
        if self.index.fetchedAt(portal, item["id"]) is not None:
            seasons = self.index.seasonList(portal, item["id"])
        else:
            seasons = self.seasons(portal, id)
        if seasonId not in [s["id"] for s in seasons]:
            return None
        at = self.index.fetchedAt(portal, item["id"], seasonId)
        if not self.fresh(at):
            try:
                self.index.setEpisodes(portal, item["id"], seasonId, self.fetchEpisodes(item, seasonId),
                                       self.clock())
            except PortalError:
                if at is None:
                    raise
                logger.info("On Demand Episodes of {} {} {}: the portal failed, serving the copy from {}".format(
                    portal, item["id"], seasonId, at))
        return self.index.episodeList(portal, item["id"], seasonId)

    # The portal side, per shape.

    def listAll(self, portal, params, source="vod"):
        """Every row of a get_ordered_list, page by page. Stops on an empty or repeated page
        (Xtream's type=series ignores p), or once `total` rows are in."""
        rows, previous = [], None
        for p in range(1, MAX_LIST_PAGES + 1):
            page = self.catalogue.list(portal, params, p, source)
            if page is None:
                raise PortalError(portal)
            items = page["items"]
            if not items or items == previous:
                break
            rows.extend(items)
            previous = items
            if len(rows) >= page["total"]:
                break
        return rows

    def fetchSeasons(self, item):
        """[(season, episodes or None)] from the portal (Shape 1 needs no request)."""
        raw, shape = item["raw"], seriesShape(item)
        if shape == "legacy":
            numbers = episodeNumbers(raw.get("series"))
            season = {"id": "1", "number": 1, "name": None, "episodeCount": len(numbers)}
            return [(season, numbered([(n, {"cmd": raw.get("cmd"), "series": n}) for n in numbers], "1"))]
        if shape == "xtream":
            seasons = {}
            for position, row in enumerate(self.listAll(item["portal"], {"movie_id": raw["id"]}, "series")):
                n = xtreamSeasonNumber(row, position)
                numbers = episodeNumbers(row.get("series"))
                season = {"id": str(n), "number": n, "name": present(row.get("name")),
                          "episodeCount": len(numbers)}
                seasons[season["id"]] = (season, numbered(
                    [(e, {"cmd": row.get("cmd"), "series": e}) for e in numbers], season["id"]))
            return list(seasons.values())
        return [({"id": str(row["id"]), "number": number(row.get("season_number"), int),
                  "name": present(row.get("season_name")),
                  "episodeCount": number(row.get("season_series"), int)}, None)
                for row in self.listAll(item["portal"], {"movie_id": raw["id"]})
                if row.get("id") not in (None, "")]

    def fetchEpisodes(self, item, seasonId):
        raw = item["raw"]
        if seriesShape(item) != "ministra":
            # Their Episodes come with the Season rows.
            return next((episodes for season, episodes in self.fetchSeasons(item) if season["id"] == seasonId), [])
        rows = self.listAll(item["portal"], {"movie_id": raw["id"], "season_id": seasonId})
        return [{"id": str(row["id"]), "seasonId": seasonId, "number": number(row.get("series_number"), int),
                 "name": present(row.get("series_name")),
                 "play": {"movie_id": str(raw["id"]), "season_id": seasonId, "episode_id": str(row["id"])}}
                for row in rows if row.get("id") not in (None, "")]


def progressOf(position, duration, watched, updated):
    """The `progress` field of a Movie or an Episode."""
    return {"positionSec": position, "durationSec": duration, "watched": bool(watched), "updatedAt": updated}


def upNextOf(season, seasonNumber, episode, episodeNumber, name, position, duration):
    """The `upNext` field of a Series."""
    return {"seasonId": season, "seasonNumber": seasonNumber, "episodeId": episode,
            "episodeNumber": episodeNumber, "name": name, "positionSec": position, "durationSec": duration}


# Up next with its Episode's Resume point: format with the leading columns and any join.
UP_NEXT = ("SELECT {} u.season, u.season_number, u.episode, u.episode_number, u.episode_name, v.position, "
           "v.duration, u.updated FROM progress.up_next u {} LEFT JOIN progress.viewed v ON "
           "v.account = u.account AND v.portal = u.portal AND v.item = u.series AND v.season = u.season "
           "AND v.episode = u.episode WHERE u.account = ? AND ")


class Progress:
    """Each Account's Resume points, Watched markers and Up next (ADR 0006), kept in the
    durable progress file the Index attaches. Accounts are keyed by username; an item key is
    (portal, id) for a Movie or (portal, series id, Season id, Episode id) for an Episode.

    Writes take a player's report or a hand mark, and return False for an unknown Episode:

        report(account, key, positionSec, durationSec=None)
        mark(account, key, watched)

    dismiss(account, portal, item) takes a title off Continue watching, clear(account, portal,
    item) forgets a title's Watch history and forgetAccount(account) all of it.

    - A Resume point needs RESUME_MIN seconds. Reaching WATCHED_SHARE of the reported
      duration marks the item Watched and clears it; with no duration, never.
    - Watched sticks: rewatching keeps it and records a new Resume point. Marking unwatched
      clears the Resume point too.
    - Up next, one per (Account, Series): the Episode touched last, or the one after it once
      it becomes Watched (the next in its Season, else the first of the next Season), worked
      out now from the Seasons and Episodes the SeriesCache keeps, fetching the next Season
      once if it isn't there. None after the last Episode.

    Reads never ask the portal. Rows of hidden, vanished or switched-off items are kept and
    only skipped where they don't join, so they come back with the item. Callers check the
    viewer may see the item, and that a Movie key is a Movie and an Episode's a Series.
    """

    def __init__(self, index, series, clock=time.time):
        self.index = index
        self.series = series
        self.clock = clock
        self.pruned = None

    # Writes.

    def report(self, account, key, positionSec, durationSec=None):
        if durationSec and positionSec >= WATCHED_SHARE * durationSec:
            watched, position = True, None
        else:
            watched, position = None, int(positionSec) if positionSec >= RESUME_MIN else None
        duration = int(durationSec) if durationSec else None
        return self.write(account, key, position, watched, lambda old: duration)

    def mark(self, account, key, watched):
        return self.write(account, key, None, bool(watched), lambda old: old)

    def write(self, account, key, position, watched, duration):
        """Store one item's new state. `watched` None keeps the flag; `duration(old)` gives
        the duration to store from the stored one."""
        episode = len(key) == 4
        label = self.episode(*key) if episode else (None, None)
        if label is None:
            return False
        season, found = label
        portal, item, seasonId, episodeId = key if episode else (key[0], key[1], "", "")
        now = int(self.clock())
        self.maybePrune(now)
        where = (account, portal, item, seasonId, episodeId)
        with self.index.transaction() as db:
            old = db.execute("SELECT duration, watched FROM progress.viewed WHERE account = ? AND portal = ? "
                             "AND item = ? AND season = ? AND episode = ?", where).fetchone()
            if watched is None:
                watched = bool(old and old[1])
            if position is None and not watched:
                db.execute("DELETE FROM progress.viewed WHERE account = ? AND portal = ? AND item = ? "
                           "AND season = ? AND episode = ?", where)
            else:
                db.execute("INSERT OR REPLACE INTO progress.viewed VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", (
                    *where, position, duration(old[0] if old else None), int(watched), now,
                    season and season["number"], found and found["number"], found and found["name"]))
        if episode:
            upNext = (season, found)
            if watched and position is None:
                try:
                    upNext = self.following(portal, item, seasonId, episodeId)
                except PortalError:
                    logger.info("On Demand Up next of {} {}: the portal didn't send the next Season, "
                                "keeping this Episode".format(portal, item))
            self.setUpNext(account, portal, item, upNext, now)
        return True

    def episode(self, portal, series, seasonId, episodeId):
        """(season, episode) of a Series' Episode, or None if it has no such Episode. The
        stored lists answer when they know it (any age: they minted the link); otherwise the
        SeriesCache, which may ask the portal (PortalError)."""
        def find(rows, id):
            return next((row for row in rows if row["id"] == id), None)

        season = find(self.index.seasonList(portal, series), seasonId) or find(
            self.series.seasons(portal, series) or [], seasonId)
        if season is None:
            return None
        found = find(self.index.episodeList(portal, series, seasonId), episodeId) or find(
            self.series.episodes(portal, series, seasonId) or [], episodeId)
        return None if found is None else (season, found)

    def following(self, portal, series, seasonId, episodeId):
        """(season, episode) after this Episode, or None after the last one."""
        seasons = self.index.seasonList(portal, series)
        ids = [s["id"] for s in seasons]
        episodes = self.index.episodeList(portal, series, seasonId)
        at = [e["id"] for e in episodes].index(episodeId)
        if at + 1 < len(episodes):
            return seasons[ids.index(seasonId)], episodes[at + 1]
        for season in seasons[ids.index(seasonId) + 1:]:
            if self.index.fetchedAt(portal, series, season["id"]) is not None:
                episodes = self.index.episodeList(portal, series, season["id"])
            else:
                episodes = self.series.episodes(portal, series, season["id"]) or []
            if episodes:
                return season, episodes[0]
        return None

    def setUpNext(self, account, portal, series, upNext, now):
        with self.index.transaction() as db:
            db.execute("DELETE FROM progress.up_next WHERE account = ? AND portal = ? AND series = ?",
                       (account, portal, series))
            if upNext is not None:
                season, episode = upNext
                db.execute("INSERT INTO progress.up_next VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", (
                    account, portal, series, season["id"], episode["id"], season["number"], episode["number"],
                    episode["name"], now))

    def dismiss(self, account, portal, item):
        """Take a Movie or Series off `account`'s Continue watching: a Movie's Resume point
        goes (Watched stays), a Series' Up next goes (its Episodes keep theirs). Playing it
        again brings it back."""
        where = (account, portal, item)
        with self.index.transaction() as db:
            db.execute("DELETE FROM progress.viewed WHERE account = ? AND portal = ? AND item = ? "
                       "AND season = '' AND watched = 0", where)
            db.execute("UPDATE progress.viewed SET position = NULL WHERE account = ? AND portal = ? "
                       "AND item = ? AND season = ''", where)
            db.execute("DELETE FROM progress.up_next WHERE account = ? AND portal = ? AND series = ?", where)

    def clear(self, account, portal, item):
        """Forget `account`'s Watch history of a Movie (its Resume point and Watched) or of a
        Series (every Episode's, and its Up next)."""
        where = (account, portal, item)
        with self.index.transaction() as db:
            db.execute("DELETE FROM progress.viewed WHERE account = ? AND portal = ? AND item = ?", where)
            db.execute("DELETE FROM progress.up_next WHERE account = ? AND portal = ? AND series = ?", where)

    # Lifecycle.

    def maybePrune(self, now):
        if self.pruned is None or now - self.pruned >= PRUNE_EVERY:
            self.prune()

    def prune(self):
        """Drop Resume points (and Up next) untouched for RESUME_AGE, and each Account's
        oldest Watched markers past WATCHED_MAX."""
        now = int(self.clock())
        self.pruned = now
        old = now - RESUME_AGE
        with self.index.transaction() as db:
            db.execute("DELETE FROM progress.viewed WHERE updated < ? AND watched = 0", (old,))
            db.execute("UPDATE progress.viewed SET position = NULL WHERE updated < ? AND position IS NOT NULL",
                       (old,))
            db.execute("DELETE FROM progress.up_next WHERE updated < ?", (old,))
            db.execute(
                "DELETE FROM progress.viewed WHERE rowid IN (SELECT rowid FROM (SELECT rowid, row_number() "
                "OVER (PARTITION BY account ORDER BY updated DESC, rowid DESC) AS n FROM progress.viewed "
                "WHERE watched = 1) WHERE n > ?)", (WATCHED_MAX,))

    def forgetAccount(self, account):
        """Delete an Account's rows, so re-creating the username starts clean."""
        self.forget("account", account)

    def forgetPortal(self, portal):
        self.forget("portal", portal)

    def forget(self, column, value):
        with self.index.transaction() as db:
            for table in ("viewed", "up_next"):
                db.execute("DELETE FROM progress.{} WHERE {} = ?".format(table, column), (value,))

    # Reads.

    def movies(self, account, keys):
        """{(portal, id): progress} of those of these Movies with any."""
        found = {}
        for portal, ids in byPortal(keys).items():
            with self.index.lock:
                rows = self.index.db.execute(
                    "SELECT item, position, duration, watched, updated FROM progress.viewed WHERE account = ? "
                    "AND portal = ? AND season = '' AND item IN ({})".format(",".join("?" * len(ids))),
                    [account, portal, *ids]).fetchall()
            for item, *state in rows:
                found[(portal, item)] = progressOf(*state)
        return found

    def episodes(self, account, portal, series, seasonId):
        """{Episode id: progress} of a Season's Episodes with any."""
        with self.index.lock:
            rows = self.index.db.execute(
                "SELECT episode, position, duration, watched, updated FROM progress.viewed WHERE account = ? "
                "AND portal = ? AND item = ? AND season = ? AND episode != ''",
                (account, portal, series, seasonId)).fetchall()
        return {episode: progressOf(*state) for episode, *state in rows}

    def upNext(self, account, keys):
        """{(portal, series id): upNext} of those of these Series with one."""
        found = {}
        for portal, ids in byPortal(keys).items():
            with self.index.lock:
                rows = self.index.db.execute(
                    UP_NEXT.format("u.series,", "") + "u.portal = ? AND u.series IN ({})".format(
                        ",".join("?" * len(ids))), [account, portal, *ids]).fetchall()
            for series, *state, updated in rows:
                found[(portal, series)] = upNextOf(*state)
        return found

    def continueWatching(self, account, portals, visible=Filter(), limit=CONTINUE_MAX):
        """What `account` is in the middle of, most recently played first, at most `limit`:
        list items of the Movies with a Resume point (plus `progress`) and of the Series with
        an Up next (plus `upNext`). Items not in these portals' index, or that `visible` (a
        Filter) removes, are skipped."""
        portals = list(portals)
        if not portals:
            return []
        columns = "i.portal, i.id, i.kind, i.name, i.year, i.rating, i.added, i.json,"
        inPortals = "i.portal IN ({})".format(",".join("?" * len(portals)))
        moviesWhere, moviesArgs = visibleWhere(
            ["v.account = ?", "v.season = ''", "v.position IS NOT NULL", "i.kind = 'movie'", inPortals],
            [account, *portals], visible)
        seriesWhere, seriesArgs = visibleWhere([inPortals], portals, visible)
        with self.index.lock:
            movies = self.index.db.execute(
                "SELECT {} v.position, v.duration, v.watched, v.updated FROM progress.viewed v JOIN items i "
                "ON i.portal = v.portal AND i.id = v.item WHERE {} ORDER BY v.updated DESC LIMIT ?".format(
                    columns, moviesWhere), moviesArgs + [limit]).fetchall()
            series = self.index.db.execute(
                UP_NEXT.format(columns, "JOIN items i ON i.portal = u.portal AND i.id = u.series")
                + seriesWhere + " ORDER BY u.updated DESC LIMIT ?", [account] + seriesArgs + [limit]).fetchall()
        entries = []
        for row in movies:
            item = listItem(*row[:7], json.loads(row[7]))
            item["progress"] = progressOf(*row[8:])
            entries.append((row[-1], item))
        for row in series:
            item = listItem(*row[:7], json.loads(row[7]))
            item["upNext"] = upNextOf(*row[8:-1])
            entries.append((row[-1], item))
        entries.sort(key=lambda entry: entry[0], reverse=True)
        return [item for _, item in entries[:limit]]


def byPortal(keys):
    """[(portal, id)] as {portal: [id]}."""
    grouped = {}
    for portal, id in keys:
        grouped.setdefault(portal, []).append(str(id))
    return grouped
