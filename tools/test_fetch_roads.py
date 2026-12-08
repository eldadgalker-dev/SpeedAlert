# Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
"""Tests of the database fixes in fetch_roads.py. Run: python -m unittest tools/test_fetch_roads.py"""
import os, sys, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fetch_roads as fr  # noqa: E402

M = 1e-5  # about 1.1 m of latitude


def way(hw, pts, maxspeed=None, **tags):
    t = {"highway": hw, **tags}
    if maxspeed is not None:
        t["maxspeed"] = str(maxspeed)
    return {"type": "way", "tags": t, "geometry": [{"lat": 32 + a * M, "lon": 34.8 + b * M} for a, b in pts]}


def limits(elements):
    return [int(line.split()[0]) for line in fr.build({"elements": elements})]


class Limits(unittest.TestCase):
    def test_normal_limit(self):
        self.assertEqual([fr.normal_limit(v) for v in (5, 15, 20, 24, 25, 50, 55, 64, 90)],
                         [0, 0, 20, 30, 30, 50, 60, 70, 90])

    def test_untagged_tertiary_outside_town_stays_unknown(self):
        self.assertEqual(limits([way("tertiary", [(0, 0), (0, 900)])]), [0])

    def test_untagged_primary_in_town(self):
        els = [way("primary", [(0, 0), (0, 900)]),
               way("residential", [(-500, 0), (0, 0), (500, 0)]),
               way("residential", [(-500, 900), (0, 900)])]
        self.assertEqual(limits(els)[0], 50)

    def test_untagged_primary_outside_town_stays_unknown(self):
        els = [way("primary", [(0, 0), (0, 900)]), way("residential", [(-500, 0), (0, 0)])]
        self.assertEqual(limits(els)[0], 0)

    def test_sandwich(self):
        els = [way("primary", [(0, 0), (0, 900)], 70), way("primary", [(0, 900), (0, 940)], 50),
               way("primary", [(0, 940), (0, 1900)], 70)]
        self.assertEqual(limits(els), [70, 70, 70])

    def test_long_middle_way_kept(self):
        els = [way("primary", [(0, 0), (0, 900)], 70), way("primary", [(0, 900), (0, 1000)], 50),
               way("primary", [(0, 1000), (0, 1900)], 70)]
        self.assertEqual(limits(els), [70, 50, 70])

    def test_short_oneway_link_takes_successor(self):
        els = [way("primary_link", [(100, 0), (40, 0)], 30, oneway="yes"),
               way("primary", [(40, -900), (40, 0), (40, 900)], 90)]
        self.assertEqual(limits(els), [90, 90])

    def test_link_without_oneway_kept(self):
        els = [way("primary_link", [(100, 0), (40, 0)], 30),
               way("primary", [(40, -900), (40, 0), (40, 900)], 90)]
        self.assertEqual(limits(els), [30, 90])


if __name__ == "__main__":
    unittest.main()
