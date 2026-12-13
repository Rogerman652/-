import copy
import json
import tempfile
import unittest
from pathlib import Path

from simulate import (DAY, MINUTE, Player, curve, failure, fixed_cases,
                      gain, load_config, roll, run, specialization)


class CalibrationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.config = load_config()
        cls.rows = curve(cls.config)

    def test_reject_corrupt_file(self):
        with tempfile.TemporaryDirectory() as path:
            root = Path(path)
            (root / "manifest.json").write_text(json.dumps({
                "profile": "test", "version": "test-v1",
                "files": [{"path": "broken.json", "sha256": "0" * 64}],
            }), encoding="utf-8")
            (root / "broken.json").write_text("{}", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Checksum mismatch"):
                load_config(root)

    def test_formula_examples(self):
        self.assertEqual(fixed_cases(self.config), {
            "herbs72h": 8640, "rounds630s": 22,
            "pillsAndMinutes": {"0": [20, 5], "1": [21, 4]},
            "lateAndReserve": [3300, 660], "attemptsPpm": [800000, 900000, 1000000],
            "herbsUsed": 60,
        })
        self.assertEqual(sum(sum(t) / rate * 3 / 2 for t, rate in self.rows), 180 * DAY)
        milestones, days = specialization(self.config, False)
        self.assertEqual(milestones, [207, 24451, 197406])
        self.assertAlmostEqual(float(days), 60.31, places=2)
        self.assertLess(specialization(self.config, True)[1], days)

    def test_reserve_and_failure_order(self):
        amount, reserve, idle = gain(0, 0, 180 * MINUTE, self.rows[0])
        self.assertEqual((amount, reserve, idle), (7920, 660, 40 * MINUTE))
        self.assertEqual(failure(3300, 100, 3300, self.config["breakthrough"]), (3235, 0))

    def test_hmac_vector(self):
        values = [roll(bytes(32), n, "extra") for n in range(1, 4)]
        self.assertEqual(values, [545819, 417260, 152888])

    def test_split_gathering_then_resume(self):
        whole = Player(self.config, self.rows, 1)
        whole.mastery["凝血草"] = 206
        whole.choose("凝血草")
        split = copy.deepcopy(whole)
        for ms in (29999, 1, 1, 14799, 585200):
            split.advance(ms)
            split = copy.deepcopy(split)
        whole.advance(630000)
        self.assertEqual(whole.number, 22)
        self.assertEqual(vars(whole), vars(split))
        split.advance(0)
        self.assertEqual(vars(whole), vars(split))

    def test_processing_returns_to_training(self):
        whole = Player(self.config, self.rows, 2)
        whole.stock["铁矿石"] = 6
        whole.choose("铁锭")
        split = copy.deepcopy(whole)
        whole.advance(2 * MINUTE)
        for ms in (1, 59998, 1, 60000):
            split.advance(ms)
        self.assertEqual(vars(whole), vars(split))
        self.assertEqual(whole.activity, "修炼")
        self.assertEqual(whole.amount, 66)
        self.assertEqual(whole.stock["铁矿石"], 0)
        self.assertEqual(whole.stock["铁锭"], 2)

    def test_login_model_budget(self):
        for hours in ((8, 12, 18, 22), (8, 20)):
            player = run(self.config, self.rows, 1, hours)
            self.assertEqual(len(player.arrivals), 11)
            self.assertEqual(sum(player.time.values()), player.arrivals[-1])
            self.assertEqual(player.failures, 0)
            self.assertGreaterEqual(min(player.stock.values()), 0)
            self.assertEqual(player.arrivals, sorted(player.arrivals))


if __name__ == "__main__":
    unittest.main()
