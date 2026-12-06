import threading
import time
import unittest
from unittest import mock

from tests.support import PORTAL, loadApp, portalConfig
from tests.test_app_preview import FakeProcess

CHANNELS = [{"id": i, "name": "Channel " + i, "cmd": "ffrt http://localhost/ch/" + i} for i in ("2", "3", "4", "5")]


class TunerTestCase(unittest.TestCase):
    """Two tuners, and a portal allowing two streams on its one MAC, unless a test changes them."""

    def setUp(self):
        cfg = {
            "portals": {PORTAL: portalConfig(**{"streams per mac": "2"})},
            "settings": {"test streams": "false", "hdhr tuners": "2"},
        }
        self.app = loadApp(self, cfg)
        self.client = self.app.app.test_client()
        self.app.SHARE_GRACE = 0.3
        for target, name, kwargs in [
            (self.app.subprocess, "Popen", {"side_effect": lambda cmd, **kw: FakeProcess(cmd)}),
            (self.app.stb, "getAllChannels", {"return_value": CHANNELS}),
            (self.app.stb, "getLink", {"return_value": "http://stream.test/live"}),
            (self.app, "moveMac", {}),
        ]:
            patcher = mock.patch.object(target, name, **kwargs)
            started = patcher.start()
            if name == "moveMac":
                self.moveMac = started
            self.addCleanup(patcher.stop)
        self.addCleanup(self.stopAll)

    def stopAll(self):
        for tile in list(self.app.previews):
            self.app.stopPreview(tile)
        for stream in list(self.app.sharedStreams.values()):
            stream.end()

    def play(self, channel, tile=None, viewer="browser1", ip="10.0.0.7", recording=None):
        """Request a channel and, if it plays, keep reading it in the background like a player."""
        query = []
        if tile is not None:
            query += ["web=true", "viewer=" + viewer, "tile=" + tile]
        if recording:
            query.append("recording=" + recording)
        path = "/play/{}/{}".format(PORTAL, channel) + ("?" + "&".join(query) if query else "")
        response = self.client.get(path, environ_base={"REMOTE_ADDR": ip})
        if response.status_code == 200:
            chunks = iter(response.response)
            next(chunks)
            threading.Thread(target=lambda: [None for _ in chunks], daemon=True).start()
        return response

    def open(self):
        """The channels with a stream open, sorted."""
        return sorted(key[1] for key, s in list(self.app.sharedStreams.items()) if not s.done)

    def entry(self, channel):
        return next(e for e in self.app.occupied.get(PORTAL, []) if e["channel id"] == channel)


class BrokenChannelTest(TunerTestCase):
    def test_a_channel_that_wont_start_is_not_a_busy_tuner(self):
        # The portal gave no working link (its stream server answered 404, say) while the
        # MAC was free: players must not show "No room for this channel".
        self.app.stb.getLink.return_value = None
        response = self.play("2")
        self.assertEqual(response.status_code, 502)
        self.assertIn(b"couldn't start this channel", response.data)
        self.assertEqual(self.open(), [])


class PreviewTilesTest(TunerTestCase):
    def test_one_browser_can_preview_in_several_tiles(self):
        self.assertEqual(self.play("2", tile="t0").status_code, 200)
        self.assertEqual(self.play("3", tile="t1").status_code, 200)
        self.assertEqual(self.open(), ["2", "3"])

    def test_a_tile_replaces_its_own_last_preview(self):
        self.play("2", tile="t0")
        self.play("3", tile="t0")
        self.assertEqual(self.open(), ["3"])
        self.moveMac.assert_not_called()

    def test_streams_list_who_is_watching(self):
        self.play("2", ip="10.0.0.5")
        self.play("2", tile="t0")
        streaming = self.client.get("/streaming").get_json()[PORTAL]
        self.assertEqual(len(streaming), 1)
        self.assertEqual((streaming[0]["viewers"], streaming[0]["kinds"]), (2, ["client", "preview"]))

    def test_recordings_always_go_through_ffmpeg(self):
        self.app.getSettings()["stream method"] = "redirect"
        response = self.play("2", recording="r1")
        self.assertEqual(response.status_code, 200)
        self.assertEqual(self.entry("2")["kinds"], ["recording"])


