"""STB-Proxy web viewer BFF (spec 1.2/1.3/1.4).

Same-origin FastAPI server: authenticates viewers against STB-Proxy, holds their
credentials server-side, proxies the lineup / guide / live TS, and serves the
built Svelte SPA.
"""

from __future__ import annotations

import asyncio
import logging
import re
from contextlib import asynccontextmanager
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import quote

import httpx
from fastapi import FastAPI, Request, Response
from fastapi.responses import FileResponse, JSONResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles

from .cache import TTLCache
from .config import config
from .epg import parse_now_next
from .errors import (
    ApiError,
    all_tuners_busy,
    api_error_handler,
    not_found,
    proxy_error,
    proxy_unreachable,
    session_invalid,
    unauthorized,
)
from .hls import HlsManager
from .security import apply_security_headers, check_origin, login_limiter, valid_csrf
from .sessions import Session, SessionStore

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("stbweb")


@asynccontextmanager
async def lifespan(app: FastAPI):
    app.state.client = httpx.AsyncClient(
        base_url=config.proxy_url,
        follow_redirects=True,
        timeout=httpx.Timeout(config.request_timeout, read=config.stream_timeout),
    )
    app.state.store = SessionStore(config.session_db)
    app.state.lineup_cache = TTLCache()
    app.state.epg_cache = TTLCache()
    app.state.guide_cache = TTLCache()
    # Why STB-Proxy last refused a channel to a login, for the player to show.
    app.state.refusal_cache = TTLCache()
    # One /xmltv download + parse per account at a time, shared by concurrent callers.
    app.state.epg_inflight = {}
    app.state.hls = (
        HlsManager(config.hls_dir, config.proxy_url, config.hls_ttl, config.ffmpeg_bin)
        if config.hls_enabled
        else None
    )
    revalidate_task = asyncio.create_task(_revalidate_loop(app))
    reap_task = asyncio.create_task(_hls_reap_loop(app))
    logger.info("BFF ready; upstream=%s static=%s", config.proxy_url, config.static_dir)
    try:
        yield
    finally:
        revalidate_task.cancel()
        reap_task.cancel()
        for task in (revalidate_task, reap_task):
            try:
                await task
            except asyncio.CancelledError:
                pass
        if app.state.hls is not None:
            app.state.hls.shutdown()
        await app.state.client.aclose()


app = FastAPI(title="STB-Proxy Web", docs_url=None, redoc_url=None, openapi_url=None,
              lifespan=lifespan)
app.add_exception_handler(ApiError, api_error_handler)


@app.middleware("http")
async def security_headers(request: Request, call_next):
    response = await call_next(request)
    apply_security_headers(response.headers)
    # Re-issue the cookie on activity so its browser Max-Age tracks the sliding
    # idle window (spec 1.4); the server-side expiry stays authoritative. Only routes
    # that slid the idle timer (_get_session) count as activity: a playing stream,
    # its segments and posters (_peek_session) must not keep a login alive.
    token = getattr(request.state, "slid_session_token", None)
    if token:
        _set_cookie(response, token)
    return response


def _basic(request: Request, session: Session) -> tuple[str, str]:
    return session.basic(request.app.state.store.fernet)


def _identity(session: Session) -> tuple[str, str | None]:
    """Who a cached answer belongs to: the login's username and the Account STB-Proxy named
    for it at sign-in (None for the operator). Every per-login cache is keyed by it, so two
    logins never see each other's data, even an operator and an Account with one username."""
    return (session.username, session.account)


def _get_session(request: Request) -> Session:
    token = request.cookies.get(config.cookie_name)
    session = request.app.state.store.get(token) if token else None
    if session is None:
        raise unauthorized()
    request.state.slid_session_token = token
    return session


def _set_cookie(response: Response, token: str) -> None:
    response.set_cookie(
        config.cookie_name,
        token,
        max_age=config.idle,
        httponly=True,
        secure=config.cookie_secure,
        samesite="lax",
        path="/",
    )


