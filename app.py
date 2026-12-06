import flask
import stb
import accounts
import availability
import plex
import jellyfin
import guide
import tvmaze
import logos
import recordings
import ondemand
import ondemandsession
import downloads
import changelog
import version
import collections
import os
import shutil
import json
import subprocess
import uuid
import logging
import re
import queue
import threading
import time
import requests
from urllib.parse import urljoin, urlparse
import xml.etree.cElementTree as ET
from flask import (
    Flask,
    g,
    render_template,
    redirect,
    request,
    Response,
    make_response,
    flash,
)
from datetime import datetime, timezone
from functools import wraps
import secrets
import waitress

app = Flask(__name__)
app.secret_key = secrets.token_urlsafe(32)

logger = logging.getLogger("STB-Proxy")
logger.setLevel(logging.INFO)
logFormat = logging.Formatter("%(asctime)s [%(levelname)s] %(message)s")
fileHandler = logging.FileHandler("STB-Proxy.log")
fileHandler.setFormatter(logFormat)
logger.addHandler(fileHandler)
consoleFormat = logging.Formatter("[%(levelname)s] %(message)s")
consoleHandler = logging.StreamHandler()
consoleHandler.setFormatter(consoleFormat)
logger.addHandler(consoleHandler)

basePath = os.path.abspath(os.getcwd())

if os.getenv("HOST"):
    host = os.getenv("HOST")
else:
    host = "localhost:8001"

if os.getenv("CONFIG"):
    configFile = os.getenv("CONFIG")
else:
    configFile = os.path.join(basePath, "config.json")

occupied = {}
# The browser preview each tile is watching, by (viewer id, tile id), so a new channel in
# that tile can stop it at once instead of waiting for its connection to close. The preview
# player is tile "player"; Multiview's tiles are "t0" to "t8".
previews = {}
config = {}

d_ffmpegcmd = "ffmpeg -re -http_proxy <proxy> -timeout <timeout> -i <url> -map 0 -codec copy -f mpegts pipe:"

defaultSettings = {
    "stream method": "ffmpeg",
    "ffmpeg command": "ffmpeg -re -http_proxy <proxy> -timeout <timeout> -i <url> -map 0 -codec copy -f mpegts pipe:",
    "ffmpeg timeout": "5",
    "test streams": "true",
    "try all macs": "false",
    "use channel genres": "true",
    "use channel numbers": "true",
    "sort playlist by channel genre": "false",
    "sort playlist by channel number": "false",
    "sort playlist by channel name": "false",
    "enable security": "false",
    "username": "admin",
    "password": "12345",
    "enable hdhr": "false",
    "hdhr name": "STB-Proxy",
    "hdhr id": str(uuid.uuid4().hex),
    "hdhr tuners": "",  # blank: as many as the portals allow; a number caps that
    "plex url": "",
    "plex token": "",
    "api token": "",
    "jellyfin url": "",
    "jellyfin api key": "",
    "recordings folder": "",
    "downloads movies folder": "",
    "downloads tv folder": "",
    "downloads adult movies folder": "",
    "downloads adult tv folder": "",
    # Episode numbers, titles, "New" and show art for the Guide, from TVmaze's schedules.
    "tvmaze": "true",
    "tvmaze countries": "US,CA",
}

defaultPortal = {
    "enabled": "true",
    "name": "",
    "url": "",
    "macs": {},
    "streams per mac": "1",
    "proxy": "",
    "enabled channels": [],
    "custom channel names": {},
    "custom channel numbers": {},
    "custom genres": {},
    "custom epg ids": {},
    "fallback channels": {},
    "custom logos": {},
    "logos": "portal",
    "channel blocks": {},
    "dead channels": [],
    "favourite channels": [],
}


configLock = threading.Lock()


def writeConfig(data):
    """Write to a temporary file and swap it in, so a crash mid-write leaves the old config intact."""
    with configLock:
        tmp = configFile + ".tmp"
        with open(tmp, "w") as f:
            json.dump(data, f, indent=4)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp, configFile)


def defaultEpgId(portal, channelId):
    # Short on purpose: Plex takes its whole channel map in one URL of at most 32 KB, and
    # each channel's id appears in it twice. Six characters of the portal id keep it unique.
    return "{}.{}".format(portal[:6], channelId)


def previewLink(portal, channelId):
    # Relative, so the browser plays it from whatever address it's using: the LAN, or a
    # reverse proxy (with its login and HTTPS). Plex and players get full links built from HOST.
    return "/play/{}/{}?web=true".format(portal, channelId)


def loadConfig():
    if os.path.exists(configFile):
        try:
            with open(configFile) as f:
                data = json.load(f)
        except (OSError, ValueError) as e:
            # Never replace a config we can't read: it holds every portal and edit.
            logger.critical(
                "Can't read config {} ({}). Not starting, so it isn't overwritten. "
                "Fix or restore it, then restart.".format(configFile, e)
            )
            raise SystemExit(1)
    else:
        logger.warning("No existing config found. Creating a new one")
        data = {}

    data.setdefault("portals", {})
    data.setdefault("settings", {})
    data.setdefault("blocks", {})
    data.setdefault("saved filters", {})
    if not isinstance(data.get("block favourites"), dict):
        data["block favourites"] = {}
    if not isinstance(data.get("hidden blocks"), list):
        data["hidden blocks"] = []
    if not isinstance(data.get("default blocks"), list):
        data["default blocks"] = []
    else:
        data["default blocks"] = [name for name in data["default blocks"] if isinstance(name, str)]
    # Keyed by merged, normalised name, like the categories viewers see (ADR 0004).
    hiddenOnDemand = data.get("hidden on demand categories")
    hiddenOnDemand = hiddenOnDemand if isinstance(hiddenOnDemand, list) else []
    data["hidden on demand categories"] = list(dict.fromkeys(
        ondemand.normalisedName(name) for name in hiddenOnDemand if isinstance(name, str) and name.strip()))
    if not isinstance(data.get("block order"), list):
        data["block order"] = []
    else:
        data["block order"] = [name for name in data["block order"] if isinstance(name, str)]
    data["accounts"] = accounts.normaliseAccounts(data.get("accounts"))

    settings = data["settings"]
    settingsOut = {}

    for setting, default in defaultSettings.items():
        value = settings.get(setting)
        if not value or type(default) != type(value):
            value = default
        settingsOut[setting] = value

    if not settingsOut["api token"]:
        settingsOut["api token"] = secrets.token_urlsafe(24)
    data["settings"] = settingsOut

    portals = data["portals"]
    portalsOut = {}

    for portal in portals:
        portalsOut[portal] = {}
        for setting, default in defaultPortal.items():
            value = portals[portal].get(setting)
            if not value or type(default) != type(value):
                value = default
            portalsOut[portal][setting] = value
        portalsOut[portal]["channel blocks"] = availability.normaliseChannelBlocks(
            portalsOut[portal]["channel blocks"]
        )
        if portalsOut[portal]["logos"] not in LOGO_SOURCES:
            portalsOut[portal]["logos"] = defaultPortal["logos"]
        if "logos" not in portals[portal] and settings.get("match logos") == "false":
            # Looking logos up used to be one switch in Settings, for every portal.
            portalsOut[portal]["logos"] = "portal only"

    data["portals"] = portalsOut

    writeConfig(data)

    return data


def getPortals():
    return config["portals"]


def savePortals(portals):
    config["portals"] = portals
    writeConfig(config)


def getSettings():
    return config["settings"]


def saveSettings(settings):
    config["settings"] = settings
    writeConfig(config)


def getSavedFilters():
    return config.setdefault("saved filters", {})


def saveSavedFilters(saved):
    config["saved filters"] = saved
    writeConfig(config)


def getBlocks():
    return config["blocks"]


def saveBlocks(blocks):
    config["blocks"] = blocks
    names = availability.blockNames(getPortals())
    config["hidden blocks"] = [name for name in getHiddenBlocks() if name in names]
    config["default blocks"] = [name for name in getDefaultBlocks() if name in names]
    config["block order"] = [name for name in getBlockOrder() if name in names]
    config["block favourites"] = pruneBlockFavourites(getPortals(), getBlockFavourites())
    accounts.pruneBlocks(getAccounts(), names)
    writeConfig(config)


def getBlockOrder():
    """The operator's block order: names first in this list, then the rest alphabetically."""
    return config.setdefault("block order", [])


def saveBlockOrder(order):
    config["block order"] = order
    writeConfig(config)


def orderedBlockNames():
    """Every block name in the operator's order, then any new ones alphabetically."""
    return availability.orderedNames(availability.blockNames(getPortals()), getBlockOrder())


def getDefaultBlocks():
    """Block names scoping requests that resolve to neither Operator nor Account (off when empty)."""
    return config.setdefault("default blocks", [])


def saveDefaultBlocks(names):
    config["default blocks"] = names
    writeConfig(config)


def getAccounts():
    """Viewer accounts: {"username", "hash", "blocks", "enabled"} records (see accounts.py)."""
    return config["accounts"]


def saveAccounts(records):
    config["accounts"] = records
    writeConfig(config)


def getBlockFavourites():
    """Favourites within a block, apart from the overall favourites: {block: {portal: [channelId]}}."""
    return config.setdefault("block favourites", {})


def pruneBlockFavourites(portals, favourites):
    """Only channels still in the block (and blocks that still have some)."""
    pruned = {}
    for block, byPortal in favourites.items():
        for portal, channelIds in byPortal.items():
            channelBlocks = portals.get(portal, {}).get("channel blocks", {})
            kept = [c for c in channelIds if block in channelBlocks.get(c, [])]
            if kept:
                pruned.setdefault(block, {})[portal] = kept
    return pruned


def blockFavouritesOf(portal, channelId):
    """The blocks a channel is a favourite in, by name."""
    return sorted(b for b, byPortal in getBlockFavourites().items() if channelId in byPortal.get(portal, []))


# The recorder, made on first use so tests can load the app against their own config.
recorder = None
recorderLock = threading.Lock()


def recordingUrl(portal, channelId, id):
    # A recording reads from /play like Plex does, so it shares streams and tuners.
    return "http://127.0.0.1:8001/play/{}/{}?recording={}".format(portal, channelId, id)


def getRecorder():
    global recorder
    with recorderLock:
        if recorder is None:
            store = recordings.RecordingStore(
                os.path.join(os.path.dirname(os.path.abspath(configFile)), "recordings.json"), logger)
            recorder = recordings.Recorder(
                store, lambda: getSettings().get("recordings folder", "").strip(), recordingUrl, logger)
        return recorder


def plexLineup(portal, blocks=None):
    """The channels of a portal that go to Plex and Jellyfin (not those only in STB-Proxy-only blocks)."""
    return availability.lineupChannels(portal, getBlocks() if blocks is None else blocks, viewerHidden())


def getHiddenBlocks():
    """Blocks left out of the API, so integrations such as Home Assistant don't see them."""
    return config.setdefault("hidden blocks", [])


def viewerHidden():
    """Which hidden blocks to leave out of this request's lineup.

    A hidden ("STB-Proxy only") block is kept out of anonymous and operator requests
    (so Plex, Jellyfin and the API never see it), but an Account assigned to it does
    see it. Admin and background callers have no Account on flask.g, so they get the
    full hidden list as before.
    """
    if flask.has_request_context() and getattr(g, "account", None) is not None:
        return []
    return getHiddenBlocks()


def resolveViewer():
    """Who the request's Basic credentials are, parked on flask.g.

    ("operator", None) for the operator login, ("account", record) for a matching,
    enabled Account whose password verifies, else (None, None). Security does not gate
    this: it gates rejection, not scoping (see ADR 0001 and the feed decorators).
    """
    auth = request.authorization
    settings = getSettings()
    viewer, account = None, None
    if auth and auth.username == settings["username"] and auth.password == settings["password"]:
        viewer = "operator"
    elif auth:
        candidate = accounts.findAccount(getAccounts(), auth.username)
        if candidate and candidate["enabled"] and accounts.verifyPassword(auth.password, candidate["hash"]):
            viewer, account = "account", candidate
    g.viewer = viewer
    g.account = account
    return viewer, account


def viewerLabel():
    """Who is making this request, for the active-streams list: the Account's username,
    "operator", or None (anonymous, shown by IP). Requires resolveViewer() to have run."""
    account = getattr(g, "account", None)
    if account:
        return account["username"]
    if getattr(g, "viewer", None) == "operator":
        return "operator"
    return None


def viewerBlocks():
    """The block dict to scope a request with: the account's assigned blocks with their
    global on/off state, the configured default blocks for an anonymous request, or None
    for the full lineup (operator / no request context).

    None reproduces today's full lineup exactly; offering only the account's assigned,
    globally-on blocks makes plexLineup yield public channels union those blocks. An
    anonymous request takes the same shape using the configured default blocks.
    """
    if not flask.has_request_context():
        return None
    account = getattr(g, "account", None)
    if account is not None:
        return {name: getBlocks().get(name, "false") for name in account["blocks"]}
    if getattr(g, "viewer", None) is None:
        defaultBlocks = getDefaultBlocks()
        if defaultBlocks:
            return {name: getBlocks().get(name, "false") for name in defaultBlocks}
    return None


def getHiddenOnDemand():
    """The merged names of the On Demand categories no viewer sees (ADR 0004)."""
    return config.setdefault("hidden on demand categories", [])


OnDemandViewer = collections.namedtuple("OnDemandViewer", "account filter")


def viewerOnDemand():
    """Who this request may use On Demand as, else None (ADR 0004): an OnDemandViewer of
    the Account and its effective ondemand.Filter (the hidden categories, plus adult
    content unless its "adult on demand" switch is on).

    Only an enabled Account with its "on demand" switch on. Anonymous requests and the
    operator login (which Plex and Jellyfin use) never get On Demand. Requires
    resolveViewer() to have run.
    """
    account = getattr(g, "account", None) if flask.has_request_context() else None
    if account is not None and account["enabled"] and account.get("on demand") is True:
        return OnDemandViewer(account, ondemand.Filter(
            hidden=getHiddenOnDemand(), adult=account.get("adult on demand") is True))
    return None


def authorise(f):
    """The operator/admin gate: security off, or the operator login. Accounts are viewers
    only, so presenting account credentials here is rejected with the usual challenge."""
    @wraps(f)
    def decorated(*args, **kwargs):
        viewer, _ = resolveViewer()
        settings = getSettings()
        if settings["enable security"] == "false" or viewer == "operator":
            return f(*args, **kwargs)

        return make_response(
            "Could not verify your login!",
            401,
            {"WWW-Authenticate": 'Basic realm="Login Required"'},
        )

    return decorated


def feedAuthorise(f):
    """The feed gate: the operator, a resolved Account, or anonymous when security is off.
    A resolved Account is parked on flask.g by resolveViewer so the route can scope to it."""
    @wraps(f)
    def decorated(*args, **kwargs):
        viewer, _ = resolveViewer()
        settings = getSettings()
        if viewer or settings["enable security"] == "false":
            return f(*args, **kwargs)

        return make_response(
            "Could not verify your login!",
            401,
            {"WWW-Authenticate": 'Basic realm="Login Required"'},
        )

    return decorated


def moveMac(portalId, mac):
    portals = getPortals()
    macs = portals[portalId]["macs"]
    x = macs[mac]
    del macs[mac]
    macs[mac] = x
    portals[portalId]["macs"] = macs
    savePortals(portals)


@app.route("/", methods=["GET"])
@authorise
def home():
    return redirect("/portals", code=302)


@app.route("/portals", methods=["GET"])
@authorise
def portals():
    devices = {mac: deviceForForm(details) for mac, details in stb.loadDevices().items()}
    with logoRefreshesLock:
        refreshes = dict(logoRefreshes)
    return render_template("portals.html", portals=getPortals(), devices=devices,
                           logoSources=LOGO_SOURCES, logoRefreshes=refreshes)


# The device details asked for in the portal form, and where each goes in devices.json.
DEVICE_FIELDS = {
    "model": ("profile", "stb_type"),
    "serial": ("profile", "sn"),
    "device id": ("profile", "device_id"),
    "device id2": ("profile", "device_id2"),
    "signature": ("profile", "signature"),
    "timezone": ("cookies", "timezone"),
}


def modelHeader(model):
    return "Model: {}; Link: Ethernet".format(model)


def deviceFromForm(form):
    """The devices.json entry described by the portal form, or (None, why not)."""
    extra = form.get("device extra", "").strip()
    try:
        details = json.loads(extra) if extra else {}
    except ValueError as e:
        return None, "Device lock: the Advanced box isn't valid JSON ({})".format(e)
    if not isinstance(details, dict) or not all(
        isinstance(details.get(section, {}), dict) for section in ("cookies", "headers", "handshake", "profile")
    ):
        return None, 'Device lock: the Advanced box should look like {"headers": {...}, "profile": {...}}'
    for field, (section, key) in DEVICE_FIELDS.items():
        value = form.get("device " + field, "").strip()
        if value:
            details.setdefault(section, {})[key] = value
    model = details.get("profile", {}).get("stb_type")
    if model:
        # What a MAG box sends; portals that check the model often check this too.
        details.setdefault("headers", {}).setdefault("X-User-Agent", modelHeader(model))
    if not details:
        return None, "Device lock is on, but no device details were filled in"
    return details, None


def deviceForForm(details):
    """Split a devices.json entry into the form's fields and the rest (for Advanced)."""
    details = json.loads(json.dumps(details))
    fields = {}
    for field, (section, key) in DEVICE_FIELDS.items():
        value = details.get(section, {}).pop(key, None)
        if value is not None:
            fields[field] = value
    headers = details.get("headers", {})
    if "model" in fields and headers.get("X-User-Agent") == modelHeader(fields["model"]):
        del headers["X-User-Agent"]  # filled in from the model again on save
    extra = {k: v for k, v in details.items() if v != {}}
    return {"fields": fields, "extra": extra}


def applyDeviceForm(form, macs):
    """Save or clear the device details sent with a portal, before its MACs are tested.

    "device state" is "on", "off", or "keep" (the form couldn't show them: leave as is).
    Returns an error message, or None.
    """
    state = form.get("device state", "keep")
    if state == "off":
        for mac in macs:
            stb.removeDevice(mac)
    elif state == "on":
        details, error = deviceFromForm(form)
        if error:
            return error
        for mac in macs:
            stb.saveDevice(mac, details)
    return None


def formMacs(form):
    macs = []
    for mac in form["macs"].split(","):
        mac = mac.strip()
        if mac and mac not in macs:
            macs.append(mac)
    return macs


def duplicateName(name, portals):
    """A free name for a copy: "Name (copy)", then "Name (copy 2)" and so on."""
    taken = {portal["name"] for portal in portals.values()}
    candidate = "{} (copy)".format(name)
    n = 2
    while candidate in taken:
        candidate = "{} (copy {})".format(name, n)
        n += 1
    return candidate


def locatePortal(name, url, macs, proxy):
    """Find the portal's API address from whatever was typed, saying what happened."""
    scheme = url.strip().split("://", 1)[0] if "://" in url else "http"
    if scheme.lower() not in ("http", "https"):
        message = "Portal({})'s address starts with {}://. It should start with http:// or https://.".format(name, scheme)
        logger.error(message)
        flash(message, "danger")
        return None
    found, tried = stb.findPortal(url, macs, proxy)
    if not found:
        message = (
            "Couldn't log in to Portal({}) at any of: {}. Check the address and MACs. "
            "If the portal only accepts your MAC from one box, turn on Device lock.".format(name, ", ".join(tried))
        )
        logger.error(message)
        flash(message, "danger")
    elif found != url.strip():
        flash("Found Portal({}) at {}".format(name, found), "info")
    return found


def testMac(name, url, mac, proxy, deviceLocked):
    """The MAC's expiry if the portal accepts it, flashing the result either way."""
    token = stb.getToken(url, mac, proxy)
    if token:
        stb.getProfile(url, mac, token, proxy)
        expiry = stb.getExpires(url, mac, token, proxy)
        if expiry:
            logger.info("Successfully tested MAC({}) for Portal({})".format(mac, name))
            flash("Successfully tested MAC({}) for Portal({})".format(mac, name), "success")
            return expiry
    message = "Portal({}) at {} refused MAC({}).".format(name, url, mac)
    if not deviceLocked:
        message += " If the portal only accepts this MAC from one box, turn on Device lock and add that box's details."
    else:
        message += " Check the device details: some portals check more than the main fields (see Advanced)."
    logger.error(message)
    flash(message, "danger")


@app.route("/portal/add", methods=["POST"])
@authorise
def portalsAdd():
    id = uuid.uuid4().hex
    enabled = "true"
    name = request.form["name"]
    url = request.form["url"]
    macs = formMacs(request.form)
    streamsPerMac = request.form["streams per mac"]
    proxy = request.form["proxy"]
    logoSource = request.form.get("logos")
    if logoSource not in LOGO_SOURCES:
        logoSource = defaultPortal["logos"]

    error = applyDeviceForm(request.form, macs)
    if error:
        flash(error, "danger")
        return redirect("/portals", code=302)

    url = locatePortal(name, url, macs, proxy)
    if not url:
        return redirect("/portals", code=302)

    deviceLocked = request.form.get("device state") == "on"
    macsd = {}
    for mac in macs:
        expiry = testMac(name, url, mac, proxy, deviceLocked)
        if expiry:
            macsd[mac] = expiry

    if len(macsd) > 0:
        portal = {
            "enabled": enabled,
            "name": name,
            "url": url,
            "macs": macsd,
            "streams per mac": streamsPerMac,
            "proxy": proxy,
            "logos": logoSource,
        }

        for setting, default in defaultPortal.items():
            if not portal.get(setting):
                portal[setting] = default

        portals = getPortals()
        portals[id] = portal
        savePortals(portals)
        logger.info("Portal({}) added!".format(portal["name"]))
        flash("Portal({}) added!".format(name), "success")
        startOnDemand()  # index its On Demand now, not at the next refresh

    else:
        logger.error("None of the MACs tested OK for Portal({}). Not added".format(name))

    return redirect("/portals", code=302)


@app.route("/portal/update", methods=["POST"])
@authorise
def portalUpdate():
    id = request.form["id"]
    enabled = request.form.get("enabled", "false")
    name = request.form["name"]
    url = request.form["url"]
    newmacs = formMacs(request.form)
    streamsPerMac = request.form["streams per mac"]
    proxy = request.form["proxy"]
    retest = request.form.get("retest", None)

    error = applyDeviceForm(request.form, newmacs)
    if error:
        flash(error, "danger")
        return redirect("/portals", code=302)

    portals = getPortals()
    logoSource = request.form.get("logos")
    if logoSource not in LOGO_SOURCES:
        logoSource = portals[id].get("logos", defaultPortal["logos"])
    if url.strip() != portals[id]["url"] or retest:
        url = locatePortal(name, url, newmacs, proxy)
        if not url:
            return redirect("/portals", code=302)

    deviceLocked = request.form.get("device state") == "on" or any(stb.device(mac) for mac in newmacs)
    oldmacs = portals[id]["macs"]
    macsout = {}

    for mac in newmacs:
        if retest or mac not in oldmacs.keys():
            expiry = testMac(name, url, mac, proxy, deviceLocked)
            if expiry:
                macsout[mac] = expiry
        else:
            macsout[mac] = oldmacs[mac]

    if len(macsout) > 0:
        portals[id]["enabled"] = enabled
        portals[id]["name"] = name
        portals[id]["url"] = url
        portals[id]["macs"] = macsout
        portals[id]["streams per mac"] = streamsPerMac
        portals[id]["proxy"] = proxy
        logosChanged = logoSource != portals[id].get("logos")
        portals[id]["logos"] = logoSource
        savePortals(portals)
        logger.info("Portal({}) updated!".format(name))
        flash("Portal({}) updated!".format(name), "success")
        if enabled == "true":
            startOnDemand()  # a portal switched on (again) is indexed now if it's due
        if logosChanged:
            portalLogos.pop(id, None)
            if looksUpLogos(portals[id]):
                currentLogoIndex()  # may not have been needed before
            threading.Thread(target=syncPlex, daemon=True).start()  # so Plex and Jellyfin show them

    else:
        logger.error("None of the MACs tested OK for Portal({}). Not updated".format(name))

    return redirect("/portals", code=302)