class TunerPoolTest(TunerTestCase):
    def reason(self, tile, viewer="browser1"):
        return self.client.get("/preview/status?viewer={}&tile={}".format(viewer, tile)).get_json()["reason"]

    def test_a_preview_never_stops_anything_and_the_tile_is_told(self):
        self.play("2", tile="t0")
        self.play("3", tile="t1")
        response = self.play("4", tile="t2")
        self.assertEqual(response.status_code, 503)
        self.assertEqual(response.get_json()["error"], "All tuners are busy")
        self.assertEqual(self.reason("t2"), "busy")
        self.assertEqual(self.open(), ["2", "3"])
        self.app.stopPreview(("browser1", "t1"))  # a tile closes
        self.assertEqual(self.play("4", tile="t2").status_code, 200)
        self.assertIsNone(self.reason("t2"))  # a good start clears it

    def test_a_player_stops_the_oldest_preview_and_the_tile_is_told(self):
        self.play("2", tile="t0")
        self.play("3", tile="t1")
        self.assertEqual(self.play("4", ip="10.0.0.5").status_code, 200)
        self.assertEqual(self.open(), ["3", "4"])
        self.assertEqual(self.reason("t0"), "client")
        self.assertIsNone(self.reason("t1"))
        self.assertNotIn(("browser1", "t0"), self.app.previews)
        self.moveMac.assert_not_called()  # stopped on purpose, not the MAC's fault

    def test_a_stream_a_player_shares_is_not_stopped_for_another_player(self):
        self.play("2", ip="10.0.0.5")  # Plex
        self.play("2", tile="t0")  # a preview of the same channel
        self.play("3", tile="t1")
        self.assertEqual(self.play("4", ip="10.0.0.6").status_code, 200)
        self.assertEqual(self.open(), ["2", "4"])
        self.assertIsNone(self.reason("t0"))
        self.assertEqual(self.reason("t1"), "client")

    def test_players_never_stop_each_other(self):
        self.play("2", ip="10.0.0.5")
        self.play("3", ip="10.0.0.6")
        response = self.play("4", ip="10.0.0.8")
        self.assertEqual(response.status_code, 503)
        self.assertEqual(self.open(), ["2", "3"])

    def test_a_recording_stops_a_preview_but_not_a_player(self):
        self.play("2", ip="10.0.0.5")
        self.play("3", tile="t0")
        self.assertEqual(self.play("4", recording="r1").status_code, 200)
        self.assertEqual(self.open(), ["2", "4"])
        self.assertEqual(self.reason("t0"), "recording")
        self.assertEqual(self.play("5", recording="r2").status_code, 503)

    def test_two_tiles_on_one_channel_share_a_tuner(self):
        self.play("2", tile="t0")
        self.play("2", tile="t1")
        self.assertEqual(self.play("3", tile="t2").status_code, 200)
        self.assertEqual(self.open(), ["2", "3"])
        self.assertEqual(self.entry("2")["viewers"], 2)

    def test_watching_an_open_channel_needs_no_free_tuner(self):
        self.play("2", ip="10.0.0.5")
        self.play("3", ip="10.0.0.6")
        self.assertEqual(self.play("2", tile="t0").status_code, 200)
        self.assertEqual(self.entry("2")["kinds"], ["client", "preview"])

    def test_the_tuners_setting_caps_channels_even_when_the_portal_has_room(self):
        self.app.getSettings()["hdhr tuners"] = "1"
        self.play("2", ip="10.0.0.5")
        self.assertEqual(self.play("3", ip="10.0.0.6").status_code, 503)

    def test_the_portal_limit_applies_even_with_spare_tuners(self):
        self.app.getSettings()["hdhr tuners"] = "3"
        self.app.getPortals()[PORTAL]["streams per mac"] = "1"
        self.play("2", tile="t0")
        self.assertEqual(self.play("3", ip="10.0.0.5").status_code, 200)
        self.assertEqual(self.reason("t0"), "client")

    def test_an_empty_tuners_setting_uses_what_the_portals_allow(self):
        # The portal allows two streams on its one MAC; a second switched-on portal adds three more.
        self.app.getPortals()["p2"] = portalConfig(**{
            "name": "Second", "streams per mac": "3", "macs": {"00:1A:79:00:00:09": "2027"}})
        for value in ("", "0", "abc", None):
            self.app.getSettings()["hdhr tuners"] = value
            self.assertEqual(self.app.tunerCount(), 5)
        self.assertEqual(self.app.portalTuners(), {"Test portal": 2, "Second": 3})

    def test_a_tuners_number_caps_what_the_portals_allow(self):
        self.app.getSettings()["hdhr tuners"] = "1"
        self.assertEqual(self.app.tunerCount(), 1)
        self.app.getSettings()["hdhr tuners"] = "9"
        self.assertEqual(self.app.tunerCount(), 2)  # a cap never adds tuners the portals don't have

    def test_switched_off_portals_add_no_tuners(self):
        self.app.getSettings()["hdhr tuners"] = ""
        self.app.getPortals()["p2"] = portalConfig(**{"name": "Off", "enabled": "false", "streams per mac": "3"})
        self.assertEqual(self.app.tunerCount(), 2)

    def test_unlimited_streams_per_mac_counts_as_a_fixed_number(self):
        self.app.getSettings()["hdhr tuners"] = ""
        self.app.getPortals()[PORTAL]["streams per mac"] = "0"
        self.assertEqual(self.app.tunerCount(), self.app.UNLIMITED_STREAMS_PER_MAC)

    def test_no_switched_on_portal_still_counts_one(self):
        self.app.getSettings()["hdhr tuners"] = ""
        self.app.getPortals()[PORTAL]["enabled"] = "false"
        self.assertEqual(self.app.tunerCount(), 1)

    def test_automatic_count_admits_and_refuses_streams(self):
        self.app.getSettings()["hdhr tuners"] = ""  # the portal's two streams
        self.assertEqual(self.play("2", ip="10.0.0.5").status_code, 200)
        self.assertEqual(self.play("3", ip="10.0.0.6").status_code, 200)
        self.assertEqual(self.play("4", ip="10.0.0.7").status_code, 503)

    def test_hdhomerun_discovery_reports_the_count(self):
        self.app.getSettings()["hdhr tuners"] = ""
        self.app.getPortals()["p2"] = portalConfig(**{"name": "Second", "streams per mac": "3"})
        self.assertEqual(self.client.get("/discover.json").get_json()["TunerCount"], 5)

    def test_a_refusal_names_the_portal_limit_when_the_portal_is_full(self):
        self.app.getSettings()["hdhr tuners"] = "4"
        self.app.getPortals()["p2"] = portalConfig(**{"name": "Second", "streams per mac": "3"})
        self.play("2", ip="10.0.0.5")
        self.play("3", ip="10.0.0.6")
        refused = self.play("4", ip="10.0.0.7")
        self.assertEqual(refused.status_code, 503)
        body = refused.get_json()
        self.assertEqual(body["reason"], "portal")
        self.assertEqual(body["message"], "Test portal is at its limit of 2 streams")
        self.assertEqual(body["error"], self.app.TUNER_BUSY)  # older clients read this

    def test_a_refusal_names_the_tuners_when_they_are_all_taken(self):
        self.app.getSettings()["hdhr tuners"] = "1"
        self.play("2", ip="10.0.0.5")
        body = self.play("3", ip="10.0.0.6").get_json()
        self.assertEqual((body["reason"], body["message"]), ("tuners", "All 1 tuner is in use"))

    def test_closing_a_tile_frees_its_tuner_at_once(self):
        self.app.SHARE_GRACE = 60  # would linger a minute if it waited for the grace
        response = self.client.get("/play/{}/2?web=true&viewer=browser1&tile=t0".format(PORTAL))
        next(iter(response.response))
        response.close()
        self.assertEqual(self.open(), [])

    def test_a_player_takes_a_tuner_nobody_is_watching_but_a_preview_waits(self):
        self.app.SHARE_GRACE = 60  # a closed stream lingers for a quick reconnect
        idle = self.client.get("/play/{}/2".format(PORTAL), environ_base={"REMOTE_ADDR": "10.0.0.5"})
        next(iter(idle.response))
        idle.close()
        self.play("3", ip="10.0.0.6")
        self.assertEqual(self.play("4", tile="t0").status_code, 503)
        self.assertEqual(self.play("4", ip="10.0.0.8").status_code, 200)
        self.assertEqual(self.open(), ["3", "4"])

    def test_status_without_a_known_tile_is_null(self):
        self.assertIsNone(self.reason("t5", viewer="someone-else"))

    def test_api_status_reports_tuners_and_viewers(self):
        self.play("2", ip="10.0.0.5")
        self.play("2", tile="t0")
        status = self.client.get("/api/status", headers={"X-API-Key": self.app.getSettings()["api token"]}).get_json()
        self.assertEqual(status["tuners"], {"total": 2, "used": 1})
        self.assertEqual(status["viewers"], {"client": 1, "recording": 0, "preview": 1})


