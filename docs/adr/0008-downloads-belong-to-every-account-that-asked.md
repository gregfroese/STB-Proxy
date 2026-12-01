# Downloads belong to every Account that asked for them

There is still one **Download** per item ([ADR 0007](0007-on-demand-downloads.md)): asking for an item that's already queued, running or downloaded gives that download, not a second file. What changes is whose it is. A download record keeps `accounts`, every **Account** that asked for it, in the order they asked (and `askedAt`, when each did). `account` stays as the first of them, for the operator's On Demand page. Records saved before this get `accounts = [account]` when `downloads.json` is read.

What a viewer sees follows from that:
- `GET /api/ondemand/downloads` lists only the downloads whose `accounts` include the viewer (and that it may still see, as before). Nothing in an item says who else asked, or when: `createdAt` is when this viewer asked. `mine` is always true, for older apps.
- A queued item says why it waits (`waiting`): someone is watching on its portal, it's waiting its turn, it broke off and is tried again at a set time, or there's no downloads folder for it. Never who is watching or what, or whose download goes first.
- The download on a title page or an Episode row (`download`) is there only for an Account that asked for it. To anyone else the title looks not downloaded; asking for it adds them to the download (one that's finished shows as done at once).
- `DELETE /api/ondemand/downloads/<id>` takes it off the viewer's list. Once no Account is left, an unfinished one is cancelled, as before. A finished file is never deleted by a viewer: it just leaves their list, and the operator deletes files. Another Account's download is not found (404).

The operator's pages are unchanged in what they show: every download, with every Account that asked for it.

## Considered options

- *Keep one owner, show everyone everything (ADR 0007 as it was):* rejected. Every Account saw the titles, progress and status of what everyone else downloaded, and on a title page whether someone had asked for it.
- *One download per Account and item:* rejected. Two Accounts asking for the same Movie would save the same file twice, and each copy would wait for a quiet portal in turn.
- *Let the last Account to let go also delete a finished file:* rejected. The file is in Plex's library by then, and other people may watch it there who never asked for it in STB-Proxy.

## Consequences

- Asking for a title shows at once if someone else has asked for it already (it comes back downloading, or done). That is the price of one shared file; it still doesn't say who.
- A finished download nobody lists any more stays on disk and on the operator's page until the operator deletes it.
