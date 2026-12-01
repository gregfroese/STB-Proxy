import json
import os
import tempfile
import unittest
from datetime import datetime, timezone

import tvmaze

FIXTURES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fixtures", "tvmaze")


def fixture(name):
    with open(os.path.join(FIXTURES, name)) as f:
        return json.load(f)


def at(text):
    return int(datetime.fromisoformat(text).replace(tzinfo=timezone.utc).timestamp())


# The recorded schedule is for 2026-12-01 (US); its evening airings are 01:00-02:00 UTC on the 2nd.
NOW = at("2026-12-01T18:00:00")
NCIS = at("2026-12-02T01:00:00")
DOC = at("2026-12-02T02:00:00")
HOUR = 3600


def programme(start, title, channel="1", portal="p1", length=HOUR):
    return (start, start + length, title, "", portal, channel)


class FakeTvMaze:
    """Answers schedule and singlesearch URLs from the recorded fixtures; counts calls."""

    def __init__(self, shows=None, fail=False):
        self.calls = []
        self.shows = shows if shows is not None else {"seinfeld": fixture("singlesearch-seinfeld.json")}
        self.fail = fail

    def __call__(self, url):
        self.calls.append(url)
        if self.fail:
            raise OSError("unreachable")
        if "/schedule?" in url:
            if "country=US" in url and "date=2026-12-01" in url:
                return fixture("schedule-US-2026-12-01.json")
            return []
        if "/singlesearch/shows?q=" in url:
            return self.shows.get(url.split("q=", 1)[1].replace("%20", " "))
        raise AssertionError(url)


def loaded(fake=None, countries="US,CA", **kwargs):
    fake = fake or FakeTvMaze()
    maze = tvmaze.TvMaze(fetch=fake, clock=lambda: NOW, background=False, sleep=lambda s: None, **kwargs)
    maze.refreshIfDue(countries)
    return maze, fake


class NormaliseTest(unittest.TestCase):
    def test_case_punctuation_the_and_new_markers_do_not_matter(self):
        self.assertEqual(tvmaze.normaliseTitle("The Real Housewives of New York City"), "real housewives of new york city")
        self.assertEqual(tvmaze.normaliseTitle("NCIS (New)"), "ncis")
        self.assertEqual(tvmaze.normaliseTitle("New: NCIS"), "ncis")
        self.assertEqual(tvmaze.normaliseTitle("Love & Hip Hop"), "love and hip hop")
        self.assertEqual(tvmaze.normaliseTitle("Pokémon (2023)"), "pokemon")

    def test_a_show_prefix_is_a_second_key(self):
        self.assertEqual(tvmaze.titleKeys("Moonshiners: Sixteen Sticks"), ["moonshiners sixteen sticks", "moonshiners"])
        self.assertEqual(tvmaze.titleKeys("Doc: When It Rains"), ["doc when it rains"])  # "doc" is too short

    def test_countries(self):
        self.assertEqual(tvmaze.parseCountries(" us, ca ,,gb"), ("CA", "GB", "US"))
        self.assertEqual(tvmaze.parseCountries("USA, x"), ())

    def test_schedule_dates_cover_twelve_hours_back_to_a_day_ahead(self):
        self.assertEqual(tvmaze.scheduleDates(at("2026-12-01T18:00:00")), ["2026-12-01", "2026-12-02"])
        self.assertEqual(tvmaze.scheduleDates(at("2026-12-01T03:00:00")), ["2026-11-30", "2026-12-01", "2026-12-02"])