@app.post("/api/login")
async def login(request: Request):
    if not check_origin(request):
        raise ApiError(403, "csrf", "Cross-site request rejected.")

    try:
        body = await request.json()
    except ValueError:
        raise ApiError(400, "bad_request", "Expected a JSON body.")
    username = str(body.get("username") or "").strip()
    password = str(body.get("password") or "")
    if not username or not password:
        raise ApiError(400, "bad_request", "Username and password are required.")

    retry_after = login_limiter.retry_after(username)
    if retry_after > 0:
        return JSONResponse(
            {"error": "Too many attempts. Try again later.", "code": "rate_limited"},
            status_code=429,
            headers={"Retry-After": str(retry_after)},
        )

    client: httpx.AsyncClient = request.app.state.client
    try:
        upstream = await client.get("/api/lineup", auth=(username, password))
    except httpx.HTTPError:
        raise ApiError(503, "proxy_unreachable", "STB-Proxy is unreachable right now.")

    if upstream.status_code == 401:
        login_limiter.record_failure(username)
        raise ApiError(401, "bad_credentials", "Wrong username or password.")
    if upstream.status_code >= 500:
        raise ApiError(503, "proxy_error", "STB-Proxy returned an error.")
    if upstream.status_code != 200:
        raise ApiError(502, "proxy_error", "STB-Proxy returned an error.")
    try:
        data = upstream.json()
    except ValueError:
        raise ApiError(502, "proxy_error", "STB-Proxy returned an error.")

    account = data.get("account")
    login_limiter.record_success(username)

    token, csrf = request.app.state.store.create(
        username=username,
        account=account,
        password=password,
        user_agent=request.headers.get("user-agent"),
        remote_ip=request.client.host if request.client else None,
    )
    response = JSONResponse({"account": account, "operator": account is None, "csrf": csrf})
    _set_cookie(response, token)
    return response


@app.post("/api/logout")
async def logout(request: Request):
    session = _get_session(request)
    if not valid_csrf(session.csrf, request.headers.get("x-csrf-token")):
        raise ApiError(403, "csrf", "Invalid CSRF token.")
    request.app.state.store.delete_hash(session.token_hash)
    response = JSONResponse({"ok": True})
    response.delete_cookie(config.cookie_name, path="/")
    return response


@app.get("/api/session")
async def session_info(request: Request):
    session = _get_session(request)
    return {
        "account": session.account,
        "operator": session.account is None,
        "csrf": session.csrf,
    }


@app.get("/api/lineup")
async def lineup(request: Request):
    session = _get_session(request)
    cache: TTLCache = request.app.state.lineup_cache
    key = ("lineup", *_identity(session))
    cached = cache.get(key)
    if cached is not None:
        return cached

    client: httpx.AsyncClient = request.app.state.client
    try:
        upstream = await client.get("/api/lineup", auth=_basic(request, session))
    except httpx.HTTPError:
        raise proxy_unreachable()

    if upstream.status_code == 401:
        request.app.state.store.delete_hash(session.token_hash)
        raise session_invalid()
    if upstream.status_code != 200:
        raise proxy_error()
    try:
        data = upstream.json()
    except ValueError:
        raise proxy_error()

    for channel in data.get("channels", []):
        url = channel.get("url", "")
        if isinstance(url, str) and url.startswith("/play/"):
            channel["url"] = "/stream/" + url[len("/play/"):]

    cache.set(key, data, config.lineup_ttl)
    return data


@app.get("/api/tuners")
async def tuners(request: Request):
    """How many Tuners are free, and which channels this login already plays (they join
    free). Uncached: it changes as anyone starts or stops watching, and `mine` belongs to
    this login alone. Counts only; STB-Proxy never names another viewer's streams."""
    session = _get_session(request)
    client: httpx.AsyncClient = request.app.state.client
    try:
        upstream = await client.get("/api/tuners", auth=_basic(request, session))
    except httpx.HTTPError:
        raise proxy_unreachable()
    if upstream.status_code == 401:
        request.app.state.store.delete_hash(session.token_hash)
        raise session_invalid()
    if upstream.status_code == 404:
        raise not_found("This STB-Proxy doesn't report its tuners.")
    if upstream.status_code != 200:
        raise proxy_error()
    try:
        data = upstream.json()
    except ValueError:
        raise proxy_error()
    return JSONResponse(data, headers={"Cache-Control": "no-store"})


@app.get("/api/epg")
async def epg(request: Request):
    session = _get_session(request)
    cache: TTLCache = request.app.state.epg_cache
    key = ("epg", *_identity(session))
    cached = cache.get(key)
    if cached is not None:
        return cached

    # Concurrent misses for one account share a single download + parse.
    inflight: dict = request.app.state.epg_inflight
    task = inflight.get(key)
    if task is None:
        task = asyncio.ensure_future(_fetch_epg(request, session))
        inflight[key] = task
        task.add_done_callback(lambda _done: inflight.pop(key, None))
    data = await asyncio.shield(task)
    cache.set(key, data, config.epg_ttl)
    return data