@app.route("/portal/remove", methods=["POST"])
@authorise
def portalRemove():
    id = request.form["deleteId"]
    portals = getPortals()
    name = portals[id]["name"]
    del portals[id]
    savePortals(portals)
    purgeOnDemandPortal(id)
    logger.info("Portal ({}) removed!".format(name))
    flash("Portal ({}) removed!".format(name), "success")
    return redirect("/portals", code=302)


# A portal's settings for its own channels, by the portal's channel IDs. They mean the same
# channels only on the same provider, so a copy for another subscription starts without them.
CHANNEL_SETTINGS = (
    "enabled channels",
    "custom channel names",
    "custom channel numbers",
    "custom genres",
    "custom epg ids",
    "fallback channels",
    "custom logos",
    "channel blocks",
    "dead channels",
    "favourite channels",
)


@app.route("/portal/duplicate", methods=["POST"])
@authorise
def portalDuplicate():
    """Copy a portal, switched off, so it has to be turned on deliberately.

    "channels" is "keep" (the same provider at a new address: its channel IDs still match)
    or "clear" (a new subscription: only the connection settings are copied).
    """
    sourceId = request.form["id"]
    keepChannels = request.form.get("channels", "keep") != "clear"
    portals = getPortals()
    source = portals[sourceId]
    newId = uuid.uuid4().hex
    duplicate = json.loads(json.dumps(source))  # deep copy: the copies must not share lists or dicts
    duplicate["enabled"] = "false"
    duplicate["name"] = duplicateName(source["name"], portals)
    if not keepChannels:
        for setting in CHANNEL_SETTINGS:
            duplicate[setting] = type(defaultPortal[setting])()
    else:
        for byPortal in getBlockFavourites().values():
            if sourceId in byPortal:
                byPortal[newId] = list(byPortal[sourceId])

    ordered = {}
    for pid, portal in portals.items():
        ordered[pid] = portal
        if pid == sourceId:
            ordered[newId] = duplicate  # keep the copy next to the original
    savePortals(ordered)

    logger.info("Portal({}) duplicated as {} ({} channel settings)!".format(
        source["name"], duplicate["name"], "with" if keepChannels else "without"))
    flash("Portal({}) duplicated as {}{}. It's off until you turn it on.".format(
        source["name"], duplicate["name"],
        " with its channel settings" if keepChannels else " for a new subscription, with no channel settings"),
        "success")
    return redirect("/portals", code=302)


# Channel logos: your own (set in the Playlist Editor), else the portal's and one looked up
# by name in the iptv-org database (downloaded in the background, refreshed weekly), in the
# order each portal's "logos" setting picks.
LOGO_SOURCES = {
    "portal": "The portal's, looked up where it has none",
    "lookup": "Looked up, the portal's where none is found",
    "portal only": "The portal's only",
    "lookup only": "Looked up only",
}
LOGO_INDEX_MAX_AGE = 7 * 24 * 3600
LOGO_RETRY_AGE = 3600
logoIndex = {"index": None, "time": 0, "tried": 0}
logoIndexLock = threading.Lock()
portalLogos = {}


def logoIndexFile():
    return os.path.join(os.path.dirname(os.path.abspath(configFile)), "logo-index.json")


def refreshLogoIndex(force=False):
    """Load the logo index from disk, downloading a fresh one if it's missing or a week old
    (or always, with force). False if a download was needed and failed."""
    with logoIndexLock:
        path = logoIndexFile()
        if not force:
            try:
                with open(path) as f:
                    logoIndex.update(index=json.load(f), time=os.path.getmtime(path))
                portalLogos.clear()
            except (OSError, ValueError):
                pass
            if logoIndex["index"] is not None and time.time() - logoIndex["time"] < LOGO_INDEX_MAX_AGE:
                return True
        try:
            # Tens of MB of JSON to parse: never at the same time as the guide.
            with guideLock:
                data = [requests.get(u, timeout=60).json() for u in (logos.CHANNELS_URL, logos.LOGOS_URL, logos.FEEDS_URL)]
                index = logos.buildIndex(*data)
                del data
            tmp = path + ".tmp"
            with open(tmp, "w") as f:
                json.dump(index, f)
            os.replace(tmp, path)
            logoIndex.update(index=index, time=time.time())
            portalLogos.clear()
            logger.info("Channel logos downloaded from iptv-org: {} names".format(len(index)))
            return True
        except Exception as e:
            logger.error("Couldn't download channel logos from iptv-org ({}); trying again later".format(e))
            return False


def looksUpLogos(portal):
    return portal.get("logos", defaultPortal["logos"]) != "portal only"


def currentLogoIndex():
    """The logo index if it's ready (None if not). Loads it in the background."""
    now = time.time()
    stale = logoIndex["index"] is None or now - logoIndex["time"] > LOGO_INDEX_MAX_AGE
    if stale and now - logoIndex["tried"] > LOGO_RETRY_AGE and not logoIndexLock.locked():
        logoIndex["tried"] = now
        threading.Thread(target=refreshLogoIndex, daemon=True).start()
    return logoIndex["index"]


def matchedLogos(portalId, allChannels, genres=None):
    """{channel id: logo URL} matched by name for a portal's channels (worked out once per list)."""
    if not looksUpLogos(getPortals().get(portalId, {})):
        return {}
    index = currentLogoIndex()
    if not index or not allChannels:
        return {}
    cached = portalLogos.get(portalId)
    if cached and cached[0] == id(allChannels) and cached[1] == id(index):
        return cached[2]
    genres = genres or {}
    entries = [(str(c["id"]), str(c["name"]), genres.get(str(c.get("tv_genre_id")), "")) for c in allChannels]
    result = logos.matchAll(index, entries)
    portalLogos[portalId] = (id(allChannels), id(index), result)
    return result


def knownLogos(portalId):
    """The matched logos last worked out for a portal (for places without its channel list)."""
    cached = portalLogos.get(portalId)
    return cached[2] if cached and looksUpLogos(getPortals().get(portalId, {})) else {}


def portalLogoUrl(portal, portalLogo):
    """The full address of a logo as the portal lists it ("" if it has none)."""
    portalLogo = str(portalLogo or "")
    if not portalLogo or "://" in portalLogo:
        return portalLogo
    parsed = urlparse(portal["url"])
    base = parsed.scheme + "://" + parsed.netloc
    if portalLogo.startswith("/"):
        return base + portalLogo
    # A bare file name: Stalker portals keep logos under misc/logos/320 next to server/.
    root = parsed.path.split("/server/")[0] if "/server/" in parsed.path else ""
    return base + root + "/misc/logos/320/" + portalLogo


def channelLogo(portal, channelId, portalLogo, matched, yours=True):
    """The logo to show for a channel: yours, else the portal's and the matched one in the
    order the portal's "logos" setting picks."""
    custom = portal.get("custom logos", {}).get(channelId) if yours else None
    if custom:
        return custom
    fromPortal = portalLogoUrl(portal, portalLogo)
    lookedUp = matched.get(channelId, "")
    source = portal.get("logos", defaultPortal["logos"])
    if source == "portal only":
        return fromPortal
    if source == "lookup only":
        return lookedUp
    if source == "lookup":
        return lookedUp or fromPortal
    return fromPortal or lookedUp


# "Refresh logos" on the Portals page: the latest result for each portal, by portal id.
logoRefreshes = {}
logoRefreshesLock = threading.Lock()


def refreshPortalLogos(portalId):
    """Load a portal's channels (and so its logos) afresh, download the logo index again and
    match the names again, then update Plex and Jellyfin. The result goes in logoRefreshes."""
    portal = getPortals()[portalId]
    notes = []
    try:
        if looksUpLogos(portal) and refreshLogoIndex(force=True) is False:
            notes.append("couldn't download logos from iptv-org, so the last ones were used")
        allChannels = genres = None
        for mac in portal["macs"]:
            try:
                token = stb.getToken(portal["url"], mac, portal["proxy"])
                stb.getProfile(portal["url"], mac, token, portal["proxy"])
                allChannels = stb.getAllChannels(portal["url"], mac, token, portal["proxy"], refresh=True)
                genres = stb.getGenreNames(portal["url"], mac, token, portal["proxy"], refresh=True)
                break
            except Exception:
                allChannels = None
        if not allChannels:
            message, ok = "Couldn't load the channels from the portal", False
        else:
            portalLogos.pop(portalId, None)
            matched = matchedLogos(portalId, allChannels, genres)
            enabled = set(portal.get("enabled channels", []))
            channels = [c for c in allChannels if str(c["id"]) in enabled] or allChannels
            counts = {"yours": 0, "portal": 0, "lookup": 0, "none": 0}
            for c in channels:
                channelId = str(c["id"])
                logo = channelLogo(portal, channelId, c.get("logo"), matched)
                if not logo:
                    counts["none"] += 1
                elif logo == portal.get("custom logos", {}).get(channelId):
                    counts["yours"] += 1
                elif logo == portalLogoUrl(portal, c.get("logo")):
                    counts["portal"] += 1
                else:
                    counts["lookup"] += 1
            message = "{} {}: {} from the portal, {} looked up, {} yours, {} without".format(
                len(channels), "in the playlist" if enabled else "channels",
                counts["portal"], counts["lookup"], counts["yours"], counts["none"])
            ok = True
            category, synced = syncPlex()
            if category != "info":
                notes.append(synced)
    except Exception as e:
        logger.exception("Refreshing logos for Portal({}) failed".format(portal["name"]))
        message, ok = "Refreshing logos failed ({})".format(e.__class__.__name__), False
    message = "; ".join([message] + notes)
    (logger.info if ok else logger.error)("Logos for Portal({}): {}".format(portal["name"], message))
    with logoRefreshesLock:
        logoRefreshes[portalId] = {
            "running": False,
            "ok": ok,
            "message": message,
            "time": datetime.now().strftime("%Y-%m-%d %H:%M"),
        }


@app.route("/portal/logos", methods=["POST"])
@authorise
def portalLogosRefresh():
    id = request.form["id"]
    portals = getPortals()
    if id not in portals:
        flash("That portal no longer exists", "danger")
        return redirect("/portals", code=302)
    source = request.form.get("logos")
    if source in LOGO_SOURCES and source != portals[id].get("logos"):
        portals[id]["logos"] = source
        savePortals(portals)
    with logoRefreshesLock:
        if logoRefreshes.get(id, {}).get("running"):
            flash("Logos for {} are already being refreshed".format(portals[id]["name"]), "info")
            return redirect("/portals", code=302)
        logoRefreshes[id] = {"running": True, "ok": True, "message": "Refreshing logos...",
                             "time": datetime.now().strftime("%Y-%m-%d %H:%M")}
    threading.Thread(target=refreshPortalLogos, args=(id,), daemon=True).start()
    flash("Refreshing the channel logos for {}. It takes a minute or two; the result shows on its card."
          .format(portals[id]["name"]), "info")
    return redirect("/portals", code=302)


@app.route("/portal/logos/status", methods=["GET"])
@authorise
def portalLogosStatus():
    with logoRefreshesLock:
        return flask.jsonify(logoRefreshes)


@app.route("/editor", methods=["GET"])
@authorise
def editor():
    return render_template("editor.html", allBlocks=sorted(availability.blockNames(getPortals())))


@app.route("/editor_data", methods=["GET"])
@authorise
def editor_data():
    channels = []
    portals = getPortals()
    for portal in portals:
        if portals[portal]["enabled"] == "true":
            portalName = portals[portal]["name"]
            url = portals[portal]["url"]
            macs = list(portals[portal]["macs"].keys())
            proxy = portals[portal]["proxy"]
            enabledChannels = portals[portal].get("enabled channels", [])
            customChannelNames = portals[portal].get("custom channel names", {})
            customGenres = portals[portal].get("custom genres", {})
            customChannelNumbers = portals[portal].get("custom channel numbers", {})
            customEpgIds = portals[portal].get("custom epg ids", {})
            customLogos = portals[portal].get("custom logos", {})
            fallbackChannels = portals[portal].get("fallback channels", {})
            channelBlocks = portals[portal].get("channel blocks", {})
            deadChannels = portals[portal].get("dead channels", [])
            favouriteChannels = portals[portal].get("favourite channels", [])
            available = availability.availableChannels(portals[portal], getBlocks())

            for mac in macs:
                try:
                    token = stb.getToken(url, mac, proxy)
                    stb.getProfile(url, mac, token, proxy)
                    allChannels = stb.getAllChannels(url, mac, token, proxy)
                    genres = stb.getGenreNames(url, mac, token, proxy)
                    break
                except:
                    allChannels = None
                    genres = None

            if allChannels and genres:
                matched = matchedLogos(portal, allChannels, genres)
                for channel in allChannels:
                    channelId = str(channel["id"])
                    channelName = str(channel["name"])
                    channelNumber = str(channel["number"])
                    genre = str(genres.get(str(channel["tv_genre_id"])))
                    if channelId in enabledChannels:
                        enabled = True
                    else:
                        enabled = False
                    customChannelNumber = customChannelNumbers.get(channelId)
                    if customChannelNumber == None:
                        customChannelNumber = ""
                    customChannelName = customChannelNames.get(channelId)
                    if customChannelName == None:
                        customChannelName = ""
                    customGenre = customGenres.get(channelId)
                    if customGenre == None:
                        customGenre = ""
                    customEpgId = customEpgIds.get(channelId)
                    if customEpgId == None:
                        customEpgId = ""
                    fallbackChannel = fallbackChannels.get(channelId)
                    if fallbackChannel == None:
                        fallbackChannel = ""
                    channels.append(
                        {
                            "portal": portal,
                            "portalName": portalName,
                            "enabled": enabled,
                            "channelNumber": channelNumber,
                            "customChannelNumber": customChannelNumber,
                            "channelName": channelName,
                            "customChannelName": customChannelName,
                            "genre": genre,
                            "customGenre": customGenre,
                            "channelId": channelId,
                            "customEpgId": customEpgId,
                            "logo": channelLogo(portals[portal], channelId, channel.get("logo"), matched),
                            "customLogo": customLogos.get(channelId, ""),
                            "autoLogo": channelLogo(portals[portal], channelId, channel.get("logo"), matched, yours=False),
                            "fallbackChannel": fallbackChannel,
                            "blocks": channelBlocks.get(channelId, []),
                            "dead": channelId in deadChannels,
                            "favourite": channelId in favouriteChannels,
                            "blockFavourites": blockFavouritesOf(portal, channelId),
                            "available": channelId in available,
                            "link": previewLink(portal, channelId),
                        }
                    )
            else:
                logger.error(
                    "Error getting channel data for {}, skipping".format(portalName)
                )
                flash(
                    "Error getting channel data for {}, skipping".format(portalName),
                    "danger",
                )

    data = {"data": channels}

    return flask.jsonify(data)


@app.route("/editor/save", methods=["POST"])
@authorise
def editorSave():
    enabledEdits = json.loads(request.form["enabledEdits"])
    numberEdits = json.loads(request.form["numberEdits"])
    nameEdits = json.loads(request.form["nameEdits"])
    genreEdits = json.loads(request.form["genreEdits"])
    epgEdits = json.loads(request.form["epgEdits"])
    fallbackEdits = json.loads(request.form["fallbackEdits"])
    blockEdits = json.loads(request.form.get("blockEdits", "[]"))
    logoEdits = json.loads(request.form.get("logoEdits", "[]"))
    portals = getPortals()
    blocks = getBlocks()
    availableBefore = {p: plexLineup(portals[p], blocks) for p in portals}
    for edit in enabledEdits:
        portal = edit["portal"]
        channelId = edit["channel id"]
        enabled = edit["enabled"]
        if enabled:
            portals[portal].setdefault("enabled channels", [])
            portals[portal]["enabled channels"].append(channelId)
        else:
            portals[portal]["enabled channels"] = list(
                filter((channelId).__ne__, portals[portal]["enabled channels"])
            )

    for edit in numberEdits:
        portal = edit["portal"]
        channelId = edit["channel id"]
        customNumber = edit["custom number"]
        if customNumber:
            portals[portal].setdefault("custom channel numbers", {})
            portals[portal]["custom channel numbers"].update({channelId: customNumber})
        else:
            portals[portal]["custom channel numbers"].pop(channelId)

    for edit in nameEdits:
        portal = edit["portal"]
        channelId = edit["channel id"]
        customName = edit["custom name"]
        if customName:
            portals[portal].setdefault("custom channel names", {})
            portals[portal]["custom channel names"].update({channelId: customName})
        else:
            portals[portal]["custom channel names"].pop(channelId)

    for edit in genreEdits:
        portal = edit["portal"]
        channelId = edit["channel id"]
        customGenre = edit["custom genre"]
        if customGenre:
            portals[portal].setdefault("custom genres", {})
            portals[portal]["custom genres"].update({channelId: customGenre})
        else:
            portals[portal]["custom genres"].pop(channelId)

    for edit in epgEdits:
        portal = edit["portal"]
        channelId = edit["channel id"]
        customEpgId = edit["custom epg id"]
        if customEpgId:
            portals[portal].setdefault("custom epg ids", {})
            portals[portal]["custom epg ids"].update({channelId: customEpgId})
        else:
            portals[portal]["custom epg ids"].pop(channelId)

    for edit in fallbackEdits:
        portal = edit["portal"]
        channelId = edit["channel id"]
        channelName = edit["channel name"]
        if channelName:
            portals[portal].setdefault("fallback channels", {})
            portals[portal]["fallback channels"].update({channelId: channelName})
        else:
            portals[portal]["fallback channels"].pop(channelId)

    for edit in logoEdits:
        portal = edit["portal"]
        customLogos = dict(portals[portal].get("custom logos", {}))
        if edit["logo"].strip():
            customLogos[edit["channel id"]] = edit["logo"].strip()
        else:
            customLogos.pop(edit["channel id"], None)
        portals[portal]["custom logos"] = customLogos

    # Build new dicts rather than mutating: other threads may be iterating the old ones.
    newChannelBlocks = {}
    for edit in blockEdits:
        portal = edit["portal"]
        channelId = edit["channel id"]
        names = availability.parseBlockNames(edit["block"])
        channelBlocks = newChannelBlocks.setdefault(
            portal, dict(portals[portal].get("channel blocks", {}))
        )
        if names:
            channelBlocks[channelId] = names
        else:
            channelBlocks.pop(channelId, None)
    for portal, channelBlocks in newChannelBlocks.items():
        portals[portal]["channel blocks"] = channelBlocks

    savePortals(portals)
    saveBlocks(availability.pruneBlocks(portals, blocks))
    logger.info("Playlist config saved!")
    flash("Playlist config saved!", "success")

    availableAfter = {p: plexLineup(portals[p]) for p in portals}
    if availableAfter != availableBefore:
        category, message = syncPlex()
        flash(message, category)

    return redirect("/editor", code=302)


@app.route("/editor/reset", methods=["POST"])
@authorise
def editorReset():
    portals = getPortals()
    for portal in portals:
        portals[portal]["enabled channels"] = []
        portals[portal]["custom channel numbers"] = {}
        portals[portal]["custom channel names"] = {}
        portals[portal]["custom genres"] = {}
        portals[portal]["custom epg ids"] = {}
        portals[portal]["fallback channels"] = {}
        portals[portal]["custom logos"] = {}

    savePortals(portals)
    logger.info("Playlist reset!")
    flash("Playlist reset!", "success")

    return redirect("/editor", code=302)


@app.route("/blocks", methods=["GET"])
@authorise
def blocksPage():
    return render_template(
        "blocks.html",
        blocks=availability.blockSummaries(getPortals(), getBlocks(), getHiddenBlocks(), getBlockOrder()),
        allBlocks=orderedBlockNames(),
        assignableBlocks=defaultBlockChoices(),
        defaultBlocks=getDefaultBlocks(),
        favourites=sum(
            len(p.get("favourite channels", [])) for p in getPortals().values() if p["enabled"] == "true"
        ),
        lastPlexSync=lastPlexSync,
        plexConfigured=plexConfigured(),
        lastJellyfinSync=lastJellyfinSync,
        jellyfinConfigured=jellyfinConfigured(),
        retryAt=syncRetry["at"],
    )


@app.route("/blocks/move", methods=["POST"])
@authorise
def blocksMove():
    """Move a block up or down in the operator's order."""
    name = request.form["name"]
    order = orderedBlockNames()
    if name not in order:
        flash("No block called {}".format(name), "danger")
        return redirect("/blocks", code=302)
    i = order.index(name)
    j = i - 1 if request.form.get("direction") == "up" else i + 1
    if 0 <= j < len(order):
        order[i], order[j] = order[j], order[i]
        saveBlockOrder(order)
    return redirect("/blocks", code=302)


@app.route("/blocks/toggle", methods=["POST"])
@authorise
def blocksToggle():
    name = request.form["name"]
    enabled = request.form.get("enabled") == "true"
    if name not in availability.blockNames(getPortals()):
        flash("No block called {}".format(name), "danger")
        return redirect("/blocks", code=302)

    blocks = getBlocks()
    portals = getPortals()
    before = {p: plexLineup(portals[p]) for p in portals}
    blocks[name] = "true" if enabled else "false"
    saveBlocks(blocks)
    logger.info("Block({}) switched {}".format(name, "on" if enabled else "off"))
    flash("{} switched {}".format(name, "on" if enabled else "off"), "success")

    if {p: plexLineup(portals[p]) for p in portals} != before:  # not for an STB-Proxy-only block
        category, message = syncPlex()
        flash(message, category)
    return redirect("/blocks", code=302)


@app.route("/blocks/rename", methods=["POST"])
@authorise
def blocksRename():
    name = request.form["name"]
    newNames = availability.parseBlockNames(request.form.get("newName", ""))
    portals = getPortals()
    if name not in availability.blockNames(portals):
        flash("No block called {}".format(name), "danger")
        return redirect("/blocks", code=302)
    if len(newNames) != 1:
        flash("Give the block one new name, without commas", "danger")
        return redirect("/blocks", code=302)
    newName = newNames[0]
    if newName == name:
        return redirect("/blocks", code=302)
    if newName in availability.blockNames(portals):
        flash("There's already a block called {}".format(newName), "danger")
        return redirect("/blocks", code=302)

    # The lineup doesn't change, so Plex and Jellyfin don't need updating.
    availability.renameBlock(portals, name, newName)
    blocks = getBlocks()
    if name in blocks:
        blocks[newName] = blocks.pop(name)
    config["hidden blocks"] = [newName if n == name else n for n in getHiddenBlocks()]
    config["default blocks"] = [newName if n == name else n for n in getDefaultBlocks()]
    favourites = getBlockFavourites()
    if name in favourites:
        favourites[newName] = favourites.pop(name)
    for pageFilters in getSavedFilters().values():
        for filters in pageFilters.values():
            if filters.get("block") == name:
                filters["block"] = newName
    accounts.renameBlock(getAccounts(), name, newName)
    saveBlocks(blocks)
    logger.info("Block({}) renamed to {}".format(name, newName))
    flash("{} renamed to {}".format(name, newName), "success")
    return redirect("/blocks", code=302)


@app.route("/blocks/hide", methods=["POST"])
@authorise
def blocksHide():
    name = request.form["name"]
    hidden = request.form.get("hidden") == "true"
    if name not in availability.blockNames(getPortals()):
        flash("No block called {}".format(name), "danger")
        return redirect("/blocks", code=302)

    portals = getPortals()
    before = {p: plexLineup(portals[p]) for p in portals}
    names = [n for n in getHiddenBlocks() if n != name]
    config["hidden blocks"] = names + [name] if hidden else names
    writeConfig(config)
    message = "{} is STB-Proxy only" if hidden else "{} is in the API, Plex and Jellyfin again"
    logger.info("Block({}) {}".format(name, "STB-Proxy only" if hidden else "shared again"))
    flash(message.format(name), "success")
    if {p: plexLineup(portals[p]) for p in portals} != before:
        category, message = syncPlex()
        flash(message, category)
    return redirect("/blocks", code=302)


