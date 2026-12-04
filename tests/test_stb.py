import time
import unittest
from unittest import mock

import stb

URL = "http://portal.test/stalker_portal/server/load.php"


def response(channels):
    r = mock.Mock()
    r.json.return_value = {"js": {"data": channels}}
    return r


class ChannelListCacheTest(unittest.TestCase):
    def setUp(self):
        stb.channelLists.clear()
        self.addCleanup(stb.channelLists.clear)
        patcher = mock.patch.object(stb.s, "get", return_value=response([{"id": "1"}]))
        self.get = patcher.start()
        self.addCleanup(patcher.stop)

    def fetch(self, mac="00:1A:79:00:00:01", **kwargs):
        return stb.getAllChannels(URL, mac, "token", **kwargs)

    def test_kept_for_a_day(self):
        self.assertEqual(self.fetch(), [{"id": "1"}])
        self.assertEqual(self.fetch(), [{"id": "1"}])
        self.assertEqual(self.get.call_count, 1)

    def test_refetched_when_stale_or_asked(self):
        self.fetch()
        self.fetch(refresh=True)
        self.assertEqual(self.get.call_count, 2)
        stb.channelLists[(URL, "00:1A:79:00:00:01")]["time"] = time.time() - stb.CHANNELS_TTL - 1
        self.fetch()
        self.assertEqual(self.get.call_count, 3)

    def test_failures_are_not_cached(self):
        self.get.return_value = response(None)
        self.assertIsNone(self.fetch())
        self.get.return_value = response([{"id": "1"}])
        self.assertEqual(self.fetch(), [{"id": "1"}])

    def test_each_mac_has_its_own_list(self):
        self.fetch(mac="00:1A:79:00:00:01")
        self.fetch(mac="00:1A:79:00:00:02")
        self.assertEqual(self.get.call_count, 2)

    def test_fetched_with_a_timeout(self):
        self.fetch()
        self.assertEqual(self.get.call_args.kwargs["timeout"], stb.CHANNELS_TIMEOUT)


def genres(*pairs):
    r = mock.Mock()
    r.json.return_value = {"js": [{"id": gid, "title": title} for gid, title in pairs] or None}
    return r


class GenreCacheTest(unittest.TestCase):
    MAC = "00:1A:79:00:00:01"

    def setUp(self):
        stb.genreLists.clear()
        self.addCleanup(stb.genreLists.clear)
        patcher = mock.patch.object(stb.s, "get", return_value=genres(("9", "Sports")))
        self.get = patcher.start()
        self.addCleanup(patcher.stop)

    def fetch(self, mac=MAC, **kwargs):
        return stb.getGenreNames(URL, mac, "token", **kwargs)

    def test_kept_for_a_day(self):
        self.assertEqual(self.fetch(), {"9": "Sports"})
        self.assertEqual(self.fetch(), {"9": "Sports"})
        self.assertEqual(self.get.call_count, 1)
        self.assertEqual(self.get.call_args.kwargs["timeout"], stb.TIMEOUT)

    def test_refetched_when_stale_or_asked(self):
        self.fetch()
        self.get.return_value = genres(("9", "Sport"))
        self.assertEqual(self.fetch(refresh=True), {"9": "Sport"})
        stb.genreLists[(URL, self.MAC)]["time"] = time.time() - stb.CHANNELS_TTL - 1
        self.fetch()
        self.assertEqual(self.get.call_count, 3)

    def test_a_failed_fetch_falls_back_to_the_last_good_copy(self):
        # A busy portal refusing one request mustn't hide its channels (the lineup treats
        # a portal without genres as failed).
        self.fetch()
        stb.genreLists[(URL, self.MAC)]["time"] = time.time() - stb.CHANNELS_TTL - 1
        self.get.return_value = genres()
        with self.assertLogs("STB-Proxy", "WARNING"):
            self.assertEqual(self.fetch(), {"9": "Sports"})
        self.get.side_effect = Exception("timed out")
        self.assertEqual(self.fetch(refresh=True), {"9": "Sports"})

    def test_a_first_failure_is_logged_and_not_cached(self):
        self.get.return_value = genres()
        with self.assertLogs("STB-Proxy", "ERROR"):
            self.assertIsNone(self.fetch())
        self.get.return_value = genres(("9", "Sports"))
        self.assertEqual(self.fetch(), {"9": "Sports"})

    def test_each_mac_has_its_own_list(self):
        self.fetch(mac="00:1A:79:00:00:01")
        self.fetch(mac="00:1A:79:00:00:02")
        self.assertEqual(self.get.call_count, 2)


if __name__ == "__main__":
    unittest.main()


class ShortEpgPauseTest(unittest.TestCase):
    def setUp(self):
        r = mock.Mock()
        r.json.return_value = {"js": [{"name": "Show"}]}
        patcher = mock.patch.object(stb.s, "get", return_value=r)
        self.get = patcher.start()
        self.addCleanup(patcher.stop)
        self.sleep = mock.Mock()

    def test_pauses_between_channels_not_before_the_first(self):
        epg = stb.getShortEpg(URL, "00:1A:79:00:00:01", "token", ["1", "2", "3"], sleep=self.sleep)
        self.assertEqual(sorted(epg), ["1", "2", "3"])
        self.assertEqual(self.get.call_count, 3)
        self.assertEqual(self.sleep.call_args_list, [mock.call(stb.SHORT_EPG_PAUSE)] * 2)

    def test_one_channel_has_no_pause(self):
        stb.getShortEpg(URL, "00:1A:79:00:00:01", "token", ["1"], sleep=self.sleep)
        self.sleep.assert_not_called()

    def test_the_pause_is_a_real_gap(self):
        self.assertGreater(stb.SHORT_EPG_PAUSE, 0)