class MatchTest(unittest.TestCase):
    def setUp(self):
        self.maze, self.fake = loaded()

    def test_a_first_run_airing_gets_its_episode(self):
        out = self.maze.annotate([programme(NCIS, "NCIS")])
        self.assertEqual(
            out[("p1", "1", NCIS)],
            {
                "tvmazeId": 60,
                "showImage": "https://static.tvmaze.com/uploads/images/medium_portrait/644/1611234.jpg",
                "genres": ["Drama", "Action", "Crime"],
                "isNew": True,
                "season": 24,
                "number": 7,
                "episodeTitle": "Lucky Shot",
            },
        )

    def test_it_must_start_within_fifteen_minutes(self):
        out = self.maze.annotate([programme(NCIS + 14 * 60, "NCIS", "1"), programme(NCIS + 20 * 60, "NCIS", "2")])
        self.assertTrue(out[("p1", "1", NCIS + 14 * 60)]["isNew"])
        # Too far off to be that airing: the show is still known, but not new.
        self.assertNotIn("isNew", out[("p1", "2", NCIS + 20 * 60)])
        self.assertEqual(out[("p1", "2", NCIS + 20 * 60)]["tvmazeId"], 60)

    def test_a_title_with_the_episode_after_a_colon_matches(self):
        out = self.maze.annotate([programme(NCIS, "Moonshiners: Sixteen Sticks of Payback")])
        self.assertEqual(out[("p1", "1", NCIS)]["season"], 16)

    def test_a_pacific_feed_matches_three_hours_later(self):
        out = self.maze.annotate([programme(NCIS + 3 * HOUR, "NCIS", "west"), programme(DOC + 3 * HOUR, "Doc", "west")])
        self.assertTrue(out[("p1", "west", NCIS + 3 * HOUR)]["isNew"])
        self.assertTrue(out[("p1", "west", DOC + 3 * HOUR)]["isNew"])

    def test_a_repeat_later_on_the_same_channel_is_not_new(self):
        out = self.maze.annotate(
            [programme(NCIS, "NCIS"), programme(DOC, "Doc"), programme(NCIS + 3 * HOUR, "NCIS"), programme(DOC + HOUR, "Doc")]
        )
        self.assertTrue(out[("p1", "1", NCIS)]["isNew"])
        self.assertTrue(out[("p1", "1", DOC)]["isNew"])
        self.assertNotIn("isNew", out[("p1", "1", NCIS + 3 * HOUR)])
        self.assertNotIn("isNew", out[("p1", "1", DOC + HOUR)])

    def test_an_airing_an_hour_early_is_not_new(self):
        out = self.maze.annotate([programme(NCIS - HOUR, "NCIS")])
        self.assertNotIn("isNew", out[("p1", "1", NCIS - HOUR)])

    def test_daily_shows_keep_a_real_episode_title_but_no_year_season(self):
        gma = at("2026-12-01T12:00:00")
        club = at("2026-12-01T14:00:00")
        out = self.maze.annotate([programme(gma, "Good Morning America"), programme(club, "The 700 Club", "2")])
        self.assertEqual(out[("p1", "1", gma)]["episodeTitle"], "Pedro Pascal, Dallas Cowboys Cheerleaders")
        self.assertNotIn("season", out[("p1", "1", gma)])
        # "Episode 235" of season 2026 says nothing.
        self.assertNotIn("episodeTitle", out[("p1", "2", club)])
        self.assertNotIn("season", out[("p1", "2", club)])
        self.assertTrue(out[("p1", "2", club)]["isNew"])

    def test_a_special_without_a_number_has_no_episode_number(self):
        out = self.maze.annotate([programme(NCIS, "Dancing with the Stars")])
        fields = out[("p1", "1", NCIS)]
        self.assertNotIn("season", fields)
        self.assertNotIn("number", fields)
        self.assertEqual(fields["episodeTitle"], "Dancing with the Holidays")

    def test_the_network_in_the_channel_name_breaks_a_tie(self):
        # Two shows named alike at the same time: the one on the channel's network wins.
        fields = {"tvmazeId": 1}
        other = {"tvmazeId": 2}
        self.maze.airings = {"ncis": [(NCIS, "discovery", other), (NCIS, "cbs", fields)]}
        names = {("p1", "1"): "US: CBS East"}
        out = self.maze.annotate([programme(NCIS, "NCIS")], lambda p, c: names.get((p, c), ""))
        self.assertIs(out[("p1", "1", NCIS)], fields)

    def test_unknown_titles_get_nothing_and_fields_are_shared(self):
        out = self.maze.annotate([programme(NCIS, "Something Else"), programme(NCIS, "NCIS", "2"), programme(NCIS, "NCIS", "3")])
        self.assertNotIn(("p1", "1", NCIS), out)
        self.assertIs(out[("p1", "2", NCIS)], out[("p1", "3", NCIS)])

    def test_switched_to_other_countries_it_refreshes(self):
        self.assertEqual(len(self.fake.calls), 4)  # US and CA, two days each
        self.maze.refreshIfDue("US,CA")
        self.assertEqual(len(self.fake.calls), 4)
        self.maze.refreshIfDue("CA")
        self.assertEqual(len(self.fake.calls), 6)
        self.assertEqual(self.maze.annotate([programme(NCIS, "NCIS")]), {})


