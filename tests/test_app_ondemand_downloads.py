"""On Demand downloads through the app: the viewer API, the Account switch, the slot a
running download holds and gives up, and the operator's controls. The fake portal and
storage host are test_app_ondemand_play's; ffmpeg is stood in for by a plain copy."""
import json
import os
import shutil
import tempfile
import threading
from unittest import mock

import downloads
import ondemand
from tests.support import PORTAL
from tests.test_api_lineup import basic
from tests.test_app_ondemand_play import SEGMENT, PlayTestCase


def copyRemux(parts, out):
    with open(out, "wb") as f:
        for part in parts:
            with open(part, "rb") as p:
                shutil.copyfileobj(p, f)


class DownloadTestCase(PlayTestCase):
    def setUp(self):
        super().setUp()
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.app.getSettings()["downloads movies folder"] = os.path.join(self.dir.name, "movies")
        self.app.getSettings()["downloads tv folder"] = os.path.join(self.dir.name, "tv")
        os.makedirs(os.path.join(self.dir.name, "movies"))
        os.makedirs(os.path.join(self.dir.name, "tv"))
        self.app.getAccounts()[0]["downloads"] = True  # "viewer"; "other" has it off
        self.downloader = self.app.getDownloader()
        self.downloader.remux = copyRemux
        self.downloader.started = -10 ** 9  # STB-Proxy has been up for ages: the portal is quiet
        self.downloader.start = lambda: None  # no background thread: the tests run the queue

    def download(self, body, username="viewer", status=202):
        response = self.client.post("/api/ondemand/downloads", json=body, headers=basic(username, "secret"))
        self.assertEqual(response.status_code, status, response.get_data(as_text=True))
        return response.get_json()

    def listed(self, username="viewer"):
        return self.fetch("/api/ondemand/downloads", username).get_json()

    def runQueue(self):
        self.downloader.tick()
        job = self.downloader.running.get(PORTAL)
        if job is not None:
            job["thread"].join(10)
        return job