@app.route("/blocks/remove", methods=["POST"])
@authorise
def blocksRemove():
    """Remove a block by taking every channel out of it.

    A block exists only while a channel references it, so this empties and removes it.
    saveBlocks() then prunes the block from the operator's order, the hidden and default
    sets, its favourites and every account; its own entry and any saved-filter reference
    are dropped here.
    """
    name = request.form["name"]
    portals = getPortals()
    if name not in availability.blockNames(portals):
        flash("No block called {}".format(name), "danger")
        return redirect("/blocks", code=302)

    before = {p: plexLineup(portals[p]) for p in portals}
    availability.removeBlock(portals, name)
    savePortals(portals)

    blocks = getBlocks()
    blocks.pop(name, None)
    for pageFilters in getSavedFilters().values():
        for filters in pageFilters.values():
            if filters.get("block") == name:
                filters["block"] = ""
    saveBlocks(availability.pruneBlocks(portals, blocks))
    logger.info("Block({}) removed, taking out all its channels".format(name))
    flash("{} removed".format(name), "success")

    if {p: plexLineup(portals[p]) for p in portals} != before:
        category, message = syncPlex()
        flash(message, category)
    return redirect("/blocks", code=302)


@app.route("/blocks/sync", methods=["POST"])
@authorise
def blocksSync():
    category, message = syncPlex()
    flash(message, category)
    return redirect("/blocks", code=302)


@app.route("/blocks/defaults", methods=["POST"])
@authorise
def blocksDefaults():
    assignable = set(defaultBlockChoices())
    names = [name for name in request.form.getlist("default blocks") if name in assignable]
    saveDefaultBlocks(names)
    logger.info("Default blocks set to {}".format(names))
    flash("Default blocks updated", "success")
    return redirect("/blocks", code=302)


def accountBlocks():
    """Every block name an account can be assigned.

    STB-Proxy-only ("hidden") blocks are included: an account assigned one does see it,
    while anonymous and operator requests still never see it (see viewerHidden()).
    """
    return orderedBlockNames()


def defaultBlockChoices():
    """Blocks offered for the anonymous "default blocks" set, in the operator's order.

    Never STB-Proxy-only ("hidden") blocks: that set scopes public requests.
    """
    hidden = set(getHiddenBlocks())
    return [name for name in orderedBlockNames() if name not in hidden]


def accountBlocksFromForm():
    """The blocks ticked on an account form, ignoring unknown ones."""
    known = set(accountBlocks())
    return [name for name in request.form.getlist("blocks") if name in known]


@app.route("/accounts", methods=["GET"])
@authorise
def accountsPage():
    return render_template(
        "accounts.html",
        accounts=getAccounts(),
        allBlocks=accountBlocks(),
        hiddenBlocks=sorted(getHiddenBlocks()),
        # A block must be switched on to contribute; show that where it's assigned.
        offBlocks=sorted(name for name in accountBlocks() if getBlocks().get(name) != "true"),
    )


@app.route("/accounts/create", methods=["POST"])
@authorise
def accountsCreate():
    username = request.form.get("username", "").strip()
    password = request.form.get("password", "")
    if not username:
        flash("Give the account a username", "danger")
        return redirect("/accounts", code=302)
    if not password:
        flash("Give the account a password", "danger")
        return redirect("/accounts", code=302)
    if accounts.findAccount(getAccounts(), username):
        flash("There's already an account called {}".format(username), "danger")
        return redirect("/accounts", code=302)

    records = getAccounts()
    records.append({
        "username": username,
        "hash": accounts.hashPassword(password),
        "blocks": accountBlocksFromForm(),
        "enabled": request.form.get("enabled") == "true",
        "on demand": False,
        "adult on demand": False,
        "downloads": False,
    })
    saveAccounts(records)
    logger.info("Account({}) created".format(username))
    flash("Account {} created".format(username), "success")
    return redirect("/accounts", code=302)


@app.route("/accounts/update", methods=["POST"])
@authorise
def accountsUpdate():
    username = request.form.get("username", "").strip()
    account = accounts.findAccount(getAccounts(), username)
    if not account:
        flash("No account called {}".format(username), "danger")
        return redirect("/accounts", code=302)

    account["blocks"] = accountBlocksFromForm()
    saveAccounts(getAccounts())
    logger.info("Account({}) blocks changed".format(username))
    flash("Account {} updated".format(username), "success")
    return redirect("/accounts", code=302)


@app.route("/accounts/password", methods=["POST"])
@authorise
def accountsPassword():
    username = request.form.get("username", "").strip()
    password = request.form.get("password", "")
    account = accounts.findAccount(getAccounts(), username)
    if not account:
        flash("No account called {}".format(username), "danger")
        return redirect("/accounts", code=302)
    if not password:
        flash("Give the account a password", "danger")
        return redirect("/accounts", code=302)

    account["hash"] = accounts.hashPassword(password)
    saveAccounts(getAccounts())
    logger.info("Account({}) password reset".format(username))
    flash("Password for {} reset".format(username), "success")
    return redirect("/accounts", code=302)


@app.route("/accounts/toggle", methods=["POST"])
@authorise
def accountsToggle():
    username = request.form.get("username", "").strip()
    enabled = request.form.get("enabled") == "true"
    account = accounts.findAccount(getAccounts(), username)
    if not account:
        flash("No account called {}".format(username), "danger")
        return redirect("/accounts", code=302)

    account["enabled"] = enabled
    saveAccounts(getAccounts())
    logger.info("Account({}) {}".format(username, "enabled" if enabled else "disabled"))
    flash("{} {}".format(username, "enabled" if enabled else "disabled"), "success")
    if enabled:
        startOnDemand()  # it may be the first Account with On Demand on
    return redirect("/accounts", code=302)


ONDEMAND_SWITCHES = {"on demand": "On Demand", "adult on demand": "Adult On Demand", "downloads": "Downloads"}


@app.route("/accounts/ondemand", methods=["POST"])
@authorise
def accountsOnDemand():
    """Switch On Demand, Adult On Demand or Downloads on or off for one Account (ADR 0004)."""
    username = request.form.get("username", "").strip()
    switch = request.form.get("switch")
    on = request.form.get("value") == "true"
    account = accounts.findAccount(getAccounts(), username)
    if not account:
        flash("No account called {}".format(username), "danger")
        return redirect("/accounts", code=302)
    if switch not in ONDEMAND_SWITCHES:
        flash("Unknown switch", "danger")
        return redirect("/accounts", code=302)

    account[switch] = on
    saveAccounts(getAccounts())
    label = ONDEMAND_SWITCHES[switch]
    logger.info("Account({}) {} {}".format(username, label, "on" if on else "off"))
    flash("{} for {} {}".format(label, username, "on" if on else "off"), "success")
    if on:
        startOnDemand()  # the first Account switched on starts indexing the portals
    return redirect("/accounts", code=302)


@app.route("/accounts/delete", methods=["POST"])
@authorise
def accountsDelete():
    username = request.form.get("username", "").strip()
    records = [record for record in getAccounts() if record["username"] != username]
    if len(records) == len(getAccounts()):
        flash("No account called {}".format(username), "danger")
        return redirect("/accounts", code=302)

    saveAccounts(records)
    forgetOnDemandAccount(username)
    logger.info("Account({}) deleted".format(username))
    flash("Account {} deleted".format(username), "success")
    return redirect("/accounts", code=302)


@app.route("/channel/dead", methods=["POST"])
@authorise
def channelDead():
    portal = request.form["portal"]
    channelId = request.form["channelId"]
    dead = request.form.get("dead") == "true"
    portals = getPortals()
    if portal not in portals:
        return flask.jsonify({"error": "Unknown portal"}), 404

    blocks = getBlocks()
    wasAvailable = channelId in plexLineup(portals[portal], blocks)
    deadChannels = [c for c in portals[portal].get("dead channels", []) if c != channelId]
    if dead:
        deadChannels.append(channelId)
    portals[portal]["dead channels"] = deadChannels
    savePortals(portals)
    logger.info(
        "Channel({}) for Portal({}) marked {}".format(channelId, portal, "dead" if dead else "working")
    )

    plexMessage = ""
    if wasAvailable != (channelId in plexLineup(portals[portal], blocks)):
        _, plexMessage = syncPlex()
    return flask.jsonify({"dead": dead, "plex": plexMessage})


@app.route("/channel/blocks", methods=["POST"])
@authorise
def channelBlocks():
    portal = request.form["portal"]
    channelId = request.form["channelId"]
    names = availability.parseBlockNames(",".join(request.form.getlist("blocks")))
    portals = getPortals()
    if portal not in portals:
        return flask.jsonify({"error": "Unknown portal"}), 404

    blocks = getBlocks()
    wasAvailable = channelId in plexLineup(portals[portal], blocks)
    # Build a new dict rather than mutating: other threads may be iterating the old one.
    channelBlocks = dict(portals[portal].get("channel blocks", {}))
    if names:
        channelBlocks[channelId] = names
    else:
        channelBlocks.pop(channelId, None)
    portals[portal]["channel blocks"] = channelBlocks
    savePortals(portals)
    saveBlocks(availability.pruneBlocks(portals, blocks))
    logger.info("Channel({}) for Portal({}) blocks set to {}".format(channelId, portal, names))

    plexMessage = ""
    if wasAvailable != (channelId in plexLineup(portals[portal])):
        _, plexMessage = syncPlex()
    return flask.jsonify(
        {"blocks": names, "allBlocks": sorted(availability.blockNames(portals)), "plex": plexMessage}
    )


@app.route("/block/favourite", methods=["POST"])
@authorise
def blockFavourite():
    """Make a channel a favourite within one of its blocks, or not. Overall favourites are separate."""
    portal = request.form["portal"]
    channelId = request.form["channelId"]
    block = request.form["block"]
    portals = getPortals()
    if portal not in portals:
        return flask.jsonify({"error": "Unknown portal"}), 404
    if block not in portals[portal].get("channel blocks", {}).get(channelId, []):
        return flask.jsonify({"error": "That channel isn't in {}".format(block)}), 400
    favourites = getBlockFavourites()
    channelIds = [c for c in favourites.get(block, {}).get(portal, []) if c != channelId]
    if request.form.get("favourite") == "true":
        channelIds.append(channelId)
    favourites.setdefault(block, {})[portal] = channelIds
    saveBlocks(getBlocks())  # tidies empty lists and saves
    logger.info("Channel({}) for Portal({}) {} favourite in Block({})".format(
        channelId, portal, "made a" if request.form.get("favourite") == "true" else "no longer a", block))
    return flask.jsonify({"blockFavourites": blockFavouritesOf(portal, channelId)})


@app.route("/channels/blocks", methods=["POST"])
@authorise
def channelsBlocks():
    """Add many channels to a block, or take them out of it, in one save.

    JSON: {"channels": [{"portal", "channelId"}, ...], "block": "name(s)", "action": "add"|"remove"}
    """
    data = request.get_json(force=True, silent=True) or {}
    names = availability.parseBlockNames(str(data.get("block", "")))
    action = data.get("action")
    if not names or action not in ("add", "remove"):
        return flask.jsonify({"error": "Give a block name and add or remove"}), 400

    portals = getPortals()
    blocks = getBlocks()
    before = {p: plexLineup(portals[p], blocks) for p in portals}
    # Build new dicts rather than mutating: other threads may be iterating the old ones.
    newChannelBlocks = {}
    changed = []
    for channel in data.get("channels", []):
        portal = channel.get("portal")
        channelId = str(channel.get("channelId"))
        if portal not in portals:
            continue
        channelBlocks = newChannelBlocks.setdefault(portal, dict(portals[portal].get("channel blocks", {})))
        current = list(channelBlocks.get(channelId, []))
        if action == "add":
            current += [n for n in names if n not in current]
        else:
            current = [n for n in current if n not in names]
        if current:
            channelBlocks[channelId] = current
        else:
            channelBlocks.pop(channelId, None)
        changed.append({"portal": portal, "channelId": channelId, "blocks": current})
    for portal, channelBlocks in newChannelBlocks.items():
        portals[portal]["channel blocks"] = channelBlocks
    savePortals(portals)
    saveBlocks(availability.pruneBlocks(portals, blocks))
    logger.info("{} {} channel(s) {} block(s) {}".format(
        "Added" if action == "add" else "Removed", len(changed), "to" if action == "add" else "from", names))

    plexMessage = ""
    if {p: plexLineup(portals[p]) for p in portals} != before:
        _, plexMessage = syncPlex()
    return flask.jsonify(
        {"channels": changed, "allBlocks": sorted(availability.blockNames(portals)), "plex": plexMessage}
    )


@app.route("/channel/favourite", methods=["POST"])
@authorise
def channelFavourite():
    portal = request.form["portal"]
    channelId = request.form["channelId"]
    favourite = request.form.get("favourite") == "true"
    portals = getPortals()
    if portal not in portals:
        return flask.jsonify({"error": "Unknown portal"}), 404

    favouriteChannels = [c for c in portals[portal].get("favourite channels", []) if c != channelId]
    if favourite:
        favouriteChannels.append(channelId)
    portals[portal]["favourite channels"] = favouriteChannels
    savePortals(portals)
    logger.info(
        "Channel({}) for Portal({}) {}".format(channelId, portal, "favourited" if favourite else "unfavourited")
    )
    return flask.jsonify({"favourite": favourite})


GUIDE_MAX_AGE = 3600
GUIDE_RETRY_AGE = 300
guideCache = {"loaded": 0, "time": None, "programmes": [], "channels": {}, "failed": [], "partial": []}
guideLock = threading.Lock()


def loadGuide(force=False):
    """The guide for every channel on the enabled portals, reloaded once it's an hour old."""
    global guideCache
    with guideLock:
        if not force and time.time() - guideCache["loaded"] < GUIDE_MAX_AGE:
            return guideCache

        now = int(time.time())
        programmes = []
        channels = {}
        failed = []
        partial = []
        portals = getPortals()
        for portal in portals:
            if portals[portal]["enabled"] != "true":
                continue
            name = portals[portal]["name"]
            url = portals[portal]["url"]
            proxy = portals[portal]["proxy"]
            allChannels = None
            epg = None
            short = False
            for mac in portals[portal]["macs"].keys():
                try:
                    token = stb.getToken(url, mac, proxy)
                    stb.getProfile(url, mac, token, proxy)
                    allChannels = stb.getAllChannels(url, mac, token, proxy, refresh=force)
                    epg = stb.getEpg(url, mac, token, 24, proxy)
                    if not epg:
                        # No bulk guide: fetching every channel one by one would take too long,
                        # so fall back to the channels in the lineup, as the XMLTV does.
                        short = True
                        epg = stb.getShortEpg(
                            url, mac, token, availability.availableChannels(portals[portal], getBlocks()), proxy
                        )
                    if allChannels and epg:
                        break
                except Exception:
                    allChannels = None
                    epg = None

            if not (allChannels and epg):
                logger.error("Error loading the guide for {}, skipping".format(name))
                failed.append(name)
                continue
            if short:
                partial.append(name)
            for c in allChannels:
                channels[(portal, str(c["id"]))] = {
                    "name": str(c["name"]),
                    "number": str(c["number"]),
                    "logo": str(c.get("logo") or ""),
                }
            programmes.extend(guide.programmes(portal, epg, now))

        logger.info("Guide loaded: {} programmes on {} channels".format(len(programmes), len(channels)))
        guideCache = {
            # Try a failed portal again sooner than the usual refresh.
            "loaded": time.time() - (GUIDE_MAX_AGE - GUIDE_RETRY_AGE if failed else 0),
            "time": time.time(),
            "programmes": programmes,
            "channels": channels,
            "failed": failed,
            "partial": partial,
        }
        annotateGuide()
        return guideCache


# TVmaze's episode data for the guide's Programmes (see tvmaze.py and ADR 0009). Matching
# runs on what is already in memory; downloads happen in the background, so TVmaze being
# slow or down only means Programmes without it.
TVMAZE = tvmaze.TvMaze(
    cachePath=os.path.join(os.path.dirname(os.path.abspath(configFile)), "tvmaze-shows.json"), log=logger
)
# {(portal, channelId, start): fields} for the current guideCache.
tvmazeAnnotations = {}


def tvmazeOn():
    return getSettings().get("tvmaze", "true") == "true"


def annotateGuide():
    """Match the guide's Programmes against TVmaze's data again (after either changes)."""
    global tvmazeAnnotations
    if not tvmazeOn():
        tvmazeAnnotations = {}
        return
    cache = guideCache
    names = cache["channels"]

    def channelName(portal, channelId):
        return (names.get((portal, channelId)) or {}).get("name", "")

    try:
        tvmazeAnnotations = TVMAZE.annotate(cache["programmes"], channelName)
    except Exception as e:
        logger.error("TVmaze matching failed ({})".format(e))
        tvmazeAnnotations = {}


TVMAZE.onChange = annotateGuide


def episodeData():
    """TVmaze's fields by (portal, channelId, start) for the guide's Programmes; empty when
    switched off. Starts a background refresh when one is due, never waiting for it."""
    if not tvmazeOn():
        return {}
    try:
        TVMAZE.refreshIfDue(getSettings().get("tvmaze countries", ""))
    except Exception as e:
        logger.error("TVmaze refresh failed to start ({})".format(e))
    return tvmazeAnnotations


def programmeJson(p, episodes):
    """A guide.py Programme tuple as the clients get it, with TVmaze's fields when known."""
    out = {"start": p[0], "stop": p[1], "title": p[2], "desc": p[3]}
    extra = episodes.get((p[4], p[5], p[0]))
    if extra:
        out.update(extra)
    return out


# One channel's schedule, for the player and the channel lists. The portal's per-channel
# EPG is one quick request and often covers several days, unlike the 24 h bulk guide.
CHANNEL_GUIDE_TTL = 900
channelGuides = {}
channelGuidesLock = threading.Lock()


def channelProgrammes(portalId, channelId):
    key = (portalId, channelId)
    with channelGuidesLock:
        cached = channelGuides.get(key)
        if cached and time.time() - cached["time"] < CHANNEL_GUIDE_TTL:
            return cached["programmes"]

    portal = getPortals()[portalId]
    url = portal["url"]
    proxy = portal["proxy"]
    now = int(time.time())
    programmes = []
    for mac in portal["macs"].keys():
        try:
            token = stb.getToken(url, mac, proxy)
            if not token:
                continue
            stb.getProfile(url, mac, token, proxy)
            epg = stb.getShortEpg(url, mac, token, [channelId], proxy)
            if epg:
                programmes = guide.programmes(portalId, epg, now)
            break
        except Exception:
            continue
    if not programmes:
        # The portal had nothing for this channel: use the full guide if it's already loaded.
        programmes = [p for p in guideCache["programmes"] if p[4] == portalId and p[5] == channelId]
    programmes.sort()

    with channelGuidesLock:
        for k in [k for k, v in channelGuides.items() if time.time() - v["time"] >= CHANNEL_GUIDE_TTL]:
            del channelGuides[k]
        channelGuides[key] = {"time": time.time(), "programmes": programmes}
    return programmes


@app.route("/channel/guide", methods=["GET"])
@authorise
def channelGuide():
    portalId = request.args["portal"]
    channelId = request.args["channelId"]
    if portalId not in getPortals():
        return flask.jsonify({"error": "Unknown portal"}), 404
    now = int(time.time())
    upcoming = [p for p in channelProgrammes(portalId, channelId) if p[1] > now][:60]
    episodes = episodeData()
    return flask.jsonify({"programmes": [programmeJson(p, episodes) for p in upcoming]})


@app.route("/guide", methods=["GET"])
@authorise
def guidePage():
    return render_template("guide.html", allBlocks=sorted(availability.blockNames(getPortals())))


@app.context_processor
def versionForTemplates():
    return {"version": version.VERSION}


@app.route("/changelog", methods=["GET"])
@authorise
def changelogPage():
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "CHANGELOG.md")) as f:
        body = changelog.render(f.read())
    return render_template("changelog.html", body=flask.Markup(body))


@app.route("/multiview", methods=["GET"])
@authorise
def multiview():
    blocks = getBlocks()
    enabledBlocks = sorted(n for n in availability.blockNames(getPortals()) if blocks.get(n) == "true")
    return render_template("multiview.html", tuners=tunerCount(), enabledBlocks=enabledBlocks)


@app.route("/recordings", methods=["GET"])
@authorise
def recordingsPage():
    return render_template("recordings.html", folder=getSettings().get("recordings folder", "").strip())


@app.route("/recordings/list", methods=["GET"])
@authorise
def recordingsList():
    folder = getSettings().get("recordings folder", "").strip()
    free = None
    if folder:
        # The first recording makes the folder; until then, the space where it will be.
        path = os.path.abspath(folder)
        while not os.path.isdir(path) and os.path.dirname(path) != path:
            path = os.path.dirname(path)
        try:
            free = shutil.disk_usage(path).free
        except OSError:
            pass
    return flask.jsonify({"recordings": getRecorder().list(), "folder": folder, "free": free})


@app.route("/recordings/start", methods=["POST"])
@authorise
def recordingsStart():
    """Record a channel now. JSON: {portal, channelId, name, minutes?} or {..., until?}."""
    data = request.get_json(force=True, silent=True) or {}
    portal = str(data.get("portal", ""))
    channelId = str(data.get("channelId", ""))
    if portal not in getPortals() or not channelId:
        return flask.jsonify({"error": "Unknown channel"}), 404
    name = str(data.get("name") or channelId)[:100]
    stop = None
    try:
        if data.get("minutes") is not None:
            minutes = float(data["minutes"])
            if not 0 < minutes <= 24 * 60:
                raise ValueError
            stop = time.time() + minutes * 60
        elif data.get("until") is not None:
            stop = float(data["until"])
            if not time.time() < stop <= time.time() + 24 * 3600:
                raise ValueError
    except (TypeError, ValueError):
        return flask.jsonify({"error": "Record for up to 24 hours, ending in the future"}), 400
    try:
        rec = getRecorder().start(portal, channelId, name, stop=stop)
    except recordings.RecordingError as e:
        return flask.jsonify({"error": str(e)}), 503
    return flask.jsonify(rec)


@app.route("/recordings/<id>/stop", methods=["POST"])
@authorise
def recordingsStop(id):
    if not getRecorder().stop(id):
        return flask.jsonify({"error": "That recording isn't running"}), 404
    return flask.jsonify({"stopping": True})


@app.route("/recordings/<id>/delete", methods=["POST"])
@authorise
def recordingsDelete(id):
    rec = getRecorder().store.get(id)
    if not rec:
        return flask.jsonify({"error": "No such recording"}), 404
    if not getRecorder().delete(id):
        return flask.jsonify({"error": "Stop it before deleting it"}), 409
    logger.info("Recording({}) deleted".format(id))
    return flask.jsonify({"deleted": True})


@app.route("/recordings/<id>/watch", methods=["GET"])
@authorise
def recordingsWatch(id):
    """Watch a recording from its start, even while it's still recording."""
    rec = getRecorder().store.get(id)
    if rec and rec["status"] != "recording" and rec.get("file") and os.path.isfile(rec["file"]):
        return redirect("/recordings/{}/file".format(id), code=302)
    if not rec or rec["status"] != "recording":
        return flask.jsonify({"error": "No such recording"}), 404
    return Response(watchRecording(id), mimetype="application/octet-stream")


