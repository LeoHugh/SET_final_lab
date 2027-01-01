"""Offline tests of the measurement tool; substitutes never count as live evidence."""
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import sprint1_performance as perf


class PerformanceToolTest(unittest.TestCase):
    def test_nearest_rank_and_threshold(self):
        self.assertEqual(perf.p95(list(range(20))), 18)
        self.assertEqual(perf.evaluate([{"status": "SUCCEEDED", "seconds": 0.5}] * 20, 0.5), 0.5)

    def test_bad_measurements(self):
        for values in ([0.1] * 19, [float("nan")] * 20, [float("inf")] * 20,
                       [-1] * 20, [True] * 20):
            with self.subTest(values=values), self.assertRaises(ValueError):
                perf.p95(values)

    def test_failures_and_missing_samples_block_verdict(self):
        for status in ("FAILED", "TIMEOUT", "CANCELLED", "PENDING", "ERROR"):
            records = [{"status": "SUCCEEDED", "seconds": 0.01} for _ in range(20)]
            records[0]["status"] = status
            with self.subTest(status=status), self.assertRaises(ValueError):
                perf.evaluate(records, 0.5)
        with self.assertRaises(ValueError):
            perf.evaluate([{"status": "SUCCEEDED", "seconds": 0.01}] * 19, 0.5)
        with self.assertRaises(ValueError):
            perf.evaluate([{"status": "SUCCEEDED", "seconds": 0.501}] * 20, 0.5)

    def test_combined_login_uses_new_token(self):
        cases = [{"caseCode": x} for x in ("IEEE_14", "IEEE_30", "IEEE_118")]
        with patch.object(perf, "request", side_effect=[{"token": "new-token"}, cases]) as req:
            with patch.object(perf.time, "monotonic", side_effect=[10.0, 10.6]):
                self.assertAlmostEqual(perf.login_sample("http://example", "u", "p")["seconds"], 0.6)
            self.assertEqual(req.call_args.args[2], "new-token")

    def test_invalid_login_or_first_screen_not_timed_as_success(self):
        for responses in ([{}], [{"token": "t"}, []]):
            with patch.object(perf, "request", side_effect=responses), self.assertRaises(ValueError):
                perf.login_sample("http://example", "u", "p")

    def test_transport_error_blocks_sample(self):
        with patch.object(perf, "request", side_effect=OSError), self.assertRaises(OSError):
            perf.login_sample("http://example", "u", "p")

    def test_failed_terminal_status_is_preserved(self):
        tid = "00000000-0000-0000-0000-000000000001"
        for status in ("SUCCEEDED", "FAILED", "TIMEOUT", "CANCELLED"):
            with patch.object(perf, "request", side_effect=[{"id": tid}, {"status": status}]):
                result = perf.task_sample("http://example", "t", "m")
                self.assertEqual(result["status"], status)
                self.assertEqual(result["taskId"], tid)

    def test_poll_timeout(self):
        tid = "00000000-0000-0000-0000-000000000001"
        with patch.object(perf, "request", return_value={"id": tid}):
            with patch.object(perf.time, "monotonic", side_effect=[0, 61]), self.assertRaises(TimeoutError):
                perf.task_sample("http://example", "t", "m")

    def test_collection_preserves_failed_attempts_without_secrets(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "samples.json"
            with self.assertRaises(ValueError):
                perf.collect(lambda: (_ for _ in ()).throw(ValueError("secret")), 0.5, path)
            records = json.loads(path.read_text())
            self.assertEqual(len(records), 20)
            self.assertEqual(records[0]["status"], "ERROR")
            self.assertNotIn("secret", path.read_text())


if __name__ == "__main__":
    unittest.main()