async def _fetch_epg(request: Request, session: Session) -> dict:
    client: httpx.AsyncClient = request.app.state.client
    try:
        # episodes=1: with TVmaze's episode details, which plain /xmltv (Plex's) leaves out.
        upstream = await client.get("/xmltv", params={"episodes": "1"}, auth=_basic(request, session))
    except httpx.HTTPError:
        raise proxy_unreachable()

    if upstream.status_code == 401:
        request.app.state.store.delete_hash(session.token_hash)
        raise session_invalid()
    if upstream.status_code != 200:
        raise proxy_error()

    # The XMLTV is large: parse it off the event loop so live streams keep flowing.
    return await asyncio.to_thread(
        parse_now_next, upstream.content, datetime.now(timezone.utc)
    )


_GUIDE_SEARCH_PARAMS = ("q", "mode", "now", "channel", "channelMode", "limit")


def _upstream_message(response: httpx.Response) -> str:
    try:
        return str(response.json().get("error") or "STB-Proxy rejected the request.")
    except ValueError:
        return "STB-Proxy rejected the request."


def _guide_payload(request: Request, session: Session, upstream: httpx.Response):
    """The server guide JSON, passed through unchanged; errors map like /api/epg, plus the
    two client errors (bad query -> 400, out-of-scope channel -> 404) surfaced as such."""
    if upstream.status_code == 401:
        request.app.state.store.delete_hash(session.token_hash)
        raise session_invalid()
    if upstream.status_code == 400:
        raise ApiError(400, "bad_request", _upstream_message(upstream))
    if upstream.status_code == 404:
        raise not_found(_upstream_message(upstream))
    if upstream.status_code != 200:
        raise proxy_error()
    try:
        return upstream.json()
    except ValueError:
        raise proxy_error()


@app.get("/api/guide/search")
async def guide_search(request: Request):
    """Proxy the account-scoped guide search; uncached (query-specific, the server is warm)."""
    session = _get_session(request)
    params = {key: request.query_params[key] for key in _GUIDE_SEARCH_PARAMS if key in request.query_params}

    client: httpx.AsyncClient = request.app.state.client
    try:
        upstream = await client.get("/api/guide/search", params=params, auth=_basic(request, session))
    except httpx.HTTPError:
        raise proxy_unreachable()
    return _guide_payload(request, session, upstream)


@app.get("/api/guide/channel")
async def guide_channel(request: Request):
    """Proxy one channel's timeline, cached per account+channel; refresh=1 bypasses."""
    session = _get_session(request)
    portal = request.query_params.get("portal", "")
    channel_id = request.query_params.get("channelId", "")
    cache: TTLCache = request.app.state.guide_cache
    key = ("guide-channel", *_identity(session), portal, channel_id)
    if request.query_params.get("refresh") not in ("1", "true"):
        cached = cache.get(key)
        if cached is not None:
            return cached

    client: httpx.AsyncClient = request.app.state.client
    try:
        upstream = await client.get(
            "/api/guide/channel",
            params={"portal": portal, "channelId": channel_id},
            auth=_basic(request, session),
        )
    except httpx.HTTPError:
        raise proxy_unreachable()
    data = _guide_payload(request, session, upstream)
    cache.set(key, data, config.guide_ttl)
    return data


_GUIDE_GRID_PARAMS = ("from", "to", "channels")


@app.get("/api/guide/grid")
async def guide_grid(request: Request):
    """Proxy the grid Guide (many channels, one window), cached per account+query."""
    session = _get_session(request)
    params = {key: request.query_params[key] for key in _GUIDE_GRID_PARAMS if key in request.query_params}
    cache: TTLCache = request.app.state.guide_cache
    key = ("guide-grid", *_identity(session), tuple(sorted(params.items())))
    cached = cache.get(key)
    if cached is not None:
        return cached

    client: httpx.AsyncClient = request.app.state.client
    try:
        upstream = await client.get("/api/guide/grid", params=params, auth=_basic(request, session))
    except httpx.HTTPError:
        raise proxy_unreachable()
    data = _guide_payload(request, session, upstream)
    cache.set(key, data, config.guide_ttl)
    return data