class ApiTest(DownloadTestCase):
    def test_a_movie_downloads_into_the_movies_folder(self):
        [queued] = self.download({"portal": PORTAL, "id": "5"})["items"]
        self.assertEqual((queued["status"], queued["kind"], queued["title"], queued["mine"]),
                         ("queued", "movie", "Heat", True))
        self.assertEqual(queued["item"], {"portal": PORTAL, "id": "5"})
        detail = self.fetch("/api/ondemand/item/{}/5".format(PORTAL)).get_json()
        self.assertTrue(detail["canDownload"])
        self.assertEqual((detail["download"]["status"], detail["download"]["mine"]), ("queued", True))
        other = self.fetch("/api/ondemand/item/{}/5".format(PORTAL), "other").get_json()
        self.assertIsNone(other["download"])  # it's not theirs (ADR 0008)

        self.runQueue()
        [done] = self.listed()["items"]
        self.assertEqual((done["status"], done["progress"]), ("done", 100))
        path = os.path.join(self.dir.name, "movies", "Heat (2020)", "Heat (2020).mp4")
        with open(path, "rb") as f:
            self.assertEqual(f.read(), SEGMENT * 3)
        self.assertEqual(done["sizeBytes"], len(SEGMENT) * 3)
        self.assertEqual(self.streaming(), [])  # its slot is back
        self.assertEqual(self.portal.mints, [("/media/5.mpg", "0")])

    def test_plex_scans_the_new_folder_when_it_is_set_up(self):
        self.app.getSettings().update({"plex url": "http://plex.test:32400", "plex token": "tok"})
        with mock.patch.object(self.app.plex, "scanFolder", return_value="x") as scan:
            self.download({"portal": PORTAL, "id": "5"})
            self.runQueue()
        movies = os.path.join(self.dir.name, "movies")
        scan.assert_called_once_with("http://plex.test:32400", "tok", "movie", movies,
                                     os.path.join(movies, "Heat (2020)"))

    def test_the_switch_and_the_folder_gate_it(self):
        self.assertEqual(self.download({"portal": PORTAL, "id": "5"}, "other", 403)["code"], "downloads_off")
        self.assertFalse(self.fetch("/api/ondemand/item/{}/5".format(PORTAL), "other").get_json()["canDownload"])
        self.app.getSettings()["downloads movies folder"] = ""
        self.assertEqual(self.download({"portal": PORTAL, "id": "5"}, status=503)["code"], "downloads_unavailable")
        self.assertFalse(self.fetch("/api/ondemand/item/{}/5".format(PORTAL)).get_json()["canDownload"])
        self.assertTrue(self.listed()["canDownload"])  # Episodes still can
        self.download({"portal": PORTAL, "seriesId": "77", "seasonId": "31685"})
        self.app.getSettings()["downloads tv folder"] = ""
        self.assertFalse(self.listed()["canDownload"])

    def test_only_what_the_viewer_may_see(self):
        self.download({"portal": PORTAL, "id": "8"})
        self.assertEqual(len(self.listed()["items"]), 1)
        self.app.config["hidden on demand categories"] = [ondemand.normalisedName("Hidden")]
        self.assertEqual(self.listed()["items"], [])
        self.assertEqual(self.download({"portal": PORTAL, "id": "8"}, status=404)["code"], "not_found")

    def test_a_season_queues_every_episode_named_for_plex(self):
        [episode] = self.download({"portal": PORTAL, "seriesId": "77", "seasonId": "31685"})["items"]
        self.assertEqual((episode["kind"], episode["title"]), ("episode", "Show - S2 E3"))
        self.assertEqual(episode["item"], {"portal": PORTAL, "seriesId": "77", "seasonId": "31685", "episodeId": "901"})
        episodes = self.fetch("/api/ondemand/series/{}/77/season/31685".format(PORTAL)).get_json()
        self.assertEqual(episodes[0]["download"]["status"], "queued")
        again = self.download({"portal": PORTAL, "seriesId": "77", "seasonId": "31685", "episodeId": "901"})
        self.assertEqual(again["items"][0]["id"], episode["id"])  # the same download
        self.runQueue()
        rec = self.downloader.get(episode["id"])
        self.assertEqual(rec["status"], "done", rec["error"])
        self.assertTrue(rec["file"].startswith(os.path.join(self.dir.name, "tv", "Show")))
        self.assertIn(os.path.join("Season 02", "Show"), rec["file"])
        self.assertTrue(rec["file"].endswith(" - S02E03.mp4"))

    def test_other_accounts_never_see_it_and_only_its_askers_cancel(self):
        [queued] = self.download({"portal": PORTAL, "id": "5"})["items"]
        self.assertEqual(self.listed("other")["items"], [])
        url = "/api/ondemand/downloads/" + queued["id"]
        self.assertEqual(self.client.delete(url, headers=basic("other", "secret")).status_code, 404)
        self.assertEqual(self.downloader.get(queued["id"])["status"], "queued")
        self.assertEqual(self.client.delete(url, headers=basic("viewer", "secret")).status_code, 204)
        self.assertEqual(self.listed()["items"], [])
        self.assertIsNone(self.downloader.get(queued["id"]))  # nobody wants it: cancelled
        self.assertEqual(self.client.delete(url, headers=basic("viewer", "secret")).status_code, 404)

    def test_a_finished_download_leaves_the_list_and_only_the_operator_deletes_it(self):
        [queued] = self.download({"portal": PORTAL, "id": "5"})["items"]
        self.runQueue()
        url = "/api/ondemand/downloads/" + queued["id"]
        self.assertEqual(self.client.delete(url, headers=basic("viewer", "secret")).status_code, 204)
        self.assertEqual(self.listed()["items"], [])
        rec = self.downloader.get(queued["id"])
        self.assertEqual((rec["status"], rec["accounts"]), ("done", []))
        self.assertTrue(os.path.exists(rec["file"]))  # the file stays in the library
        self.assertIsNone(self.fetch("/api/ondemand/item/{}/5".format(PORTAL)).get_json()["download"])
        page = self.client.get("/ondemand", headers=basic("admin", "12345")).get_data(as_text=True)
        self.assertIn("viewer, no longer listed", page)  # the operator still sees it
        response = self.client.post("/ondemand/downloads/delete", data={"id": queued["id"]},
                                    headers=basic("admin", "12345"))
        self.assertEqual(response.status_code, 302)
        self.assertFalse(os.path.exists(rec["file"]))

    def test_asking_again_after_leaving_puts_it_back_on_the_list(self):
        [queued] = self.download({"portal": PORTAL, "id": "5"})["items"]
        self.runQueue()
        self.client.delete("/api/ondemand/downloads/" + queued["id"], headers=basic("viewer", "secret"))
        [again] = self.download({"portal": PORTAL, "id": "5"})["items"]
        self.assertEqual((again["id"], again["status"]), (queued["id"], "done"))
        self.assertEqual([d["id"] for d in self.listed()["items"]], [queued["id"]])

    def test_the_operator_page_lists_downloads_and_who_asked(self):
        self.app.getAccounts()[1]["downloads"] = True
        self.download({"portal": PORTAL, "id": "5"})
        self.download({"portal": PORTAL, "id": "5"}, "other")
        page = self.client.get("/ondemand", headers=basic("admin", "12345")).get_data(as_text=True)
        self.assertIn("<td>Heat</td>", page)
        self.assertIn("Queued", page)
        self.assertIn("<td>viewer, other</td>", page)