class ReviewFixesTest(TunerTestCase):
    def reason(self, tile, viewer="browser1"):
        return self.client.get("/preview/status?viewer={}&tile={}".format(viewer, tile)).get_json()["reason"]

    def holdLinks(self, *channels):
        """getLink for these channels waits until the returned event is set, so their streams stay connecting."""
        gate = threading.Event()

        def getLink(url, mac, token, cmd, proxy):
            if any(cmd.endswith("/ch/" + c) for c in channels):
                gate.wait(5)
            return "http://stream.test/live"

        patcher = mock.patch.object(self.app.stb, "getLink", side_effect=getLink)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.addCleanup(gate.set)
        return gate

    def playInBackground(self, *args, **kwargs):
        """play() on another thread; returns a list that gets its response."""
        result = []
        thread = threading.Thread(target=lambda: result.append(self.play(*args, **kwargs)), daemon=True)
        thread.start()
        for _ in range(100):  # until it's waiting on the portal
            if any(not s.done and s.process is None for s in list(self.app.sharedStreams.values())):
                break
            time.sleep(0.01)
        return result, thread

    def test_a_new_try_forgets_the_last_reason(self):
        self.play("2", tile="t0")
        self.play("3", tile="t1")
        self.assertEqual(self.reason("t2") if self.play("4", tile="t2").status_code == 503 else None, "busy")
        self.app.stopPreview(("browser1", "t1"))
        with mock.patch.object(self.app.stb, "getLink", return_value=None):  # this time the portal fails
            self.assertEqual(self.play("4", tile="t2").status_code, 502)  # a broken channel, not a busy tuner
        self.assertIsNone(self.reason("t2"))  # not "No free tuner" again: it may be dead

    def test_a_tile_can_change_channel_while_its_last_one_is_still_connecting(self):
        self.play("2", ip="10.0.0.5")  # Plex has one tuner
        gate = self.holdLinks("3")
        first, thread = self.playInBackground("3", tile="player")
        self.assertEqual(self.play("4", tile="player").status_code, 200)  # channel up again, quickly
        gate.set()
        thread.join(5)
        self.assertEqual(first[0].status_code, 503)  # the abandoned one gave up
        self.assertEqual(self.open(), ["2", "4"])

    def test_a_player_can_stop_previews_that_are_still_connecting(self):
        gate = self.holdLinks("2", "3")
        a, threadA = self.playInBackground("2", tile="t0")
        b, threadB = self.playInBackground("3", tile="t1")
        self.assertEqual(self.play("4", ip="10.0.0.5").status_code, 200)
        gate.set()
        threadA.join(5)
        threadB.join(5)
        self.assertIn(self.open(), (["3", "4"], ["2", "4"]))
        self.assertIn("client", (self.reason("t0"), self.reason("t1")))

    def test_a_player_never_stops_a_recording(self):
        self.play("2", recording="r1")
        self.play("3", recording="r2")
        self.assertEqual(self.play("4", ip="10.0.0.5").status_code, 503)
        self.assertEqual(self.open(), ["2", "3"])

    def test_a_stream_that_gains_a_player_before_it_is_stopped_is_left_alone(self):
        self.play("2", tile="t0")
        stream = self.app.sharedStreams[(PORTAL, "2")]
        self.play("2", ip="10.0.0.5")  # Plex joins after it was picked to stop
        self.assertFalse(self.app.stopForRoom(stream, "client"))
        self.assertFalse(stream.done)
        self.assertIsNone(self.reason("t0"))


if __name__ == "__main__":
    unittest.main()