# On Demand (ADR 0005): /api/ondemand/* is mirrored 1:1 onto STB-Proxy with the session's
# Basic login, so the web viewer and the Companion app share one URL shape. Status codes and
# the {error, code} bodies pass through unchanged; only an upstream 401 is mapped, to the
# BFF's session_invalid, so the SPA signs the viewer out.


def _ondemand_path(*parts: str) -> str:
    """The upstream path for these route params, each one a single quoted segment."""
    for part in parts:
        if part in ("", ".", ".."):
            raise not_found("Not found.")
    return "/api/ondemand/" + "/".join(quote(part, safe="") for part in parts)


def _ondemand_reply(request: Request, session: Session, upstream: httpx.Response) -> Response:
    """An upstream JSON (or empty) reply, passed through as it came."""
    if upstream.status_code == 401:
        request.app.state.store.delete_hash(session.token_hash)
        raise session_invalid()
    content_type = upstream.headers.get("content-type", "")
    if upstream.content and not content_type.startswith("application/json"):
        raise proxy_error()
    headers = {"Cache-Control": "no-store"}
    if upstream.content:
        headers["Content-Type"] = content_type
    return Response(upstream.content, status_code=upstream.status_code, headers=headers)


async def _ondemand_json(request: Request, method: str, path: str) -> Response:
    """Forward one On Demand JSON call; uncached, since progress changes what it returns.

    A change (anything but GET) needs the session's CSRF token, as logout does. Its body is
    forwarded as JSON whatever type the browser labelled it, so a progress report sent by a
    keepalive fetch while the page hides still lands."""
    session = _get_session(request)
    headers = {}
    content = None
    if method != "GET":
        if not valid_csrf(session.csrf, request.headers.get("x-csrf-token")):
            raise ApiError(403, "csrf", "Invalid CSRF token.")
        content = await request.body()
        if content:
            headers["Content-Type"] = "application/json"
    client: httpx.AsyncClient = request.app.state.client
    try:
        upstream = await client.request(
            method,
            path,
            params=request.url.query,
            content=content,
            headers=headers,
            auth=_basic(request, session),
        )
    except httpx.HTTPError:
        raise proxy_unreachable()
    return _ondemand_reply(request, session, upstream)


@app.get("/api/ondemand/categories")
async def ondemand_categories(request: Request):
    return await _ondemand_json(request, "GET", _ondemand_path("categories"))


@app.get("/api/ondemand/items")
async def ondemand_items(request: Request):
    return await _ondemand_json(request, "GET", _ondemand_path("items"))


@app.get("/api/ondemand/item/{portal}/{item_id}")
async def ondemand_item(portal: str, item_id: str, request: Request):
    return await _ondemand_json(request, "GET", _ondemand_path("item", portal, item_id))


@app.get("/api/ondemand/series/{portal}/{series_id}/season/{season_id}")
async def ondemand_season(portal: str, series_id: str, season_id: str, request: Request):
    return await _ondemand_json(
        request, "GET", _ondemand_path("series", portal, series_id, "season", season_id)
    )


@app.get("/api/ondemand/continue")
async def ondemand_continue(request: Request):
    return await _ondemand_json(request, "GET", _ondemand_path("continue"))


@app.delete("/api/ondemand/continue/{portal}/{item_id}")
async def ondemand_continue_remove(portal: str, item_id: str, request: Request):
    return await _ondemand_json(request, "DELETE", _ondemand_path("continue", portal, item_id))


@app.delete("/api/ondemand/history")
async def ondemand_history_clear(request: Request):
    return await _ondemand_json(request, "DELETE", _ondemand_path("history"))


@app.delete("/api/ondemand/history/{portal}/{item_id}")
async def ondemand_history_clear_title(portal: str, item_id: str, request: Request):
    return await _ondemand_json(request, "DELETE", _ondemand_path("history", portal, item_id))


def _peek_session(request: Request) -> Session:
    """The BFF session, without sliding its idle timer: a playing video alone doesn't keep
    a login alive."""
    token = request.cookies.get(config.cookie_name)
    session = request.app.state.store.peek(token) if token else None
    if session is None:
        raise unauthorized()
    return session


