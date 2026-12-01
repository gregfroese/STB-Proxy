// Hand-written types mirroring the BFF/lineup contract (spec 1.2, 1.4). No zod.

export interface Channel {
  portal: string;
  portalName: string;
  channelId: string;
  name: string;
  number: string | null;
  logo: string | null;
  genre: string | null;
  epgId: string | null;
  blocks: string[];
  favourite: boolean;
  blockFavourites: string[];
  url: string;
}

export interface Lineup {
  account: string | null;
  blocks: string[];
  channels: Channel[];
  failedPortals: string[];
  /** True when this login's Account may use On Demand (ADR 0004). */
  onDemand?: boolean;
}

export interface SessionInfo {
  account: string | null;
  operator: boolean;
  csrf: string;
}

export interface ApiErrorBody {
  error: string;
  code: string;
}

// EPG — server-side now/next keyed by epgId (spec 2.6).

/**
 * TVmaze's episode data on a Programme, when the server matched it (all optional): season
 * and episode number (both or neither), the episode's title, whether this airing is its
 * first (new), the show's poster, and TVmaze's id for the show.
 */
export interface EpisodeFields {
  season?: number | null;
  number?: number | null;
  episodeTitle?: string | null;
  isNew?: boolean | null;
  showImage?: string | null;
  tvmazeId?: number | null;
  genres?: string[] | null;
}

export interface Programme extends EpisodeFields {
  title: string;
  start: Date;
  stop: Date | null;
  description: string | null;
}

export interface NowNext {
  now: Programme | null;
  next: Programme | null;
}

export type Epg = Record<string, NowNext>;

/** The wire shape of GET /api/epg (dates are ISO strings). */
export interface RawProgramme extends EpisodeFields {
  title: string;
  start: string;
  stop: string | null;
  description: string | null;
}

export interface RawNowNext {
  now: RawProgramme | null;
  next: RawProgramme | null;
}

export type RawEpg = Record<string, RawNowNext>;

// Guide — the account-scoped schedule the server serves (ADR 0002). Times are epoch seconds.

export interface GuideProgramme extends EpisodeFields {
  start: number;
  stop: number;
  title: string;
  desc: string;
}

/** One programme in a search hit, joined to the Channel it airs on. */
export interface GuideHit extends GuideProgramme {
  portal: string;
  channelId: string;
  channelName: string;
  channelNumber: string | null;
  logo: string | null;
  epgId: string | null;
}

export interface GuideSearchResult {
  results: GuideHit[];
  total: number;
  loadedAt: number | null;
  programmes: number;
  failed: string[];
  partial: string[];
  account: string | null;
}

/** One Channel's upcoming Programmes (GET /api/guide/channel). */
export interface GuideChannelProgrammes {
  portal: string;
  channelId: string;
  programmes: GuideProgramme[];
}

// On Demand — the viewer catalogue (/api/ondemand/*, ADRs 0003-0006).

export type OnDemandKind = "movie" | "series";

/** A Movie's viewing state for this Account (ADR 0006). */
export interface OnDemandProgress {
  positionSec: number | null;
  durationSec: number | null;
  watched: boolean;
  updatedAt: number;
}

/** A Series' next Episode for this Account (ADR 0006). */
export interface OnDemandUpNext {
  seasonId: string;
  seasonNumber: number | null;
  episodeId: string;
  episodeNumber: number | null;
  name: string | null;
  positionSec: number | null;
  durationSec: number | null;
}

/** One Movie or Series in a list (/items, /continue). */
export interface OnDemandItem {
  portal: string;
  portalName: string;
  id: string;
  kind: OnDemandKind;
  name: string;
  year: number | null;
  rating: number | null;
  added: string | null;
  poster: string | null;
  /** The portal marks it HD (absent from STB-Proxy before 1.35.0). */
  hd?: boolean;
  /** How many votes `rating` stands on, when the portal says. */
  votes?: number | null;
  /** Movies only; null when never played. */
  progress?: OnDemandProgress | null;
  /** Series only; null when there is none. */
  upNext?: OnDemandUpNext | null;
}

export interface OnDemandCategory {
  id: string;
  name: string;
  count: number;
  /** The names of the portals with titles in it (absent from STB-Proxy before 1.24.0). */
  portals?: string[];
}

