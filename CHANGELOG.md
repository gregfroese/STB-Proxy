# Changelog

STB-Proxy is a fork of [Chris230291/STB-Proxy](https://github.com/Chris230291/STB-Proxy), which had no version numbers. Version 1.0.0 is everything added since the fork. From here on, every change bumps the version: the minor number for new features, the patch number for fixes.

## [1.39.3] - 2026-12-05

### A broken channel no longer says there's no tuner

- **When a channel won't start although a tuner was free** (the portal's stream server answered "Not Found" or didn't answer), STB-Proxy now says so with HTTP 502, "<portal> couldn't start this channel". The Android app shows "Channel didn't start" and the web viewer "Stream unreachable", in place of "No room for this channel" and an offer to wait for a tuner that couldn't help.
- A real lack of room (every tuner, or the portal's streams per MAC, in use) still answers 503 as before.

## [1.39.2] - 2026-12-03

### A busy portal no longer hides its channels

- **A portal's genre list is kept for a day**, like its channel list, and if fetching it fails, the last good copy is used. Before, the genres were fetched on every Live TV load, and one refused request (say, while On Demand was refreshing the same portal and someone was watching) showed "<portal> isn't answering" and hid all its channels.
- A failed genre fetch is now logged. The channel-list and genre requests now give up after a stall (60 and 15 seconds) instead of waiting forever.

## [1.39.1] - 2026-12-02

### Long channel names show in full (Android 1.27.1 and the web viewer)

- **A channel's name wraps onto as many lines as it needs** in the channel list, in place of ending in "…", so event channels that name the game can be read on a phone. Short names still take one line.

## [1.39.0] - 2026-12-02

### Channel rows on TVs, with the portal on its own line (Android 1.27.0 and the web viewer)

- **Each channel row is one line taller**: the channel's name gets the whole width, its portal sits on the line under it (with "Playing on another screen" or "<portal> is full" when that applies), and what's on with the time left is the third line. The list's column heads are now just No. and Channel.
- **TVs list channels the same way** in Live TV and the Multiview channel picker, in place of the logo cards. The focused row gets a white ring, and so does "See all". In the picker, focus starts on the Tile's current channel, which is highlighted. Back from a tab opened with See all returns focus to that See all.
- The web viewer on wider screens keeps the logo cards.

## [1.38.0] - 2026-12-01

### Live TV as a channel list on phones (Android 1.26.0 and the web viewer)

- **On phones, Live TV and the Multiview channel picker list channels one per row**: the channel number, its logo, its name (★ for a favourite) and its portal, with what's on and the time left underneath in grey (NEW first, and "Playing on another screen" or "<portal> is full" when that applies). Text that doesn't fit ends in "…"; nothing scrolls. The poster-style cards were too small to read on a phone.
- Under All, Favourites and each Block (or Genre) are a section of four rows with "See all"; a Block tab, Favourites, Recent and a search are one list. In the Multiview picker the Tile's current channel is highlighted.
- TVs, and the web viewer on wider screens, keep the logo cards.

## [1.37.0] - 2026-12-01

### Live TV with channel logos (Android 1.25.0 and the web viewer)

- **Live TV and the Multiview channel picker show channels as square cards with the channel's logo large**, sized like On Demand's posters (three across on a phone). On the card: the channel number, a ★ for favourites and how far the programme has got. Under it: what's on now, its episode with a NEW mark, the channel with the time left, and its portal.
- **Titles too long for the card scroll by**: on their own on phones and tablets, while the card is focused on a TV, and on hover on a computer. Titles that fit stay still, and nothing scrolls when your device is set to reduce motion (Android: "Remove animations").
- **Dark logos on a see-through background get a light plate** so they stay readable; other logos sit on a dark plate tinted for the channel. A channel without a logo shows its initials. On the web this works for portals that allow it; other dark logos get a faint light outline.
- **The Android Multiview picker looks like Live TV**: the same tabs (All, ★ Favourites, Recent, each Block or Genre, More) and Filter, plus its own search field. The Tile's current channel is outlined, and on a TV focus starts on it.

## [1.36.0] - 2026-12-01

### Browsing that feels like a streaming app (Android, 1.24.0)

- **Live TV, On Demand and the Guide each have one row of tabs and a Filter button**, on phones and TVs. Live TV: All, ★ Favourites, Recent, then each Block (or Genre). On Demand: All, Movies, Series, then categories. The Guide: a Now / Tonight / Later control, then All, ★ Favourites and each Block. Long lists end in a "More" tab with the rest and their counts. "All" keeps the landing page you know; any other tab shows that group's channels or titles.
- **Filter** (a sheet on phones, a side panel on TVs) holds the rest: group channels by Blocks or Genres, Block favourites only, which Portal, the On Demand sort order, and whether the Guide shows channels without guide data. A dot on the button says a filter is on.
- **A Search tab** (phone: in the bottom bar; TV: first in the side menu) searches channels, what's on and coming up, and On Demand titles at once. Recent searches are kept on the device for each login. The Guide's old match modes (Words, Starts with, Contains, Exact, Regex) are behind the tune icon in the field.
- The per-screen search fields, refresh buttons and second chip rows are gone. Phones refresh with a pull; screens also refresh when you come back to them. On phones, Settings moved to a gear on Home, and On Demand keeps a Downloads button under its tabs.

### Episode details in the Guide

- **"S2 E5", the episode title and a NEW mark** wherever a programme is described in both apps: the Guide, search results, the player's info panel, the live cards and Home. The show's poster fills a live card when there is one. The data comes from [TVmaze](https://www.tvmaze.com)'s schedules for the countries in **Settings → Guide** (default US and Canada), matched by title and start time. It's on by default and can be switched off.
- **Plex, Jellyfin and other players get the portal's guide unchanged.** Only the apps ask for the extra details.

### Phones

- **Android picture-in-picture:** leave the app while something plays (or tap the PiP button) and it keeps playing in a small window. Closing the window stops the stream and frees the tuner, as leaving the app does. When a title finishes in the window, it closes.
- **Headset, Bluetooth and keyboard media keys** play and pause in the Android players, which also show what's playing to the system.
- **The web viewer installs as an app** ("Add to Home screen" on Android and iPhone) and opens full screen. It never keeps an old copy: updates show on the next load.
- **The web viewer's live player on a phone held upright** shows the picture at the top, then what's on now and next, then the channel list to switch with. Turn the phone or tap full screen for the full-screen player.

### For people using the API

- `/api/ondemand/items` takes `kind=movie` or `kind=series`.

## [1.35.1] - 2026-12-01

### Fixed

- **Android app (1.23.1): video showed a black picture with sound.** The subtitles added in 1.23.0 left the picture with no size until the stream said how big it was, and the stream never got to say. Every channel and title played sound over black, on phones and TVs (unless the picture shape was set to 16:9 or 4:3).
- **Android app: subtitles no longer show each line twice** on streams whose subtitle pieces repeat a line that runs on from the one before.
- **Android phone: Downloads is easier to find.** On Demand's header now has a labelled "Downloads" button instead of a bare download icon next to Refresh.

## [1.35.0] - 2026-12-01

### Downloads are your own

- **Each login sees only its own downloads.** Before, every Account could see what everyone else was downloading, and a title's page showed whether anyone had asked for it. Two Accounts asking for the same title still share one download and one file; neither learns the other asked.
- **A Downloads screen** in the web viewer and the Android app (TV: in the side menu; phone: from On Demand): what's downloading (with progress), what's waiting and why ("Waits until nobody is watching on Main", "Waiting its turn", "Trying again at 3:05 PM", "No downloads folder"), what failed (with Try again) and what's done. Select one to open its page.
- **Cancel and Remove from list.** Cancelling takes it off your list; it's only stopped once nobody else still wants it. A finished download can be removed from your list too: the file stays in the library (only the operator deletes files).
- The operator's On Demand page lists everyone who asked for each download.

### Free tuners, without saying who's watching what

- **Live TV, Home, the player's channel list and Multiview show how many tuners are free** ("2 of 4 tuners free"), in both apps. Multiview uses it instead of guessing.
- **A channel you're already playing on another screen says so**: joining it needs no free tuner.
- **When a portal has no room left, its channels say "Main is full"**, and when every tuner is in use, a notice says so. Nothing ever shows what another Account is watching, so a channel someone else is on isn't marked (it may still play).

### Audio, subtitles and quality

- **Choose the audio language, subtitles and picture quality** in the On Demand players of both apps, and in the Android live player. The menu shows only when the stream has a choice. The audio and subtitle language you pick is remembered on the device and used the next time a stream has it.
- **Subtitles now show in the Android app.** They weren't drawn before.
- In the web viewer, live channels have no menu yet: the way they're played allows only one audio track.

### More of what the server knows

- **Whole programme descriptions** in the Guide, search results and the player's info panel; they were cut at 300 characters. Long ones scroll.
- **The Guide pages ahead** with Now, Tonight and Later, and says when it was last updated. The web viewer's live player gains an info panel (I key) with now and next.
- **On Demand shows the number of votes** beside a title's rating, **the number of Episodes on each Season tab**, and **the title's categories**, which open that category.
- The server now also passes on each title's HD flag and its IMDb rating where the portal has one. The apps don't show an HD badge, since portals mark nearly every title HD.

### Fixed

- Web viewer: an operator and an Account with the same username no longer share cached channels or guide data, and a converted live stream belongs only to the login that started it.
- An Account can no longer play channels outside its Lineup by asking for a channel the way the operator's previews or recordings do. Its streams are always checked against its Lineup and count as an ordinary player.

## [1.34.0] - 2026-12-01

### Live TV and On Demand look like Home in the Android app (1.22.0)

- **Live TV** opens on a banner for something on now, over a row of show cards per Block (or Genre), on TV and phone. Each row ends in a **See all** card that opens its full grid. Search, the portal filter, Favourites and the Block / Genre chips all stay.
- **On Demand** opens on a banner for a title (**Resume from…** or **Play**, and **Details**), then **Continue watching**, **Recently added** and a row per category, each with See all. Search, sort and the portal filter stay.
- **On TV**, entering a screen lands on the banner, Up and Down between rows keep each row's place, Back from a See all grid returns to its card, and Back on the rows goes to the side menu. On Home, the first Back goes up to the banner and the second leaves. Home's See all links open the matching Live TV or On Demand view.
- **The TV Home movies row no longer jumps** as you move along it. The focused card's grow effect was changing the size the row scrolls by, and cards without a year or rating were shorter than the rest.

### Quick wins in the web viewer

- **A banner says when a portal isn't answering** (its channels are missing from the list), on Home and Live TV. OK hides it until the list changes.
- **Continue watching plays in one tap**: a Movie from its Resume point, a Series from its Up next. The ⓘ button (or the long-press menu) still opens the title's page.
- **Keys in the live player:** M mute, F full screen, C Channels, G Guide, digits to type a channel number ("CH 12_", tunes after 1.5 seconds or Enter), L or Backspace for the previous channel, + and − for volume, and ? for the list.
- **Back from the player returns to the same place in Live TV**: its group, search, filter and scroll are kept.
- **Volume and mute are remembered** on the device, with a volume slider in both players. Live channels show "Tuning…" while they start.
- **A frozen or dropped stream restarts quietly** once (in the player and Multiview tiles), at most once a minute.
- **Multiview:** the player's Multiview button puts the playing channel in a Tile; Tiles, layout and sound are kept per login; the Tile picker opens on Recent channels.
- **Mark an Episode or a whole Season watched** (or not) on a Series' page.
- **The site loads faster:** each screen and the video player load when first needed (the main download went from 1,079 kB to 106 kB), and the browser keeps them cached.

### Quick wins in the Android app (1.22.0)

- **Channels start sooner:** the player starts the stream straight away instead of waiting for the channel list.
- **A frozen or dropped channel restarts quietly**, at most twice in two minutes, before an error shows.
- **Remote keys:** digits type a channel number ("CH 12_", tunes after 1.5 seconds or OK), INFO shows what's on now and next with descriptions, and GUIDE opens the Guide. Some TVs keep the GUIDE key for themselves, so it may do nothing on your remote.
- **A banner says when a portal isn't answering**, on Home and Live TV.
- **Continue watching plays in one tap** on Home and On Demand; Details is in the long-press menu.
- **Multiview:** opened from the player, the playing channel gets a Tile with the sound; each Account's last layout, Tiles and sound come back next time; on TV, a Tile's bar has **Full screen**. On phones, Live TV has a Multiview button.
- **Mark an Episode or Season watched**: hold OK (or long-press) on an Episode, or use **Mark Season watched** under the list. A Series' synopsis now sits above its Episodes.
- **The Guide on TV opens with focus on what's on now**, in the grid.

## [1.33.1] - 2026-11-30

### Web viewer

- **What's on stays current.** The guide's "on now" and the channel list refresh on their own while the site stays open (every 5 and 10 minutes, and when you come back to the tab). Before, they loaded once, so after a programme or two Home's "On now" rows and banner, Live TV's cards and Multiview ran out of guide data until you reloaded the page.
- **A refused channel says why**, as the Android app already did: "Backup is at its limit of 3 streams" or "All 4 tuners are in use", instead of always "every tuner is in use". Multiview tiles show it too.
- **"Wait for a free tuner" really waits.** It tries again every 10 seconds for up to 3 minutes, with **Stop waiting**. Before, it was the same as Retry.
- **Recent channels belong to the signed-in Account** on this browser, as in the Android app; the first Account to sign in after the update keeps the old list. A channel joins them only after it has played for 5 seconds, so zapping past channels no longer pushes the ones you watched off the list.
- **Signing out after an hour of inactivity works again.** Watching alone was keeping the login alive (every chunk of video counted as activity), against the rule that only using the site does.
- Loading the guide no longer makes other viewers' live streams stall for a moment, and several viewers asking for it at once share one download.

### Android app (1.21.1)

- **What's on stays current.** Home, Live TV, the show tiles, the player and the Guide's On now filter no longer show a programme that has ended: the next one takes over. Home's "On now" rows and banner no longer empty on a TV left on Home, and Home and Live TV fetch the guide again at programme boundaries and the channel list every 10 minutes while they're showing. In the player, the info bar moves on when a programme ends, not one programme later.
- **A server that's down no longer signs you out.** If STB-Proxy can't be reached when the app starts (a power cut, a restart), a **Can't reach STB-Proxy** screen keeps trying on its own and signs in when the server is back. **Edit connection** opens sign-in with everything filled in, password included. Switching accounts while the server is down keeps you on the current one.
- **Error buttons work with a TV remote.** When a channel fails, its first button is selected, and Up/Down move between the buttons instead of changing channel (the remote's channel keys still change channel).
- **"Wait for a free tuner" really waits.** It tries again every 5 seconds for up to 3 minutes, with Cancel.
- **Clearer error messages.** The player and Multiview tiles say whether a channel is gone, was refused, didn't start, or uses a format this device can't play, instead of always blaming the network.
- **12-hour times** on devices set to 12-hour.

## [1.33.0] - 2026-11-30

### Adult downloads go to folders of their own

- **Adult titles no longer download into your Movies and TV Shows folders.** Before, an adult Movie or Series went into the same folder as everything else, and Plex added it to the ordinary library, where every Plex user who can see that library saw it.
- **Two new settings** in Settings → Recording: **Adult Movies folder** and **Adult TV Shows folder**. Adult downloads are saved there instead, and Plex is asked to scan that folder. Point a Plex library of its own at each and share it only with whom you choose. Their last folder names must differ from the other download folders' (say `adult-movies`), because that's how STB-Proxy finds the matching Plex library.
- **Left empty, adult titles can't be downloaded.** Their Download button doesn't show, and asking anyway is refused with "Adult titles can't be downloaded: there's no adult downloads folder". Both are empty to start with.
- A title counts as adult when the portal flags it, or when it's in a category the portal flags adult. That's the same rule that hides it from Accounts without **Adult On Demand**. Portals' flags aren't perfect, so a few ordinary titles may count as adult and the odd adult one may not.
- The On Demand page's Downloads section names the adult folders too.

### Multiview's channel picker looks like Live TV

- **Web:** picking a channel for a tile opens a sheet of show tiles (what's on, time left, what's next and the portal), with search, the portal filter, All / Favourites / Block faves and the Block or Genre chips, which list only the groups with channels from the chosen portal. The portal choice is the one Live TV uses, so picking a portal in either applies to both. On phones the sheet fills the screen.
- **Android app (1.21.0):** the same in the TV and phone apps, by D-pad or touch. On TV, focus starts on the tile's current channel. The picker also shows your Recent channels.

### Recent channels up front in the Android app (1.21.0)

- **OK while watching (TV):** the channel guide it opens now has a **Recent** row above the channel list. Up and Down move between them; holding OK on a recent channel removes it, and **✕ Clear** empties the row. Before, the recent strip disappeared whenever the guide was open.
- **Live TV:** a **Recent** row comes first, above Favourites, following the portal filter. A long press (hold OK on TV) removes a channel. The Recent chip still lists them all.

## [1.32.0] - 2026-11-30

### Remove one item from Recent channels or Continue watching

- **Web: Recent channels on Home.** Each channel has a ✕ in its corner. It shows on hover or keyboard focus, and always on touch screens. A right-click or a long press works too. The channel leaves the list straight away, with nothing to confirm: nothing is lost, and watching it again brings it back.
- **Android app (1.20.0): a long press removes one item.** On a TV remote, hold OK.
  - **Recent channels** leave at once, with a short "Removed … from Recent" message. This works on Home's Recent channels row, in Live TV's Recent list and in the player's recent strip. **✕ Clear** still clears them all.
  - **Continue watching** asks first, as before, because it loses your place. This works on Home's Continue watching row (new: it had no remove since the redesign), the TV On Demand Continue watching list and the phone On Demand strip.
  - **Focus on TV** moves to the next item after a removal, or the one before. Holding OK removes only the item you started on.
- Continue watching on the web already had its ✕, right-click and long press.

## [1.31.1] - 2026-11-30

### Fixed

- **A gentler guide on portals without a bulk guide.** When a portal's bulk guide comes back empty, STB-Proxy asks for each channel's guide one at a time. It now waits a quarter of a second between those requests instead of sending them all back to back, so a whole lineup's guide doesn't hit the portal as one burst. For 100 channels the guide takes about 25 seconds longer to refresh, which happens at most once an hour.

## [1.31.0] - 2026-11-30

### Live TV: laid out like On Demand, with show tiles

- **Live TV opens on a hero** for something on now (a favourite if one is airing), with **Watch live** and **Guide**. Below it is a row per Block (or Genre), with **Favourites** first. Choosing a chip, or **See all**, opens that group's grid with the **All / Favourites / Block faves** filter. On the web, search, the portal filter and Blocks/Genres sit in the sticky bar.
- **Channel cards are show tiles.** What's on now is drawn big on the channel's colour, like an On Demand poster with no art. The logo and number sit in the corner, a thin line shows the progress, and under the tile are the channel, the time left, what's next and the portal. This applies on Live TV, Home and the player's Channels strip.
- **No LIVE badge on channel cards.** Every card is live, so the badge said nothing. The hero and the player keep theirs.
- **Long titles scroll.** A channel, programme or On Demand title that doesn't fit slides across to show the rest while its card is hovered (web) or focused (web and TV), then back. Titles that fit don't move. This covers live tiles, posters, Continue watching and recent channels. On the web it's off when the device asks for reduced motion.
- **Android app 1.19.0** has the same changes. On TV the hero, search, filters and chips scroll with the rows rather than staying at the top, so the D-pad moves through them in order. Its filter row also gets the Blocks/Genres toggle, and the Recent chip stays. **Settings → Update** offers it.

## [1.30.0] - 2026-11-30

### Portals: a tag on everything, and a filter

- **Every channel and On Demand title shows the portal it comes from**, as a small tag with a coloured dot (the same colour for a portal everywhere). This covers the web app and the Android app (1.18.0): Live TV cards, Home, the Guide, the player and its Channels strip, Multiview, posters, Continue watching, a title's page and the On Demand player.
- **Live TV and On Demand have a portal filter** when there are two or more portals: **All portals**, or one portal. It's remembered per browser or device, separately for Live TV and On Demand. A portal that's gone falls back to all.
- **The chips follow the filter.** With a portal chosen, Live TV shows only the Blocks (or Genres) with channels from it, and On Demand only the categories with titles from it, with that portal's counts. Search, the shelves, Recently added and Continue watching keep to it too. Channel up/down in the player stays within that portal's channels.
- `GET /api/ondemand/categories` and `GET /api/ondemand/items` take `?portal=<portal id>`. It keeps the categories (and their counts) or the items to that portal, and combines with the other parameters. The categories' `portals` status list still lists every portal. An unknown or switched-off portal lists nothing.
- The Android app is now version 1.18.0, which **Settings → Update** offers.

## [1.29.0] - 2026-11-29

### Android app (1.17.0): a new look

The app gets the web app's redesign: a dark theme with a cyan accent, the Inter font, artwork-first cards, pill buttons and a white focus ring on TV.

- **Home is the start screen** on phones and TVs. A hero shows a programme on now with **Watch live** and **Guide**. Rows follow: Continue watching, favourites on now, recent channels, recently added On Demand titles and what's on in each Block (or Genre). Leaving On Demand goes back to Home.
- **Live TV** (formerly Channels) is a grid of live cards: what's on, its progress, minutes left and what's next. Two columns on phones. Block (or Genre) chips sit on top, on TV too, instead of the side rail.
- **The Guide is a timeline grid** (from `/api/guide/grid`): channels down the side, half-hour columns and a line at now. A programme opens its details with **Watch now**. Search is unchanged.
- **On Demand title pages** have a blurred poster backdrop, a large Play/Resume button, round icon buttons, season tabs and episode rows. The TV preview pane matches. Phone On Demand opens on shelves.
- **The player** shows a top bar with the channel while its controls are up. **Channels** (formerly Guide) opens a strip of live cards along the bottom to zap from; phone portrait keeps its bottom sheet.
- The phone bottom bar is Home, Live TV, Guide, On Demand and Settings; Multiview is still in the player. Status and navigation bar icons are always light.
- The app is now version 1.17.0, which **Settings → Update** offers to phones and TVs on 1.16.x.

## [1.28.0] - 2026-11-29

### Web app: a new look

The web app is redesigned along the lines of Plex, Netflix and Prime Video: a dark theme with a cyan accent, the Inter font (served by the app itself), artwork-first cards and pill buttons.

- **Home is the new start page.** A hero shows a programme on now (from a recent or favourite channel) with its progress and **Watch live**. Rows follow: Continue watching, favourites on now, recent channels, recently added On Demand titles, and what's on in each Block (or Genre). Each row has **See all**.
- **One navigation bar.** Home, Live TV, Guide, On Demand and Multiview sit along the top, with search and Settings on the right. The bar is see-through over a hero and frosted once the page scrolls. Phones get a bottom tab bar instead.
- **Live TV** shows every channel as a live card: what's on, how far in, minutes left and what's next. Block (or Genre) chips stay pinned at the top. There are All, Favourites and Block faves filters, and the search also matches what's on now.
- **The Guide is a timeline.** Channels run down the side and half-hour columns along the top. Each programme is a cell sized to its length, and a red line marks now. **Now** scrolls back to the current time. A cell opens the programme's details with **Watch now**, and a channel's logo plays it. Chips pick Favourites or a Block. Programme search and its options are unchanged, under the options button.
- **The player** shows its controls over the video and hides them after a few seconds. The top has the channel and where you're zapping. The bottom has the programme, its progress and minutes left, channel up and down, mute, **Channels** (a strip of live cards to zap from), Guide, Multiview and full screen. An **Up next** card shows what's on after this programme.
- **On Demand** opens with a featured new title. Category chips (with search) stay pinned, then come Continue watching, Recently added and each category's row. A category or search shows a poster grid with the sort options.
- **A title's page** has a blurred poster backdrop, a large Play/Resume button, season tabs and episode rows with their progress, Up next and download buttons.
- **Settings** is grouped into Account, Channels, On Demand, Apps and About. **Multiview** and its channel picker match the new look. Login shows the new brand mark.
- Times read without a leading zero (7:45 PM rather than 07:45 PM, depending on the browser's locale).

### Guide

- `GET /api/guide/grid?from=<epoch>&to=<epoch>[&channels=<portal:id>,…]` returns many channels' programmes in one time window (default: from the last half hour, 6 hours; at most 12). Each channel lists the programmes that overlap the window. Channels the account can't see, dead channels and channels with no programmes in the window are left out. The web app's BFF passes it through and caches it like the rest of the guide.

## [1.27.0] - 2026-11-29

### Watch history

- **Clear a title's watch history.** A Movie's or Series' page has a **Remove…** button whenever the title has any history. It offers **Remove from Continue watching** while the title is on that row, and **Clear watch history**. Clearing forgets a Movie's Resume point and Watched mark, or every Episode's progress and Watched mark plus the Series' Up next. The button is on the web title page, the Android phone title page and the Android TV preview pane.
- **Clear all watch history.** Settings has an **On Demand watch history** section with **Clear all watch history…**, which asks first. It clears the signed-in Account's history on every device, and Continue watching empties. This is on the web app and the Android app.

### Android app (1.16.0)

- **Remove from Continue watching on Android.** A long press on a phone Continue watching card offers Remove from Continue watching and Clear watch history. On TV, the Continue watching list's preview pane has the Remove… button.
- The app is now version 1.16.0, which **Settings → Update** offers to phones and TVs on 1.15.x.

### On Demand

- `DELETE /api/ondemand/history/<portal>/<id>` forgets this Account's Watch history of one Movie or Series, and `DELETE /api/ondemand/history` all of it. The web app's BFF passes both through.

## [1.26.0] - 2026-11-29

### Web app

- **Remove a title from Continue watching.** Each card has a ✕ in its corner: shown on hover or keyboard focus, and always on touch screens. A right-click or a long press works too. The card asks to confirm first. A Movie loses its Resume point but stays Watched if it was. A Series loses its Up next, and its Episodes keep their progress. Playing the title again brings it back.

### On Demand

- `DELETE /api/ondemand/continue/<portal>/<id>` takes a title off this Account's Continue watching. The web app's BFF passes it through.

## [1.25.1] - 2026-11-29

### On Demand

- **Movies and Episodes play on portals that list a file by its bare storage URL.** Those portals' video servers refuse a link without a fresh token, so every title failed with HTTP 403. STB-Proxy now asks for such a file by its id (`/media/file_<id>.mpg`), as the portal's own player does, and the portal answers with the link and its token. If the portal won't, the listed URL is tried as before.

## [1.25.0] - 2026-11-29

### Android app

- **Recent channels**: phones and TVs remember the last 5 live channels each Account watched on that device.
  - In the player, a strip along the bottom (shown with the other controls) has **↺ Previous** to flip back to the channel before, the last few channels to jump straight to, and **✕ Clear**. On TV, the remote's **LAST** button does Previous, and Left from the top buttons reaches the strip. Back is still Back.
  - On Channels, a **↺ Recent** chip next to the favourites lists them across every group, with **✕ Clear** beside it.
  - A channel you only zap past (under 5 seconds) doesn't push a real one out of the list.
- The app is now version 1.15.0, which **Settings → Update** offers to phones and TVs on 1.14.x.

## [1.24.1] - 2026-11-29

### Android app

- **Channels in the nav bar works again**: on a phone or TV, choosing Channels from Guide, Settings or On Demand did nothing, and only Back got you there. The nav bar kept the screen it was first drawn on as "where you are", so Channels always looked like the screen you were already on.
- The app is now version 1.14.1, which **Settings → Update** offers to phones and TVs on 1.14.0.

## [1.24.0] - 2026-11-29

### Server and Operator UI

- On Demand categories now say which portals their titles come from. Categories with the same name on two portals are still merged into one.

### Web viewer

- **Which portal a category comes from**: with more than one portal, each On Demand category shows the portals it comes from under its name, e.g. "Main · Backup".
- **Long category names**: in the category list a long name ends in "…", and hovering shows it whole. The open category's full name (and its portals) is shown above its titles.

### Android app

- **Which portal a category comes from**: with more than one portal, each On Demand category shows the portals it comes from under its name, on TV and phone. Each title already named its portal.
- **Long category names**: on TV, the focused category's name scrolls by when it's too long for the list, and the open category's full name is shown above its titles. On a phone, names take up to two lines in the list and three on the category's own screen.
- The app is now version 1.14.0, which **Settings → Update** offers to phones and TVs on 1.13.2.

## [1.23.1] - 2026-11-29

### Server and Operator UI

- **The weekly On Demand re-read is gentler on the portal**: the full re-read each week now asks for one page every 3 seconds instead of every second. On a big catalogue (about 7,000 pages) it takes about 6 hours, starting around 4 am, instead of 2, so the provider doesn't see a whole catalogue read as one burst. A new portal's first read and the 2-hourly refreshes keep their pace.

## [1.23.0] - 2026-11-29

### Server and Operator UI

- **Portals shows which portals are on**: each portal's tile has an On or Off badge, and a switched-off portal's tile is faded until you point at it. Before, the only sign was a small icon beside the name.

## [1.22.3] - 2026-11-29

### Server and Operator UI

- **Adult On Demand categories have their titles**: some portals leave the titles of their adult (censored) On Demand categories out of the "All" list STB-Proxy indexes, and only list them when a box opens the category itself. Those categories stayed empty, and empty categories are hidden, so even an Account with Adult On Demand on saw none. The On Demand crawl now also lists each adult category on its own. A portal that refuses one keeps the rest of its index, and the weekly re-crawl then removes nothing. Accounts with Adult On Demand off still see none of it.

## [1.22.2] - 2026-11-28

### Server and Operator UI

- **A refused stream says why**: when there's no room for another channel, STB-Proxy's refusal now says which limit was hit: the portal's ("Backup is at its limit of 3 streams", its MACs times Streams per MAC) or the Tuners ("All 4 tuners are in use"). Before, both looked the same, so a portal that was full looked like a tuner shortage.

### Android app

- A Multiview Tile or the player that can't get a channel shows STB-Proxy's reason, e.g. "Backup is at its limit of 3 streams.", instead of "All tuners busy (4/4 in use)". That count was only the grid's own channels, so it could say 4/4 while the server had a tuner free and the portal was the limit. With an older STB-Proxy the old message stays.
- **A frozen Multiview Tile restarts itself**: when a Tile shows no new picture for 10 seconds while it should be playing (its player stuck on the stream, or the stream stopped arriving), the app restarts it, the same as pressing Retry. A channel that freezes 3 times within 2 minutes stops being restarted and says "Keeps freezing", with Retry.
- The app is now version 1.13.2, the first that **Settings → Update** can bring to a phone or TV on 1.13.1.

## [1.22.1] - 2026-11-28

The same code as 1.22.0, released under this number by mistake.

## [1.22.0] - 2026-11-28

### Server and Operator UI

- **Tuners works itself out**: leave **Tuners** (Settings → HDHomeRun) empty and STB-Proxy uses what your switched-on portals allow between them, each portal's MACs times its Streams per MAC, so adding, removing or switching a portal on or off updates it. Before, Tuners was a single number you had to keep in step by hand, and a stale one refused streams a new portal had room for. A number in the field now caps that total instead, for when this machine or your internet connection is the limit. A portal with unlimited Streams per MAC counts as 4 per MAC unless you set a cap. Plex, Jellyfin, Multiview and the Android app are told the same number. Existing settings keep their number, so nothing changes until you empty the field.

## [1.21.4] - 2026-11-28

### Server and Operator UI

- **Duplicate asks what the copy is for**: Duplicate (in Edit Portal) is now a menu. **Same provider, new address** copies everything as before, plus the portal's block favourites. **New subscription** copies only the connection settings (address, MACs, device lock, streams per MAC, proxy, logo source) and starts with no channel settings. Channel settings (enabled, dead and favourite channels, blocks, custom names, numbers, genres, EPG IDs, logos and fallbacks) use the portal's own channel IDs, which mean different channels at another provider, so a copy for a new subscription used to make random channels public and hide others as dead.

## [1.21.3] - 2026-11-28

### Server and Operator UI

- **Adding a portal follows its redirects**: some providers forward an old address to the portal's new home, which loses the login request on the way, so Add Portal couldn't log in at any of the addresses it tried. STB-Proxy now follows the address you type to where it leads and looks for the API there first (then where you typed it), and says which address it found.
- An address that starts with something other than `http://` or `https://` (say `hhttp://`) is now pointed out straight away, instead of failing at every address tried.

## [1.21.2] - 2026-11-27

### Android app

- **Download Season shows that it worked**: the Season's button kept saying "Download Season N" after you pressed it, so it looked as if nothing was queued (the Episodes were). Once every Episode of the Season is asked for, it now says "Season queued (2 of 5 downloaded)", then "Season downloaded", and can't be pressed again; it offers the download again if one failed.
- The app is now version 1.13.1, the first that **Settings → Update** can bring to a phone or TV on 1.13.0.

## [1.21.1] - 2026-11-27

### Server and Operator UI

- **Plex sees On Demand downloads at once**: when a download finishes and Plex is set up (Settings → Plex), STB-Proxy asks Plex to scan just the folder it landed in. Plex can't notice new files on a network share by itself, so before this they only showed up at its next scheduled scan. Plex sees the files under its own paths, so STB-Proxy matches the downloads folder's name (`movies`, `tv`) to a Plex library's folder; when none matches clearly, it scans every Movies or TV Shows library instead. A failed scan is only logged.

## [1.21.0] - 2026-11-27

### Server and Operator UI

- **On Demand downloads**: an Account with the new **Downloads** switch on (Accounts page, off by default) can have STB-Proxy save a Movie, an Episode or a whole Season as an MP4 in the new **On Demand Movies folder** and **On Demand TV Shows folder** settings (Settings → Recording), named the way Plex and Jellyfin expect, so they can be Plex's own library folders. Either can stay empty to turn that kind off. Downloads wait in a queue and run one at a time per portal, only once nobody has watched from that portal for 3 minutes. Anyone who starts watching (live, a preview, a recording or On Demand) pauses the download straight away, and it goes on later from where it stopped. A running download shows on the Streams page, where you can pause it. The On Demand page lists every download with Cancel, Retry and Delete. The list is kept in `downloads.json` beside `config.json`.
- **Companion app updates**: STB-Proxy offers the newest `STB-Proxy-Companion-<version>.apk` from a `companion` folder beside `config.json`, at `/companion.apk` and `/api/companion` (its version). Before, the APK had to be dropped into `static/`, which the Docker image doesn't keep.

### Web viewer

- A **Download** button on a Movie, **Download this Season** and a per-Episode download on a Series, with each item's status (Queued, Paused at 42%, Downloading, Downloaded, Failed). You can cancel your own downloads before they finish.
- The **Download the Android app** link now gets the newest APK from STB-Proxy's `companion` folder.

### Android app

- The same **Download** buttons and statuses on phone and TV.
- **Update** in Settings: the app checks the server for a newer version, downloads it and opens Android's installer. The first time, Android asks you to allow installs from the app.
- The app is now version 1.13.0. Install this one by hand; later versions can come through **Update**.

## [1.20.3] - 2026-10-30

### Web viewer

- **A Docker image for the web viewer**: `web/Dockerfile` builds the SPA and the BFF into one image (`docker build web/`). The session database and the HLS segments live in `/data`, and `PROXY_URL` defaults to `http://stb-proxy:8001`, the proxy's name in a compose project next to it. Nothing changes for the proxy itself.

## [1.20.2] - 2026-10-26

### Android app

- **Back leaves an On Demand title on TV**: Back while watching now leaves the player (with the controls showing, the first Back hides them). Before, Back only brought the controls up and hid them again, so you couldn't get out unless you paused first.
- **Leaving the app frees the stream**: pressing Home (or switching apps) while watching now stops the stream at once, so another device can use the slot or tuner straight away instead of waiting about 2 minutes. On Demand saves your place and shows **Resume from** when you come back; a live channel starts again by itself.
- The app is now version 1.12.2.

## [1.20.1] - 2026-10-26

### Android app

- **Guide in the TV player**: press **OK** while watching to open the channel guide (once the buttons have faded; while they show, OK presses the highlighted one). The guide opens on the channel you're watching, the D-pad walks the list with a visible highlight, **OK** switches channel and **Back** closes it. Before, the player's buttons faded after 4 seconds and the next key press only brought them back, so getting to **Guide** with the remote rarely worked, and inside the guide the selected row was hard to see.
- The app is now version 1.12.1.

## [1.20.0] - 2026-10-23

### Server and Operator UI

- **On Demand catalogue**: once an Account has On Demand switched on, STB-Proxy reads every enabled portal's Movies and Series into a local index beside `config.json` (`ondemand.sqlite`). The first read of a large portal takes a while; after that each portal is checked for new titles every 2 hours and read in full once a week. A portal that fails keeps its last good catalogue and is retried after 5 minutes. Adding or switching on a portal starts reading it straight away. Deleting a portal removes its titles; a switched-off portal keeps them, hidden.
- **On Demand page**: a new **On Demand** page (nav **Programme**) shows each portal's catalogue status and title counts, and lists the categories merged across portals, with an **Adult** badge and a **Hide** toggle. A hidden category disappears for every viewer, in browsing, search and playback. Adult categories stay hidden from an Account unless its **Adult** switch is on.
- **Playing On Demand**: a Movie or Episode plays as its own **On Demand session**, passed through STB-Proxy so the portal's address never reaches a viewer. A session uses one of its portal's Streams Per MAC slots but no Tuner, so it competes with live TV on that portal: when the slot is taken, live viewers and On Demand viewers get "All tuners are busy" rather than knocking each other off. A session ends when the viewer leaves, after 2 minutes with nothing playing, when the operator stops it, or when the portal stops sending it. Set Streams Per MAC to the portal's real limit.
- **Streams page**: On Demand sessions are listed with an **on demand** badge, the title and the Account, and **Stop** ends them.
- **Resume, Watched and Up next**: STB-Proxy keeps each Account's Resume points (from a minute in), Watched marks (at 90%, or by hand) and each Series' Up next Episode in `ondemand-progress.sqlite`, so they follow the viewer between the web viewer and the app. Deleting an Account or a portal removes its rows.
- **Viewer API**: `/api/ondemand/*` now answers categories, browse and search, title detail, posters, Seasons and Episodes, Continue watching, progress and playback, for Accounts with On Demand on.

### Web viewer

- **On Demand**: an **On Demand** button in the Channels bar, for Accounts that have it, opens the catalogue: **Continue watching**, **Recently added** and a shelf per category, a category grid with sorting, and search across every portal.
- **Title pages**: a Movie's page has **Play**, **Resume from** with **Start over**, and **Mark watched**. A Series has its Up next button, Season chips and an Episode list showing what's watched and how far in.
- **Player**: play, 10-second skips, a seek bar, mute, **Aspect** and full screen, with keyboard shortcuts and TV remote seeking that speeds up while held. At the end of an Episode the next one starts after a 15-second countdown, with **Still watching?** after three in a row. A long pause restarts the stream where it was, without asking. If the stream is taken by another device, stopped from the Streams page or interrupted, the player says so and offers **Resume**.
- If On Demand is switched off for the login, the button disappears and the viewer returns to Channels with a notice.

### Android app

- **On Demand**: an **On Demand** entry between Guide and Multiview, for Accounts that have it. On Android TV it's a categories pane, a title list with search and sorting, and a preview pane with the title's detail. On phones it's Continue watching and the categories, then a category's titles, then the title.
- **Title detail and Series**: **Play**, **Resume from** with **Start over**, **Play again** and **Mark watched**; Series get Up next, Season chips and the Episode list with progress.
- **Player**: seeking (accelerating on a held D-pad), the next-Episode countdown and **Still watching?**, a silent restart after a long pause, and the **Resume** overlay when the stream is taken by another device, stopped or interrupted. Progress is saved as you watch, so Resume picks up on the web too.
- If On Demand is switched off for the login, its entry disappears and the app returns to Channels with a notice, including in the middle of playback.
- The app is now version 1.12.0.

## [1.19.0] - 2026-10-23

### Accounts

- **On Demand switches**: each Account on the Accounts page has an **On Demand** switch and an **Adult** switch beside it, both off by default. Adult can only be switched on while On Demand is on. This is the first step towards browsing and playing the portals' Movies and Series in the web viewer and the Android app; the catalogue itself arrives in later versions.
- **The lineup tells the apps**: `/api/lineup` now carries `"onDemand": true|false`, so the web viewer and the Android app can show an On Demand entry only to Accounts that have it.
- **A new viewer door, `/api/ondemand/*`**: only an Account with On Demand switched on gets in. Everyone else, including the operator login that Plex and Jellyfin use, gets 404, so On Demand never reaches Plex or Jellyfin. For now it only answers `/api/ondemand/categories`, with an empty list.

## [1.18.4] - 2026-10-22

### Web viewer

- **The player's channel list scrolls on TV**: on TV browsers the right-hand pane (On now, Up next, channel up/down) now scrolls the page, with the video pinned on the left, like the channel grid in 1.18.1.
- **Deploys reach TV browsers**: the page is now served with `Cache-Control: no-cache`, so browsers (notably Downloader's on Fire TV) check for a new version on every load instead of running an old build. The scripts and styles keep their versioned names and caching.

## [1.18.3] - 2026-10-22

### Web viewer

- **Full screen in Downloader (and other TV apps' built-in browsers)**: full screen now grows the player to fill the browser instead of asking for real full screen. Fire TV draws video on a hardware layer positioned by the app's browser view, so once the page was handed to a separate full-screen view the picture stayed at its old size. The remote's Back button leaves full screen (and stays on the channel you zapped to), instead of leaving the page. Silk and desktop browsers keep real full screen.

## [1.18.2] - 2026-10-22

### Web viewer

- **Full screen on Fire TV, take two**: the player now filled the screen, but Fire TV kept drawing the picture at its old size and place (it snapped to full size only for a moment when leaving full screen). Fire TV draws video on a hardware layer that doesn't follow page layout changes, so the player now briefly hides and re-shows the video whenever its size changes (full screen on/off, window resize), which makes the browser redraw the picture at the new size. Playback continues.
- `?debug=1` on the player now also shows the window size, the video's on-page size and the full-screen state, to diagnose TV browsers.

## [1.18.1] - 2026-10-22

### Web viewer

- **Full screen fills the TV**: on Fire TV (Silk, or the Downloader app's browser) and on desktop, full screen now grows the player to cover the whole screen and fullscreens the page. Before, TV browsers hid everything around the video but left the picture at its old size. Phones still fullscreen the video itself. Back or Esc leaves full screen, and the ⤢ button stays on screen.
- **Download the app from Downloader**: the **Download the Android app (APK)** link no longer uses the `download` attribute, which Downloader's built-in browser silently ignores. It's now a plain link; the server already sends the APK as an attachment, so every browser still downloads it.
- **Channel list scrolls on TV**: on TV browsers the channel grid now scrolls the page itself (the group list stays pinned on the left), because Silk's cursor and a WebView's D-pad don't scroll a box inside the page.

## [1.18.0] - 2026-10-22

### Android app

- **One navigation everywhere**: Channels, Guide, Multiview and Settings are always one step away. On Android TV a slim icon rail sits on the left and widens to show labels when you press Left into it; on phones it's a bottom navigation bar. Settings is no longer reachable only from some screens, and the per-screen button rows are gone.
- **Consistent screens**: every screen shares the same header (title, account, its own action such as Refresh), spacing and focus ring. Settings is regrouped into cards (Proxy, Channel grouping, Accounts, Sign out).
- **Search works with a remote**: on Android TV the search box (Channels and Guide) is now reachable with the D-pad. Press OK to type; the keyboard's Search key takes you to the results, and Up/Down or Back leave the box.
- **Text fields no longer trap the remote**: moving over a text field in Settings or Login on TV no longer pops the keyboard and captures the D-pad; press OK to edit.
- **Back returns where you were**: coming back from the player puts focus on the channel you were watching, Back from Multiview returns to the screen that opened it, and Back from any top-level screen goes to Channels, then exits.
- **Guide opens on a group**: the Guide now starts on the first Block/Genre instead of an empty list.
- **Aspect per channel**: the player has an **Aspect** button (Auto / 16:9 / 4:3 / Zoom), remembered per channel, for channels whose stream reports the wrong picture shape (typically SD channels that don't flag widescreen). Auto now sizes the picture with media3's own presentation state (non-square SD pixels included) and hides the previous channel's last frame until the new one is drawn.
- **Portrait player clears the status bar**: on phones the picture and its buttons sit below the clock/status icons and the camera cutout instead of underneath them.
- **Swipe hint**: swiping up or down on the video (player and Multiview on phones) shows which way you're going and the channel it lands on, then confirms the switch.

## [1.17.0] - 2026-10-18

### Web viewer

- **Download the app from the login page**: the sign-in screen now has a **Download the Android app (APK)** link, so the companion app can be grabbed before logging in. The BFF's `/companion.apk` is served without a session for this (the app still needs an account to use).

## [1.16.0] - 2026-10-18

### Guide — Android app & web viewer

- **Guide screen**: both viewers gain a **Guide** for browsing the schedule. Channels are grouped the way you group them (**Blocks** or **Genres**), with a **programme search** (words / prefix / contains / exact / regex), an **On now** filter and a channel-name sub-filter. Expanding a channel shows its next-24-hour timeline, with progress on the programme airing now; tapping a programme plays its channel.
- **Scoped to your account**: the Guide comes from new account-scoped endpoints (`GET /api/guide/search`, `GET /api/guide/channel`) that reuse the operator's guide engine but hide dead channels and hidden ("STB-Proxy only") Blocks. The web viewer reaches them through its BFF, which caches a channel's timeline per account.
- **Channel up/down follows where you launched**: a channel opened from search walks the result set; from **On now**, that list; from the picker, its Block or Genre. The scope's label shows in the player.
- **Channel up/down by gesture**: the web player takes **PageUp**/**PageDown** and a vertical swipe on the video; the Android phone player takes a vertical swipe (Android TV keeps the D-pad). In **Multiview**, **ChannelUp**/**ChannelDown** (TV) and a phone swipe step the focused/audio tile through the whole lineup.

## [1.15.0] - 2026-10-18

### Web viewer

- **Companion app download**: the web viewer's Settings has a **Download the Android app (APK)** link. The BFF streams the APK STB-Proxy already serves from its static folder, so the browser (which can't reach STB-Proxy directly) can sideload it. Login is required, same as the rest of the viewer.

## [1.14.0] - 2026-10-18

### Playlist Editor

- **Filter by portal**: a **Portal** dropdown beside the genre and block filters narrows the editor to one portal's channels, with each portal's name and channel count. Like the other filters it's remembered between visits and kept in saved filters.

## [1.13.0] - 2026-10-18

### Blocks

- **Remove a block**: a trash button on each row of the Blocks page takes every channel out of the block. Since a block only exists while it holds channels, this removes it — its entry is also dropped from the operator's order, the **hidden** and **default** sets, its block favourites and any accounts assigned it, and Plex/Jellyfin are re-synced if the lineup changed. Handy after switching servers, when the old channel numbers no longer exist.

## [1.12.0] - 2026-10-18

### Android app & web viewer

- **Channel grouping**: a per-device **Channel grouping** switch in each viewer's Settings lets the picker arrange channels by the portal's **Genres** instead of **Blocks**.
- **Blocks still scope the lineup**: whichever grouping is chosen, a channel only present in an off or hidden Block never appears. When an account has no Blocks at all, the picker falls back to Genres automatically so nothing lands in a lone "Other" bucket.
- Genres are merged across portals by name; channels the portal gives no genre for group under **Other**. The player's channel up/down (and Multiview's picker) follow the active group.

## [1.11.0] - 2026-10-18

### Added

- **Portals**: a **Duplicate** button on a portal's edit dialog copies it — same URL, MACs, proxy, logos and channel edits — under "Name (copy)", **switched off** so nothing starts using it until you turn it on.

## [1.10.1] - 2026-10-18

### Fixed

- **Portals**: the Add/Edit modal scrolls again, so the **Add** and **Save** buttons are reachable when the device-lock fields make the form taller than the screen.
- **Portals**: adding or saving now shows a spinner and "Testing portal…" while it logs in over the network, instead of appearing to do nothing, and portal lookups time out after 15 seconds instead of hanging.

## [1.10.0] - 2026-10-13

### Changed

- **Operator UI modernisation**: the whole Operator UI is restyled on a vendored front-end stack — **Bootstrap 5.3.8**, **Bootstrap Icons 1.13.2**, **jQuery 3.7.1** and **DataTables 2.3.8 + Buttons** (no CDN) — behind a single **token theme** (`static/theme.css`) and a **shared shell** (grouped top bar, skip link, bottom-right toasts, hamburger sheet).
- **Canonical components**: token cards, tables, forms and switches, buttons (including labelled icon buttons), tabs, modals, notices, badges and empty states, plus the shared card grid, composed across every page.
- **Page restyle**: Dashboard, Streams, Recordings, Multiview, Playlist Editor, Guide, Blocks, Portals, Accounts, Settings and Changelog are rebuilt from those components.
- **Light mode**: a `data-bs-theme` switch with a sun/moon toggle and a no-FOUC inline script, alongside the default dark theme.

## [1.9.0] - 2026-10-13

### Web viewer

- A new **web viewer client** (`web/`), a browser app that mirrors the Android companion: log in as an Account, browse channels grouped by Block, play one channel with now/next EPG, or watch a Multiview — for desktop and phone equally.
- **BFF + SPA**: a small **FastAPI** server (`web/bff/`) holds Account credentials server-side, proxies the int-only STB-Proxy's `/api/lineup`, `/xmltv` (as now/next `/api/epg`) and live `/play` (as `/stream/…`), and serves a **Svelte 5 + Vite + TypeScript** SPA (`web/app/`). The proxy stays off the internet; no CORS.
- **Auth**: login form → server-side sessions (opaque token, Fernet-encrypted credentials, `__Host-session` HttpOnly cookie), idle 60 min + absolute 12 h, ~15 min credential re-validation, per-username login backoff, CSRF and security headers.
- Hosted on LXC 119 `stb-proxy-web` behind Caddy at `watch.home.gregfroese.com`; `web/deploy.sh` builds and restarts the systemd unit.

### Active streams page

- A new **Streams** page (nav **Streams**) lists every active stream: **who is watching** (the Account username, or the client IP for anonymous players), the client IP, the kind of viewer (client / recording / preview), the portal, MAC, channel and duration. Each stream has a **Stop** button that ends it and frees its tuner.
- `/streaming` now includes the resolved `account` for each stream, so the Dashboard and the Streams page can name the viewer behind a shared connection (e.g. the web viewer's BFF).

## [1.8.0] - 2026-10-12

### Android app

- A custom **launcher icon** and **TV banner** (a screen with a play triangle), replacing the placeholder.
- The APK is now named **`STB-Proxy-Companion-<version>.apk`** (`./gradlew assembleCompanion`).
- Docs: the README describes the app as the **companion app** for STB-Proxy.

## [1.7.1] - 2026-10-12

### Android app

- **Fix**: the picker's title no longer wraps on a narrow phone — the title sits on its own line, with **Refresh / Multiview / Settings** below it.
- Docs: the README now covers viewer accounts and the Android app, with phone and Android TV screenshots.

## [1.7.0] - 2026-10-12

### Block ordering

- **Order your blocks**: the Blocks page has **up/down** buttons to arrange them, saved as a top-level `block order` in `config.json`. The order is used everywhere — the Blocks page, the Accounts and Default-blocks pickers, and the Android app's block rail (via `/api/lineup`).

## [1.6.2] - 2026-10-12

### Accounts

- The **Accounts** page now marks blocks that are **switched off** (`Canada — off`) alongside STB-Proxy-only ones. A block must be **on** (Blocks page) to contribute channels, even to an account it's assigned to — this makes it obvious why assigning an off block changes nothing.

## [1.6.1] - 2026-10-12

### Android app

- **Refresh the lineup**: a **Refresh** button on the picker (phone and TV). The lineup also reloads on launch and when you switch accounts.
- **Fix**: on TV, the Multiview top bar (Back / **Grid** layout / Refresh) is reachable again — press **Up** from the top row of Tiles, then Left/Right to pick an item and Enter to activate it.

## [1.6.0] - 2026-10-12

### Favourites in the app

- **`/api/lineup`** now carries each channel's **`favourite`** flag and its **`blockFavourites`** list, and sorts favourites first (overall favourites, then block favourites, then the rest by number and name).
- The Android picker has **All / ★ Favourites / ★ Block faves** filter chips, and favourites sort to the top of the list.

### Android TV Multiview

- The **D-pad drives Multiview directly**: Left/Right/Up/Down move between Tiles, and selecting a Tile opens a **screen-level action bar** (Pick / Swap / Audio / Remove / Close) navigated with Left/Right and Enter — so you can set a Tile's **audio source** or **change its channel**.
- TV buttons now show a bright focus ring when selected.

## [1.5.1] - 2026-10-12

### Android app

- **TV single view is full-screen**: the guide starts hidden (the video fills the screen); a **Guide** button overlays it, the remote's **Back** closes it, and a second **Back** leaves the player.
- **TV Multiview gets a layout chooser**: a **Grid** button cycles **1×1 / 2×1 / 1×2 / 2×2**. The first Tile is focused so the remote can navigate the grid, and selecting an empty Tile opens the channel picker.
- **Fix**: Settings and the Accounts list were dark text on the dark background; the theme now sets a proper content colour, so everything is readable.
- **Switching accounts reloads the channel lineup** — the picker no longer keeps the previous account's channels.

## [1.5.0] - 2026-10-12

### Accounts

- **STB-Proxy-only blocks can be assigned to accounts.** A hidden block is still kept out of anonymous and operator requests, the public API, Plex and Jellyfin — but you can now assign it to an **Account**, and that account sees its channels on every feed (`/playlist`, `/xmltv`, `/lineup.json`, `/lineup.post` and `/api/lineup`). Hidden blocks are marked in the Accounts block picker; the anonymous **Default blocks** picker still excludes them.

## [1.4.1] - 2026-10-12

### Android app

- **Fix: the screen no longer sleeps while watching.** Keep-screen-on is now a reference-counted window flag, so moving between the player and Multiview (or between Tiles) no longer drops it.

## [1.4.0] - 2026-10-12

### Android app

- **Channel pickers are a list now**: each channel is one row — logo, full-width name (so long names show), channel number, a now/next teaser and its Block tags — in the picker and in the Multiview **Pick channel** overlay, instead of grid boxes.
- **Fixes**: the Multiview full-screen button no longer wraps vertically in portrait, and the player/Multiview buttons are kept to a single line.

## [1.3.0] - 2026-10-12

### Android app

- **Controls that get out of the way**: the on-screen controls fade after a few seconds and return on a tap or a remote key, in the single player and in Multiview.
- **Video keeps its shape**: streams are letterboxed to their real aspect ratio instead of being stretched — in the player and in every Multiview Tile. Multiview in portrait now stacks two Tiles rather than stretching one to fill the screen.
- **Full-screen Multiview** on phones, with the same full-screen toggle as the player.
- **A dismissible guide**: the full-screen now/next panel has a ✕ Close button and can be swiped off to the right.
- **The screen stays awake** while a video is playing.
- **Multiview playback fixes**: Tiles no longer take audio focus from each other (which could freeze the silent Tile), and each Tile uses a texture surface for reliability.

## [1.2.0] - 2026-10-12

### Android app

- **Full-screen playback**: the player fills the screen in landscape, hiding the system bars, and a **Full screen** button does the same in any orientation. While full-screen, a **Guide** button shows or hides the now/next sidebar as an overlay.
- **Multiview is easier to reach**: a labelled **Multiview** button on the channel picker and in the player, next to a clearer **Settings** button.
- The app's **version** is shown on the Login and Settings screens.
- Screens keep clear of the system bars (status and navigation).

## [1.1.0] - 2026-10-12

### Viewer accounts

- **Accounts**: viewer logins (username and password) for the feed endpoints, each mapped to a set of **Blocks**. A request authenticating as an account gets its public channels plus the channels of its assigned, switched-on blocks. Hidden (STB-Proxy only) blocks stay invisible to accounts. Passwords are stored only as salted PBKDF2-SHA256 hashes.
- A new **Accounts** page to create, edit, reset the password of, enable or delete accounts, and to assign their blocks. Renaming or emptying a block keeps every account's assignment in step.
- The operator login and the API token are unchanged; accounts are viewer-only, over HTTP Basic, so Plex, Jellyfin and any M3U/HDHomeRun player are scoped per account for free.

### Account-scoped feeds and API

- `/playlist`, `/xmltv`, `/lineup.json` and `/lineup.post` are scoped to the account presented in the request. Operator and unauthenticated requests behave exactly as before.
- **`GET /api/lineup`**: one flat, enveloped JSON endpoint for clients — `account`, `blocks`, `channels` (each with portal, name, number, logo, genre, XMLTV id, its blocks and a relative play URL) and `failedPortals`. It uses the same account credentials as the feeds.
- **Default blocks**: an optional, default-off setting on the Blocks page that scopes requests with no account the same way an account's blocks do. It is not a filter, so individually enabled public channels stay visible.

### Android app — "STB Proxy"

- A single app for **phone and Android TV** (launcher entry only), sideloaded as a self-signed release APK. Log in as an account over HTTP Basic; several accounts can share one proxy address.
- **Channel picker** grouped by block: a block rail (TV) or chip strip (phone) beside a grid of channel tiles with logo, number, name and block tags, and a search across every block.
- **Player** with a persistent now/next sidebar (TV) or bottom sheet (phone), channel up/down through the block a channel was launched from, and clear states for all-tuners-busy, an unreachable stream and a redirect.
- **Multiview**: several channels at once — 2 × 2 on TV, 1 × 2 on phone landscape, a single full-bleed tile in portrait — with per-tile pick, swap, audio and remove, and tuner budgeting.

## [1.0.0] - 2026-10-09

### Channel blocks

- **Blocks**: group channels and switch the whole group on or off. A channel is in your lineup when it's enabled on its own or in a block that's on, and it isn't dead. One rule drives the playlist, XMLTV, HDHomeRun lineup and Plex sync. [#1](https://github.com/gregfroese/STB-Proxy/pull/1)
- A **Blocks** page, with the channels and dead count of each block, and a **Favourites** tab. [#1](https://github.com/gregfroese/STB-Proxy/pull/1), [#2](https://github.com/gregfroese/STB-Proxy/pull/2)
- A channel can be in several blocks. Add many channels to a block, or take them out, in one go from the Playlist Editor. Dead counts stay live. [#15](https://github.com/gregfroese/STB-Proxy/pull/15)
- **Rename** a block; its channels, state, saved filters and favourites move with it. [#23](https://github.com/gregfroese/STB-Proxy/pull/23)
- **STB-Proxy only** blocks: hidden from the API, and when on, their channels stay out of Plex and Jellyfin but still play in STB-Proxy. [#23](https://github.com/gregfroese/STB-Proxy/pull/23), [#29](https://github.com/gregfroese/STB-Proxy/pull/29)
- **Block favourites**: favourites within a block, apart from the overall ones. They come first in the block's list, with a **Favourites only** switch, and channel up / down follows them. [#28](https://github.com/gregfroese/STB-Proxy/pull/28)

### Dead channels and favourites

- **Mark dead** a channel that doesn't play, from the preview or from any list without playing it. Dead channels are left out of everything sent to players. [#1](https://github.com/gregfroese/STB-Proxy/pull/1), [#6](https://github.com/gregfroese/STB-Proxy/pull/6)
- **Favourites**, starred from any list or the player. [#2](https://github.com/gregfroese/STB-Proxy/pull/2)

### Playing channels

- A **preview player** docked in the corner, so pages stay usable while a channel plays. [#4](https://github.com/gregfroese/STB-Proxy/pull/4)
- **Channel up / down** (Page Up / Page Down) through the list a channel was played from. [#6](https://github.com/gregfroese/STB-Proxy/pull/6)
- **Full screen** with the controls as an overlay, and previews that start in about half a second. [#7](https://github.com/gregfroese/STB-Proxy/pull/7)
- **Now and next** in the player, and any channel's schedule from every list. [#12](https://github.com/gregfroese/STB-Proxy/pull/12)
- Previews work through a reverse proxy, and browsers behind one proxy are told apart. [#13](https://github.com/gregfroese/STB-Proxy/pull/13)
- **Multiview**: several channels at once, in layouts of 1, 2, 2 × 2 and 3 × 3, or one big tile with three small ones. The divider can be dragged, and one tile plays sound. [#24](https://github.com/gregfroese/STB-Proxy/pull/24)
- Multiview's channel picker has **Search**, **Favourites** and **Blocks** tabs. The make-big button switches back to the view you had. [#25](https://github.com/gregfroese/STB-Proxy/pull/25)

### Recording

- **Record now** from a Multiview tile or the preview player: until stopped, until the programme on now ends, or for 30 minutes to 2 hours. Recordings are saved as MP4 files that Plex and Jellyfin can use as a library. [#26](https://github.com/gregfroese/STB-Proxy/pull/26)
- A **Recordings** page: what's recording now, and what's recorded, which you can play in the browser, download or delete. [#26](https://github.com/gregfroese/STB-Proxy/pull/26)
- Recordings survive dropped streams and restarts, and keep room on the disk for their MP4. [#26](https://github.com/gregfroese/STB-Proxy/pull/26)
- **Watch a recording from the start**, or the channel **live**, while it records. Channels being recorded get a **REC** badge. [#27](https://github.com/gregfroese/STB-Proxy/pull/27)

### Guide

- A searchable **Guide** of every channel's programmes, with filters for on now, your lineup, favourites and dead channels. [#3](https://github.com/gregfroese/STB-Proxy/pull/3)
- A search language for the guide and the Playlist Editor's filter bar: whole words, word starts with, contains, exact name or regex, with "or", "leave out" and phrases. Filters can be saved by name. [#16](https://github.com/gregfroese/STB-Proxy/pull/16)

### Channel logos

- Logos matched by name from the [iptv-org](https://github.com/iptv-org/database) database, or set your own. [#14](https://github.com/gregfroese/STB-Proxy/pull/14)
- Choose each portal's logo source, and refresh logos on demand. [#21](https://github.com/gregfroese/STB-Proxy/pull/21)

### Plex and Jellyfin

- **Plex DVR sync**: lineup changes map the channels in Plex and reload its guide. [#1](https://github.com/gregfroese/STB-Proxy/pull/1)
- Syncs run one at a time and are retried when Plex can't be reached. [#17](https://github.com/gregfroese/STB-Proxy/pull/17)
- **Jellyfin**: set up its Live TV from STB-Proxy, and keep it in step with every lineup change. [#18](https://github.com/gregfroese/STB-Proxy/pull/18)
- Large lineups fit into Plex's channel map, and Jellyfin's tuner has no stream limit of its own. [#19](https://github.com/gregfroese/STB-Proxy/pull/19)

### Tuners and portal connections

- **One portal connection per channel**, shared by every player and browser preview watching it. [#20](https://github.com/gregfroese/STB-Proxy/pull/20), [#22](https://github.com/gregfroese/STB-Proxy/pull/22)
- **One tuner pool**, capped by the Tuners setting. A new channel stops a preview to make room for Plex or a recording, and players never stop each other. [#24](https://github.com/gregfroese/STB-Proxy/pull/24)

### Portals and accounts

- **Device lock** settings (model, serial, device IDs, signature) in the portal form. The portal's API address is found from whatever address you type. [#9](https://github.com/gregfroese/STB-Proxy/pull/9), [#10](https://github.com/gregfroese/STB-Proxy/pull/10)
- **Account activity** on the Dashboard: whether another app or box is using each MAC. [#15](https://github.com/gregfroese/STB-Proxy/pull/15)

### Integrations

- A JSON **API** for Home Assistant and others: status, and blocks you can switch on or off. Calls need an API token from Settings. [#17](https://github.com/gregfroese/STB-Proxy/pull/17)

### Reliability and setup

- The config can't be lost in a crash, memory use is lower, and channel switching is faster and more reliable. [#5](https://github.com/gregfroese/STB-Proxy/pull/5)
- A working Docker image and a Docker Compose quick start. The container stops promptly. [#8](https://github.com/gregfroese/STB-Proxy/pull/8), [#10](https://github.com/gregfroese/STB-Proxy/pull/10), [#11](https://github.com/gregfroese/STB-Proxy/pull/11)
- A version number in the menu (linking to this changelog), on the Settings page, in the API's status and in the log.