async def _open_upstream(
    request: Request, session: Session, path: str, headers: dict[str, str] | None = None
) -> httpx.Response:
    """GET `path` from STB-Proxy as this session's Account, unread (stream=True)."""
    client: httpx.AsyncClient = request.app.state.client
    upstream_request = client.build_request(
        "GET", path, headers={"Accept-Encoding": "identity", **(headers or {})}
    )
    try:
        return await client.send(upstream_request, stream=True, auth=_basic(request, session))
    except httpx.HTTPError:
        raise proxy_unreachable()


def _relay(upstream: httpx.Response, status_code: int, headers: dict[str, str]) -> StreamingResponse:
    """Stream an opened upstream body through as it arrives; a client that goes away closes
    the upstream."""

    async def body():
        try:
            async for chunk in upstream.aiter_raw(65536):
                yield chunk
        finally:
            await upstream.aclose()

    return StreamingResponse(
        body(), status_code=status_code, headers={**headers, "X-Accel-Buffering": "no"}
    )


async def _ondemand_stream(
    request: Request, path: str, pass_headers: tuple[str, ...], forward: tuple[str, ...] = ()
) -> Response:
    """Stream one On Demand file (a poster, a playlist, a segment) through as-is: no rewrite,
    no remux. The named response headers pass through. Uses peek, like /stream."""
    session = _peek_session(request)
    upstream = await _open_upstream(
        request,
        session,
        path,
        {name: request.headers[name] for name in forward if name in request.headers},
    )

    if upstream.status_code >= 400:
        try:
            await upstream.aread()
        except httpx.HTTPError:
            raise proxy_unreachable()
        finally:
            await upstream.aclose()
        return _ondemand_reply(request, session, upstream)

    return _relay(
        upstream,
        upstream.status_code,
        {name: upstream.headers[name] for name in pass_headers if name in upstream.headers},
    )


@app.get("/api/ondemand/poster/{portal}/{item_id}")
async def ondemand_poster(portal: str, item_id: str, request: Request):
    return await _ondemand_stream(
        request,
        _ondemand_path("poster", portal, item_id),
        ("Content-Type", "Content-Length", "Cache-Control", "ETag", "Last-Modified"),
    )


@app.get("/api/ondemand/session/{sid}/{name}")
async def ondemand_session_file(sid: str, name: str, request: Request):
    """A session's playlist or segment. STB-Proxy already made every playlist URI a bare
    name relative to this path, so nothing is rewritten; a seek is a Range or a new segment."""
    return await _ondemand_stream(
        request,
        _ondemand_path("session", sid, name),
        ("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges", "Cache-Control"),
        forward=("Range",),
    )


@app.put("/api/ondemand/progress")
async def ondemand_progress(request: Request):
    return await _ondemand_json(request, "PUT", _ondemand_path("progress"))


@app.post("/api/ondemand/play")
async def ondemand_play(request: Request):
    return await _ondemand_json(request, "POST", _ondemand_path("play"))


@app.delete("/api/ondemand/session/{sid}")
async def ondemand_session_end(sid: str, request: Request):
    return await _ondemand_json(request, "DELETE", _ondemand_path("session", sid))


@app.get("/api/ondemand/downloads")
async def ondemand_downloads(request: Request):
    return await _ondemand_json(request, "GET", _ondemand_path("downloads"))


@app.post("/api/ondemand/downloads")
async def ondemand_download(request: Request):
    return await _ondemand_json(request, "POST", _ondemand_path("downloads"))


@app.delete("/api/ondemand/downloads/{download_id}")
async def ondemand_download_cancel(download_id: str, request: Request):
    return await _ondemand_json(request, "DELETE", _ondemand_path("downloads", download_id))


@app.get("/stream/{portal}/{channel_id}")
async def stream(portal: str, channel_id: str, request: Request):
    session = _peek_session(request)
    upstream = await _open_upstream(request, session, f"/play/{portal}/{channel_id}")

    if upstream.status_code == 503:
        refusal = await _read_refusal(upstream)
        request.app.state.refusal_cache.set(
            (session.token_hash, portal, channel_id), refusal, REFUSAL_TTL
        )
        raise all_tuners_busy(refusal.get("message"))
    if upstream.status_code == 404:
        await upstream.aclose()
        raise not_found()
    if upstream.status_code == 401:
        await upstream.aclose()
        request.app.state.store.delete_hash(session.token_hash)
        raise session_invalid()
    if upstream.status_code >= 400:
        await upstream.aclose()
        raise proxy_error()

    content_type = upstream.headers.get("content-type", "application/octet-stream")
    return _relay(upstream, 200, {"Content-Type": content_type, "Cache-Control": "no-store"})


