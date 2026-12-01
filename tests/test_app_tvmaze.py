import copy
import json
import os
import time
import unittest
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from unittest import mock

from tests.support import PORTAL, loadApp, portalConfig

FIXTURES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fixtures", "tvmaze")


def entry(start, stop, name, descr=""):
    return {"start_timestamp": str(int(start)), "stop_timestamp": str(int(stop)), "name": name, "descr": descr}


class FakeSchedule:
    """TVmaze with one first-run airing (a recorded NCIS episode) starting at `airstamp`."""

    def __init__(self, airstamp):
        with open(os.path.join(FIXTURES, "schedule-US-2026-12-01.json")) as f:
            ncis = next(e for e in json.load(f) if e["show"]["name"] == "NCIS")
        self.entry = copy.deepcopy(ncis)
        self.entry["airstamp"] = datetime.fromtimestamp(airstamp, timezone.utc).isoformat()
        self.date = datetime.fromtimestamp(airstamp, timezone.utc).strftime("%Y-%m-%d")
        self.calls = []

    def __call__(self, url):
        self.calls.append(url)
        if "/schedule?" in url and "country=US" in url and "date=" + self.date in url:
            return [self.entry]
        if "/schedule?" in url:
            return []
        return None


class TvMazeGuideTestCase(unittest.TestCase):
    def setUp(self):
        self.app = loadApp(self, {"portals": {PORTAL: portalConfig(**{"enabled channels": ["1", "2"]})}})
        self.client = self.app.app.test_client()
        now = int(time.time())
        self.start = now - 600
        epg = {
            "1": [entry(self.start, self.start + 3600, "NCIS", "Agents investigate."),
                  entry(self.start + 3600, self.start + 7200, "Local News")],
            "2": [entry(self.start, self.start + 3600, "Something Else")],
        }
        patcher = mock.patch.object(self.app.stb, "getEpg", return_value=epg)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.fake = FakeSchedule(self.start)
        self.app.TVMAZE.fetch = self.fake

    def grid(self):
        data = self.client.get("/api/guide/grid").get_json()
        return {(c["channelId"], p["title"]): p for c in data["channels"] for p in c["programmes"]}

    def test_the_grid_carries_a_matched_episode(self):
        rows = self.grid()
        ncis = rows[("1", "NCIS")]
        self.assertEqual(ncis["season"], 24)
        self.assertEqual(ncis["number"], 7)
        self.assertEqual(ncis["episodeTitle"], "Lucky Shot")
        self.assertIs(ncis["isNew"], True)
        self.assertEqual(ncis["tvmazeId"], 60)
        self.assertTrue(ncis["showImage"].startswith("https://static.tvmaze.com/"))
        self.assertEqual(ncis["desc"], "Agents investigate.")
        # The rest stay as they were.
        self.assertEqual(set(rows[("1", "Local News")]), {"start", "stop", "title", "desc"})
        self.assertEqual(set(rows[("2", "Something Else")]), {"start", "stop", "title", "desc"})

    def test_the_channel_timeline_and_search_carry_it(self):
        programmes = self.client.get(
            "/api/guide/channel", query_string={"portal": PORTAL, "channelId": "1"}
        ).get_json()["programmes"]
        self.assertEqual(programmes[0]["episodeTitle"], "Lucky Shot")
        self.assertNotIn("episodeTitle", programmes[1])

        hit = self.client.get("/api/guide/search", query_string={"q": "ncis"}).get_json()["results"][0]
        self.assertEqual((hit["season"], hit["number"], hit["isNew"]), (24, 7, True))
        self.assertEqual(hit["channelName"], "One")

    def test_plain_xmltv_for_plex_and_jellyfin_carries_no_tvmaze_details(self):
        self.client.get("/api/guide/grid")  # the guide (and TVmaze) are loaded on first use
        self.assertTrue(self.grid()[("1", "NCIS")]["isNew"])  # there is a match
        plain = self.client.get("/xmltv").get_data()
        self.app.getSettings()["tvmaze"] = "false"
        self.assertEqual(plain, self.client.get("/xmltv").get_data())
        for tag in (b"<sub-title", b"<episode-num", b"<new", b"<icon src=\"https://static.tvmaze"):
            self.assertNotIn(tag, plain)

    def test_apps_opt_in_with_the_same_login_and_scope(self):
        self.client.get("/api/guide/grid")
        with_details = self.client.get("/xmltv", query_string={"episodes": "1"}).get_data(as_text=True)
        plain = self.client.get("/xmltv").get_data(as_text=True)
        channels = lambda body: sorted(c.get("id") for c in ET.fromstring(body).iter("channel"))
        self.assertEqual(channels(with_details), channels(plain))
        self.assertIn("<new />", with_details)
        self.app.getSettings()["enable security"] = "true"
        self.assertEqual(self.client.get("/xmltv", query_string={"episodes": "1"}).status_code, 401)

    def test_now_next_xmltv_uses_xmltv_elements(self):
        self.client.get("/api/guide/grid")  # the guide (and TVmaze) are loaded on first use
        root = ET.fromstring(self.client.get("/xmltv?episodes=1").get_data(as_text=True))
        ncis = next(p for p in root.iter("programme") if p.findtext("title") == "NCIS")
        self.assertEqual(
            [child.tag for child in ncis], ["title", "sub-title", "desc", "icon", "episode-num", "episode-num", "new"]
        )
        self.assertEqual(ncis.findtext("sub-title"), "Lucky Shot")
        nums = {e.get("system"): e.text for e in ncis.findall("episode-num")}
        self.assertEqual(nums, {"xmltv_ns": "23.6.", "onscreen": "S24 E7"})
        self.assertTrue(ncis.find("icon").get("src").startswith("https://"))
        other = next(p for p in root.iter("programme") if p.findtext("title") == "Local News")
        self.assertEqual([child.tag for child in other], ["title", "desc"])

    def test_switched_off_there_is_none_and_tvmaze_is_not_asked(self):
        self.app.getSettings()["tvmaze"] = "false"
        self.assertEqual(set(self.grid()[("1", "NCIS")]), {"start", "stop", "title", "desc"})
        self.assertEqual(self.fake.calls, [])

    def test_tvmaze_unreachable_leaves_the_guide_as_it_was(self):
        def down(url):
            raise OSError("down")

        self.app.TVMAZE.fetch = down
        rows = self.grid()
        self.assertEqual(set(rows[("1", "NCIS")]), {"start", "stop", "title", "desc"})
        self.assertEqual(len(rows), 3)

    def test_requests_name_no_viewer(self):
        self.grid()
        self.assertTrue(self.fake.calls)
        for url in self.fake.calls:
            self.assertTrue(url.startswith("https://api.tvmaze.com/schedule?country="), url)

    def test_settings_save_tidies_the_countries(self):
        form = {k: v for k, v in self.app.getSettings().items() if k != "api token"}
        form["tvmaze countries"] = " us, gb ,nonsense"
        self.client.post("/settings/save", data=form)
        self.assertEqual(self.app.getSettings()["tvmaze countries"], "GB,US")
        form["tvmaze countries"] = ""
        self.client.post("/settings/save", data=form)
        self.assertEqual(self.app.getSettings()["tvmaze countries"], "US,CA")

    def test_settings_page_has_the_switch(self):
        body = self.client.get("/settings").get_data(as_text=True)
        self.assertIn('name="tvmaze"', body)
        self.assertIn('name="tvmaze countries"', body)


if __name__ == "__main__":
    unittest.main()