class SharedTest(DownloadTestCase):
    """One download per item, belonging to every Account that asked for it (ADR 0008)."""

    def setUp(self):
        super().setUp()
        self.app.getAccounts()[1]["downloads"] = True  # "other" may download too
        self.clock = 5000.0
        self.downloader.clock = lambda: self.clock

    def test_a_second_account_joins_the_download(self):
        [first] = self.download({"portal": PORTAL, "id": "5"})["items"]
        self.clock += 60
        [joined] = self.download({"portal": PORTAL, "id": "5"}, "other")["items"]
        self.assertEqual(joined["id"], first["id"])
        self.assertEqual(len(self.downloader.list()), 1)  # no second download
        self.assertEqual(self.downloader.get(first["id"])["accounts"], ["viewer", "other"])
        self.assertEqual((first["createdAt"], joined["createdAt"]), (5000.0, 5060.0))  # when each asked
        [mine] = self.listed()["items"]
        [theirs] = self.listed("other")["items"]
        self.assertEqual((mine["createdAt"], theirs["createdAt"], mine["mine"], theirs["mine"]),
                         (5000.0, 5060.0, True, True))
        self.clock += 60
        again = self.download({"portal": PORTAL, "id": "5"}, "other")["items"][0]
        self.assertEqual(again["createdAt"], 5060.0)  # asking twice changes nothing
        self.assertEqual(self.downloader.get(first["id"])["accounts"], ["viewer", "other"])

    def test_it_is_cancelled_only_when_the_last_account_lets_go(self):
        [rec] = self.download({"portal": PORTAL, "id": "5"})["items"]
        self.download({"portal": PORTAL, "id": "5"}, "other")
        url = "/api/ondemand/downloads/" + rec["id"]
        self.assertEqual(self.client.delete(url, headers=basic("viewer", "secret")).status_code, 204)
        self.assertEqual(self.listed()["items"], [])
        self.assertIsNone(self.fetch("/api/ondemand/item/{}/5".format(PORTAL)).get_json()["download"])
        self.assertEqual([d["id"] for d in self.listed("other")["items"]], [rec["id"]])
        self.assertEqual(self.downloader.get(rec["id"])["status"], "queued")  # still wanted
        self.runQueue()
        self.assertEqual(self.downloader.get(rec["id"])["status"], "done")
        self.assertEqual(self.client.delete(url, headers=basic("other", "secret")).status_code, 204)
        self.assertEqual(self.downloader.get(rec["id"])["accounts"], [])  # done: the file stays

    def test_a_failed_download_asked_for_again_is_retried_for_both(self):
        [rec] = self.download({"portal": PORTAL, "id": "5"})["items"]
        self.downloader.store.update(rec["id"], status="failed", error="The portal won't play that")
        [failed] = self.listed()["items"]
        self.assertEqual((failed["status"], failed["error"], failed["waiting"]),
                         ("failed", "The portal won't play that", None))
        [retried] = self.download({"portal": PORTAL, "id": "5"}, "other")["items"]
        self.assertEqual((retried["id"], retried["status"]), (rec["id"], "queued"))
        self.assertEqual(self.downloader.get(rec["id"])["accounts"], ["viewer", "other"])

    def test_nothing_says_who_else_asked(self):
        self.download({"portal": PORTAL, "id": "5"})
        responses = [
            self.download({"portal": PORTAL, "id": "5"}, "other"),
            self.listed("other"),
            self.fetch("/api/ondemand/item/{}/5".format(PORTAL), "other").get_json(),
        ]
        for body in responses:
            self.assertNotIn("viewer", json.dumps(body))
        self.assertEqual(set(responses[0]["items"][0]), {
            "id", "kind", "item", "title", "poster", "status", "progress", "error", "waiting",
            "sizeBytes", "mine", "createdAt", "finishedAt"})

    def test_episode_rows_show_only_the_viewers_own(self):
        self.download({"portal": PORTAL, "seriesId": "77", "seasonId": "31685"})
        url = "/api/ondemand/series/{}/77/season/31685".format(PORTAL)
        self.assertEqual(self.fetch(url).get_json()[0]["download"]["status"], "queued")
        self.assertIsNone(self.fetch(url, "other").get_json()[0]["download"])

    def test_the_streams_page_names_everyone_who_asked(self):
        self.download({"portal": PORTAL, "id": "5"})
        self.download({"portal": PORTAL, "id": "5"}, "other")
        rec = self.downloader.list()[0]
        mac, release = self.app.admitDownload(rec, lambda: True)
        self.addCleanup(release)
        [entry] = self.streaming()
        self.assertEqual((entry["account"], entry["accounts"]), ("viewer", ["other", "viewer"]))