class RefreshTest(unittest.TestCase):
    def test_unreachable_means_no_data_and_a_retry_later(self):
        clock = [NOW]
        fake = FakeTvMaze(fail=True)
        maze = tvmaze.TvMaze(fetch=fake, clock=lambda: clock[0], background=False, sleep=lambda s: None)
        maze.refreshIfDue("US")
        self.assertEqual(maze.annotate([programme(NCIS, "NCIS")]), {})
        calls = len(fake.calls)
        maze.refreshIfDue("US")
        self.assertEqual(len(fake.calls), calls)
        clock[0] += tvmaze.RETRY_AFTER
        fake.fail = False
        maze.refreshIfDue("US")
        self.assertIn(("p1", "1", NCIS), maze.annotate([programme(NCIS, "NCIS")]))

    def test_schedules_refresh_every_few_hours(self):
        clock = [NOW]
        fake = FakeTvMaze()
        maze = tvmaze.TvMaze(fetch=fake, clock=lambda: clock[0], background=False, sleep=lambda s: None)
        maze.refreshIfDue("US")
        clock[0] += tvmaze.SCHEDULE_MAX_AGE - 1
        maze.refreshIfDue("US")
        self.assertEqual(len(fake.calls), 2)
        clock[0] += 1
        maze.refreshIfDue("US")
        self.assertEqual(len(fake.calls), 2 + len(tvmaze.scheduleDates(clock[0])))

    def test_calls_keep_to_the_rate_limit(self):
        clock = [NOW]
        waits = []

        def sleep(seconds):
            waits.append(seconds)
            clock[0] += seconds

        maze = tvmaze.TvMaze(fetch=FakeTvMaze(), clock=lambda: clock[0], background=False, sleep=sleep)
        maze.refreshIfDue("US,CA")
        self.assertEqual(len(waits), 3)
        for wait in waits:
            self.assertAlmostEqual(wait, tvmaze.CALL_SPACING, places=3)

    def test_too_many_requests_stops_the_round(self):
        def fetch(url):
            raise tvmaze.TooManyRequests(url)

        maze = tvmaze.TvMaze(fetch=fetch, clock=lambda: NOW, background=False, sleep=lambda s: None)
        maze.refreshIfDue("US,CA")
        self.assertEqual(maze.airings, {})

    def test_change_callback_runs_after_new_data(self):
        maze = tvmaze.TvMaze(fetch=FakeTvMaze(), clock=lambda: NOW, background=False, sleep=lambda s: None)
        seen = []
        maze.onChange = lambda: seen.append(True)
        maze.refreshIfDue("US")
        self.assertEqual(seen, [True])

    def test_a_background_refresh_does_not_block_the_caller(self):
        import threading

        release = threading.Event()

        def slow(url):
            release.wait(5)
            return []

        maze = tvmaze.TvMaze(fetch=slow, clock=lambda: NOW, sleep=lambda s: None)
        maze.refreshIfDue("US")  # returns at once, the thread waits on TVmaze
        self.assertIsNotNone(maze.worker)
        self.assertEqual(maze.annotate([programme(NCIS, "NCIS")]), {})
        release.set()
        maze.worker.join(5)


