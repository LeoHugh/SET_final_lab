"""Negative controls for Sprint 1 numeric oracle; no actual solver execution."""
import contextlib
import io
import unittest

import compare_baseline as comparator


class ComparatorTest(unittest.TestCase):
    def test_tolerance_equivalence_classes(self):
        for actual, expected, match in ((1.0001, 1, True), (1000.05, 1000, True),
                                        (0.0001, 0, True), (0.0001001, 0, False),
                                        (1.001, 1, False), (True, 1, False),
                                        ("1", 1, False), (None, 1, False)):
            with self.subTest(actual=actual, expected=expected):
                self.assertEqual(comparator.numbers_match(actual, expected)[0], match)

    def test_nonfinite_values_are_not_json_numbers(self):
        for value in (float("nan"), float("inf"), -float("inf")):
            with self.subTest(value=value):
                self.assertFalse(comparator.is_num(value))

    def test_missing_power_balance_operand_is_detected(self):
        baseline = {"network": {"busCount": 0, "branchCount": 0},
                    "losses": {"activePowerMw": 0}, "buses": [], "branches": []}
        result = {"schemaVersion": "1.0", "taskType": "LOAD_FLOW", "loadFlow": {
            "mode": "DC", "converged": True, "iterationCount": 0,
            "summary": {"busCount": 0, "branchCount": 0, "totalLossMw": 0,
                        "totalGenerationMw": 0, "totalLoadMw": 0}, "buses": [], "branches": []}}
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(comparator.compare_result(result, baseline, "IEEE_14", "DC"), [])
            for key in ("totalGenerationMw", "totalLoadMw"):
                original = result["loadFlow"]["summary"].pop(key)
                mismatch = comparator.compare_result(result, baseline, "IEEE_14", "DC")
                self.assertTrue(any(m["path"] == "loadFlow.summary." + key for m in mismatch))
                result["loadFlow"]["summary"][key] = original


if __name__ == "__main__":
    unittest.main()