class WaitingTest(DownloadTestCase):
    """Why a queued download hasn't started, in words the apps can show, never whose."""

    def waiting(self, username="viewer"):
        [item] = self.listed(username)["items"]
        return item["waiting"]

    def test_it_waits_its_turn_when_nothing_stops_it(self):
        self.download({"portal": PORTAL, "id": "5"})
        self.assertEqual(self.waiting(), {"reason": "turn", "retryAt": None})

    def test_it_waits_while_someone_watches_on_its_portal(self):
        self.download({"portal": PORTAL, "id": "5"})
        self.assertEqual(self.live("2").status_code, 200)
        self.assertEqual(self.waiting(), {"reason": "watching", "retryAt": None})
        self.stopAll()
        self.assertEqual(self.waiting(), {"reason": "watching", "retryAt": None})  # for QUIET seconds
        self.downloader.lastBusy[PORTAL] -= downloads.QUIET
        self.assertEqual(self.waiting(), {"reason": "turn", "retryAt": None})

    def test_it_waits_its_turn_behind_another_download_on_the_portal(self):
        self.download({"portal": PORTAL, "id": "5"})
        self.download({"portal": PORTAL, "id": "6"})
        self.downloader.running[PORTAL] = {"id": "another", "stop": threading.Event(), "why": None}
        self.addCleanup(self.downloader.running.pop, PORTAL, None)
        waiting = [d["waiting"] for d in self.listed()["items"]]
        self.assertEqual(waiting, [{"reason": "turn", "retryAt": None}] * 2)

    def test_it_says_when_a_broken_download_is_tried_again(self):
        [rec] = self.download({"portal": PORTAL, "id": "5"})["items"]
        at = self.downloader.clock() + 600
        self.downloader.store.update(rec["id"], retryAt=at, attempts=1)
        self.assertEqual(self.waiting(), {"reason": "retry", "retryAt": at})

    def test_it_says_there_is_no_downloads_folder(self):
        self.download({"portal": PORTAL, "id": "5"})
        self.app.getSettings()["downloads movies folder"] = ""
        self.assertEqual(self.waiting(), {"reason": "no_folder", "retryAt": None})

    def test_only_a_queued_download_waits(self):
        self.download({"portal": PORTAL, "id": "5"})
        self.runQueue()
        self.assertIsNone(self.waiting())


