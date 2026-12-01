# Episode data for the Guide comes from TVmaze, matched by title and time

Portal EPGs give a **Programme** a title, times and sometimes a description: no season or episode, no episode title, nothing that says a showing is new, no artwork. STB-Proxy now takes those from TVmaze's public API (no key, CC BY-SA 4.0), in `tvmaze.py`:

- **Schedules** (`/schedule?country=XX&date=…`, the first-run airings of a country's networks for a day), for the operator's countries (default `US,CA`) and the UTC dates from 12 hours ago to a day ahead: two to three calls per country, refreshed every 6 hours (30 minutes after a failure).
- A Programme **matches** an airing when their normalised titles are equal (case, accents, punctuation, a leading "The", "(New)" and a year don't count; "Show: Episode" also tries "Show") and it starts within 15 minutes of the airing, or of the airing plus 1, 2 or 3 hours (a Central, Mountain or Pacific feed). Each channel is matched at one shift only — the one most of its matches agree on — and only its first showing of each airing, so a repeat later the same day is never new. When two airings fit, the one whose network name is in the channel's name wins.
- A match is that episode airing **new**: `season`/`number` (left out for year-numbered seasons), `episodeTitle` (left out for "Episode 231" and dates), `isNew`, `showImage`, `tvmazeId`, `genres`. Other showings of a show in the schedules get the show's fields only.
- **Show lookups** (`/singlesearch/shows`) fill in the poster and genres of titles the guide shows at least 3 times that aren't in the schedules, at most 20 an hour, only when TVmaze's name equals the title and the show is from one of the countries. Hits are kept 14 days and misses 3, in `tvmaze-shows.json` beside the config. They never set `isNew`.

Matching runs whenever the guide or TVmaze's data changes, over the guide cache, into `{(portal, channelId, start): fields}`; every Guide door (grid, channel, search, operator search) adds those fields to its Programmes. The apps' now/next comes from the XMLTV, so they ask for `/xmltv?episodes=1` (same login and Lineup scoping as `/xmltv`; nothing caches either one on the server), which writes them as XMLTV's own `sub-title`, `episode-num` (`xmltv_ns` and `onscreen`), `new` and `icon`. The plain `/xmltv`, which Plex, Jellyfin and other players read, never carries them: it stays exactly the portal's guide. The `tvmaze` setting switches all of it off.

## Considered options

- *Look every title up (`singlesearch`) and its episodes by date:* rejected. Thousands of titles, two calls each, every day, against a 20-calls-per-10-seconds limit; and it can't tell a new episode from a repeat. The schedule says what is new in a handful of calls.
- *Match on title alone, or require the network to match the channel:* rejected. Title alone makes every repeat "new". Portal channel names rarely say the network plainly (a Canadian channel simulcasting a US network's show matches on time, not name), so the network only breaks ties.
- *Shift by any amount, or earlier as well as later:* rejected. An hour before a new episode is usually last week's; other shifts are a delayed repeat as often as a feed in another zone.
- *Fetch TVmaze while serving a Guide request:* rejected. TVmaze being slow or down must never slow or break the Guide, so every download runs in a background thread and requests read what's in memory.
- *Give the apps a new now/next route:* rejected for now. Both apps already read now/next from `/xmltv`, and XMLTV has standard elements for exactly this data; an opt-in parameter is the smaller change.
- *Add the details to the plain `/xmltv` too, for Plex and Jellyfin:* rejected by the operator. A wrong match would show in Plex and Jellyfin as well, and `new` would steer their "new episodes only" recording rules; those players keep the portal's guide as it was.

## Consequences

- Most of a sports-heavy lineup won't match: sports and news rarely appear as numbered episodes. What does match is accurate on time, but a show renamed by the portal ("Crime Show" vs "Crime Show Special") doesn't match at all.
- "New" means a first-run episode on its first showing that day on that channel, including a delayed feed's; a channel moving a new episode by more than 15 minutes, or by four hours or more, loses it.
- Plex and Jellyfin see none of it. Two variants of `/xmltv` exist; a client cache in front of them (the BFF's now/next cache) must only ever fetch one, or key them apart.
- Memory stays small: the schedules for two countries are a few hundred airings, the lookup cache at most 2,000 titles, and the match map holds one shared fields dict per airing.
