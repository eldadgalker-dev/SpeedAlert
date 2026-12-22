# Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
"""Tests of the travel headings in tools/fetch_cameras.py. Run: python tools/test_fetch_cameras.py"""
import unittest

from fetch_cameras import approaches, build, mitsu_approaches

LAT, LON = 32.0, 34.8
M = 1 / 110540.0          # one metre of latitude, in degrees
K = 1 / (111320.0 * 0.848)  # one metre of longitude at 32 N


def way(points, nodes, **tags):
    """points: metres (east, north) from the camera."""
    return {"type": "way", "tags": {"highway": "primary", **tags}, "nodes": nodes,
            "geometry": [{"lat": LAT + n * M, "lon": LON + e * K} for e, n in points]}


NORTH = way([(5, -200), (5, 200)], [1, 2], oneway="yes")
SOUTH = way([(-20, 200), (-20, -200)], [3, 4], oneway="yes")


class Approaches(unittest.TestCase):
    def test_speed_camera_watches_the_carriageway_beside_it(self):
        self.assertEqual([0], approaches(LAT, LON, "speed", [NORTH, SOUTH]))

    def test_camera_on_the_median_watches_both(self):
        near = way([(-7, 200), (-7, -200)], [3, 4], oneway="yes")
        self.assertEqual([0, 180], approaches(LAT, LON, "speed", [NORTH, near]))

    def test_two_way_road(self):
        self.assertEqual([0, 180], approaches(LAT, LON, "speed", [way([(5, -200), (5, 200)], [1, 2])]))

    def test_red_light_under_a_bridge(self):
        street = way([(-200, 10), (200, 10)], [5, 6], oneway="yes")
        bridge = way([(3, -200), (3, 200)], [1, 2], oneway="yes", bridge="yes", layer="1")
        self.assertEqual([90], approaches(LAT, LON, "red_light", [bridge, street]))
        above = way([(3, -200), (3, 200)], [1, 2], oneway="yes")   # no bridge tag, no shared node
        self.assertNotIn(0, approaches(LAT, LON, "red_light", [way([(-200, 1), (200, 1)], [5, 6]), above]))

    def test_red_light_junction_has_every_road_of_it(self):
        a = way([(-200, 10), (10, 10), (200, 10)], [5, 9, 6], oneway="yes")
        b = way([(10, -200), (10, 10), (10, 200)], [7, 9, 8], oneway="yes")
        self.assertEqual([0, 90], approaches(LAT, LON, "red_light", [a, b]))

    def test_no_road(self):
        self.assertIsNone(approaches(LAT, LON, "speed", []))

    def test_mitsu_heading_is_kept_unless_no_road_runs_along_it(self):
        g = [[{"lat": LAT - 200 * M, "lon": LON}, {"lat": LAT + 200 * M, "lon": LON}]]
        cam = {"lat": LAT, "lon": LON}
        self.assertEqual([10.0], mitsu_approaches({**cam, "direction": 10.0}, g))
        self.assertEqual([0, 180], mitsu_approaches({**cam, "direction": 90.0}, g))
        self.assertEqual([90.0], mitsu_approaches({**cam, "direction": 90.0}, []))

    def test_relation_gives_the_heading_and_its_points_are_no_cameras(self):
        def node(i, north, **k):
            return {"type": "node", "id": i, "lat": LAT + north * M, "lon": LON, **k}
        data = {"elements": [
            {"type": "relation", "id": 1, "tags": {"enforcement": "maxspeed"}, "members": [
                {"type": "node", "ref": 10, "role": "device"}, {"type": "node", "ref": 11, "role": "from"},
                {"type": "node", "ref": 12, "role": "to"}]},
            node(11, 100), node(12, -5), node(10, 0, tags={"highway": "speed_camera"})]}
        cams = build(data)
        self.assertEqual([10], [c["id"] for c in cams])
        self.assertEqual([180], cams[0]["approaches"])


if __name__ == "__main__":
    unittest.main()