REFUSAL_TTL = 120


async def _read_refusal(upstream: httpx.Response) -> dict:
    """STB-Proxy's reason for a 503 (e.g. "Backup is at its limit of 3 streams")."""
    try:
        await upstream.aread()
        body = upstream.json()
    except (httpx.HTTPError, ValueError):
        body = None
    finally:
        await upstream.aclose()
    if not isinstance(body, dict):
        return {"reason": None, "message": None}
    message = body.get("message")
    reason = body.get("reason")
    return {
        "reason": reason if isinstance(reason, str) else None,
        "message": message if isinstance(message, str) and message else None,
    }


@app.get("/api/refusal/{portal}/{channel_id}")
async def refusal(portal: str, channel_id: str, request: Request):
    """Why the last /stream of this channel was refused for this login, if it was.

    mpegts.js only sees a 503's status, not its body, so the player asks here."""
    session = _peek_session(request)
    found = request.app.state.refusal_cache.get((session.token_hash, portal, channel_id))
    return found or {"reason": None, "message": None}


_HLS_NAME = re.compile(r"^(index\.m3u8|init\.mp4|seg\d+\.m4s)$")
_HLS_VARIANTS = {"copy": False, "transcode": True}


def _hls_scope(auth: Session, session: str) -> str:
    """The HLS session id as the manager keys it: the player's own id within this login,
    so one login can never read (or stop) a remux another login started."""
    return f"{auth.token_hash[:16]}-{session}"


@app.get("/hls/{portal}/{channel_id}/{variant}/{session}/{name}")
async def hls(portal: str, channel_id: str, variant: str, session: str, name: str, request: Request):
    """The HLS fallback: ffmpeg remuxes the channel; hls.js plays the playlist.

    ``copy`` repackages the TS; ``transcode`` re-encodes the video for streams
    whose bitstream the browser's hardware decoder rejects. ``session`` scopes one
    playback, so a stopped stream is not silently restarted when the player retries.
    Like /stream, playing doesn't slide the login's idle timer.
    """
    auth = _peek_session(request)
    manager: HlsManager | None = request.app.state.hls
    if manager is None or variant not in _HLS_VARIANTS or not _HLS_NAME.match(name):
        raise not_found("Not found.")

    try:
        directory = manager.playlist_dir(
            portal,
            channel_id,
            *_basic(request, auth),
            transcode=_HLS_VARIANTS[variant],
            session=_hls_scope(auth, session),
        )
    except FileNotFoundError:
        raise proxy_error()
    if directory is None:
        raise not_found("Stream ended.")

    path = directory / name
    if name == "index.m3u8":
        for _ in range(50):  # wait up to ~10s for ffmpeg to write the first playlist
            if path.is_file():
                break
            await asyncio.sleep(0.2)
    if not path.is_file():
        raise not_found("Stream not ready.")

    media_type = "application/vnd.apple.mpegurl" if name.endswith(".m3u8") else "video/mp4"
    return FileResponse(
        path,
        media_type=media_type,
        headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"},
    )


@app.delete("/hls/{portal}/{channel_id}/{variant}/{session}")
async def hls_stop(portal: str, channel_id: str, variant: str, session: str, request: Request):
    """The player left: end this HLS session now so its ffmpeg and tuner are freed."""
    auth = _get_session(request)
    manager: HlsManager | None = request.app.state.hls
    if manager is not None and variant in _HLS_VARIANTS:
        manager.stop(portal, channel_id, _HLS_VARIANTS[variant], _hls_scope(auth, session))
    return {"ok": True}


@app.get("/api/companion")
async def companion_release(request: Request):
    """The newest Companion app STB-Proxy offers ({versionName, url, sizeBytes}), for the
    app's Update button. Public, like the APK itself."""
    client: httpx.AsyncClient = request.app.state.client
    try:
        upstream = await client.get("/api/companion")
    except httpx.HTTPError:
        raise proxy_unreachable()
    if upstream.status_code == 404:
        raise not_found("This server has no Companion app to offer.")
    if upstream.status_code != 200:
        raise proxy_error()
    body = upstream.json()
    return JSONResponse(
        {"versionName": body.get("versionName"), "url": "/companion.apk", "sizeBytes": body.get("sizeBytes")},
        headers={"Cache-Control": "no-store"},
    )