class MigrationTest(DownloadTestCase):
    def test_a_download_saved_before_sharing_belongs_to_the_account_that_asked(self):
        self.downloader.store.add({
            "id": "old1", "account": "viewer", "portal": PORTAL, "key": {"id": "5"}, "kind": "movie",
            "adult": False, "title": "Heat", "names": {"name": "Heat", "year": 2020},
            "play": {"cmd": "/media/5.mpg", "series": 0}, "status": "queued", "progress": 0,
            "segments": None, "segmentsDone": 0, "bytes": 0, "file": None, "size": None, "error": None,
            "attempts": 0, "retryAt": None, "created": 1234.0, "updated": 1234.0, "finished": None,
        })
        self.app.downloaderHolder["downloader"] = None  # STB-Proxy starts again
        self.downloader = self.app.getDownloader()
        self.downloader.start = lambda: None
        self.assertEqual(self.downloader.get("old1")["accounts"], ["viewer"])
        [item] = self.listed()["items"]
        self.assertEqual((item["id"], item["createdAt"]), ("old1", 1234.0))
        self.assertEqual(self.listed("other")["items"], [])


class GivingWayTest(DownloadTestCase):
    def holdDownload(self):
        """Start the download and stop it on its second segment, holding the slot."""
        self.download({"portal": PORTAL, "id": "5"})
        reached, release = threading.Event(), threading.Event()
        realSegment = downloads.ondemandsession.Session.segment

        def slowSegment(session, name, range=None):
            if session.sid.startswith("download-") and len([f for f in self.portal.fetches if f.endswith(".ts")]) == 1:
                reached.set()
                release.wait(5)
            return realSegment(session, name, range)

        patcher = mock.patch.object(downloads.ondemandsession.Session, "segment", slowSegment)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.downloader.tick()
        self.assertTrue(reached.wait(5))
        return release

    def test_a_running_download_shows_in_streaming_and_a_viewer_pauses_it(self):
        release = self.holdDownload()
        [entry] = self.streaming()
        self.assertEqual((entry["kind"], entry["channel name"], entry["account"]), ("download", "Heat", "viewer"))

        self.assertEqual(self.live("2").status_code, 200)  # one MAC, one stream: the viewer wins
        release.set()
        job = self.downloader.running.get(PORTAL)
        if job is not None:
            job["thread"].join(5)
        rec = self.downloader.list()[0]
        self.assertEqual((rec["status"], rec["segmentsDone"]), ("queued", 1))
        self.assertEqual([e.get("kind") for e in self.streaming()], [None])  # just the live channel
        self.assertIsNone(self.runQueue())  # not while someone watches

    def test_the_operator_can_pause_it_from_the_streams_page(self):
        release = self.holdDownload()
        [entry] = self.streaming()
        response = self.client.post("/streams/stop", data={"portal": PORTAL, "download": entry["download"]},
                                    headers=basic("admin", "12345"))
        self.assertEqual(response.get_json(), {"ok": True})
        release.set()
        self.assertEqual(self.streaming(), [])

    def test_an_on_demand_viewer_pauses_it_too(self):
        release = self.holdDownload()
        self.play({"portal": PORTAL, "id": "5"}, "other")
        release.set()
        self.assertEqual([e["kind"] for e in self.streaming()], ["on demand"])