class ShowLookupTest(unittest.TestCase):
    def setUp(self):
        self.clock = [NOW]
        self.fake = FakeTvMaze()
        self.maze = tvmaze.TvMaze(fetch=self.fake, clock=lambda: self.clock[0], background=False, sleep=lambda s: None)
        self.maze.refreshIfDue("US")
        self.fake.calls.clear()

    def airings(self, title, n=3):
        return [programme(NOW + i * HOUR, title, str(i)) for i in range(n)]

    def test_a_frequent_title_gets_its_show_art_and_genres_but_never_new(self):
        progs = self.airings("Seinfeld")
        self.assertEqual(self.maze.annotate(progs), {})
        self.maze.refreshIfDue("US")
        self.assertEqual(self.fake.calls, [tvmaze.API + "/singlesearch/shows?q=seinfeld"])
        out = self.maze.annotate(progs)
        self.assertEqual(
            out[("p1", "0", NOW)],
            {
                "tvmazeId": 530,
                "showImage": "https://static.tvmaze.com/uploads/images/medium_portrait/83/207960.jpg",
                "genres": ["Comedy"],
            },
        )

    def test_rare_placeholder_and_match_titles_are_not_looked_up(self):
        self.maze.annotate(
            self.airings("Seinfeld", 2) + self.airings("No details available") + self.airings("Toronto vs. Houston")
            + self.airings("Paid Programming")
        )
        self.maze.refreshIfDue("US")
        self.assertEqual(self.fake.calls, [])

    def test_a_miss_is_remembered(self):
        progs = self.airings("Unknown Show")
        self.maze.annotate(progs)
        self.maze.refreshIfDue("US")
        self.maze.annotate(progs)
        self.maze.refreshIfDue("US")
        self.assertEqual(len(self.fake.calls), 1)

    def test_a_show_from_another_country_or_by_another_name_is_not_used(self):
        self.fake.shows = {"seinfeld": dict(fixture("singlesearch-seinfeld.json"), name="Seinfeld Chronicles")}
        progs = self.airings("Seinfeld")
        self.maze.annotate(progs)
        self.maze.refreshIfDue("US")
        self.assertEqual(self.maze.annotate(progs), {})

        maze, fake = loaded(countries="CA")
        maze.annotate(progs)
        maze.refreshIfDue("CA")
        self.assertEqual(maze.annotate(progs), {})

    def test_a_failed_lookup_waits_before_trying_again(self):
        progs = self.airings("Seinfeld")
        self.maze.annotate(progs)
        self.fake.fail = True
        self.maze.refreshIfDue("US")
        self.maze.refreshIfDue("US")
        self.assertEqual(len(self.fake.calls), 1)
        self.fake.fail = False
        self.clock[0] += tvmaze.RETRY_AFTER
        self.maze.refreshIfDue("US")
        self.assertEqual(self.maze.annotate(progs)[("p1", "0", NOW)]["tvmazeId"], 530)

    def test_an_hourly_budget(self):
        progs = []
        for i in range(tvmaze.SHOW_LOOKUPS_PER_HOUR + 5):
            progs += self.airings("Show Number {}".format(i))
        self.maze.annotate(progs)
        self.maze.refreshIfDue("US")
        self.assertEqual(len(self.fake.calls), tvmaze.SHOW_LOOKUPS_PER_HOUR)
        self.maze.refreshIfDue("US")
        self.assertEqual(len(self.fake.calls), tvmaze.SHOW_LOOKUPS_PER_HOUR)
        self.clock[0] += 3600
        self.maze.annotate(progs)
        self.maze.refreshIfDue("US")
        self.assertEqual(len(self.fake.calls), tvmaze.SHOW_LOOKUPS_PER_HOUR + 5)

    def test_lookups_survive_a_restart(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "tvmaze-shows.json")
            maze, fake = loaded(cachePath=path, countries="US")
            progs = self.airings("Seinfeld")
            maze.annotate(progs)
            maze.refreshIfDue("US")
            again, fake2 = loaded(cachePath=path, countries="US")
            self.assertEqual(again.annotate(progs)[("p1", "0", NOW)]["tvmazeId"], 530)
            self.assertFalse([c for c in fake2.calls if "singlesearch" in c])


if __name__ == "__main__":
    unittest.main()