export type OnDemandPortalStatus = "indexing" | "ready" | "stale" | "partial" | "failed";

export interface OnDemandPortal {
  portal: string;
  name: string;
  status: OnDemandPortalStatus;
  /** Percent indexed while indexing, else null. */
  progress: number | null;
  /** Epoch seconds of the last good refresh, or null. */
  lastRefresh: number | null;
}

export interface OnDemandCategories {
  categories: OnDemandCategory[];
  portals: OnDemandPortal[];
}

export interface OnDemandPage {
  items: OnDemandItem[];
  total: number;
  offset: number;
  limit: number;
}

/** A Season of a Series' detail (ascending). */
export interface OnDemandSeason {
  id: string;
  number: number | null;
  name: string | null;
  episodeCount: number | null;
}

/** GET /api/ondemand/item/<portal>/<id>: the list item plus the portal's facts. */
export interface OnDemandDetail extends OnDemandItem {
  /** Only when it differs from `name`. */
  originalName?: string | null;
  description: string | null;
  /** Comma-separated, as the portal writes it. */
  genres: string | null;
  director: string | null;
  /** Comma-separated, as the portal writes it. */
  actors: string | null;
  country: string | null;
  durationMin: number | null;
  ageRating: string | null;
  categories: string[];
  /** Series only. */
  seasons?: OnDemandSeason[];
  /** Whether this login may download (its Downloads switch, and a downloads folder). */
  canDownload?: boolean;
  /** Movies only; null when nobody asked for it. */
  download?: OnDemandDownloadBrief | null;
}

export type OnDemandDownloadStatus = "queued" | "downloading" | "done" | "failed";

/** An item's download as the detail and Episode lists show it. A queued one with progress
 * has given way to a viewer and goes on once nobody watches from its portal. */
export interface OnDemandDownloadBrief {
  id: string;
  status: OnDemandDownloadStatus;
  progress: number;
  error: string | null;
  /** This login started it, so may cancel it. */
  mine?: boolean;
}

/** Why a queued download hasn't started (absent from STB-Proxy before 1.35.0). */
export interface OnDemandDownloadWaiting {
  /** Someone is watching on its portal; another download runs there; it broke off and is
   * tried again at `retryAt`; or there's no downloads folder for it. */
  reason: "watching" | "turn" | "retry" | "no_folder";
  /** Epoch seconds, for `retry`. */
  retryAt: number | null;
}

/** One download of GET /api/ondemand/downloads (and POST's answer): one this login asked for. */
export interface OnDemandDownload extends OnDemandDownloadBrief {
  kind: "movie" | "episode";
  item: OnDemandKey;
  title: string;
  poster: string;
  sizeBytes: number | null;
  mine: boolean;
  createdAt: number;
  finishedAt: number | null;
  /** Set while it's queued. */
  waiting?: OnDemandDownloadWaiting | null;
}

/** One Episode of GET /api/ondemand/series/<portal>/<seriesId>/season/<seasonId>. */
export interface OnDemandEpisode {
  id: string;
  seasonId: string;
  number: number | null;
  name: string | null;
  progress: OnDemandProgress | null;
  download?: OnDemandDownloadBrief | null;
}

/** What POST /play and PUT progress name: a Movie, or one Episode of a Series. */
export type OnDemandKey =
  | { portal: string; id: string }
  | { portal: string; seriesId: string; seasonId: string; episodeId: string };

/** POST /api/ondemand/play's answer: an On Demand session (ADR 0005). */
export interface OnDemandSession {
  session: string;
  type: "hls";
  url: string;
  durationSec: number | null;
}

/** GET /api/tuners: free Tuners (counts only) and the channels this login plays now. */
export interface Tuners {
  total: number;
  used: number;
  free: number;
  /** Each switched-on portal's room for a new channel. */
  portals: { portal: string; name: string; free: number }[];
  /** Channels this login plays now, on any device or Tile (joining one needs no Tuner). */
  mine: { portal: string; channelId: string }[];
}

/** GET /api/guide/grid: many Channels' Programmes in one window (epoch seconds). */
export interface GuideGrid {
  from: number;
  to: number;
  loadedAt: number | null;
  channels: GuideChannelProgrammes[];
}