def watchRecording(id):
    """A recording so far, from its start, as fragmented MP4 for the browser (as previews
    are), following it as it grows. It reads the recording's files: no tuner."""
    remux = subprocess.Popen(PREVIEW_REMUX, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    stop = threading.Event()

    def feed():
        parts = getRecorder().follow(id)
        try:
            for chunk in parts:
                if stop.is_set():
                    break
                remux.stdin.write(chunk)
        except (OSError, ValueError):
            pass  # the viewer left
        finally:
            parts.close()
            try:
                remux.stdin.close()
            except (OSError, ValueError):
                pass

    threading.Thread(target=feed, daemon=True).start()
    try:
        while True:
            chunk = remux.stdout.read1(65536)
            if not chunk:
                break
            yield chunk
    finally:
        stop.set()
        remux.kill()
        remux.wait()


@app.route("/recordings/<id>/file", methods=["GET"])
@authorise
def recordingsFile(id):
    # Only a file the recorder wrote: the path comes from the recording, never the request.
    rec = getRecorder().store.get(id)
    if not rec or not rec.get("file") or not os.path.isfile(rec["file"]):
        return flask.jsonify({"error": "No such recording"}), 404
    return flask.send_file(rec["file"], mimetype="video/mp4", conditional=True,
                           as_attachment=request.args.get("download") == "1",
                           download_name=os.path.basename(rec["file"]))


@app.route("/guide/search", methods=["GET"])
@authorise
def guideSearch():
    query = request.args.get("q", "").strip()
    onNow = request.args.get("now") == "true"
    lineupOnly = request.args.get("lineup") == "true"
    favouritesOnly = request.args.get("favourites") == "true"
    hideDead = request.args.get("hideDead", "true") == "true"
    mode = request.args.get("mode", "prefix")
    if mode not in ("words", "prefix", "contains", "exact", "regex"):
        mode = "prefix"
    channelQuery = request.args.get("channel", "").strip()
    try:
        guide.parseQuery(query, mode)
        channelTest = guide.parseQuery(channelQuery, request.args.get("channelMode", "words"))
    except ValueError as e:
        return flask.jsonify({"error": str(e)}), 400

    cache = loadGuide(force=request.args.get("refresh") == "true")
    portals = getPortals()
    blocks = getBlocks()
    available = {p: availability.availableChannels(portals[p], blocks) for p in portals}

    def keep(portal, channelId):
        if portal not in portals or (portal, channelId) not in cache["channels"]:
            return False
        if hideDead and channelId in portals[portal].get("dead channels", []):
            return False
        if lineupOnly and channelId not in available[portal]:
            return False
        if favouritesOnly and channelId not in portals[portal].get("favourite channels", []):
            return False
        if channelTest:
            custom = portals[portal].get("custom channel names", {}).get(channelId, "")
            if not (channelTest(cache["channels"][(portal, channelId)]["name"]) or (custom and channelTest(custom))):
                return False
        return True

    matches, total = [], 0
    if query or onNow or lineupOnly or favouritesOnly or channelQuery:
        matches, total = guide.search(cache["programmes"], query, int(time.time()), keep, onNow, mode=mode)

    results = []
    episodes = episodeData()
    for start, stop, title, desc, portal, channelId in matches:
        channel = cache["channels"][(portal, channelId)]
        p = portals[portal]
        results.append(
            {
                **episodes.get((portal, channelId, start), {}),
                "start": start,
                "stop": stop,
                "title": title,
                "desc": desc,
                "portal": portal,
                "portalName": p["name"],
                "channelId": channelId,
                "channelName": channel["name"],
                "customChannelName": p.get("custom channel names", {}).get(channelId, ""),
                "channelNumber": p.get("custom channel numbers", {}).get(channelId) or channel["number"],
                "logo": channelLogo(p, channelId, channel.get("logo"), knownLogos(portal)),
                "dead": channelId in p.get("dead channels", []),
                "favourite": channelId in p.get("favourite channels", []),
                "blocks": p.get("channel blocks", {}).get(channelId, []),
                "available": channelId in available[portal],
                "link": previewLink(portal, channelId),
            }
        )

    return flask.jsonify(
        {
            "results": results,
            "total": total,
            "loadedAt": cache["time"],
            "programmes": len(cache["programmes"]),
            "failed": cache["failed"],
            "partial": cache["partial"],
        }
    )


GUIDE_MODES = ("words", "prefix", "contains", "exact", "regex")
GUIDE_LIMIT_DEFAULT = 200
GUIDE_LIMIT_MAX = 500


def guideChannelFields(portal, channelId, cache, portals):
    """The Channel fields a viewer Guide row carries, joining a Programme to its Channel.

    A Programme tuple holds no channel details, so a viewer hit is enriched from the
    guide cache. The clients already hold the rest of a Channel from /api/lineup; this
    is the trimmed set a row needs, including epgId — their only programme↔channel key.
    """
    channel = cache["channels"][(portal, channelId)]
    p = portals[portal]
    name = p.get("custom channel names", {}).get(channelId)
    if name is None:
        name = channel["name"]
    number = p.get("custom channel numbers", {}).get(channelId)
    if number is None:
        number = channel["number"]
    return {
        "channelName": name,
        "channelNumber": number,
        "logo": channelLogo(p, channelId, channel.get("logo"), knownLogos(portal)),
        "epgId": p.get("custom epg ids", {}).get(channelId) or defaultEpgId(portal, channelId),
    }


def viewerGuideLimit(value):
    """The clamped result limit for a viewer Guide search (default 200, max 500)."""
    try:
        limit = int(value)
    except (TypeError, ValueError):
        return GUIDE_LIMIT_DEFAULT
    return max(0, min(limit, GUIDE_LIMIT_MAX))


# Accounts reach the Guide through this viewer door, not the operator /guide/search: it scopes
# to the Account's Lineup (hidden-block aware) and trims the operator-only result fields. The
# engine (guide.py, guideCache) and the operator route are untouched (see ADR 0002).
@app.route("/api/guide/search", methods=["GET"])
@feedAuthorise
def apiGuideSearch():
    """The account-scoped Guide search the companion app and web viewer consume."""
    query = request.args.get("q", "").strip()
    onNow = request.args.get("now") == "true"
    mode = request.args.get("mode", "prefix")
    if mode not in GUIDE_MODES:
        mode = "prefix"
    channelQuery = request.args.get("channel", "").strip()
    try:
        guide.parseQuery(query, mode)
        channelTest = guide.parseQuery(channelQuery, request.args.get("channelMode", "words"))
    except ValueError as e:
        return flask.jsonify({"error": str(e)}), 400
    limit = viewerGuideLimit(request.args.get("limit", GUIDE_LIMIT_DEFAULT))

    cache = loadGuide()
    portals = getPortals()
    account = getattr(g, "account", None)
    blocks = viewerBlocks()
    available = {p: plexLineup(portals[p], blocks) for p in portals}

    def keep(portal, channelId):
        if portal not in portals or (portal, channelId) not in cache["channels"]:
            return False
        if channelId in portals[portal].get("dead channels", []):
            return False
        if channelId not in available[portal]:
            return False
        if channelTest:
            custom = portals[portal].get("custom channel names", {}).get(channelId, "")
            if not (channelTest(cache["channels"][(portal, channelId)]["name"]) or (custom and channelTest(custom))):
                return False
        return True

    matches, total = [], 0
    if query or onNow or channelQuery:
        matches, total = guide.search(cache["programmes"], query, int(time.time()), keep, onNow, limit, mode)

    results = []
    episodes = episodeData()
    for start, stop, title, desc, portal, channelId in matches:
        hit = guideChannelFields(portal, channelId, cache, portals)
        results.append(
            {
                "portal": portal,
                "channelId": channelId,
                "start": start,
                "stop": stop,
                "title": title,
                "desc": desc,
                **episodes.get((portal, channelId, start), {}),
                **hit,
            }
        )

    return flask.jsonify(
        {
            "results": results,
            "total": total,
            "loadedAt": cache["time"],
            "programmes": len(cache["programmes"]),
            "failed": cache["failed"],
            "partial": cache["partial"],
            "account": account["username"] if account else None,
        }
    )


@app.route("/api/guide/channel", methods=["GET"])
@feedAuthorise
def apiGuideChannel():
    """One Channel's upcoming Programmes, next-24h, for the viewer clients' timeline."""
    portal = request.args.get("portal", "")
    channelId = request.args.get("channelId", "")
    portals = getPortals()
    blocks = viewerBlocks()
    available = {p: plexLineup(portals[p], blocks) for p in portals}
    if portal not in portals or channelId not in available[portal]:
        return flask.jsonify({"error": "Unknown channel"}), 404

    cache = loadGuide()
    now = int(time.time())
    upcoming = sorted(
        p for p in cache["programmes"] if p[4] == portal and p[5] == channelId and p[1] > now
    )
    episodes = episodeData()
    return flask.jsonify(
        {
            "portal": portal,
            "channelId": channelId,
            "programmes": [programmeJson(p, episodes) for p in upcoming],
        }
    )


GUIDE_GRID_DEFAULT_SPAN = 6 * 3600
GUIDE_GRID_MAX_SPAN = 12 * 3600


def guideGridWindow(fromArg, toArg, now):
    """The [from, to) window of a grid Guide request, or None when it is empty.

    `from` defaults to half an hour ago, floored to the half hour; `to` to six hours after
    `from`. A window longer than twelve hours is cut to twelve.
    """
    start = int(fromArg) if fromArg else (now - 1800) // 1800 * 1800
    stop = int(toArg) if toArg else start + GUIDE_GRID_DEFAULT_SPAN
    stop = min(stop, start + GUIDE_GRID_MAX_SPAN)
    if stop <= start:
        return None
    return start, stop


@app.route("/api/guide/grid", methods=["GET"])
@feedAuthorise
def apiGuideGrid():
    """Many Channels' Programmes in one time window, for the viewer clients' grid Guide.

    Scoped to the Account's Lineup like the other viewer Guide routes. `channels` narrows it to
    `portal:channelId` pairs (a Block's worth); without it every Lineup Channel is included.
    Channels with nothing in the window are left out.
    """
    try:
        window = guideGridWindow(request.args.get("from"), request.args.get("to"), int(time.time()))
    except ValueError:
        return flask.jsonify({"error": "from and to must be epoch seconds"}), 400
    if window is None:
        return flask.jsonify({"error": "to must be after from"}), 400
    start, stop = window

    portals = getPortals()
    blocks = viewerBlocks()
    available = {
        p: set(plexLineup(portals[p], blocks)) - set(portals[p].get("dead channels", [])) for p in portals
    }
    wanted = None
    if request.args.get("channels"):
        wanted = set()
        for pair in request.args["channels"].split(","):
            portal, _, channelId = pair.strip().partition(":")
            if channelId:
                wanted.add((portal, channelId))

    cache = loadGuide()
    byChannel = {}
    for p in cache["programmes"]:
        key = (p[4], p[5])
        if p[1] <= start or p[0] >= stop:
            continue
        if wanted is not None and key not in wanted:
            continue
        if p[4] not in available or p[5] not in available[p[4]]:
            continue
        byChannel.setdefault(key, []).append(p)

    episodes = episodeData()
    channels = [
        {
            "portal": portal,
            "channelId": channelId,
            "programmes": [programmeJson(p, episodes) for p in sorted(progs)],
        }
        for (portal, channelId), progs in byChannel.items()
    ]
    return flask.jsonify({"from": start, "to": stop, "loadedAt": cache["time"], "channels": channels})


@app.route("/settings", methods=["GET"])
@authorise
def settings():
    settings = getSettings()
    return render_template(
        "settings.html", settings=settings, defaultSettings=defaultSettings,
        portalTuners=portalTuners(), tunerCount=tunerCount(),
    )


@app.route("/settings/save", methods=["POST"])
@authorise
def save():
    settings = {}

    for setting, _ in defaultSettings.items():
        value = request.form.get(setting, "false")
        settings[setting] = value

    settings["api token"] = getSettings()["api token"]  # changed only by "New token"
    settings["jellyfin url"] = request.form.get("jellyfin url", "").strip().rstrip("/")
    if request.form.get("clear jellyfin api key") == "true":
        settings["jellyfin api key"] = ""
    elif not request.form.get("jellyfin api key"):
        settings["jellyfin api key"] = getSettings()["jellyfin api key"]
    settings["plex url"] = request.form.get("plex url", "").strip().rstrip("/")
    # The token field is never pre-filled, so blank means "keep the saved token".
    if request.form.get("clear plex token") == "true":
        settings["plex token"] = ""
    elif not request.form.get("plex token"):
        settings["plex token"] = getSettings()["plex token"]

    settings["recordings folder"] = request.form.get("recordings folder", "").strip()
    countries = tvmaze.parseCountries(request.form.get("tvmaze countries", ""))
    settings["tvmaze countries"] = ",".join(countries) or defaultSettings["tvmaze countries"]
    settings["downloads movies folder"] = request.form.get("downloads movies folder", "").strip()
    settings["downloads tv folder"] = request.form.get("downloads tv folder", "").strip()
    settings["downloads adult movies folder"] = request.form.get("downloads adult movies folder", "").strip()
    settings["downloads adult tv folder"] = request.form.get("downloads adult tv folder", "").strip()

    saveSettings(settings)
    annotateGuide()
    logger.info("Settings saved!")
    flash("Settings saved!", "success")
    return redirect("/settings", code=302)


@app.route("/settings/jellyfin-setup", methods=["POST"])
@authorise
def jellyfinSetup():
    settings = getSettings()
    if not jellyfinConfigured():
        flash("Save the Jellyfin address and API key first.", "danger")
        return redirect("/settings", code=302)
    try:
        # No Jellyfin-side stream limit: STB-Proxy knows what each portal account allows.
        message = jellyfin.setup(settings["jellyfin url"], settings["jellyfin api key"], "http://" + host)
        logger.info(message)
        flash(message + ".", "success")
    except jellyfin.JellyfinError as e:
        logger.error("Jellyfin setup failed: {}".format(e))
        flash("Couldn't set up Jellyfin: {}".format(e), "danger")
    return redirect("/settings", code=302)


@app.route("/settings/api-token", methods=["POST"])
@authorise
def newApiToken():
    settings = dict(getSettings())
    settings["api token"] = secrets.token_urlsafe(24)
    saveSettings(settings)
    logger.info("New API token made; the old one no longer works")
    flash("New API token made. Update it wherever you use the API (e.g. Home Assistant).", "success")
    return redirect("/settings", code=302)


@app.route("/playlist", methods=["GET"])
@feedAuthorise
def playlist():
    channels = []
    portals = getPortals()
    for portal in portals:
        if portals[portal]["enabled"] == "true":
            enabledChannels = plexLineup(portals[portal], viewerBlocks())
            if len(enabledChannels) != 0:
                name = portals[portal]["name"]
                url = portals[portal]["url"]
                macs = list(portals[portal]["macs"].keys())
                proxy = portals[portal]["proxy"]
                customChannelNames = portals[portal].get("custom channel names", {})
                customGenres = portals[portal].get("custom genres", {})
                customChannelNumbers = portals[portal].get("custom channel numbers", {})
                customEpgIds = portals[portal].get("custom epg ids", {})

                for mac in macs:
                    try:
                        token = stb.getToken(url, mac, proxy)
                        stb.getProfile(url, mac, token, proxy)
                        allChannels = stb.getAllChannels(url, mac, token, proxy)
                        genres = stb.getGenreNames(url, mac, token, proxy)
                        break
                    except:
                        allChannels = None
                        genres = None

                if allChannels and genres:
                    matched = matchedLogos(portal, allChannels, genres)
                    for channel in allChannels:
                        channelId = str(channel.get("id"))
                        if channelId in enabledChannels:
                            logo = channelLogo(portals[portal], channelId, channel.get("logo"), matched)
                            channelName = customChannelNames.get(channelId)
                            if channelName == None:
                                channelName = str(channel.get("name"))
                            genre = customGenres.get(channelId)
                            if genre == None:
                                genreId = str(channel.get("tv_genre_id"))
                                genre = genres.get(genreId) or ""
                            channelNumber = customChannelNumbers.get(channelId)
                            if channelNumber == None:
                                channelNumber = str(channel.get("number"))
                            epgId = customEpgIds.get(channelId)
                            if epgId == None:
                                epgId = defaultEpgId(portal, channelId)
                            channels.append(
                                "#EXTINF:-1"
                                + ' tvg-id="'
                                + epgId
                                + ('" tvg-logo="' + logo.replace('"', "%22") if logo else "")
                                + (
                                    '" tvg-chno="' + channelNumber
                                    if getSettings().get("use channel numbers", "true")
                                    == "true"
                                    else ""
                                )
                                + (
                                    '" group-title="' + genre
                                    if getSettings().get("use channel genres", "true")
                                    == "true"
                                    else ""
                                )
                                + '",'
                                + channelName
                                + "\n"
                                + "http://"
                                + host
                                + "/play/"
                                + portal
                                + "/"
                                + channelId
                            )
                else:
                    logger.error("Error making playlist for {}, skipping".format(name))

    if getSettings().get("sort playlist by channel name", "true") == "true":
        # The name follows the last '",' of the #EXTINF line (a logo URL may hold commas).
        channels.sort(key=lambda k: k.split("\n")[0].rsplit('",', 1)[1])
    if getSettings().get("use channel numbers", "true") == "true":
        if getSettings().get("sort playlist by channel number", "false") == "true":
            channels.sort(key=lambda k: k.split('tvg-chno="')[1].split('"')[0])
    if getSettings().get("use channel genres", "true") == "true":
        if getSettings().get("sort playlist by channel genre", "false") == "true":
            channels.sort(key=lambda k: k.split('group-title="')[1].split('"')[0])

    playlist = "#EXTM3U \n"
    playlist = playlist + "\n".join(channels)

    return Response(playlist, mimetype="text/plain")


@app.route("/xmltv", methods=["GET"])
@feedAuthorise
def xmltv():
    # Plex, Jellyfin and other players get the portal's guide as it is. The apps ask for
    # ?episodes=1 to have TVmaze's episode details added (ADR 0009); same login, same scope.
    episodes = episodeData() if request.args.get("episodes") == "1" else {}
    # The bulk EPG takes a few hundred MB to parse: never build this and the guide at once.
    with guideLock:
        return buildXmltv(episodes)


def xmltvEpisode(programmeEle, episode):
    """TVmaze's data in XMLTV's own elements (after <desc>, in the DTD's order): the show's
    image, the season and episode (xmltv_ns counts from 0) and <new/> for a first airing."""
    if episode.get("showImage"):
        ET.SubElement(programmeEle, "icon", src=episode["showImage"])
    if episode.get("season") and episode.get("number"):
        ET.SubElement(programmeEle, "episode-num", system="xmltv_ns").text = "{}.{}.".format(
            episode["season"] - 1, episode["number"] - 1
        )
        ET.SubElement(programmeEle, "episode-num", system="onscreen").text = "S{} E{}".format(
            episode["season"], episode["number"]
        )
    if episode.get("isNew"):
        ET.SubElement(programmeEle, "new")


def buildXmltv(episodes=None):
    """The XMLTV guide for this request's lineup. `episodes` ({(portal, channelId, start):
    fields}, see episodeData) adds TVmaze's details; without it the guide is the portal's."""
    episodes = episodes or {}
    channels = ET.Element("tv")
    programmes = ET.Element("tv")
    portals = getPortals()
    for portal in portals:
        if portals[portal]["enabled"] == "true":
            enabledChannels = plexLineup(portals[portal], viewerBlocks())
            if len(enabledChannels) != 0:
                name = portals[portal]["name"]
                url = portals[portal]["url"]
                macs = list(portals[portal]["macs"].keys())
                proxy = portals[portal]["proxy"]
                customChannelNames = portals[portal].get("custom channel names", {})
                customEpgIds = portals[portal].get("custom epg ids", {})

                for mac in macs:
                    try:
                        token = stb.getToken(url, mac, proxy)
                        stb.getProfile(url, mac, token, proxy)
                        allChannels = stb.getAllChannels(url, mac, token, proxy)
                        genres = stb.getGenreNames(url, mac, token, proxy)
                        epg = stb.getEpg(url, mac, token, 24, proxy)
                        if not epg:
                            epg = stb.getShortEpg(url, mac, token, enabledChannels, proxy)
                        break
                    except:
                        allChannels = None
                        epg = None

                if allChannels and epg:
                    matched = matchedLogos(portal, allChannels, genres)
                    for c in allChannels:
                        try:
                            channelId = c.get("id")
                            if str(channelId) in enabledChannels:
                                channelName = customChannelNames.get(str(channelId))
                                if channelName == None:
                                    channelName = str(c.get("name"))
                                epgId = customEpgIds.get(channelId)
                                if epgId == None:
                                    epgId = defaultEpgId(portal, channelId)
                                channelEle = ET.SubElement(
                                    channels, "channel", id=epgId
                                )
                                ET.SubElement(
                                    channelEle, "display-name"
                                ).text = channelName
                                logo = channelLogo(portals[portal], str(channelId), c.get("logo"), matched)
                                if logo:
                                    ET.SubElement(channelEle, "icon", src=logo)
                                for p in epg.get(channelId) or []:
                                    try:
                                        start = (
                                            datetime.utcfromtimestamp(
                                                int(p.get("start_timestamp"))
                                            ).strftime("%Y%m%d%H%M%S")
                                            + " +0000"
                                        )
                                        stop = (
                                            datetime.utcfromtimestamp(
                                                int(p.get("stop_timestamp"))
                                            ).strftime("%Y%m%d%H%M%S")
                                            + " +0000"
                                        )
                                        programmeEle = ET.SubElement(
                                            programmes,
                                            "programme",
                                            start=start,
                                            stop=stop,
                                            channel=epgId,
                                        )
                                        ET.SubElement(
                                            programmeEle, "title"
                                        ).text = p.get("name")
                                        episode = episodes.get(
                                            (portal, str(channelId), int(p.get("start_timestamp")))
                                        )
                                        if episode and episode.get("episodeTitle"):
                                            ET.SubElement(programmeEle, "sub-title").text = episode["episodeTitle"]
                                        ET.SubElement(
                                            programmeEle, "desc"
                                        ).text = p.get("descr")
                                        if episode:
                                            xmltvEpisode(programmeEle, episode)
                                    except:
                                        pass
                        except:
                            pass
                else:
                    logger.error("Error making XMLTV for {}, skipping".format(name))

    xmltv = channels
    for programme in programmes.iter("programme"):
        xmltv.append(programme)

    return Response(
        ET.tostring(xmltv, encoding="unicode", xml_declaration=True),
        mimetype="text/xml",
    )


# One portal connection per channel: a request for a channel that's already streaming
# (from Plex, Jellyfin, an app or a browser preview) joins that stream instead of opening
# another, since portals limit connections per account.
SHARE_GRACE = 5  # seconds an unwatched shared stream stays open, for a quick reconnect
# Chunks (ffmpeg writes about 32 KB at a time) a viewer may fall behind before it's
# dropped: room for the burst a stream starts with, several seconds of 4K the portal
# had buffered. Memory is only used while a viewer is behind.
VIEWER_BACKLOG = 2048
sharedStreams = {}
sharedStreamsLock = threading.Lock()
# Each kind of viewer's claim on a tuner: a new channel may stop streams whose viewers all
# have a lower claim. Plex and other players come first, then recordings, then previews.
KIND_PRIORITY = {"preview": 0, "recording": 1, "client": 2}
TUNER_BUSY = recordings.TUNER_BUSY
# Why a tile's last preview ended or didn't start, by (viewer id, tile id), so the page can
# say: "busy" (no free tuner) or the kind of viewer that needed its tuner.
previewOutcomes = {}
OUTCOME_KEEP = 600  # seconds
admissionLock = threading.Lock()
# Previews still connecting to the portal, by (viewer id, tile id): (stream, viewer), so a
# tile that changes channel again before the last one started can give that one up.
pendingPreviews = {}


class SharedStream:
    """One ffmpeg reading a channel, its output copied to every viewer of that channel."""

    def __init__(self, key):
        self.key = key
        self.viewers = []
        self.lock = threading.Lock()
        self.process = None
        self.done = False
        self.idleSince = None
        self.entry = None  # its line in `occupied`
        self.onEnd = None
        self.created = time.time()
        self.closing = False  # being stopped to free its tuner: nobody new may join

    def join(self, ip, kind="client", tile=None, account=None):
        """kind: "client" (Plex, Jellyfin, apps), "recording" or "preview"; tile: a preview's
        (viewer id, tile id); account: the Account username (or "operator"), for the streams list."""
        viewer = {
            "queue": queue.Queue(VIEWER_BACKLOG),
            "ip": ip,
            "kind": kind,
            "tile": tile,
            "account": account,
        }
        with self.lock:
            if self.done or self.closing:
                return None
            self.viewers.append(viewer)
            self.idleSince = None
            self.count()
        return viewer

    def leave(self, viewer, linger=True):
        """linger: keep the stream open SHARE_GRACE seconds if that was its last viewer, in
        case it comes back; otherwise close it at once."""
        with self.lock:
            if viewer in self.viewers:
                self.viewers.remove(viewer)
            last = not self.viewers
            if last:
                self.idleSince = time.time()
            self.count()
        if last and not linger and self.process is not None:
            self.end()

    def count(self):
        if self.entry is not None:
            self.entry["viewers"] = len(self.viewers)
            self.entry["kinds"] = sorted({v["kind"] for v in self.viewers})
            self.entry["accounts"] = sorted(
                {v["account"] for v in self.viewers if v.get("account")}
            )

    def priority(self):
        """The highest claim among its viewers; a stream nobody watches has the lowest."""
        with self.lock:
            return max((KIND_PRIORITY[v["kind"]] for v in self.viewers), default=0)

    def start(self, cmd, entry, onEnd):
        """Start reading the channel. False if it was stopped while it was connecting."""
        with self.lock:
            if self.done or self.closing:
                return False
            self.entry, self.onEnd = entry, onEnd
            self.count()
            self.process = subprocess.Popen(cmd, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        threading.Thread(target=self.pump, daemon=True).start()
        return True

    def abandon(self, viewer):
        """A viewer gave up while the stream was still connecting; stop connecting if it was the only one."""
        with self.lock:
            if viewer in self.viewers:
                self.viewers.remove(viewer)
            unwanted = not self.viewers and self.process is None
            self.count()
        if unwanted:
            self.end()

    def closeForRoom(self, kind):
        """Mark it closing if a viewer of this kind may take its tuner: only streams that
        nobody but previews watches can be stopped, and previews can't stop them. Returns
        its preview tiles, or None if it must stay."""
        with self.lock:
            if self.done:
                return []
            claim = max((KIND_PRIORITY[v["kind"]] for v in self.viewers), default=KIND_PRIORITY["preview"])
            if claim > KIND_PRIORITY["preview"] or KIND_PRIORITY[kind] <= claim:
                return None
            self.closing = True
            return [v["tile"] for v in self.viewers if v["tile"]]

    def pump(self):
        failed = False
        try:
            while True:
                chunk = self.process.stdout.read1(65536)
                if not chunk:
                    failed = self.process.wait(5) != 0
                    break
                with self.lock:
                    viewers = list(self.viewers)
                    idle = self.idleSince is not None and time.time() - self.idleSince > SHARE_GRACE
                if idle:
                    break  # nobody has watched for a while
                for viewer in viewers:
                    try:
                        viewer["queue"].put_nowait(chunk)
                    except queue.Full:
                        logger.info("A viewer ({}) fell too far behind Portal({}):Channel({}) and was dropped".format(viewer["ip"], *self.key))
                        self.leave(viewer)  # too far behind: let the others carry on
                        # Let go of its backlog now: a browser that stopped reading may keep
                        # its connection (and this queue) for many minutes.
                        backlog = viewer["queue"]
                        with backlog.mutex:
                            backlog.queue.clear()
                        backlog.put_nowait(None)
        except Exception:
            failed = True
        finally:
            self.end(failed)

    def end(self, failed=False):
        with self.lock:
            if self.done:
                return
            self.done = True
            viewers = list(self.viewers)
        if self.process:
            self.process.kill()
            self.process.wait()
        with sharedStreamsLock:
            if sharedStreams.get(self.key) is self:
                del sharedStreams[self.key]
        for viewer in viewers:
            try:
                viewer["queue"].put_nowait(None)
            except queue.Full:
                pass
        if self.onEnd:
            self.onEnd(failed)


def watchShared(stream, viewer):
    try:
        while True:
            try:
                chunk = viewer["queue"].get(timeout=30)
            except queue.Empty:
                break
            if chunk is None:
                break
            yield chunk
    finally:
        stream.leave(viewer)


# Browsers play fragmented MP4, so a preview remuxes its copy of the shared stream here.
# Half-second fragments as well as one per keyframe: the browser can start once it has a
# whole fragment, and keyframes can be seconds apart.
PREVIEW_REMUX = [
    "ffmpeg", "-loglevel", "panic", "-hide_banner", "-f", "mpegts", "-i", "pipe:0",
    "-vcodec", "copy", "-f", "mp4", "-movflags", "frag_keyframe+empty_moov+default_base_moof",
    "-frag_duration", "500000", "pipe:1",
]


def watchPreview(stream, viewer, tile):
    """A browser preview of a shared stream, as fragmented MP4, in tile (viewer id, tile id).
    The tile's next preview stops it (see stopPreview), and the stream closes at once if
    nobody else watches."""
    previewOutcomes.pop(tile, None)  # it's playing: nothing to explain
    preview = {
        "stop": threading.Event(),
        "process": None,
        "leave": lambda: stream.leave(viewer, linger=False),  # the next channel may need the connection now
    }
    previews[tile] = preview
    remux = None
    try:
        remux = subprocess.Popen(PREVIEW_REMUX, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        preview["process"] = remux
        threading.Thread(target=feedPreview, args=(viewer, remux, preview), daemon=True).start()
        while not preview["stop"].is_set():
            chunk = remux.stdout.read1(65536)
            if not chunk:
                break
            yield chunk
    finally:
        if remux:
            remux.kill()
            remux.wait()
        preview["leave"]()
        try:
            viewer["queue"].put_nowait(None)  # let feedPreview finish
        except queue.Full:
            pass
        if previews.get(tile) is preview:
            previews.pop(tile, None)


def feedPreview(viewer, remux, preview):
    try:
        while not preview["stop"].is_set():
            try:
                chunk = viewer["queue"].get(timeout=30)
            except queue.Empty:
                break
            if chunk is None:
                break
            remux.stdin.write(chunk)
            remux.stdin.flush()
    except (OSError, ValueError):
        pass  # the preview stopped
    finally:
        try:
            remux.stdin.close()
        except (OSError, ValueError):
            pass


def ffmpegCommand(link, proxy, realTime=True):
    """The ffmpeg command from Settings for a stream at link, as a list."""
    cmd = str(getSettings()["ffmpeg command"]).replace("<url>", link)
    cmd = cmd.replace("<timeout>", str(int(getSettings()["ffmpeg timeout"]) * int(1000000)))
    if proxy:
        cmd = cmd.replace("<proxy>", proxy)
    else:
        cmd = cmd.replace("-http_proxy <proxy>", "")
    cmd = cmd.split()
    if not realTime:
        # Without -re ffmpeg passes on what the portal has buffered at once, so a
        # preview starts sooner; after that a live stream comes in real time anyway.
        cmd = [part for part in cmd if part != "-re"]
    return cmd


def startShared(shared, cmd, portalId, portalName, mac, channelId, channelName, ip, account=None):
    """Start shared reading the channel. False if it was stopped while it was connecting."""
    entry = {
        "mac": mac,
        "channel id": channelId,
        "channel name": channelName,
        "client": ip,
        "account": account,
        "portal name": portalName,
        "start time": datetime.now(timezone.utc).timestamp(),
    }
    occupied.setdefault(portalId, []).append(entry)
    logger.info("Occupied Portal({}):MAC({})".format(portalId, mac))

    def onEnd(failed):
        entries = occupied.get(portalId, [])
        for i, e in enumerate(entries):
            if e is entry:
                del entries[i]
                break
        logger.info("Unoccupied Portal({}):MAC({})".format(portalId, mac))
        if failed:
            logger.info("Ffmpeg closed with error. Moving MAC({}) for Portal({})".format(mac, portalName))
            moveMac(portalId, mac)

    if not shared.start(cmd, entry, onEnd):
        onEnd(False)
        return False
    return True


def stopPreview(tile):
    """Stop the preview playing (or still connecting) in tile, (viewer id, tile id), so its
    portal connection is free."""
    pending = pendingPreviews.pop(tile, None)
    if pending:
        stream, viewer = pending
        stream.abandon(viewer)
    preview = previews.pop(tile, None)
    if not preview:
        return
    preview["stop"].set()
    process = preview["process"]
    if process:
        process.kill()
    # Here rather than waiting for the preview's response to notice: it may be stuck
    # sending to the browser.
    preview["leave"]()


# What a MAC with no streams per MAC limit (0) adds to the automatic tuner count: the
# portal sets no bound, but Plex and Jellyfin need a number. A Tuners cap overrides it.
UNLIMITED_STREAMS_PER_MAC = 4


def portalTuners():
    """How many channels each switched-on portal can have open at once, {name: count}:
    its MACs times its streams per MAC."""
    counts = {}
    for portal in getPortals().values():
        if portal.get("enabled") != "true":
            continue
        try:
            perMac = int(portal.get("streams per mac") or 0)
        except (TypeError, ValueError):
            perMac = 0
        counts[portal["name"]] = len(portal.get("macs", {})) * (perMac if perMac > 0 else UNLIMITED_STREAMS_PER_MAC)
    return counts


def tunerCap():
    """The Tuners setting as a cap, or None when it is blank (automatic) or not a positive number."""
    try:
        cap = int(getSettings().get("hdhr tuners") or 0)
    except (TypeError, ValueError):
        return None
    return cap if cap > 0 else None


def tunerCount():
    """How many channels may be open at once, across all portals: what the switched-on
    portals allow between them, capped by the Tuners setting when it is set. At least 1."""
    count = sum(portalTuners().values())
    cap = tunerCap()
    if cap is not None:
        count = min(count, cap)
    return max(1, count)


def portalHasFreeSlot(portalId, ignoring=None):
    """Whether a MAC of the portal has a free slot. `ignoring` is an `occupied` entry to count
    as free: the session a `replaces` hands its slot over from."""
    return freeMacs(portalId, ignoring) != []


def freeMacs(portalId, ignoring=None):
    """The portal's MACs with a free slot (all of them with no streams per MAC limit)."""
    portal = getPortals()[portalId]
    perMac = int(portal.get("streams per mac"))
    entries = [e for e in occupied.get(portalId, []) if e is not ignoring]
    return [mac for mac in portal["macs"]
            if perMac == 0 or sum(1 for e in entries if e["mac"] == mac) < perMac]


def noteOutcome(tile, reason):
    now = time.time()
    for key in [k for k, v in previewOutcomes.items() if now - v["time"] > OUTCOME_KEEP]:
        previewOutcomes.pop(key, None)
    previewOutcomes[tile] = {"reason": reason, "time": now}


def stopForRoom(stream, kind):
    """Stop stream so a viewer of this kind can have its tuner, telling its previews why.
    False if someone it may not stop started watching it meanwhile."""
    tiles = stream.closeForRoom(kind)
    if tiles is None:
        return False
    logger.info("Stopping Portal({}):Channel({}) to free a tuner for a {}".format(stream.key[0], stream.key[1], kind))
    for tile in tiles:
        noteOutcome(tile, kind)
        stopPreview(tile)
    stream.end()
    return True


def busyReason(portalId):
    """Which limit keeps a new channel out, for the refusal: ("portal", message) when the
    portal's streams per MAC are all taken, else ("tuners", message)."""
    if not portalHasFreeSlot(portalId):
        portal = getPortals()[portalId]
        total = int(portal.get("streams per mac") or 0) * len(portal["macs"])
        return "portal", "{} is at its limit of {} stream{}".format(portal["name"], total, "" if total == 1 else "s")
    count = tunerCount()
    return "tuners", "All {} tuner{} in use".format(count, " is" if count == 1 else "s are")


def makeRoom(portalId, kind, starting):
    """Make sure a new channel for a viewer of this kind fits within the Tuners setting and
    the portal's streams per MAC, stopping streams with a lower claim, oldest first, if it
    doesn't. starting is the new channel's own shared stream. True if it fits."""
    with admissionLock:
        return roomFor(portalId, kind, starting)


def roomFor(portalId, kind, starting=None, tuner=True, ignoring=None):
    """makeRoom's work, for a caller already holding admissionLock. tuner=False is an On
    Demand session: it needs a slot on the portal's MACs but no Tuner (ADR 0005). `ignoring`
    is an `occupied` entry whose slot counts as free (see portalHasFreeSlot)."""
    onDemandSessions.sweep()  # an idle session's slot is free
    yieldDownloads(portalId)  # a download never keeps a viewer out
    while True:
        with sharedStreamsLock:
            others = [s for s in sharedStreams.values() if s is not starting and not s.done]
        tunersFull = tuner and len(others) >= tunerCount()
        portalFull = not portalHasFreeSlot(portalId, ignoring)
        if not tunersFull and not portalFull:
            return True
        # Only streams nobody but previews watches (or nobody at all), including ones
        # still connecting; and only for a recording or a player.
        victims = [
            s for s in others
            if s.priority() == KIND_PRIORITY["preview"] < KIND_PRIORITY[kind]
            and (not portalFull or s.key[0] == portalId)
        ]
        if not victims:
            return False
        stopForRoom(min(victims, key=lambda s: s.created), kind)


@app.route("/play/<portalId>/<channelId>", methods=["GET"])
def channel(portalId, channelId):
    viewer, _ = resolveViewer()
    if viewer == "account":
        # Credentials-optional: only an Account's request is enforced; the operator and no
        # credentials are allowed. An Account's ?web=true / ?recording= are ignored (see
        # playChannel): previews and recordings are the operator's, so they don't skip this.
        portal = getPortals().get(portalId)
        if portal is not None and channelId not in plexLineup(portal, viewerBlocks()):
            return make_response("Not found", 404)
    try:
        return playChannel(portalId, channelId)
    finally:
        # A shared stream set up for this request that never started: let anyone who
        # joined it in the meantime go, and stop others joining it.
        shared = flask.g.pop("startingShare", None)
        if shared is not None:
            for tile, (stream, _) in list(pendingPreviews.items()):
                if stream is shared:
                    pendingPreviews.pop(tile, None)
            if shared.process is None:
                shared.end()


@app.route("/preview/status", methods=["GET"])
@authorise
def previewStatus():
    """Why a tile's last preview stopped or didn't start, if STB-Proxy knows."""
    tile = (request.args.get("viewer") or request.remote_addr, request.args.get("tile") or "player")
    outcome = previewOutcomes.get(tile)
    fresh = outcome is not None and time.time() - outcome["time"] < OUTCOME_KEEP
    return flask.jsonify({"reason": outcome["reason"] if fresh else None})


def playChannel(portalId, channelId):
    def streamData():
        def occupy():
            occupied.setdefault(portalId, [])
            occupied.get(portalId, []).append(
                {
                    "mac": mac,
                    "channel id": channelId,
                    "channel name": channelName,
                    "client": ip,
                    "portal name": portalName,
                    "start time": startTime,
                }
            )
            logger.info("Occupied Portal({}):MAC({})".format(portalId, mac))

        def unoccupy():
            occupied.get(portalId, []).remove(
                {
                    "mac": mac,
                    "channel id": channelId,
                    "channel name": channelName,
                    "client": ip,
                    "portal name": portalName,
                    "start time": startTime,
                }
            )
            logger.info("Unoccupied Portal({}):MAC({})".format(portalId, mac))

        try:
            startTime = datetime.now(timezone.utc).timestamp()
            occupy()
            with subprocess.Popen(
                ffmpegcmd,
                stdin=subprocess.DEVNULL,
                stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL,
            ) as ffmpeg_sp:
                while True:
                    chunk = ffmpeg_sp.stdout.read(1024)
                    if len(chunk) == 0:
                        if ffmpeg_sp.poll() != 0:
                            logger.info("Ffmpeg closed with error({}). Moving MAC({}) for Portal({})".format(str(ffmpeg_sp.poll()), mac, portalName))
                            moveMac(portalId, mac)
                        break
                    yield chunk
        except:
            pass
        finally:
            unoccupy()
            ffmpeg_sp.kill()

    def testStream():
        timeout = int(getSettings()["ffmpeg timeout"]) * int(1000000)
        ffprobecmd = ["ffprobe", "-timeout", str(timeout), "-i", link]

        if proxy:
            ffprobecmd.insert(1, "-http_proxy")
            ffprobecmd.insert(2, proxy)

        with subprocess.Popen(
            ffprobecmd,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        ) as ffprobe_sb:
            ffprobe_sb.communicate()
            if ffprobe_sb.returncode == 0:
                return True
            else:
                return False

    def isMacFree():
        count = 0
        for i in occupied.get(portalId, []):
            if i["mac"] == mac:
                count = count + 1
        if count < streamsPerMac:
            return True
        else:
            return False

    portal = getPortals().get(portalId)
    portalName = portal.get("name")
    url = portal.get("url")
    macs = list(portal["macs"].keys())
    streamsPerMac = int(portal.get("streams per mac"))
    proxy = portal["proxy"]
    web = request.args.get("web")
    recording = request.args.get("recording")
    if getattr(g, "viewer", None) == "account":
        # Only the operator's UI makes previews and recordings: an Account asking for one is
        # an ordinary player (no tile to stop another browser's, no recording's claim).
        web = recording = None
    kind = "preview" if web else "recording" if recording else "client"
    ip = request.remote_addr
    account = viewerLabel()
    # Each browser sends its own ID: behind a reverse proxy every viewer has the proxy's IP.
    viewer = request.args.get("viewer") or ip
    tile = (viewer, request.args.get("tile") or "player") if web else None

    logger.info(
        "IP({}) requested Portal({}):Channel({})".format(ip, portalId, channelId)
    )
    yieldDownloads(portalId)  # also for "stream method" redirect, which skips admission

    if web:
        stopPreview(tile)
        previewOutcomes.pop(tile, None)  # a new try: whatever stopped the last one may be over

    channelName = None  # set once a MAC is free; the fallback search below reads it
    shared = None
    if web or recording or getSettings().get("stream method", "ffmpeg") == "ffmpeg":
        key = (portalId, channelId)
        with sharedStreamsLock:
            existing = sharedStreams.get(key)
            if existing is not None and not existing.done:
                joined = existing.join(ip, kind, tile, account)
                if joined:
                    logger.info("IP({}) shares the stream already open for Portal({}):Channel({})".format(ip, portalId, channelId))
                    if web:
                        return Response(watchPreview(existing, joined, tile), mimetype="application/octet-stream")
                    return Response(watchShared(existing, joined), mimetype="application/octet-stream")
            shared = SharedStream(key)
            sharedStreams[key] = shared
        flask.g.startingShare = shared
        firstViewer = shared.join(ip, kind, tile, account)
        if not makeRoom(portalId, kind, shared):
            reason, message = busyReason(portalId)
            logger.info("No room for Portal({}):Channel({}): {}".format(portalId, channelId, message))
            if tile:
                noteOutcome(tile, "busy")
            return flask.jsonify({"error": TUNER_BUSY, "reason": reason, "message": message}), 503
        if tile:
            pendingPreviews[tile] = (shared, firstViewer)

    freeMac = False

    for mac in macs:
        channels = None
        cmd = None
        link = None
        if streamsPerMac == 0 or isMacFree():
            logger.info(
                "Trying Portal({}):MAC({}):Channel({})".format(portalId, mac, channelId)
            )
            freeMac = True
            token = stb.getToken(url, mac, proxy)
            if token:
                stb.getProfile(url, mac, token, proxy)
                channels = stb.getAllChannels(url, mac, token, proxy)
                if channels and not any(str(c["id"]) == channelId for c in channels):
                    # The cached list may be older than the channel.
                    channels = stb.getAllChannels(url, mac, token, proxy, refresh=True)

        if channels:
            for c in channels:
                if str(c["id"]) == channelId:
                    channelName = portal.get("custom channel names", {}).get(channelId)
                    if channelName == None:
                        channelName = c["name"]
                    cmd = c["cmd"]
                    break

        if cmd:
            if "http://localhost/" in cmd:
                link = stb.getLink(url, mac, token, cmd, proxy)
            else:
                link = cmd.split(" ")[1]

        if link:
            # Previews skip the test: the browser retries, then offers Mark dead, by itself.
            if web or getSettings().get("test streams", "true") == "false" or testStream():
                if web:
                    cmd = ffmpegCommand(link, proxy, realTime=False)
                    if not startShared(shared, cmd, portalId, portalName, mac, channelId, channelName, ip, account):
                        return flask.jsonify({"error": TUNER_BUSY}), 503  # stopped while connecting
                    return Response(watchPreview(shared, firstViewer, tile), mimetype="application/octet-stream")

                else:
                    if recording or getSettings().get("stream method", "ffmpeg") == "ffmpeg":
                        cmd = ffmpegCommand(link, proxy)
                        if not startShared(shared, cmd, portalId, portalName, mac, channelId, channelName, ip, account):
                            return flask.jsonify({"error": TUNER_BUSY}), 503  # stopped while connecting
                        return Response(watchShared(shared, firstViewer), mimetype="application/octet-stream")
                    else:
                        logger.info("Redirect sent")
                        return redirect(link)

        logger.info(
            "Unable to connect to Portal({}) using MAC({})".format(portalId, mac)
        )
        logger.info("Moving MAC({}) for Portal({})".format(mac, portalName))
        moveMac(portalId, mac)

        if not getSettings().get("try all macs", "false") == "true":
            break

    if not web:
        logger.info(
            "Portal({}):Channel({}) is not working. Looking for fallbacks...".format(
                portalId, channelId
            )
        )

        portals = getPortals()
        for portal in portals:
            if portals[portal]["enabled"] == "true":
                fallbackChannels = portals[portal]["fallback channels"]
                if channelName in fallbackChannels.values():
                    url = portals[portal].get("url")
                    macs = list(portals[portal]["macs"].keys())
                    proxy = portals[portal]["proxy"]
                    for mac in macs:
                        channels = None
                        cmd = None
                        link = None
                        if streamsPerMac == 0 or isMacFree():
                            for k, v in fallbackChannels.items():
                                if v == channelName:
                                    try:
                                        token = stb.getToken(url, mac, proxy)
                                        stb.getProfile(url, mac, token, proxy)
                                        channels = stb.getAllChannels(
                                            url, mac, token, proxy
                                        )
                                    except:
                                        logger.info(
                                            "Unable to connect to fallback Portal({}) using MAC({})".format(
                                                portalId, mac
                                            )
                                        )
                                    if channels:
                                        fChannelId = k
                                        for c in channels:
                                            if str(c["id"]) == fChannelId:
                                                cmd = c["cmd"]
                                                break
                                        if cmd:
                                            if "http://localhost/" in cmd:
                                                link = stb.getLink(
                                                    url, mac, token, cmd, proxy
                                                )
                                            else:
                                                link = cmd.split(" ")[1]
                                            if link:
                                                if testStream():
                                                    logger.info(
                                                        "Fallback found for Portal({}):Channel({})".format(
                                                            portalId, channelId
                                                        )
                                                    )
                                                    if (
                                                        getSettings().get(
                                                            "stream method", "ffmpeg"
                                                        )
                                                        == "ffmpeg"
                                                    ):
                                                        ffmpegcmd = str(
                                                            getSettings()[
                                                                "ffmpeg command"
                                                            ]
                                                        )
                                                        ffmpegcmd = ffmpegcmd.replace(
                                                            "<url>", link
                                                        )
                                                        ffmpegcmd = ffmpegcmd.replace(
                                                            "<timeout>",
                                                            str(
                                                                int(
                                                                    getSettings()[
                                                                        "ffmpeg timeout"
                                                                    ]
                                                                )
                                                                * int(1000000)
                                                            ),
                                                        )
                                                        if proxy:
                                                            ffmpegcmd = (
                                                                ffmpegcmd.replace(
                                                                    "<proxy>", proxy
                                                                )
                                                            )
                                                        else:
                                                            ffmpegcmd = ffmpegcmd.replace(
                                                                "-http_proxy <proxy>",
                                                                "",
                                                            )
                                                        " ".join(
                                                            ffmpegcmd.split()
                                                        )  # cleans up multiple whitespaces
                                                        ffmpegcmd = ffmpegcmd.split()
                                                        return Response(
                                                            streamData(),
                                                            mimetype="application/octet-stream",
                                                        )
                                                    else:
                                                        logger.info("Redirect sent")
                                                        return redirect(link)

    if freeMac:
        logger.info(
            "No working streams found for Portal({}):Channel({})".format(
                portalId, channelId
            )
        )
        # A free MAC that couldn't start the channel (the portal's stream server
        # answered 404, say) is a broken channel, not a full tuner: 503 would have the
        # players say "No room for this channel" and offer to wait for one.
        return make_response("{} couldn't start this channel".format(portalName), 502)

    logger.info(
        "No free MAC for Portal({}):Channel({})".format(portalId, channelId)
    )
    return make_response("No streams available", 503)


ACTIVITY_WINDOW = 24 * 3600
NOW_PLAYING_TYPES = {"1": "TV", "2": "Video", "3": "Karaoke", "4": "Audio", "5": "Radio"}


def macActivity(portal, mac):
    """What the portal has told us about other use of this MAC, from our profile requests."""
    log = stb.profileLog.get((portal["url"], mac))
    if not log:
        return {"mac": mac, "checked": None}
    profile = log["profile"]
    timezone = log["timezone"]
    now = time.time()
    watchdog = stb.portalTime(profile.get("last_watchdog"), timezone)
    try:
        timeout = int(profile.get("watchdog_timeout") or 900)
    except ValueError:
        timeout = 900
    content = re.sub(r"<[^>]+>", "", str(profile.get("now_playing_content") or ""))
    content = re.sub(r"^\w+:\s*", "", content)
    content = re.sub(r"\s+from\s+\d{4}-.*$", "", content).strip()
    return {
        "mac": mac,
        "checked": log.get("checked"),
        # Logins by other devices or apps (another STB-Proxy, a box) since we started watching.
        "otherLogins": [t for t in log["others"] if now - t < ACTIVITY_WINDOW],
        "watchingSince": log["ours"][0] if log["ours"] else None,
        # Only a real box or emulator checks in, so a recent check-in means one is on.
        "boxCheckIn": watchdog,
        "boxOn": bool(watchdog and log["checked"] - watchdog < timeout),
        "boxWatching": content,
        "boxWatchingType": NOW_PLAYING_TYPES.get(str(profile.get("now_playing_type")), ""),
        "boxWatchingSince": stb.portalTime(profile.get("now_playing_start"), timezone),
    }


@app.route("/account/activity", methods=["GET"])
@authorise
def accountActivity():
    portals = getPortals()
    return flask.jsonify([
        {"portal": portals[p]["name"], "macs": [macActivity(portals[p], mac) for mac in portals[p]["macs"]]}
        for p in portals if portals[p]["enabled"] == "true"
    ])


@app.route("/account/check", methods=["POST"])
@authorise
def accountCheck():
    """Ask the portal now (one profile request per MAC; a login only if ours has expired)."""
    for portal in getPortals().values():
        if portal["enabled"] != "true":
            continue
        for mac in portal["macs"]:
            token = stb.getToken(portal["url"], mac, portal["proxy"])
            if token:
                stb.getProfile(portal["url"], mac, token, portal["proxy"], refresh=True)
    return accountActivity()


# Named filters for the editor and guide pages, kept in config.json so every browser sees them.
FILTER_PAGES = ("editor", "guide")


@app.route("/filters/<page>", methods=["GET"])
@authorise
def savedFilters(page):
    if page not in FILTER_PAGES:
        return flask.jsonify({"error": "Unknown page"}), 404
    return flask.jsonify(getSavedFilters().get(page, {}))


@app.route("/filters/<page>", methods=["POST"])
@authorise
def saveFilter(page):
    data = request.get_json(force=True, silent=True) or {}
    name = str(data.get("name", "")).strip()[:60]
    filters = data.get("filters")
    if page not in FILTER_PAGES or not name or not isinstance(filters, dict) or len(json.dumps(filters)) > 4000:
        return flask.jsonify({"error": "Give a name and the filters to save"}), 400
    saved = json.loads(json.dumps(getSavedFilters()))
    pageFilters = saved.setdefault(page, {})
    if data.get("delete"):
        pageFilters.pop(name, None)
    else:
        pageFilters[name] = filters
    saveSavedFilters(saved)
    return flask.jsonify(pageFilters)


# ---- API for integrations such as Home Assistant. JSON in and out, and every call needs
# the API token from Settings: "Authorization: Bearer <token>" (or an "X-API-Key" header).
def apiAuth(f):
    @wraps(f)
    def decorated(*args, **kwargs):
        token = getSettings()["api token"]
        given = request.headers.get("X-API-Key") or ""
        auth = request.headers.get("Authorization", "")
        if auth.lower().startswith("bearer "):
            given = auth[7:].strip()
        if not token or not secrets.compare_digest(given, token):
            return flask.jsonify({"error": "Missing or wrong API token (see Settings)"}), 401
        return f(*args, **kwargs)

    return decorated


def plexStatus():
    return {
        "configured": plexConfigured(),
        "ok": lastPlexSync["ok"],
        "message": lastPlexSync["message"],
        "time": lastPlexSync["time"],
        "retryAt": syncRetry["at"],
    }


def jellyfinStatus():
    return {
        "configured": jellyfinConfigured(),
        "ok": lastJellyfinSync["ok"],
        "message": lastJellyfinSync["message"],
        "time": lastJellyfinSync["time"],
        "retryAt": syncRetry["at"],
    }


def blockStates():
    """Every block the API shows: hidden ones are left out."""
    return [
        {"name": b["name"], "enabled": b["enabled"], "channels": b["channels"], "dead": b["dead"]}
        for b in availability.blockSummaries(getPortals(), getBlocks(), getHiddenBlocks())
        if not b["hidden"]
    ]


def findBlock(name):
    """The block called name, ignoring case if there's exactly one such; else None. Hidden blocks aren't found."""
    names = availability.blockNames(getPortals()) - set(getHiddenBlocks())
    if name in names:
        return name
    matches = [n for n in names if n.lower() == name.lower()]
    return matches[0] if len(matches) == 1 else None


def setBlock(name, enabled):
    blocks = getBlocks()
    changed = (blocks.get(name) == "true") != enabled
    if changed:
        blocks = dict(blocks)
        blocks[name] = "true" if enabled else "false"
        saveBlocks(blocks)
        logger.info("Block({}) switched {} (API)".format(name, "on" if enabled else "off"))
        syncPlex()
    block = next(b for b in blockStates() if b["name"] == name)
    return dict(block, changed=changed, plex=plexStatus(), jellyfin=jellyfinStatus())


@app.route("/api/status", methods=["GET"])
@apiAuth
def apiStatus():
    portals = getPortals()
    blocks = getBlocks()
    lineup = sum(len(plexLineup(portals[p], blocks)) for p in portals if portals[p]["enabled"] == "true")
    activity = [macActivity(portals[p], mac) for p in portals if portals[p]["enabled"] == "true" for mac in portals[p]["macs"]]
    with sharedStreamsLock:
        streams = [s for s in sharedStreams.values() if not s.done]
    viewers = {kind: 0 for kind in KIND_PRIORITY}
    for stream in streams:
        with stream.lock:
            for v in stream.viewers:
                viewers[v["kind"]] += 1
    return flask.jsonify({
        "version": version.VERSION,
        "lineup": lineup,
        "streams": sum(len(v) for v in occupied.values()),
        "tuners": {"total": tunerCount(), "used": len(streams)},
        "viewers": viewers,
        "blocks": blockStates(),
        "plex": plexStatus(),
        "jellyfin": jellyfinStatus(),
        "otherLogins": sum(len(a.get("otherLogins", [])) for a in activity),
        "boxOn": any(a.get("boxOn") for a in activity),
    })


@app.route("/api/blocks", methods=["GET"])
@apiAuth
def apiBlocks():
    return flask.jsonify(blockStates())


@app.route("/api/blocks/<path:name>", methods=["GET", "POST"])
@apiAuth
def apiBlock(name):
    found = findBlock(name)
    if not found:
        return flask.jsonify({"error": "No block called {}".format(name)}), 404
    if request.method == "GET":
        return flask.jsonify(next(b for b in blockStates() if b["name"] == found))
    data = request.get_json(force=True, silent=True) or {}
    if not isinstance(data.get("enabled"), bool):
        return flask.jsonify({"error": 'Send {"enabled": true} or {"enabled": false}'}), 400
    return flask.jsonify(setBlock(found, data["enabled"]))


@app.route("/api/blocks/<path:name>/<any(on, off, toggle):action>", methods=["POST"])
@apiAuth
def apiBlockAction(name, action):
    found = findBlock(name)
    if not found:
        return flask.jsonify({"error": "No block called {}".format(name)}), 404
    enabled = {"on": True, "off": False}.get(action, getBlocks().get(found) != "true")
    return flask.jsonify(setBlock(found, enabled))


@app.route("/api/plex", methods=["GET"])
@apiAuth
def apiPlex():
    return flask.jsonify(plexStatus())


@app.route("/api/jellyfin", methods=["GET"])
@apiAuth
def apiJellyfin():
    return flask.jsonify(jellyfinStatus())


@app.route("/api/sync", methods=["POST"])
@app.route("/api/plex/sync", methods=["POST"])
@apiAuth
def apiPlexSync():
    """Sync every configured media server (Plex and Jellyfin) now."""
    syncPlex()
    return flask.jsonify({"plex": plexStatus(), "jellyfin": jellyfinStatus(), **plexStatus()})


@app.route("/dashboard")
@authorise
def dashboard():
    return render_template("dashboard.html")


@app.route("/streaming")
@authorise
def streaming():
    onDemandSessions.sweep()  # an idle On Demand session is gone, not still streaming
    return flask.jsonify(occupied)


@app.route("/streams")
@authorise
def streams():
    return render_template("streams.html")


@app.route("/streams/stop", methods=["POST"])
@authorise
def stopStream():
    """Stop an active stream from the Streams page: kill its ffmpeg and drop its viewers,
    freeing its tuner. An On Demand session is named by `session` instead, and ends with
    the reason "stopped"."""
    download = request.form.get("download")
    if download:
        downloader = existingDownloader()
        rec = downloader.get(download) if downloader is not None else None
        if rec is None or rec["status"] != "downloading":
            return flask.jsonify({"error": "That download is not running"}), 404
        logger.info("Operator paused the download of {}".format(rec["title"]))
        yieldDownloads(rec["portal"])
        return flask.jsonify({"ok": True})
    sid = request.form.get("session")
    if sid:
        session = onDemandSessions.sessions.get(sid)
        if session is None or session.reason is not None:
            return flask.jsonify({"error": "That stream is not running"}), 404
        logger.info("Operator stopped the On Demand session of {} ({})".format(session.account, session.title))
        session.end("stopped")
        return flask.jsonify({"ok": True})
    portalId = request.form.get("portal")
    channelId = request.form.get("channel")
    with sharedStreamsLock:
        shared = sharedStreams.get((portalId, channelId))
    if shared is None:
        return flask.jsonify({"error": "That stream is not running"}), 404
    logger.info("Operator stopped Portal({}):Channel({})".format(portalId, channelId))
    shared.end()
    return flask.jsonify({"ok": True})


@app.route("/log")
@authorise
def log():
    with open("STB-Proxy.log") as f:
        log = f.read()
    return log


# HD Homerun #


def hdhr(f):
    """The HDHomeRun gate: security off, the operator, or a resolved Account; else 404.
    An Account is parked on flask.g so /lineup.json and /lineup.post can scope to it."""
    @wraps(f)
    def decorated(*args, **kwargs):
        viewer, _ = resolveViewer()
        settings = getSettings()
        hdhrenabled = settings["enable hdhr"]
        if hdhrenabled and (viewer or settings["enable security"] == "false"):
            return f(*args, **kwargs)
        return make_response("Error", 404)

    return decorated


@app.route("/discover.json", methods=["GET"])
@hdhr
def discover():
    settings = getSettings()
    name = settings["hdhr name"]
    id = settings["hdhr id"]
    data = {
        "BaseURL": host,
        "DeviceAuth": name,
        "DeviceID": id,
        "FirmwareName": "STB-Proxy",
        "FirmwareVersion": "1337",
        "FriendlyName": name,
        "LineupURL": host + "/lineup.json",
        "Manufacturer": "Chris",
        "ModelNumber": "1337",
        "TunerCount": tunerCount(),
    }
    return flask.jsonify(data)


@app.route("/lineup_status.json", methods=["GET"])
@hdhr
def status():
    data = {
        "ScanInProgress": 0,
        "ScanPossible": 0,
        "Source": "Antenna",
        "SourceList": ["Antenna"],
    }
    return flask.jsonify(data)


def portalLineup(portalId, blocks):
    """One portal's channels for a scoped lineup, with their display values resolved.

    Walks the portal's MACs to a channel list and resolves custom names, numbers, genres,
    epg ids and logos. Returns (name, channels, genres, status): status is "empty" when the
    portal is disabled or has nothing in these blocks, "failed" when its channel list
    couldn't be read, else "ok". channels is empty unless the status is "ok". The walk is
    shared by the HDHomeRun feed and /api/lineup so both resolve channels the same way.
    """
    portal = getPortals()[portalId]
    name = portal["name"]
    if portal["enabled"] != "true":
        return name, [], None, "empty"
    enabledChannels = plexLineup(portal, blocks)
    if len(enabledChannels) == 0:
        return name, [], None, "empty"

    url = portal["url"]
    macs = list(portal["macs"].keys())
    proxy = portal["proxy"]
    customChannelNames = portal.get("custom channel names", {})
    customGenres = portal.get("custom genres", {})
    customChannelNumbers = portal.get("custom channel numbers", {})
    customEpgIds = portal.get("custom epg ids", {})

    allChannels = genres = None
    for mac in macs:
        try:
            token = stb.getToken(url, mac, proxy)
            stb.getProfile(url, mac, token, proxy)
            allChannels = stb.getAllChannels(url, mac, token, proxy)
        except:
            allChannels = None
            continue
        try:
            genres = stb.getGenreNames(url, mac, token, proxy)
        except:
            genres = None
        break

    if not allChannels:
        logger.error("Error making lineup for {}, skipping".format(name))
        return name, [], None, "failed"

    matched = matchedLogos(portalId, allChannels, genres)
    channels = []
    for channel in allChannels:
        channelId = str(channel.get("id"))
        if channelId not in enabledChannels:
            continue
        channelName = customChannelNames.get(channelId)
        if channelName == None:
            channelName = str(channel.get("name"))
        genre = customGenres.get(channelId)
        if genre == None:
            genre = (genres or {}).get(str(channel.get("tv_genre_id"))) or ""
        channelNumber = customChannelNumbers.get(channelId)
        if channelNumber == None:
            channelNumber = str(channel.get("number"))
        epgId = customEpgIds.get(channelId)
        if epgId == None:
            epgId = defaultEpgId(portalId, channelId)

        channels.append(
            {
                "channelId": channelId,
                "name": channelName,
                "number": channelNumber,
                "genre": genre,
                "epgId": epgId,
                "logo": channelLogo(portal, channelId, channel.get("logo"), matched),
            }
        )
    return name, channels, genres, "ok"


def buildLineup(blocks=None):
    """Every available channel as an HDHomeRun lineup entry plus its XMLTV id.

    blocks scopes the lineup to a viewer (see viewerBlocks); None is the full lineup, which
    is what server-side syncs want so the default blocks never leak into Plex or Jellyfin.
    Returns (entries, failedPortals). failedPortals names the portals whose channel list
    couldn't be fetched, so callers can tell an empty lineup from a failed one.
    """
    entries = []
    failedPortals = []
    for portal in getPortals():
        name, channels, _, status = portalLineup(portal, blocks)
        if status == "failed":
            failedPortals.append(name)
            continue
        for channel in channels:
            entries.append(
                {
                    "GuideNumber": channel["number"],
                    "GuideName": channel["name"],
                    "URL": "http://" + host + "/play/" + portal + "/" + channel["channelId"],
                    "epgId": channel["epgId"],
                }
            )

    return entries, failedPortals


def visibleBlockNames(blocks):
    """The blocks that may appear in /api/lineup: globally on and not hidden to this viewer.

    blocks is the dict viewerBlocks() returns: an account's assigned blocks with their
    global state, or None for the full lineup (operator / anonymous). An Account sees the
    hidden blocks assigned to it; operator and anonymous requests never see hidden blocks.
    """
    hidden = set(viewerHidden())
    states = getBlocks() if blocks is None else blocks
    return {name for name, state in states.items() if state == "true" and name not in hidden}


# The one /api/ route that is not token-guarded: the Android app authenticates with the same
# HTTP Basic the feeds use (operator -> matching Account -> 401), so it uses @feedAuthorise.
@app.route("/api/lineup", methods=["GET"])
@feedAuthorise
def apiLineup():
    """The account-scoped, enveloped channel list the Android app consumes (see spec 1.4)."""
    portals = getPortals()
    blocks = viewerBlocks()
    visible = visibleBlockNames(blocks)
    account = getattr(g, "account", None)

    channels = []
    failedPortals = []
    for portal in portals:
        name, portalChannels, genres, status = portalLineup(portal, blocks)
        if status == "empty":
            continue
        if status == "failed" or not genres:
            failedPortals.append(name)
            continue

        channelBlocks = portals[portal].get("channel blocks", {})
        favouriteChannels = portals[portal].get("favourite channels", [])
        for channel in portalChannels:
            # Every visible block the channel is in: a visible channel in a visible block
            # guarantees that block has >=1 visible channel, so empty blocks never appear.
            memberBlocks = sorted(
                block
                for block in availability.channelBlockNames(channelBlocks.get(channel["channelId"], []))
                if block in visible
            )

            channels.append({
                "portal": portal,
                "portalName": name,
                "channelId": channel["channelId"],
                "name": channel["name"],
                "number": channel["number"],
                "logo": channel["logo"],
                "genre": channel["genre"],
                "epgId": channel["epgId"],
                "blocks": memberBlocks,
                "favourite": channel["channelId"] in favouriteChannels,
                "blockFavourites": blockFavouritesOf(portal, channel["channelId"]),
                "url": "/play/{}/{}".format(portal, channel["channelId"]),
            })

    # Favourites first (overall, then block favourites), then by number and name.
    channels.sort(key=lambda c: (
        not c["favourite"],
        not c["blockFavourites"],
        c["number"],
        c["name"],
    ))
    # The blocks that have a visible channel, in the operator's block order.
    visibleBlocks = {block for channel in channels for block in channel["blocks"]}
    blocksOut = [name for name in orderedBlockNames() if name in visibleBlocks]

    return flask.jsonify({
        "account": account["username"] if account else None,
        "blocks": blocksOut,
        "channels": channels,
        "failedPortals": failedPortals,
        "onDemand": viewerOnDemand() is not None,
    })


def freeSlots(portalId):
    """How many more channels the portal's MACs could take now (None: no streams per MAC
    limit). A download never counts: it gives way to any viewer (yieldDownloads)."""
    portal = getPortals()[portalId]
    try:
        perMac = int(portal.get("streams per mac") or 0)
    except (TypeError, ValueError):
        perMac = 0
    if perMac <= 0:
        return None
    entries = [e for e in occupied.get(portalId, []) if e.get("kind") != "download"]
    return sum(max(0, perMac - sum(1 for e in entries if e["mac"] == mac)) for mac in portal["macs"])


# Same door as /api/lineup. Counts only: nothing about other viewers' streams but how many
# Tuners they take, so an Account never learns what anyone else watches.
@app.route("/api/tuners", methods=["GET"])
@feedAuthorise
def apiTuners():
    """Tuners in use and free, each of this viewer's portals' room for a new channel, and the
    channels this viewer (the same Account, or the operator) is playing now, which another of
    its screens joins without a Tuner. Anonymous viewers have no `mine`."""
    total = tunerCount()
    with sharedStreamsLock:
        streams = [s for s in sharedStreams.values() if not s.done]
    me = viewerLabel()
    mine = set()
    for stream in streams:
        with stream.lock:
            if me is not None and not stream.closing and any(v.get("account") == me for v in stream.viewers):
                mine.add(stream.key)
    free = max(0, total - len(streams))
    portals = getPortals()
    blocks = viewerBlocks()
    rooms = []
    for portalId, portal in portals.items():
        if portal.get("enabled") != "true" or not plexLineup(portal, blocks):
            continue  # only the portals this viewer has channels from
        slots = freeSlots(portalId)
        rooms.append({"portal": portalId, "name": portal["name"], "free": free if slots is None else min(free, slots)})
    return flask.jsonify({
        "total": total,
        "used": len(streams),
        "free": free,
        "portals": rooms,
        "mine": [{"portal": portal, "channelId": channelId} for portal, channelId in sorted(mine)],
    })


# The On Demand index (ADR 0003): ondemand.sqlite beside config.json, filled by one
# background crawler while some Account has On Demand switched on.
ONDEMAND_BACKGROUND = True
ONDEMAND_CRAWL_INTERVAL = ondemand.CRAWL_INTERVAL
ONDEMAND_FULL_CRAWL_INTERVAL = ondemand.FULL_CRAWL_INTERVAL
onDemand = {"index": None, "crawler": None, "series": None, "progress": None}
onDemandLock = threading.Lock()


def onDemandIndexFile():
    return os.path.join(os.path.dirname(os.path.abspath(configFile)), "ondemand.sqlite")


def onDemandProgressFile():
    """The durable viewer-state file (ADR 0006), attached to the index."""
    return os.path.join(os.path.dirname(os.path.abspath(configFile)), "ondemand-progress.sqlite")


def onDemandIndex():
    with onDemandLock:
        if onDemand["index"] is None:
            onDemand["index"] = ondemand.Index(onDemandIndexFile(), progressPath=onDemandProgressFile())
        return onDemand["index"]


def onDemandCrawler():
    index = onDemandIndex()
    with onDemandLock:
        if onDemand["crawler"] is None:
            onDemand["crawler"] = ondemand.Crawler(
                index, PortalCatalogue(), interval=ONDEMAND_CRAWL_INTERVAL,
                fullInterval=ONDEMAND_FULL_CRAWL_INTERVAL, background=ONDEMAND_BACKGROUND
            )
        return onDemand["crawler"]


def existingOnDemandIndex():
    """The On Demand index, or None if nothing was ever indexed (so the file isn't made)."""
    if onDemand["index"] is None and not os.path.exists(onDemandIndexFile()):
        return None
    return onDemandIndex()


def onDemandSeries():
    """Seasons and Episodes, fetched when a viewer opens a Series and cached in the index."""
    index = onDemandIndex()
    with onDemandLock:
        if onDemand["series"] is None:
            onDemand["series"] = ondemand.SeriesCache(index, PortalCatalogue())
        return onDemand["series"]


def onDemandProgress():
    """Each Account's Resume points, Watched markers and Up next (ADR 0006)."""
    series = onDemandSeries()
    with onDemandLock:
        if onDemand["progress"] is None:
            onDemand["progress"] = ondemand.Progress(series.index, series)
        return onDemand["progress"]


def existingOnDemandProgress():
    """The viewer state, or None if nobody ever had any (so no file is made)."""
    if onDemand["progress"] is None and not os.path.exists(onDemandProgressFile()):
        return None
    return onDemandProgress()


def purgeOnDemandPortal(portalId):
    """Drop a deleted portal's On Demand index rows and viewer state (a disabled one keeps
    them, hidden)."""
    index = existingOnDemandIndex()
    if index is not None:
        index.purge(portalId)
    progress = existingOnDemandProgress()
    if progress is not None:
        progress.forgetPortal(portalId)


def forgetOnDemandAccount(username):
    """Drop a deleted Account's viewer state, so re-creating the username starts clean."""
    progress = existingOnDemandProgress()
    if progress is not None:
        progress.forgetAccount(username)


def enabledOnDemandPortals():
    """{portal id: name} of the enabled portals, in config order."""
    return {portal: p["name"] for portal, p in getPortals().items() if p["enabled"] == "true"}


def anyAccountOnDemand():
    return any(a["enabled"] and a.get("on demand") is True for a in getAccounts())


def startOnDemand():
    """Index any portal not yet indexed, if some Account has On Demand on (at boot, and
    whenever an Account's On Demand is switched on)."""
    if anyAccountOnDemand():
        onDemandCrawler().wake()


@app.route("/ondemand", methods=["GET"])
@authorise
def onDemandPage():
    """The operator's On Demand page (ADR 0004): each enabled portal's index status, the
    merged categories with Hide toggles, and hidden names no portal has any more. Visibility
    controls only, not an On Demand browser."""
    portals = enabledOnDemandPortals()
    index = existingOnDemandIndex()
    hidden = getHiddenOnDemand()
    statuses, categories = [], []
    if index is not None:
        counts = index.itemCounts(portals)
        for portal, name in portals.items():
            status = index.status(portal)
            lastRefresh = status["lastRefresh"]
            statuses.append(dict(
                status, portal=portal, name=name, items=counts[portal],
                lastRefreshIso=datetime.fromtimestamp(lastRefresh, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
                if lastRefresh else None,
                lastRefreshText=datetime.fromtimestamp(lastRefresh).strftime("%Y-%m-%d %H:%M")
                if lastRefresh else None,
            ))
        categories = [dict(c, portalNames=[portals[p] for p in c["portals"]], hidden=c["id"] in hidden)
                      for c in index.catalogue(portals)]
    known = {c["id"] for c in categories}
    downloader = existingDownloader()
    return render_template(
        "ondemand.html",
        downloads=[dict(d, statusText=DOWNLOAD_STATUS_TEXT[d["status"]], portalName=portals.get(d["portal"], d["portal"]),
                        sizeText=humanSize(d["size"] if d["status"] == "done" else d["bytes"]))
                   for d in (downloader.list() if downloader is not None else [])],
        downloadsMoviesFolder=downloadsFolder("movie"),
        downloadsTvFolder=downloadsFolder("episode"),
        downloadsAdultMoviesFolder=downloadsFolder("movie", adult=True),
        downloadsAdultTvFolder=downloadsFolder("episode", adult=True),
        indexed=index is not None,
        anyOn=anyAccountOnDemand(),
        statuses=statuses,
        categories=categories,
        stale=[name for name in hidden if name not in known],
    )


@app.route("/ondemand/hide", methods=["POST"])
@authorise
def onDemandHide():
    """Hide an On Demand category from every viewer, or show it again, by merged name."""
    name = ondemand.normalisedName(request.form.get("name", ""))
    hidden = request.form.get("hidden") == "true"
    names = [n for n in getHiddenOnDemand() if n != name]
    if hidden:
        index = existingOnDemandIndex()
        known = {c["id"] for c in index.catalogue(enabledOnDemandPortals())} if index else set()
        if name not in known:
            flash("No On Demand category called {}".format(name), "danger")
            return redirect("/ondemand", code=302)
        names.append(name)
    config["hidden on demand categories"] = names
    writeConfig(config)
    logger.info("On Demand category({}) {}".format(name, "hidden" if hidden else "shown"))
    flash("{} is {}".format(name, "hidden from every viewer" if hidden else "shown to viewers again"), "success")
    return redirect("/ondemand", code=302)


class PortalCatalogue:
    """The crawler's view of the portals (see ondemand.py), through the sessions already
    held: getToken reuses the cached session, so a crawl adds no logins of its own."""

    def portals(self):
        return enabledOnDemandPortals()

    def wanted(self):
        return anyAccountOnDemand()

    def call(self, portalId, fetch, *args, source="vod", **extra):
        portal = getPortals().get(portalId)
        if not portal:
            return None
        url, proxy = portal["url"], portal["proxy"]
        for mac in portal["macs"]:
            try:
                token = stb.getToken(url, mac, proxy)
                if not token:
                    continue
                stb.getProfile(url, mac, token, proxy)
                result = fetch(url, mac, token, *args, proxy=proxy, source=source, **extra)
                if result is not None:
                    return result
            except Exception:
                continue
        return None

    def categories(self, portalId, source="vod"):
        return self.call(portalId, stb.getOnDemandCategories, source=source)

    def page(self, portalId, page, source="vod", category="*"):
        if category == "*":
            return self.call(portalId, stb.getOnDemandPage, page, source=source)
        return self.call(portalId, stb.getOnDemandPage, page, source=source, category=category)

    def list(self, portalId, params, page, source="vod"):
        return self.call(portalId, stb.getOnDemandList, params, page, source=source)


def onDemandError(status, code, text):
    """The /api/ondemand/* error shape: {"error": <human text>, "code": <machine>}."""
    return flask.jsonify({"error": text, "code": code}), status


def onDemandAuthorise(f):
    """The On Demand gate, inside @feedAuthorise: 404 on_demand_off unless viewerOnDemand()
    finds an Account allowed On Demand. 404 rather than 403, so the feature isn't advertised
    to Plex, Jellyfin or anyone else (ADR 0004)."""
    @wraps(f)
    def decorated(*args, **kwargs):
        if viewerOnDemand() is None:
            return onDemandError(404, "on_demand_off", "On Demand isn't available on this login")
        return f(*args, **kwargs)

    return decorated


# The viewer On Demand door (ADR 0005): Basic auth like /api/lineup, then the On Demand gate.
@app.route("/api/ondemand/categories", methods=["GET"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandCategories():
    """The merged On Demand categories, with exact counts, and each enabled portal's index
    status (ADR 0003). Items from a portal still indexing are counted as they arrive.
    `?portal=` lists only that portal's categories and counts; `portals` still lists all."""
    index = onDemandIndex()
    portals = enabledOnDemandPortals()
    categories = index.categories(list(chosenOnDemandPortals(portals)), visible=viewerOnDemand().filter)
    for category in categories:
        # Viewers get the portals' names: which providers a (merged) category comes from.
        category["portals"] = [portals[p] for p in category["portals"]]
    return flask.jsonify({
        "categories": categories,
        "portals": [dict(portal=portal, name=name, **index.status(portal)) for portal, name in portals.items()],
    })


def chosenOnDemandPortals(portals):
    """The portals a viewer's `?portal=` narrows these {portal id: name} to: just that one
    (none when it isn't enabled), or all of them when it's absent or empty."""
    chosen = request.args.get("portal")
    if not chosen:
        return portals
    return {chosen: portals[chosen]} if chosen in portals else {}


# A page of /api/ondemand/items: this many items unless the viewer asks, and never more
# than the most.
ONDEMAND_LIMIT = 60
ONDEMAND_MAX_LIMIT = 200


def onDemandListItem(item, portals):
    """An index list item as viewers get it: with its portal's name and a proxied poster."""
    item = dict(item, portalName=portals[item["portal"]])
    if item["poster"] is not None:
        item["poster"] = "/api/ondemand/poster/{}/{}".format(item["portal"], item["id"])
    return item


@app.route("/api/ondemand/items", methods=["GET"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandItems():
    """Browse and search the merged catalogue of the enabled portals, a page at a time;
    `?portal=` keeps to one of them, `?kind=movie|series` to Movies or Series."""
    portals = enabledOnDemandPortals()
    try:
        offset = int(request.args.get("offset", 0))
        limit = min(ONDEMAND_MAX_LIMIT, int(request.args.get("limit", ONDEMAND_LIMIT)))
    except ValueError:
        offset = limit = -1
    if offset < 0 or limit < 1:
        return onDemandError(400, "bad_request", "offset and limit must be whole numbers, limit at least 1")
    sort = request.args.get("sort")
    if sort is not None and sort not in ondemand.SORTS:
        return onDemandError(400, "bad_request", "sort must be one of " + ", ".join(ondemand.SORTS))
    q = request.args.get("q")
    if q is not None and len(q.strip()) < 2:
        return onDemandError(400, "bad_request", "Search for at least 2 characters")
    kind = request.args.get("kind") or None
    if kind is not None and kind not in ondemand.KINDS:
        return onDemandError(400, "bad_request", "kind must be one of " + ", ".join(ondemand.KINDS))
    total, items = onDemandIndex().items(
        list(chosenOnDemandPortals(portals)), category=request.args.get("category") or None, q=q, sort=sort, offset=offset, limit=limit,
        visible=viewerOnDemand().filter, kind=kind)
    return flask.jsonify({
        "items": [onDemandListItem(item, portals) for item in withOnDemandProgress(items)],
        "total": total, "offset": offset, "limit": limit,
    })


def withOnDemandProgress(items):
    """These list items or details with this viewer's state folded in (ADR 0006): a Movie's
    `progress` and a Series' `upNext`, each null when there is none."""
    account = viewerOnDemand().account["username"]
    progress = onDemandProgress()
    movies = progress.movies(account, [(i["portal"], i["id"]) for i in items if i["kind"] == "movie"])
    upNext = progress.upNext(account, [(i["portal"], i["id"]) for i in items if i["kind"] == "series"])
    for item in items:
        if item["kind"] == "movie":
            item["progress"] = movies.get((item["portal"], item["id"]))
        else:
            item["upNext"] = upNext.get((item["portal"], item["id"]))
    return items


def onDemandDetail(portal, id):
    """An item's detail if this viewer may see it, else None: the one visibility lookup
    for a single item, shared by every route that opens one (detail, poster, Seasons and
    Episodes, play, progress). A portal switched off hides its items at once (its rows
    stay), and the viewer's Filter removes hidden and, unless allowed, adult items."""
    viewer = viewerOnDemand()
    if viewer is None or portal not in enabledOnDemandPortals():
        return None
    return onDemandIndex().detail(portal, id, visible=viewer.filter)


@app.route("/api/ondemand/item/<portal>/<id>", methods=["GET"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandItem(portal, id):
    """A Movie's or Series' detail; a Series' also lists its Seasons, fetched from the portal
    when stale. Items of a portal switched off are not found."""
    detail = onDemandDetail(portal, id)
    if detail is None:
        return onDemandError(404, "not_found", "That isn't in On Demand")
    detail = onDemandListItem(withOnDemandProgress([detail])[0], enabledOnDemandPortals())
    detail["canDownload"] = viewerCanDownload("movie" if detail["kind"] == "movie" else "episode",
                                              onDemandAdult(portal, id))
    if detail["kind"] == "movie":
        detail["download"] = downloadBrief(portal, {"id": detail["id"]})
    if detail["kind"] == "series":
        try:
            detail["seasons"] = onDemandSeries().seasons(portal, id) or []
        except ondemand.PortalError:
            return onDemandError(502, "portal_error", "The portal didn't send this Series' Seasons, try again")
    return flask.jsonify(detail)


@app.route("/api/ondemand/series/<portal>/<seriesId>/season/<seasonId>", methods=["GET"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandSeason(portal, seriesId, seasonId):
    """One Season's Episodes, [{id, seasonId, number, name}] in ascending order. The Series
    must be one this viewer may see (onDemandDetail), and the Season one of its own."""
    detail = onDemandDetail(portal, seriesId)
    episodes = None
    if detail is not None and detail["kind"] == "series":
        try:
            episodes = onDemandSeries().episodes(portal, seriesId, seasonId)
        except ondemand.PortalError:
            return onDemandError(502, "portal_error", "The portal didn't send this Season's Episodes, try again")
    if episodes is None:
        return onDemandError(404, "not_found", "That Season isn't in On Demand")
    progress = onDemandProgress().episodes(viewerOnDemand().account["username"], portal, detail["id"], seasonId)
    return flask.jsonify([dict({key: e[key] for key in ("id", "seasonId", "number", "name")},
                               progress=progress.get(e["id"]),
                               download=downloadBrief(portal, {"seriesId": detail["id"], "seasonId": seasonId,
                                                               "episodeId": e["id"]}))
                          for e in episodes])


def onDemandProgressRequest(body):
    """A PUT /api/ondemand/progress body as (item key, ("report", positionSec, durationSec)
    or ("mark", watched)), or None when it's malformed. The key is (portal, id) for a Movie
    or (portal, seriesId, seasonId, episodeId) for an Episode."""
    def ident(value):
        if isinstance(value, str) and value:
            return value
        if isinstance(value, int) and not isinstance(value, bool):
            return str(value)
        return None

    def seconds(value):
        if isinstance(value, (int, float)) and not isinstance(value, bool) and value >= 0:
            return value
        return None

    if not isinstance(body, dict):
        return None
    episode = ("seriesId", "seasonId", "episodeId")
    if "id" in body and not any(name in body for name in episode):
        key = (body.get("portal"), body["id"])
    elif "id" not in body and all(name in body for name in episode):
        key = (body.get("portal"), *(body[name] for name in episode))
    else:
        return None
    key = tuple(ident(part) for part in key)
    if None in key or ("positionSec" in body) == ("watched" in body):
        return None
    if "watched" in body:
        return (key, ("mark", body["watched"])) if isinstance(body["watched"], bool) else None
    position, duration = seconds(body["positionSec"]), body.get("durationSec")
    if duration is not None:
        duration = seconds(duration)
        if duration is None:
            return None
    return None if position is None else (key, ("report", position, duration or None))


@app.route("/api/ondemand/progress", methods=["PUT"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandProgress():
    """A player's report ({positionSec, durationSec}) or a hand mark ({watched}) for one
    Movie or Episode (ADR 0006). Keyed by item, not session: it never counts as session
    activity, so a paused player still idles out and frees its slot."""
    parsed = onDemandProgressRequest(request.get_json(silent=True))
    if parsed is None:
        return onDemandError(400, "bad_request", "Send the item plus either positionSec and durationSec, or watched")
    key, (action, *values) = parsed
    detail = onDemandDetail(key[0], key[1])
    if detail is None or detail["kind"] != ("movie" if len(key) == 2 else "series"):
        return onDemandError(404, "not_found", "That isn't in On Demand")
    progress = onDemandProgress()
    account = viewerOnDemand().account["username"]
    key = (key[0], detail["id"], *key[2:])
    try:
        known = progress.report(account, key, *values) if action == "report" else progress.mark(account, key, *values)
    except ondemand.PortalError:
        return onDemandError(502, "portal_error", "The portal didn't send this Season's Episodes, try again")
    if not known:
        return onDemandError(404, "not_found", "That Episode isn't in On Demand")
    return "", 204


@app.route("/api/ondemand/continue", methods=["GET"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandContinue():
    """Continue watching: the Movies with a Resume point and the Series with an Up next, most
    recently played first, at most 20. Hidden, vanished and switched-off items are skipped."""
    viewer = viewerOnDemand()
    portals = enabledOnDemandPortals()
    items = onDemandProgress().continueWatching(viewer.account["username"], list(portals), visible=viewer.filter)
    return flask.jsonify({"items": [onDemandListItem(item, portals) for item in items]})


@app.route("/api/ondemand/continue/<portal>/<id>", methods=["DELETE"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandContinueRemove(portal, id):
    """Take a Movie or Series off this Account's Continue watching (ADR 0006): a Movie's
    Resume point goes, Watched stays; a Series' Up next goes. Playing it again brings it
    back. 204 whether or not it was there."""
    detail = onDemandDetail(portal, id)
    if detail is None:
        return onDemandError(404, "not_found", "That isn't in On Demand")
    onDemandProgress().dismiss(viewerOnDemand().account["username"], portal, detail["id"])
    return "", 204


@app.route("/api/ondemand/history", methods=["DELETE"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandHistoryClear():
    """Forget this Account's whole Watch history: every Resume point, Watched marker and
    Up next (ADR 0006). 204."""
    onDemandProgress().forgetAccount(viewerOnDemand().account["username"])
    return "", 204


@app.route("/api/ondemand/history/<portal>/<id>", methods=["DELETE"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandHistoryClearTitle(portal, id):
    """Forget this Account's Watch history of one Movie (Resume point, Watched) or Series
    (every Episode's, and its Up next). 204 whether or not it had any."""
    detail = onDemandDetail(portal, id)
    if detail is None:
        return onDemandError(404, "not_found", "That isn't in On Demand")
    onDemandProgress().clear(viewerOnDemand().account["username"], portal, detail["id"])
    return "", 204


# Proxied posters: at most this many portal fetches at once, each with this timeout, and a
# request that waits longer than ONDEMAND_POSTER_WAIT for its turn gets 504. There is no disk
# cache; the browser, the BFF and OkHttp keep each poster for ONDEMAND_POSTER_AGE seconds.
ONDEMAND_POSTER_FETCHES = 6
ONDEMAND_POSTER_TIMEOUT = 5
ONDEMAND_POSTER_WAIT = 5
ONDEMAND_POSTER_AGE = 7 * 24 * 3600
onDemandPosterSlots = threading.BoundedSemaphore(ONDEMAND_POSTER_FETCHES)


@app.route("/api/ondemand/poster/<portal>/<id>", methods=["GET"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandPoster(portal, id):
    """An item's poster, fetched from its portal so the portal stays hidden (and an HTTPS
    viewer gets no mixed content). A portal-relative poster is on the portal's host."""
    detail = onDemandDetail(portal, id)
    if detail is None or detail["poster"] is None:
        return onDemandError(404, "not_found", "No poster")
    parsed = urlparse(getPortals()[portal]["url"])
    url = urljoin(parsed.scheme + "://" + parsed.netloc + "/", detail["poster"])
    proxy = getPortals()[portal]["proxy"]
    if not onDemandPosterSlots.acquire(timeout=ONDEMAND_POSTER_WAIT):
        return onDemandError(504, "timeout", "Too many posters at once, try again")
    try:
        upstream = requests.get(url, timeout=ONDEMAND_POSTER_TIMEOUT,
                                proxies={"http": proxy, "https": proxy} if proxy else None)
    except Exception as e:
        logger.info("On Demand poster {} failed ({})".format(url, e))
        return onDemandError(502, "portal_error", "The portal didn't send the poster")
    finally:
        onDemandPosterSlots.release()
    if upstream.status_code == 404:
        return onDemandError(404, "not_found", "No poster")
    if upstream.status_code != 200:
        return onDemandError(502, "portal_error", "The portal didn't send the poster")
    response = flask.Response(upstream.content,
                              content_type=upstream.headers.get("Content-Type", "image/jpeg"))
    response.headers["Cache-Control"] = "public, max-age={}".format(ONDEMAND_POSTER_AGE)
    return response


# On Demand sessions (ADR 0005): POST /play admits the viewer and mints the link, then the
# session's rewritten HLS is served under /api/ondemand/session/<sid>/. A session holds one
# Streams Per MAC slot (its line in `occupied`) and no Tuner, and never re-mints.
ONDEMAND_SESSION_SWEEP = 15  # seconds between sweeps for idle sessions (0: requests sweep)
onDemandSessions = ondemandsession.Sessions()
onDemandSweeper = {"thread": None}
SESSION_ENDED = {
    "evicted": "Playback stopped: the portal ended this stream",
    "failed": "Playback was interrupted: the portal stopped sending this stream",
    "idle": "Playback stopped after a while with nothing playing",
    "stopped": "Playback was stopped",
}


class OnDemandRefusal(Exception):
    """A /play that can't go ahead, as its onDemandError."""

    def __init__(self, status, code, text):
        super().__init__(text)
        self.status, self.code, self.text = status, code, text


def startOnDemandSweeper():
    """End idle sessions even when nobody asks, so their slots come back for live viewing."""
    with onDemandLock:
        if ONDEMAND_SESSION_SWEEP <= 0 or onDemandSweeper["thread"] is not None:
            return

        def sweep():
            while True:
                time.sleep(ONDEMAND_SESSION_SWEEP)
                try:
                    onDemandSessions.sweep()
                except Exception as e:
                    logger.info("On Demand session sweep failed ({})".format(e))

        onDemandSweeper["thread"] = threading.Thread(target=sweep, daemon=True)
        onDemandSweeper["thread"].start()


def onDemandId(value):
    """An id from a JSON body as text, or None if it isn't one."""
    if isinstance(value, bool) or not isinstance(value, (str, int)) or str(value) == "":
        return None
    return str(value)


def onDemandPlayable(body):
    """(portal, title, play) for a /play body: `play` is {"cmd", "series"} for create_link,
    or the get_ordered_list params of the Files step that finds the cmd (ondemand.SeriesCache).
    The item goes through onDemandDetail first, so what this viewer can't see is not found."""
    notFound = OnDemandRefusal(404, "not_found", "That isn't in On Demand")
    malformed = OnDemandRefusal(400, "bad_request", "Send portal and id, or portal, seriesId, seasonId and episodeId")
    portal = body.get("portal")
    if not isinstance(portal, str):
        raise malformed
    if "id" in body:
        id = onDemandId(body["id"])
        if id is None:
            raise malformed
        detail = onDemandDetail(portal, id)
        if detail is None or detail["kind"] != "movie":
            raise notFound
        raw = onDemandIndex().item(portal, id)["raw"]
        if str(raw.get("has_files") or "0") != "0":
            return portal, detail["name"], {"movie_id": str(raw["id"])}  # Infomir: choose a file
        return portal, detail["name"], {"cmd": raw.get("cmd"), "series": 0}
    seriesId, seasonId, episodeId = (onDemandId(body.get(k)) for k in ("seriesId", "seasonId", "episodeId"))
    if None in (seriesId, seasonId, episodeId):
        raise malformed
    detail = onDemandDetail(portal, seriesId)
    if detail is None or detail["kind"] != "series":
        raise notFound
    try:
        episodes = onDemandSeries().episodes(portal, seriesId, seasonId) or []
    except ondemand.PortalError:
        raise OnDemandRefusal(502, "portal_error", "The portal didn't send this Season's Episodes, try again")
    episode = next((e for e in episodes if e["id"] == episodeId), None)
    if episode is None:
        raise notFound
    season = next((s for s in onDemandIndex().seasonList(portal, seriesId) if s["id"] == seasonId), {})
    label = " ".join(part.format(n) for part, n in (("S{}", season.get("number")), ("E{}", episode["number"]))
                     if n is not None)
    return portal, detail["name"] + (" - " + label if label else ""), episode["play"]


def mintOnDemandLink(portalId, mac, play):
    """The session's link, minted with `mac` (the session's pinned MAC). Raises
    ondemandsession.Denied or UpstreamError."""
    portal = getPortals()[portalId]
    url, proxy = portal["url"], portal["proxy"]
    token = stb.getToken(url, mac, proxy)
    if not token:
        raise ondemandsession.UpstreamError("no portal session")
    stb.getProfile(url, mac, token, proxy)
    if "cmd" in play:
        cmd, series = play["cmd"], play["series"]
    else:
        page = stb.getOnDemandList(url, mac, token, play, 1, proxy)
        if page is None:
            raise ondemandsession.UpstreamError("the Files step failed")
        files = [row for row in page["items"] if isinstance(row, dict) and row.get("cmd")]
        if not files:
            raise ondemandsession.Denied("no file to play")
        cmd, series = files[0]["cmd"], 0
        if "://" in str(cmd) and files[0].get("id") not in (None, ""):
            # Some portals list a file by its storage URL without the token its server
            # wants (a 403). Like the portal's own player, ask for the file by id: that
            # mints the URL with a fresh token. If the portal won't, try the URL as listed.
            byId = stb.getOnDemandLink(url, mac, token, "/media/file_{}.mpg".format(files[0]["id"]), 0, proxy)
            try:
                return ondemandsession.linkFrom(byId, url)
            except (ondemandsession.Denied, ondemandsession.UpstreamError):
                pass
    if not cmd:
        raise ondemandsession.Denied("nothing to play")
    if "://" in str(cmd):
        return ondemandsession.linkFrom(cmd, url)  # a direct URL plays without create_link
    return ondemandsession.linkFrom(stb.getOnDemandLink(url, mac, token, cmd, series, proxy), url)


def freeOnDemandMac(portalId, preferred=None, ignoring=None):
    """A MAC of the portal with a free slot, `preferred` if it has one. Under admissionLock."""
    free = freeMacs(portalId, ignoring)
    return preferred if preferred in free else (free[0] if free else None)


def sessionEntry(session):
    """The `occupied` entry holding a playing session's slot, else None."""
    return next((e for e in occupied.get(session.portal, []) if e.get("session") == session.sid), None)


def startOnDemandSession(portalId, title, play, account, replaces, ip):
    """Admit, mint and open a session: {session, type, url, durationSec}. Raises
    OnDemandRefusal.

    `replaces` (the viewer's own playing session, for its next Episode or title) is swapped
    atomically: admission counts its slot as free, and only once the new session is minted and
    has its first playlist does the old one end ("stopped") and its slot pass over. Until then
    both hold a slot in `occupied`, so live viewing can't squeeze in between; if anything fails
    the old session plays on."""
    portal = getPortals()[portalId]
    replaced = onDemandSessions.find(replaces, account) if replaces else None
    with admissionLock:
        handover, preferred = None, None
        if replaced is not None and replaced.reason is None and replaced.portal == portalId:
            handover, preferred = sessionEntry(replaced), replaced.mac
        room = roomFor(portalId, "client", tuner=False, ignoring=handover)
        mac = freeOnDemandMac(portalId, preferred, ignoring=handover) if room else None
        if mac is None:
            logger.info("No free slot for an On Demand session on Portal({})".format(portalId))
            raise OnDemandRefusal(503, "busy", TUNER_BUSY)
        entry = {
            "mac": mac,
            "channel id": None,
            "channel name": title,
            "client": ip,
            "account": account,
            "portal name": portal["name"],
            "start time": datetime.now(timezone.utc).timestamp(),
            "kind": "on demand",
            "kinds": ["on demand"],
            "viewers": 1,
            "accounts": [account],
        }
        occupied.setdefault(portalId, []).append(entry)

    def release():
        entries = occupied.get(portalId, [])
        for i, e in enumerate(entries):
            if e is entry:
                del entries[i]
                break
        logger.info("Unoccupied Portal({}):MAC({})".format(portalId, mac))

    session = onDemandSessions.new(
        account, portalId, mac, title, proxy=portal["proxy"],
        headers={"User-Agent": stb.deviceHeaders(mac)["User-Agent"]}, onEnd=release)
    entry["session"] = session.sid
    logger.info("Occupied Portal({}):MAC({}) for On Demand ({}) by {}".format(portalId, mac, title, account))
    try:
        durationSec = session.open(mintOnDemandLink(portalId, mac, play))
    except Exception as e:
        session.end("stopped")
        onDemandSessions.discard(session)
        if isinstance(e, ondemandsession.Denied):
            logger.info("Portal({}) won't play {} ({})".format(portalId, title, e))
            raise OnDemandRefusal(404, "not_found", "The portal won't play that")
        if isinstance(e, ondemandsession.NotHls):
            logger.info("Portal({}) sent {} as {}, not HLS".format(portalId, title, e))
            raise OnDemandRefusal(502, "unsupported_stream", "That isn't a stream STB-Proxy can play yet")
        logger.info("On Demand link for {} on Portal({}):MAC({}) failed ({})".format(title, portalId, mac, e))
        moveMac(portalId, mac)
        raise OnDemandRefusal(502, "portal_error", "The portal didn't start playback, try again")
    if replaced is not None:
        with admissionLock:
            replaced.end("stopped")  # its slot is the new session's now (a no-op if it ended)
    startOnDemandSweeper()
    return {"session": session.sid, "type": "hls",
            "url": "/api/ondemand/session/{}/{}".format(session.sid, ondemandsession.MASTER),
            "durationSec": durationSec}


@app.route("/api/ondemand/play", methods=["POST"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandPlay():
    """Start an On Demand session for a Movie ({portal, id}) or an Episode ({portal,
    seriesId, seasonId, episodeId}), handing over the slot of the viewer's own session
    named by `replaces`."""
    body = request.get_json(silent=True)
    if not isinstance(body, dict):
        return onDemandError(400, "bad_request", "Send a JSON object")
    replaces = body.get("replaces")
    try:
        portal, title, play = onDemandPlayable(body)
        started = startOnDemandSession(portal, title, play, viewerOnDemand().account["username"],
                                       replaces if isinstance(replaces, str) else None, request.remote_addr)
    except OnDemandRefusal as refusal:
        return onDemandError(refusal.status, refusal.code, refusal.text)
    return flask.jsonify(started)


def onDemandSession(sid):
    """This viewer's session `sid` (ended or not), else None: another login's is not found."""
    return onDemandSessions.find(sid, viewerOnDemand().account["username"])


def sessionEnded(reason):
    return flask.jsonify({"error": SESSION_ENDED[reason], "code": "session_ended", "reason": reason}), 410


@app.route("/api/ondemand/session/<sid>/<name>", methods=["GET"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandSessionFile(sid, name):
    """A session's rewritten playlist, or a segment streamed through from the portal's
    storage. Its URIs are names relative to /api/ondemand/session/<sid>/."""
    session = onDemandSession(sid)
    if session is None:
        return onDemandError(404, "not_found", "No such session")
    try:
        if name.endswith(".m3u8"):
            response = flask.Response(session.playlist(name), content_type=ondemandsession.PLAYLIST_TYPE)
        else:
            status, headers, chunks = session.segment(name, request.headers.get("Range"))
            response = flask.Response(
                chunks, status=status, direct_passthrough=True,
                content_type=headers.pop("Content-Type", "application/octet-stream"), headers=headers)
    except ondemandsession.Ended as ended:
        return sessionEnded(ended.reason)
    except KeyError:
        return onDemandError(404, "not_found", "No such file in this session")
    response.headers["Cache-Control"] = "no-store"
    return response


@app.route("/api/ondemand/session/<sid>", methods=["DELETE"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandSessionEnd(sid):
    """Release a session's slot now (the player closed)."""
    session = onDemandSession(sid)
    if session is None:
        return onDemandError(404, "not_found", "No such session")
    session.end("stopped")
    return "", 204


# On Demand downloads (downloads.py): an Account with its "downloads" switch on queues a
# Movie or Episode, saved into the "downloads movies folder" or "downloads tv folder" setting
# (Plex's own library folders, say) while nobody streams from its
# portal. A running download holds one slot in `occupied` (kind "download", no Tuner) and
# gives it up the moment any viewer asks for the portal (yieldDownloads).
downloaderHolder = {"downloader": None}
DOWNLOAD_STATUS_TEXT = {"queued": "Queued", "downloading": "Downloading", "done": "Downloaded", "failed": "Failed"}


DOWNLOAD_FOLDER_SETTINGS = {"movie": "downloads movies folder", "episode": "downloads tv folder"}
# Adult titles go to folders of their own (their own Plex libraries, shared only with whom
# you choose), never the ordinary ones: with no adult folder, adult titles can't be downloaded.
ADULT_DOWNLOAD_FOLDER_SETTINGS = {"movie": "downloads adult movies folder", "episode": "downloads adult tv folder"}


def downloadsFolder(kind, adult=False):
    """The folder Movies ("movie") or Episodes ("episode") are saved in, adult ones in their
    own; "" when those are off."""
    names = ADULT_DOWNLOAD_FOLDER_SETTINGS if adult else DOWNLOAD_FOLDER_SETTINGS
    return getSettings().get(names[kind], "").strip()


def onDemandAdult(portal, id):
    """Whether a Movie or Series is adult: flagged itself, or in a category the portal flags
    adult. The same rule that hides it from Accounts without Adult On Demand."""
    return onDemandIndex().detail(portal, id, visible=ondemand.Filter(adult=False)) is None


def humanSize(size):
    if not size:
        return ""
    for unit in ("B", "KB", "MB", "GB"):
        if size < 1024 or unit == "GB":
            return "{:.1f} {}".format(size, unit) if unit in ("MB", "GB") else "{} {}".format(int(size), unit)
        size /= 1024


def portalStreaming(portalId):
    """Whether anyone but a download streams from the portal."""
    return any(e.get("kind") != "download" for e in occupied.get(portalId, []))


def admitDownload(rec, stillQuiet):
    """A slot on the download's portal, taken under admissionLock: (mac, release) or None."""
    portalId = rec["portal"]
    portal = getPortals().get(portalId)
    if portal is None or portal.get("enabled") != "true":
        return None
    with admissionLock:
        if portalStreaming(portalId) or not stillQuiet():
            return None
        macs = freeMacs(portalId)
        if not macs:
            return None
        mac = macs[0]
        entry = {
            "mac": mac,
            "channel id": None,
            "channel name": rec["title"],
            "client": "STB-Proxy",
            "account": rec["account"],
            "portal name": portal["name"],
            "start time": datetime.now(timezone.utc).timestamp(),
            "kind": "download",
            "kinds": ["download"],
            "viewers": 0,
            "accounts": sorted(rec["accounts"]),
            "download": rec["id"],
        }
        occupied.setdefault(portalId, []).append(entry)
    logger.info("Occupied Portal({}):MAC({}) to download {}".format(portalId, mac, rec["title"]))

    def release():
        entries = occupied.get(portalId, [])
        for i, e in enumerate(entries):
            if e is entry:
                del entries[i]
                logger.info("Unoccupied Portal({}):MAC({})".format(portalId, mac))
                break

    return mac, release


def openDownloadSession(rec, mac):
    portal = getPortals()[rec["portal"]]
    return ondemandsession.Session(
        "download-" + rec["id"], rec["account"], rec["portal"], mac, rec["title"], proxy=portal["proxy"],
        headers={"User-Agent": stb.deviceHeaders(mac)["User-Agent"]})


def downloadsFile():
    return os.path.join(os.path.dirname(os.path.abspath(configFile)), "downloads.json")


def existingDownloader():
    """The downloader, or None if nothing was ever downloaded (so the list isn't made)."""
    if downloaderHolder["downloader"] is None and not os.path.exists(downloadsFile()):
        return None
    return getDownloader()


def getDownloader():
    with onDemandLock:
        if downloaderHolder["downloader"] is None:
            store = downloads.DownloadStore(downloadsFile(), logger)
            downloaderHolder["downloader"] = downloads.Downloader(
                store, downloadsFolder, portalStreaming, admitDownload,
                lambda rec, mac: mintOnDemandLink(rec["portal"], mac, rec["play"]),
                openDownloadSession, logger, done=plexScanDownload)
        return downloaderHolder["downloader"]


def plexScanDownload(rec, folder):
    """A finished download: have Plex scan the folder it landed in, when Plex is set up (its
    files don't reach Plex any other way over NFS until its next scheduled scan)."""
    if rec is None or not plexConfigured():
        return
    settings = getSettings()
    asked = plex.scanFolder(settings["plex url"], settings["plex token"],
                            "movie" if rec["kind"] == "movie" else "show", folder, os.path.dirname(rec["file"]))
    logger.info("Plex scans {} for Download({})".format(asked, rec["id"]))


def startDownloads():
    """Run the queue in the background, if there's one (at boot)."""
    downloader = existingDownloader()
    if downloader is not None and downloader.list():
        downloader.start()


def yieldDownloads(portalId):
    """Someone is about to watch from the portal: a download there stops at once."""
    downloader = downloaderHolder["downloader"]
    if downloader is not None:
        downloader.yieldPortal(portalId)


def viewerCanDownload(kind=None, adult=False):
    """Whether this On Demand viewer may download (a kind, or anything): their switch, and a
    downloads folder for it (an adult one for an adult title)."""
    viewer = viewerOnDemand()
    kinds = [kind] if kind else list(DOWNLOAD_FOLDER_SETTINGS)
    return viewer is not None and viewer.account.get("downloads") is True and \
        any(downloadsFolder(k, adult) for k in kinds)


def downloadBrief(portal, key):
    """An item's download as detail and Episode lists show it, or None: also None when this
    viewer isn't one of the Accounts that asked for it (ADR 0008). `mine` is always true now;
    older apps read it."""
    downloader = existingDownloader()
    rec = downloader.find(portal, key) if downloader is not None else None
    if rec is None or viewerOnDemand().account["username"] not in rec["accounts"]:
        return None
    return {"id": rec["id"], "status": rec["status"], "progress": rec["progress"], "error": rec["error"],
            "mine": True}


def downloadView(rec, account, downloader):
    """One of this Account's downloads, for /api/ondemand/downloads (ADR 0008): nothing about
    the other Accounts that asked for it. `createdAt` is when this Account asked, `waiting`
    why a queued one hasn't started (downloads.Downloader.waiting), and `mine` is always true
    (older apps read it)."""
    key = rec["key"]
    item = dict(key, portal=rec["portal"])
    return {
        "id": rec["id"], "kind": rec["kind"], "item": item, "title": rec["title"],
        "poster": "/api/ondemand/poster/{}/{}".format(rec["portal"], key.get("id") or key["seriesId"]),
        "status": rec["status"], "progress": rec["progress"], "error": rec["error"],
        "waiting": downloader.waiting(rec),
        "sizeBytes": rec["size"] if rec["status"] == "done" else rec["bytes"],
        "mine": True, "createdAt": rec["askedAt"].get(account, rec["created"]), "finishedAt": rec["finished"],
    }


def seasonEpisodeLabel(season, episode):
    return " ".join(part.format(n) for part, n in (("S{}", season.get("number")), ("E{}", episode.get("number")))
                    if n is not None)


def onDemandDownloadables(body):
    """What a POST /api/ondemand/downloads body asks for, as [(key, kind, title, names, play, adult)]:
    a Movie ({portal, id}), an Episode ({portal, seriesId, seasonId, episodeId}) or a whole
    Season ({portal, seriesId, seasonId}). Raises OnDemandRefusal as /play does."""
    if "id" in body or "episodeId" in body:
        portal, title, play = onDemandPlayable(body)
    portal = body.get("portal")
    if "id" in body:
        detail = onDemandDetail(portal, str(body["id"]))
        return [({"id": detail["id"]}, "movie", title, {"name": detail["name"], "year": detail["year"]}, play,
                 onDemandAdult(portal, detail["id"]))]
    seriesId, seasonId = (onDemandId(body.get(k)) for k in ("seriesId", "seasonId"))
    if not isinstance(portal, str) or None in (seriesId, seasonId):
        raise OnDemandRefusal(400, "bad_request", "Send portal and id, or portal, seriesId, seasonId and episodeId")
    detail = onDemandDetail(portal, seriesId)
    if detail is None or detail["kind"] != "series":
        raise OnDemandRefusal(404, "not_found", "That isn't in On Demand")
    try:
        episodes = onDemandSeries().episodes(portal, seriesId, seasonId) or []
    except ondemand.PortalError:
        raise OnDemandRefusal(502, "portal_error", "The portal didn't send this Season's Episodes, try again")
    if "episodeId" in body:
        episodes = [e for e in episodes if e["id"] == onDemandId(body["episodeId"])]
    if not episodes:
        raise OnDemandRefusal(404, "not_found", "That Season isn't in On Demand")
    season = next((s for s in onDemandIndex().seasonList(portal, seriesId) if s["id"] == seasonId), {})
    adult = onDemandAdult(portal, detail["id"])
    wanted = []
    for episode in episodes:
        label = seasonEpisodeLabel(season, episode)
        names = {"series": detail["name"], "year": detail["year"], "season": season.get("number"),
                 "seasonName": season.get("name"), "episode": episode["number"], "episodeName": episode["name"]}
        wanted.append(({"seriesId": detail["id"], "seasonId": seasonId, "episodeId": episode["id"]}, "episode",
                       detail["name"] + (" - " + label if label else ""), names, episode["play"], adult))
    return wanted


@app.route("/api/ondemand/downloads", methods=["GET"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandDownloads():
    """This Account's downloads (the ones it asked for, ADR 0008) of items it may see, oldest
    first (the order they run in); plus whether this viewer may start one."""
    account = viewerOnDemand().account["username"]
    items, visible = [], {}
    downloader = existingDownloader()
    if downloader is not None:
        for rec in downloader.list():
            if account not in rec["accounts"]:
                continue
            itemId = rec["key"].get("id") or rec["key"]["seriesId"]
            if (rec["portal"], itemId) not in visible:
                visible[(rec["portal"], itemId)] = onDemandDetail(rec["portal"], itemId) is not None
            if visible[(rec["portal"], itemId)]:
                items.append(downloadView(rec, account, downloader))
    return flask.jsonify({"canDownload": viewerCanDownload(), "items": items})


@app.route("/api/ondemand/downloads", methods=["POST"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandDownload():
    """Download a Movie, an Episode or a whole Season into the downloads folder. Asking for
    something already queued or downloaded adds this Account to that download (ADR 0008) and
    gives it; a failed one is tried again."""
    body = request.get_json(silent=True)
    if not isinstance(body, dict):
        return onDemandError(400, "bad_request", "Send a JSON object")
    account = viewerOnDemand().account
    if account.get("downloads") is not True:
        return onDemandError(403, "downloads_off", "Downloads aren't switched on for this login")
    try:
        wanted = onDemandDownloadables(body)
    except OnDemandRefusal as refusal:
        return onDemandError(refusal.status, refusal.code, refusal.text)
    if not all(downloadsFolder(kind, adult) for _, kind, _, _, _, adult in wanted):
        if any(adult for *_, adult in wanted):
            return onDemandError(503, "downloads_unavailable",
                                 "Adult titles can't be downloaded: there's no adult downloads folder")
        return onDemandError(503, "downloads_unavailable", "Downloads aren't set up on this server")
    downloader = getDownloader()
    started = []
    for key, kind, title, names, play, adult in wanted:
        rec, queued = downloader.request(account["username"], body["portal"], key, kind, title, names, play,
                                         adult=adult)
        if queued:
            logger.info("Account({}) queued a download of {}".format(account["username"], title))
        started.append(downloadView(rec, account["username"], downloader))
    downloader.start()
    return flask.jsonify({"items": started}), 202


@app.route("/api/ondemand/downloads/<id>", methods=["DELETE"])
@feedAuthorise
@onDemandAuthorise
def apiOnDemandDownloadCancel(id):
    """Take one of this Account's downloads off its list (ADR 0008). One that isn't finished
    is cancelled once no Account wants it; a finished file stays (the operator deletes those)."""
    account = viewerOnDemand().account["username"]
    downloader = existingDownloader()
    if downloader is None or not downloader.leave(id, account):
        return onDemandError(404, "not_found", "No such download")
    logger.info("Account({}) let go of Download({})".format(account, id))
    return "", 204


@app.route("/ondemand/downloads/<action>", methods=["POST"])
@authorise
def onDemandDownloadAction(action):
    """The operator's Cancel, Delete (a finished file too) and Retry on the On Demand page."""
    id = request.form.get("id", "")
    downloader = getDownloader()
    rec = downloader.get(id)
    if rec is None or action not in ("delete", "retry"):
        flash("No such download", "danger")
        return redirect("/ondemand", code=302)
    if action == "retry":
        downloader.retry(id)
        downloader.start()
        flash("{} will be tried again".format(rec["title"]), "success")
    else:
        downloader.delete(id)
        flash("{} {}".format(rec["title"], "deleted" if rec["status"] == "done" else "cancelled"), "success")
    return redirect("/ondemand", code=302)


lastPlexSync = {"time": None, "message": "Not synced since STB-Proxy started", "ok": None}
lastJellyfinSync = {"time": None, "message": "Not refreshed since STB-Proxy started", "ok": None}
syncRetry = {"at": None}
# Syncs run one at a time. A failed one is retried in the background (Plex may be restarting)
# after each of these delays in turn, about an hour in all; any new sync starts the count again.
PLEX_RETRY_DELAYS = [60, 120, 300, 600, 900, 1200]
plexSyncLock = threading.Lock()
plexRetry = {"timer": None, "attempt": 0}


def plexConfigured():
    settings = getSettings()
    return bool(settings["plex url"] and settings["plex token"])


def cancelPlexRetry():
    if plexRetry["timer"]:
        plexRetry["timer"].cancel()
    plexRetry["timer"] = None
    syncRetry["at"] = None


def schedulePlexRetry():
    if plexRetry["attempt"] >= len(PLEX_RETRY_DELAYS):
        logger.error("Media servers still not updated after retrying for an hour; giving up until the next change")
        syncRetry["at"] = None
        return
    delay = PLEX_RETRY_DELAYS[plexRetry["attempt"]]
    plexRetry["attempt"] += 1
    timer = threading.Timer(delay, syncPlex, kwargs={"retry": True})
    timer.daemon = True
    plexRetry["timer"] = timer
    syncRetry["at"] = time.time() + delay
    timer.start()
    logger.info("Retrying the media server sync in {} min".format(delay // 60))


def jellyfinConfigured():
    settings = getSettings()
    return bool(settings["jellyfin url"] and settings["jellyfin api key"])


def syncPlex(retry=False):
    """Bring the media servers (Plex's DVR, Jellyfin's Live TV) in step with the available
    channels. Returns (flashCategory, message).

    One sync at a time: callers wait for a running one, then sync again with the latest
    state. If any server fails, all are tried again later (see PLEX_RETRY_DELAYS).
    """
    servers = [run for run, on in ((runPlexSync, plexConfigured()), (runJellyfinSync, jellyfinConfigured())) if on]
    if not servers:
        cancelPlexRetry()
        return "info", "Plex sync is off (add Plex or Jellyfin in Settings)"
    with plexSyncLock:
        if not retry:
            plexRetry["attempt"] = 0
        cancelPlexRetry()
        results = [run() for run in servers]  # each (category, message, retryable)
        failed = any(category != "success" for category, _, _ in results)
        # Retry only what waiting can fix (a server that's down), not a rejected request.
        if any(category != "success" and retryable for category, _, retryable in results):
            schedulePlexRetry()
        return ("danger" if failed else "success"), " ".join(message for _, message, _ in results)


def runJellyfinSync():
    settings = getSettings()
    try:
        message = jellyfin.refresh(settings["jellyfin url"], settings["jellyfin api key"])
        ok, retryable = True, False
    except jellyfin.JellyfinError as e:
        message = "Jellyfin not refreshed: {}".format(e)
        ok, retryable = False, e.retry
    lastJellyfinSync.update({"time": datetime.now().strftime("%Y-%m-%d %H:%M:%S"), "message": message, "ok": ok})
    if ok:
        logger.info(message)
        return "success", message, False
    logger.error(message)
    return "danger", message, retryable


def runPlexSync():
    settings = getSettings()
    entries, failedPortals = buildLineup()
    try:
        if failedPortals:
            raise plex.PlexSyncError(
                "couldn't load channels from {}, so Plex was left unchanged".format(
                    ", ".join(failedPortals)
                )
            )
        message = plex.sync(settings["plex url"], settings["plex token"], "http://" + host, entries)
        ok, retryable = True, False
    except plex.PlexSyncError as e:
        message = "Plex not updated: {}".format(e)
        ok, retryable = False, e.retry

    lastPlexSync.update(
        {"time": datetime.now().strftime("%Y-%m-%d %H:%M:%S"), "message": message, "ok": ok}
    )
    if ok:
        logger.info(message)
        return "success", message, False
    logger.error(message)
    return "danger", message, retryable


@app.route("/lineup.json", methods=["GET"])
@app.route("/lineup.post", methods=["POST"])
@hdhr
def lineup():
    entries, _ = buildLineup(viewerBlocks())
    return flask.jsonify(
        [{k: v for k, v in entry.items() if k != "epgId"} for entry in entries]
    )


# The Companion app's updates: android/'s assembleCompanion makes STB-Proxy-Companion-<version>.apk,
# copied into the "companion" folder beside config.json. The newest is offered to the app's Update
# button (and the web viewer's download link). Both routes are public, like the old static APK.
COMPANION_APK = re.compile(r"^STB-Proxy-Companion-(\d+(?:\.\d+)*)\.apk$")


def companionFolder():
    return os.path.join(os.path.dirname(os.path.abspath(configFile)), "companion")


def newestCompanion():
    """(path, versionName) of the newest Companion APK, or None."""
    try:
        names = os.listdir(companionFolder())
    except OSError:
        return None
    found = [(tuple(int(p) for p in m.group(1).split(".")), m.group(1), name)
             for name in names for m in [COMPANION_APK.match(name)] if m]
    if not found:
        return None
    _, versionName, name = max(found)
    return os.path.join(companionFolder(), name), versionName


@app.route("/api/companion", methods=["GET"])
def apiCompanion():
    """The newest Companion app the server has, for the app's Update button."""
    newest = newestCompanion()
    if newest is None:
        return flask.jsonify({"code": "not_found", "message": "This server has no Companion app to offer"}), 404
    path, versionName = newest
    return flask.jsonify({"versionName": versionName, "url": "/companion.apk", "sizeBytes": os.path.getsize(path)})


@app.route("/companion.apk", methods=["GET"])
def companionApk():
    newest = newestCompanion()
    if newest is None:
        return flask.jsonify({"code": "not_found", "message": "This server has no Companion app to offer"}), 404
    return flask.send_file(newest[0], mimetype="application/vnd.android.package-archive", as_attachment=True,
                           download_name="STB-Proxy-Companion.apk", conditional=True)


if __name__ == "__main__":
    logger.info("STB-Proxy {} starting".format(version.VERSION))
    config = loadConfig()
    # Carry on recordings that were running when STB-Proxy stopped, once it's listening:
    # they read from its own /play.
    threading.Timer(3, getRecorder().resume).start()
    startOnDemand()  # carry on indexing On Demand if an Account has it on
    startDownloads()  # carry on the download queue, once the portals are quiet
    if any(looksUpLogos(p) for p in config["portals"].values()):
        currentLogoIndex()  # start fetching channel logos in the background
    if config.get("xmltv ids") != "short":
        # Channel guide ids got shorter: once Plex and Jellyfin can reach us, map them again.
        config["xmltv ids"] = "short"
        writeConfig(config)
        threading.Timer(15, syncPlex).start()
    if "TERM_PROGRAM" in os.environ.keys() and os.environ["TERM_PROGRAM"] == "vscode":
        app.run(host="0.0.0.0", port=8001, debug=True)
    else:
        waitress.serve(app, port=8001, _quiet=True, threads=24)