@app.get("/companion.apk")
async def companion_apk(request: Request):
    """The Android companion app, proxied from STB-Proxy's /companion.apk so the browser
    (and the app's Update button) can grab it.

    STB-Proxy itself is not reachable from the browser, so this streams the newest APK in
    its companion folder, named for a clean download. Public (no session): the login page
    offers it, and the app needs credentials anyway.
    """
    client: httpx.AsyncClient = request.app.state.client
    upstream_request = client.build_request("GET", "/companion.apk")
    try:
        upstream = await client.send(upstream_request, stream=True)
    except httpx.HTTPError:
        raise proxy_unreachable()
    if upstream.status_code != 200:
        await upstream.aclose()
        raise not_found("The companion app isn't available.")

    async def body():
        try:
            async for chunk in upstream.aiter_raw(65536):
                yield chunk
        finally:
            await upstream.aclose()

    headers = {
        "Content-Type": "application/vnd.android.package-archive",
        "Content-Disposition": 'attachment; filename="STB-Proxy-Companion.apk"',
        "Cache-Control": "no-store",
    }
    length = upstream.headers.get("content-length")
    if length:
        headers["Content-Length"] = length
    return StreamingResponse(body(), status_code=200, headers=headers)


async def _hls_reap_loop(app: FastAPI) -> None:
    while True:
        await asyncio.sleep(5)
        manager: HlsManager | None = getattr(app.state, "hls", None)
        if manager is not None:
            manager.reap()


async def _revalidate_loop(app: FastAPI) -> None:
    store: SessionStore = app.state.store
    client: httpx.AsyncClient = app.state.client
    while True:
        await asyncio.sleep(config.revalidate)
        try:
            store.purge_expired()
            for session in store.all_valid():
                try:
                    auth = session.basic(store.fernet)
                except Exception:
                    store.delete_hash(session.token_hash)
                    continue
                try:
                    response = await client.get("/api/lineup", auth=auth)
                except httpx.HTTPError:
                    continue  # proxy down: keep sessions, retry next pass
                if response.status_code == 401:
                    logger.info("dropping revoked session for %s", session.username)
                    store.delete_hash(session.token_hash)
        except Exception:
            logger.exception("session revalidation pass failed")


# index.html names the current build's hashed bundles, so browsers must check it on
# every load; without this a TV app's browser keeps running an old build after a deploy.
_INDEX_HEADERS = {"Cache-Control": "no-cache"}
# Everything under /assets has a content hash in its name (Vite), so a browser may keep
# it for good: a new build names new files. Saves TV browsers re-checking the bundle.
_ASSET_HEADERS = {"Cache-Control": "public, max-age=31536000, immutable"}


# The install manifest and the service worker: checked on every load like index.html, so a
# changed name, icon or worker reaches installed apps. The manifest needs its own type.
_REVALIDATED = {
    "manifest.webmanifest": "application/manifest+json",
    "sw.js": "text/javascript",
}


class _ImmutableAssets(StaticFiles):
    async def get_response(self, path: str, scope):  # type: ignore[override]
        response = await super().get_response(path, scope)
        if response.status_code == 200:
            response.headers.update(_ASSET_HEADERS)
        return response


def _mount_spa() -> None:
    assets = config.static_dir / "assets"
    if assets.is_dir():
        app.mount("/assets", _ImmutableAssets(directory=str(assets)), name="assets")

    @app.get("/{path:path}")
    async def spa(path: str):
        if path.startswith(("api/", "stream/", "hls/")):
            raise not_found("Not found.")
        dist: Path = config.static_dir
        if path:
            candidate = (dist / path).resolve()
            try:
                candidate.relative_to(dist.resolve())
            except ValueError:
                raise not_found("Not found.")
            if candidate.is_file():
                if path in _REVALIDATED:
                    return FileResponse(
                        candidate, media_type=_REVALIDATED[path], headers=_INDEX_HEADERS
                    )
                if candidate.name == "index.html":
                    headers = _INDEX_HEADERS
                elif path.startswith("assets/"):
                    headers = _ASSET_HEADERS
                else:
                    headers = None
                return FileResponse(candidate, headers=headers)
        index = dist / "index.html"
        if index.is_file():
            return FileResponse(index, headers=_INDEX_HEADERS)
        raise not_found("The web client is not built yet.")


_mount_spa()
