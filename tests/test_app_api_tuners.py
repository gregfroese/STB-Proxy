"""GET /api/tuners: how many Tuners are free, each portal's room for a new channel, and the
channels this viewer already plays. Counts only: nothing about anyone else's streams."""
import json
import threading

from tests.support import PORTAL, loadApp, portalConfig
from tests.test_api_lineup import basic
from tests.test_app_ondemand_play import quickHash
from tests.test_app_tuners import CHANNELS, TunerTestCase

OTHER = "p2"


class ApiTunersTestCase(TunerTestCase):
    """Two Tuners, one portal allowing two streams on its one MAC; two Accounts, "viewer" and
    "other", that see every channel."""

    def setUp(self):
        super().setUp()
        self.app.getPortals()[PORTAL]["enabled channels"] = [c["id"] for c in CHANNELS]
        for username in ("viewer", "other"):
            self.app.getAccounts().append({
                "username": username, "hash": quickHash("secret"), "blocks": [], "enabled": True,
                "on demand": False, "adult on demand": False,
            })

    def watch(self, channel, username=None, password="secret", ip="10.0.0.7"):
        """Play a channel as an Account (or the operator, or nobody), reading it in the
        background like a player."""
        headers = basic(username, password) if username else {}
        response = self.client.get("/play/{}/{}".format(PORTAL, channel), headers=headers,
                                   environ_base={"REMOTE_ADDR": ip})
        if response.status_code != 200:  # (a stream that plays never ends: don't read it)
            self.fail(response.get_data(as_text=True))
        chunks = iter(response.response)
        next(chunks)
        threading.Thread(target=lambda: [None for _ in chunks], daemon=True).start()

    def tuners(self, username=None, password="secret", status=200):
        headers = basic(username, password) if username else {}
        response = self.client.get("/api/tuners", headers=headers)
        self.assertEqual(response.status_code, status, response.get_data(as_text=True))
        return response.get_json()


class ShapeTest(ApiTunersTestCase):
    def test_nothing_playing(self):
        self.assertEqual(self.tuners("viewer"), {
            "total": 2, "used": 0, "free": 2,
            "portals": [{"portal": PORTAL, "name": "Test portal", "free": 2}],
            "mine": [],
        })

    def test_a_viewer_sees_its_own_channels_and_only_counts_of_the_rest(self):
        self.watch("2", "viewer")
        self.watch("3", "other", ip="10.0.0.8")
        mine = self.tuners("viewer")
        self.assertEqual(mine, {
            "total": 2, "used": 2, "free": 0,
            "portals": [{"portal": PORTAL, "name": "Test portal", "free": 0}],
            "mine": [{"portal": PORTAL, "channelId": "2"}],
        })
        self.assertEqual(self.tuners("other")["mine"], [{"portal": PORTAL, "channelId": "3"}])

    def test_another_accounts_stream_is_only_a_count(self):
        self.watch("2", "viewer")
        body = self.tuners("other")
        self.assertEqual((body["used"], body["free"], body["mine"]), (1, 1, []))
        text = json.dumps(body)
        self.assertNotIn("viewer", text)
        self.assertNotIn('"2"', text)  # not the channel either

    def test_two_screens_of_one_account_share_a_channel(self):
        self.watch("2", "viewer")
        self.watch("2", "viewer", ip="10.0.0.9")
        body = self.tuners("viewer")
        self.assertEqual((body["used"], body["mine"]), (1, [{"portal": PORTAL, "channelId": "2"}]))

    def test_the_operator_sees_its_own_and_anonymous_viewers_have_none(self):
        self.watch("2", "admin", "12345")
        self.watch("3")
        self.assertEqual(self.tuners("admin", "12345")["mine"], [{"portal": PORTAL, "channelId": "2"}])
        anonymous = self.tuners()
        self.assertEqual((anonymous["used"], anonymous["mine"]), (2, []))


class PortalRoomTest(ApiTunersTestCase):
    def test_a_full_portal_has_no_room_while_tuners_are_free(self):
        self.app.getSettings()["hdhr tuners"] = ""
        self.app.getPortals()[PORTAL]["streams per mac"] = "1"
        self.app.getPortals()[OTHER] = portalConfig(name="Backup", macs={"00:1A:79:00:00:09": "10.19.2026"})
        self.watch("2", "other")
        body = self.tuners("viewer")
        self.assertEqual((body["total"], body["used"], body["free"]), (2, 1, 1))
        self.assertEqual(body["portals"], [{"portal": PORTAL, "name": "Test portal", "free": 0},
                                           {"portal": OTHER, "name": "Backup", "free": 1}])
        self.app.getPortals()[PORTAL]["macs"]["00:1A:79:00:00:02"] = "10.19.2026"
        self.assertEqual([p["free"] for p in self.tuners("viewer")["portals"]], [1, 1])

    def test_a_running_download_takes_no_room(self):
        self.app.occupied.setdefault(PORTAL, []).append({
            "mac": "00:1A:79:00:00:01", "channel id": None, "kind": "download", "kinds": ["download"],
            "account": "other", "accounts": ["other"], "download": "d1"})
        self.app.getPortals()[PORTAL]["streams per mac"] = "1"
        self.app.getSettings()["hdhr tuners"] = ""
        body = self.tuners("viewer")
        self.assertEqual((body["used"], body["free"], body["portals"][0]["free"]), (0, 1, 1))

    def test_no_streams_per_mac_limit_leaves_the_tuners(self):
        self.app.getPortals()[PORTAL]["streams per mac"] = "0"
        self.watch("2", "other")
        self.assertEqual(self.tuners("viewer")["portals"][0]["free"], 1)


class AuthTest(ApiTunersTestCase):
    def setUp(self):
        super().setUp()
        self.app.getSettings()["enable security"] = "true"

    def test_the_feed_door(self):
        self.assertEqual(self.client.get("/api/tuners").status_code, 401)
        self.assertEqual(self.client.get("/api/tuners", headers=basic("viewer", "wrong")).status_code, 401)
        self.tuners("viewer")
        self.tuners("admin", "12345")


class PortalScopeTest(TunerTestCase):
    """Only the portals the viewer has channels from, and only switched-on ones."""

    def setUp(self):
        super().setUp()
        portals = self.app.getPortals()
        portals[OTHER] = portalConfig(name="Backup", **{"enabled channels": [], "channel blocks": {"5": ["News"]},
                                                        "macs": {"00:1A:79:00:00:09": "10.19.2026"}})
        portals["p3"] = portalConfig(name="Switched off", enabled="false")
        self.app.getBlocks()["News"] = "true"
        for username, blocks in (("kids", []), ("news", ["News"])):
            self.app.getAccounts().append({
                "username": username, "hash": quickHash("secret"), "blocks": blocks, "enabled": True,
                "on demand": False, "adult on demand": False,
            })

    def names(self, username):
        response = self.client.get("/api/tuners", headers=basic(username, "secret"))
        return [p["name"] for p in response.get_json()["portals"]]

    def test_portals_follow_the_lineup(self):
        self.assertEqual(self.names("kids"), ["Test portal"])
        self.assertEqual(self.names("news"), ["Test portal", "Backup"])
        operator = self.client.get("/api/tuners", headers=basic("admin", "12345")).get_json()
        self.assertEqual([p["name"] for p in operator["portals"]], ["Test portal", "Backup"])


if __name__ == "__main__":
    import unittest
    unittest.main()