class AccountSwitchTest(DownloadTestCase):
    def test_the_operator_switches_downloads_on(self):
        response = self.client.post("/accounts/ondemand", data={"username": "other", "switch": "downloads",
                                                                "value": "true"}, headers=basic("admin", "12345"))
        self.assertEqual(response.status_code, 302)
        self.assertTrue(self.app.getAccounts()[1]["downloads"])
        self.download({"portal": PORTAL, "id": "5"}, "other")


class AdultTest(DownloadTestCase):
    """Adult titles download only into the adult folders, never the ordinary ones."""

    def setUp(self):
        super().setUp()
        from tests.test_app_ondemand_browse import movie
        index = self.app.onDemandIndex()
        index.setCategories(PORTAL, [{"id": "10", "title": "Action"}, {"id": "11", "title": "Hidden"},
                                     {"id": "12", "title": "Late night", "censored": "1"}])
        index.addItems(PORTAL, [
            movie(20, "Flagged", "2026-10-01 10:00:00", censored="1", cmd="/media/5.mpg", has_files="0"),
            movie(21, "In adult category", "2026-10-01 10:00:00", cat0="12", cmd="/media/5.mpg", has_files="0"),
        ])
        self.app.getAccounts()[0]["adult on demand"] = True  # "viewer" may see them
        self.adultMovies = os.path.join(self.dir.name, "adult movies")
        os.makedirs(self.adultMovies)

    def detail(self, id):
        return self.fetch("/api/ondemand/item/{}/{}".format(PORTAL, id)).get_json()

    def test_without_an_adult_folder_adult_titles_cannot_be_downloaded(self):
        for id in ("20", "21"):
            self.assertFalse(self.detail(id)["canDownload"], id)
            refused = self.download({"portal": PORTAL, "id": id}, status=503)
            self.assertEqual(refused["code"], "downloads_unavailable")
            self.assertIn("adult", str(refused).lower())
        self.assertTrue(self.detail("5")["canDownload"])  # ordinary titles still can
        self.assertEqual(self.listed()["items"], [])

    def test_adult_titles_land_in_the_adult_folder_and_plex_scans_it(self):
        self.app.getSettings()["downloads adult movies folder"] = self.adultMovies
        self.app.getSettings().update({"plex url": "http://plex.test:32400", "plex token": "tok"})
        self.assertTrue(self.detail("21")["canDownload"])
        with mock.patch.object(self.app.plex, "scanFolder", return_value="x") as scan:
            self.download({"portal": PORTAL, "id": "21"})
            self.runQueue()
        path = os.path.join(self.adultMovies, "In adult category (2020)", "In adult category (2020).mp4")
        self.assertTrue(os.path.exists(path))
        self.assertEqual(os.listdir(os.path.join(self.dir.name, "movies")), [])
        scan.assert_called_once_with("http://plex.test:32400", "tok", "movie", self.adultMovies,
                                     os.path.dirname(path))

    def test_an_ordinary_title_ignores_the_adult_folder(self):
        self.app.getSettings()["downloads adult movies folder"] = self.adultMovies
        self.download({"portal": PORTAL, "id": "5"})
        self.runQueue()
        self.assertTrue(os.path.exists(os.path.join(self.dir.name, "movies", "Heat (2020)", "Heat (2020).mp4")))
        self.assertEqual(os.listdir(self.adultMovies), [])

    def test_the_adult_folders_are_settings_shown_to_the_operator(self):
        auth = basic("admin", "12345")
        form = {k: v for k, v in self.app.getSettings().items() if k != "api token"}
        form["downloads adult movies folder"] = "  {}  ".format(self.adultMovies)
        form["downloads adult tv folder"] = ""
        self.client.post("/settings/save", data=form, headers=auth)
        self.assertEqual(self.app.getSettings()["downloads adult movies folder"], self.adultMovies)
        self.assertEqual(self.app.getSettings()["downloads adult tv folder"], "")
        self.assertIn('name="downloads adult movies folder"',
                      self.client.get("/settings", headers=auth).get_data(as_text=True))
        page = self.client.get("/ondemand", headers=auth).get_data(as_text=True)
        self.assertIn("Adult Movies go to <code>{}</code>".format(self.adultMovies), page)
