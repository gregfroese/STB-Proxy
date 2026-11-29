import json
import os
import tempfile
import unittest
from unittest import mock

import stb
from tests.support import PORTAL, loadApp, portalConfig

MAC = "00:1A:79:00:00:01"

# Shaped like a real capture: fields the form shows, plus extras only Advanced holds.
CAPTURED = {
    "_note": "Captured from the living room box",
    "cookies": {"adid": "abc", "timezone": "America/Edmonton"},
    "headers": {"User-Agent": "MAG ua", "X-User-Agent": "Model: MAG250; Link: WiFi", "Referer": "http://x/c/"},
    "handshake": {"prehash": "ph", "token": ""},
    "profile": {"sn": "SN1", "stb_type": "MAG250", "device_id": "D1", "device_id2": "D2", "signature": "SIG",
                "hw_version": "1.7-BD-00", "timestamp": "0"},
}


def tempDevices(testCase):
    tmp = tempfile.TemporaryDirectory()
    testCase.addCleanup(tmp.cleanup)
    path = os.path.join(tmp.name, "devices.json")
    patcher = mock.patch.object(stb, "devicesFile", path)
    patcher.start()
    testCase.addCleanup(patcher.stop)
    return path


class CandidatesTest(unittest.TestCase):
    def test_box_address_with_c_folder(self):
        self.assertEqual(
            stb.portalUrlCandidates("http://h:8080/c/"),
            ["http://h:8080/server/load.php", "http://h:8080/portal.php",
             "http://h:8080/stalker_portal/server/load.php", "http://h:8080/stalker_portal/portal.php"],
        )

    def test_stalker_folder_comes_first_when_typed(self):
        self.assertEqual(stb.portalUrlCandidates("h/stalker_portal/c/index.html")[0], "http://h/stalker_portal/server/load.php")

    def test_typed_api_address_is_tried_first_without_duplicates(self):
        candidates = stb.portalUrlCandidates("http://h/stalker_portal/server/load.php")
        self.assertEqual(candidates[0], "http://h/stalker_portal/server/load.php")
        self.assertEqual(len(candidates), len(set(candidates)))
        self.assertNotIn("http://h/stalker_portal/server/server/load.php", candidates)


def noRedirects(testCase):
    """Typed addresses lead nowhere else, without a real request."""
    patcher = mock.patch.object(stb, "resolveRedirects", side_effect=lambda url, proxy=None: url)
    patcher.start()
    testCase.addCleanup(patcher.stop)


class FakeResponse:
    def __init__(self, url, history):
        self.url = url
        self.history = history

    def close(self):
        pass


class ResolveRedirectsTest(unittest.TestCase):
    def test_redirected_address_gives_where_it_ends_up(self):
        response = FakeResponse("https://new.example/stalker_portal/c/", ["301"])
        with mock.patch.object(stb.s, "get", return_value=response):
            self.assertEqual(stb.resolveRedirects("http://old.example/"), "https://new.example/stalker_portal/c/")

    def test_address_that_isnt_redirected_is_kept(self):
        with mock.patch.object(stb.s, "get", return_value=FakeResponse("http://h/c/", [])):
            self.assertEqual(stb.resolveRedirects("http://h/c/"), "http://h/c/")

    def test_unreachable_address_is_kept(self):
        with mock.patch.object(stb.s, "get", side_effect=stb.requests.ConnectionError()):
            self.assertEqual(stb.resolveRedirects("http://h/c/"), "http://h/c/")


class FindPortalTest(unittest.TestCase):
    def setUp(self):
        stb.sessions.clear()
        self.addCleanup(stb.sessions.clear)

    def find(self, url, works, advertised=None, leadsTo=None):
        with mock.patch.object(stb, "getToken", side_effect=lambda u, m, p=None: "t" if u == works else None), \
                mock.patch.object(stb, "getUrl", return_value=advertised) as getUrl, \
                mock.patch.object(stb, "resolveRedirects", side_effect=lambda u, p=None: leadsTo or u):
            return stb.findPortal(url, [MAC]), getUrl

    def test_redirected_address_is_searched_where_it_leads(self):
        # The old address forwards everything, API calls included, to the portal's new home.
        (found, tried), getUrl = self.find("http://old.example", "https://new.example/stalker_portal/server/load.php",
                                           leadsTo="https://new.example/stalker_portal/c/")
        self.assertEqual(found, "https://new.example/stalker_portal/server/load.php")
        self.assertEqual(tried, ["https://new.example/stalker_portal/server/load.php"])
        getUrl.assert_called_once_with("https://new.example/stalker_portal/c/", None)

    def test_redirected_address_still_tries_where_it_was_typed(self):
        (found, tried), _ = self.find("http://old.example/c/", "http://old.example/portal.php",
                                      leadsTo="https://new.example/landing/")
        self.assertEqual(found, "http://old.example/portal.php")
        self.assertTrue(tried[0].startswith("https://new.example/"))

    def test_typed_api_address_that_works_skips_the_search(self):
        (found, tried), getUrl = self.find("http://h/portal.php", "http://h/portal.php")
        self.assertEqual((found, tried), ("http://h/portal.php", ["http://h/portal.php"]))
        getUrl.assert_not_called()

    def test_address_the_portal_advertises_is_next(self):
        (found, tried), _ = self.find("http://h/c/", "http://h/odd/load.php", advertised="http://h/odd/load.php")
        self.assertEqual(found, "http://h/odd/load.php")
        self.assertEqual(tried, ["http://h/odd/load.php"])

    def test_extra_path_typed_is_found_without_it(self):
        # Typed a folder the portal doesn't use; the API is at the server's root.
        (found, tried), _ = self.find("http://h:8080/stalker_portal/c/", "http://h:8080/portal.php")
        self.assertEqual(found, "http://h:8080/portal.php")
        self.assertEqual(tried[:2], ["http://h:8080/stalker_portal/server/load.php", "http://h:8080/stalker_portal/portal.php"])

    def test_nothing_found_reports_every_address_tried(self):
        (found, tried), _ = self.find("http://h/c/", None)
        self.assertIsNone(found)
        self.assertEqual(len(tried), 4)


class DeviceFileTest(unittest.TestCase):
    def setUp(self):
        self.path = tempDevices(self)

    def test_save_and_remove(self):
        stb.sessions[("http://h/portal.php", MAC)] = {"token": "old", "time": 9e99}
        stb.saveDevice(MAC, {"profile": {"sn": "SN1"}})
        self.assertEqual(stb.device(MAC), {"profile": {"sn": "SN1"}})
        self.assertNotIn(("http://h/portal.php", MAC), stb.sessions)  # logs in again with the new details
        self.assertFalse(os.path.exists(self.path + ".tmp"))
        stb.removeDevice(MAC)
        self.assertEqual(stb.device(MAC), {})

    def test_other_macs_are_kept(self):
        stb.saveDevice("A", {"profile": {"sn": "1"}})
        stb.saveDevice("B", {"profile": {"sn": "2"}})
        stb.removeDevice("A")
        self.assertEqual(stb.loadDevices(), {"B": {"profile": {"sn": "2"}}})


class PortalFormTest(unittest.TestCase):
    def setUp(self):
        self.path = tempDevices(self)
        self.app = loadApp(self, {"portals": {PORTAL: portalConfig(**{"macs": {MAC: "2027"}})}})
        self.client = self.app.app.test_client()
        stb.sessions.clear()
        self.addCleanup(stb.sessions.clear)
        noRedirects(self)

    def form(self, **fields):
        form = {"name": "New", "url": "http://h/c/", "macs": MAC, "streams per mac": "1", "proxy": ""}
        form.update(fields)
        return form

    def messages(self):
        return self.client.get("/portals").get_data(as_text=True)

    def test_form_round_trip_keeps_everything(self):
        split = self.app.deviceForForm(CAPTURED)
        self.assertEqual(split["fields"], {"model": "MAG250", "serial": "SN1", "device id": "D1",
                                           "device id2": "D2", "signature": "SIG", "timezone": "America/Edmonton"})
        form = {"device " + k: v for k, v in split["fields"].items()}
        form["device extra"] = json.dumps(split["extra"])
        details, error = self.app.deviceFromForm(form)
        self.assertIsNone(error)
        self.assertEqual(details, CAPTURED)

    def test_model_fills_in_the_box_header(self):
        details, _ = self.app.deviceFromForm({"device model": "MAG254", "device serial": "S"})
        self.assertEqual(details["headers"]["X-User-Agent"], "Model: MAG254; Link: Ethernet")
        self.assertEqual(self.app.deviceForForm(details)["extra"], {})  # not shown twice

    def test_add_saves_device_before_testing_and_reports_found_address(self):
        seen = []

        def getToken(url, mac, proxy=None):
            seen.append(stb.device(mac).get("profile", {}).get("sn"))
            return "t" if url == "http://h/portal.php" else None

        with mock.patch.object(self.app.stb, "getToken", side_effect=getToken), \
                mock.patch.object(self.app.stb, "getUrl", return_value=None), \
                mock.patch.object(self.app.stb, "getExpires", return_value="2027-01-01"):
            self.client.post("/portal/add", data=self.form(**{"device state": "on", "device serial": "SN9"}))
        self.assertTrue(seen and all(sn == "SN9" for sn in seen))
        added = [p for p in self.app.getPortals().values() if p["name"] == "New"]
        self.assertEqual(added[0]["url"], "http://h/portal.php")
        self.assertIn("Found Portal(New) at http://h/portal.php", self.messages())

    def test_refused_mac_suggests_device_lock(self):
        with mock.patch.object(self.app.stb, "getUrl", return_value=None), \
                mock.patch.object(self.app.stb, "getExpires", return_value=None):
            self.client.post("/portal/add", data=self.form())
        body = self.messages()
        self.assertIn("refused MAC({})".format(MAC), body)
        self.assertIn("turn on Device lock", body)
        self.assertFalse([p for p in self.app.getPortals().values() if p["name"] == "New"])

    def test_unreachable_portal_lists_addresses_tried(self):
        with mock.patch.object(self.app.stb, "getToken", return_value=None), \
                mock.patch.object(self.app.stb, "getUrl", return_value=None):
            self.client.post("/portal/add", data=self.form())
        self.assertIn("http://h/stalker_portal/portal.php", self.messages())

    def test_mistyped_scheme_is_named_and_nothing_is_tried(self):
        with mock.patch.object(self.app.stb, "findPortal") as findPortal:
            self.client.post("/portal/add", data=self.form(url="hhttp://h/c/"))
        findPortal.assert_not_called()
        self.assertIn("starts with hhttp://. It should start with http:// or https://", self.messages())
        self.assertFalse([p for p in self.app.getPortals().values() if p["name"] == "New"])

    def test_bad_advanced_json_saves_nothing(self):
        self.client.post("/portal/add", data=self.form(**{"device state": "on", "device extra": "{nope"}))
        self.assertIn("isn&#39;t valid JSON", self.messages())
        self.assertEqual(stb.loadDevices(), {})

    def test_edit_keep_leaves_devices_alone_and_off_removes_them(self):
        stb.saveDevice(MAC, CAPTURED)
        url = self.app.getPortals()[PORTAL]["url"]
        edit = {"id": PORTAL, "name": "Test portal", "url": url, "macs": MAC, "streams per mac": "1", "proxy": ""}
        self.client.post("/portal/update", data=dict(edit, **{"device state": "keep"}))
        self.assertEqual(stb.device(MAC), CAPTURED)
        self.client.post("/portal/update", data=dict(edit, **{"device state": "off"}))
        self.assertEqual(stb.device(MAC), {})

    def test_duplicate_copies_the_portal_switched_off(self):
        source = self.app.getPortals()[PORTAL]
        self.client.post("/portal/duplicate", data={"id": PORTAL})
        portals = self.app.getPortals()
        self.assertEqual(len(portals), 2)
        copy = portals[next(pid for pid in portals if pid != PORTAL)]
        self.assertEqual(copy["name"], "Test portal (copy)")
        self.assertEqual(copy["enabled"], "false")  # off until turned on deliberately
        self.assertEqual(copy["url"], source["url"])
        self.assertEqual(copy["macs"], source["macs"])
        self.assertEqual(copy["logos"], source["logos"])
        self.assertIsNot(copy["macs"], source["macs"])  # a real copy, not a shared reference
        self.assertIn("duplicated as Test portal (copy)", self.messages())

    def channelSettings(self):
        portals = self.app.getPortals()
        portals[PORTAL].update({
            "enabled channels": ["1"], "dead channels": ["2"], "channel blocks": {"1": ["NHL"]},
            "custom channel names": {"1": "One"}, "favourite channels": ["1"],
        })
        self.app.savePortals(portals)
        self.app.getBlockFavourites()["NHL"] = {PORTAL: ["1"]}

    def copyOf(self):
        portals = self.app.getPortals()
        return next(pid for pid in portals if pid != PORTAL), portals

    def test_duplicate_for_a_new_subscription_starts_without_channel_settings(self):
        self.channelSettings()
        self.client.post("/portal/duplicate", data={"id": PORTAL, "channels": "clear"})
        copyId, portals = self.copyOf()
        copy, source = portals[copyId], portals[PORTAL]
        for setting in self.app.CHANNEL_SETTINGS:
            self.assertFalse(copy[setting], setting)
            self.assertEqual(type(copy[setting]), type(self.app.defaultPortal[setting]), setting)
        self.assertEqual((copy["url"], copy["macs"]), (source["url"], source["macs"]))
        self.assertEqual(source["enabled channels"], ["1"])  # the original keeps its own
        self.assertNotIn(copyId, self.app.getBlockFavourites()["NHL"])
        self.assertIn("for a new subscription, with no channel settings", self.messages())

    def test_duplicate_for_the_same_provider_keeps_channel_settings_and_block_favourites(self):
        self.channelSettings()
        self.client.post("/portal/duplicate", data={"id": PORTAL, "channels": "keep"})
        copyId, portals = self.copyOf()
        self.assertEqual(portals[copyId]["channel blocks"], {"1": ["NHL"]})
        self.assertEqual(portals[copyId]["dead channels"], ["2"])
        self.assertEqual(self.app.getBlockFavourites()["NHL"][copyId], ["1"])
        self.assertIn("with its channel settings", self.messages())

    def test_duplicate_names_stay_unique(self):
        self.client.post("/portal/duplicate", data={"id": PORTAL})
        self.client.post("/portal/duplicate", data={"id": PORTAL})
        names = {p["name"] for p in self.app.getPortals().values()}
        self.assertEqual(names, {"Test portal", "Test portal (copy)", "Test portal (copy 2)"})

    def test_portals_page_offers_device_lock(self):
        stb.saveDevice(MAC, CAPTURED)
        body = self.client.get("/portals").get_data(as_text=True)
        self.assertEqual(body.count('name="device state"'), 2)  # add and edit forms
        data = body.split('<script id="devicesData" type="application/json">')[1].split("</script>")[0]
        self.assertEqual(json.loads(data)[MAC]["fields"]["serial"], "SN1")


if __name__ == "__main__":
    unittest.main()
