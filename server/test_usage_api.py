import json
import unittest
from datetime import datetime, timezone

import usage_api


NOW = datetime(2026, 12, 25, 8, 0, 0, tzinfo=timezone.utc)

def unix_ts(value):
    return int(value.timestamp())


class QuotaAdapterTests(unittest.TestCase):
    def test_claude_windows_scale_and_keep_zero(self):
        reset_future = unix_ts(datetime(2026, 12, 27, 0, 0, tzinfo=timezone.utc))
        extra = {
            "session_window_utilization": 0.04,
            "passive_usage_7d_utilization": 0.0,
            "passive_usage_7d_reset": reset_future,
            "passive_usage_7d_oi_utilization": 0.12,
            "passive_usage_7d_oi_reset": reset_future,
            "passive_usage_sampled_at": "2026-12-25T07:55:00Z",
            "secret_token": "SHOULD_NOT_LEAK",
        }
        quota = usage_api.build_quota("anthropic", "oauth", extra, NOW)
        self.assertTrue(quota["available"])
        self.assertEqual(quota["source"], "extra_snapshot")
        self.assertFalse(quota["stale"])
        windows = {w["key"]: w for w in quota["windows"]}
        self.assertEqual(len(quota["windows"]), 3)
        self.assertEqual(windows["5h"]["used_percent"], 4)
        self.assertEqual(windows["7d"]["used_percent"], 0)
        self.assertEqual(windows["7d"]["remaining_percent"], 100)
        self.assertEqual(windows["7d_oi"]["used_percent"], 12)
        self.assertEqual(windows["7d"]["reset_at"], "2026-12-27T00:00:00+00:00")
        self.assertEqual(windows["7d_oi"]["reset_at"], "2026-12-27T00:00:00+00:00")
        self.assertNotIn("SHOULD_NOT_LEAK", json.dumps(quota))

    def test_missing_fields_are_null_not_zero(self):
        now = NOW
        extra = {
            "codex_5h_used_percent": None,
            "codex_5h_reset_at": None,
            "codex_7d_used_percent": None,
            "codex_7d_reset_at": "2026-12-27T00:00:00Z",
            "codex_usage_updated_at": "2026-12-25T07:55:00Z",
        }
        quota = usage_api.build_quota("openai", "oauth", extra, now)
        self.assertTrue(quota["available"])
        windows = {w["key"]: w for w in quota["windows"]}
        self.assertIsNone(windows["5h"]["used_percent"])
        self.assertIsNone(windows["5h"]["remaining_percent"])
        self.assertIsNone(windows["7d"]["used_percent"])
        self.assertIsNone(windows["7d"]["remaining_percent"])

        empty = usage_api.build_quota("anthropic", "oauth", {}, now)
        self.assertFalse(empty["available"])
        self.assertEqual(empty["unavailable_reason"], "no_snapshot")
        self.assertEqual(empty["windows"], [])
        self.assertIsNone(empty["observed_at"])

    def test_expired_reset_is_stale_and_not_faked_as_zero(self):
        reset_past = unix_ts(datetime(2026, 12, 24, 0, 0, tzinfo=timezone.utc))
        extra = {
            "session_window_utilization": 0.04,
            "passive_usage_7d_utilization": 0.5,
            "passive_usage_7d_reset": reset_past,
            "passive_usage_7d_oi_utilization": 0.12,
            "passive_usage_7d_oi_reset": unix_ts(datetime(2026, 12, 27, 0, 0, tzinfo=timezone.utc)),
            "passive_usage_sampled_at": "2026-12-23T00:00:00Z",
        }
        quota = usage_api.build_quota("anthropic", "oauth", extra, NOW)
        self.assertTrue(quota["available"])
        self.assertTrue(quota["stale"])
        windows = {w["key"]: w for w in quota["windows"]}
        self.assertIsNone(windows["7d"]["used_percent"])
        self.assertIsNone(windows["7d"]["remaining_percent"])
        self.assertEqual(windows["7d"]["reset_at"], "2026-12-24T00:00:00+00:00")
        self.assertEqual(windows["5h"]["used_percent"], 4)
        self.assertEqual(windows["7d_oi"]["used_percent"], 12)

    def test_openai_existing_fields_not_regressed(self):
        extra = {
            "codex_5h_used_percent": 37,
            "codex_5h_reset_at": "2026-12-25T12:00:00Z",
            "codex_5h_window_minutes": 300,
            "codex_7d_used_percent": 63,
            "codex_7d_reset_at": "2027-01-01T00:00:00Z",
            "codex_7d_window_minutes": 10080,
            "codex_usage_updated_at": "2026-12-25T07:55:00Z",
        }
        h5 = usage_api.build_window(extra, "5h", group_mode=True)
        d7 = usage_api.build_window(extra, "7d", group_mode=True)
        self.assertEqual(h5["used_percent"], 37.0)
        self.assertEqual(h5["reset_at"], "2026-12-25T12:00:00Z")
        self.assertEqual(d7["used_percent"], 63.0)
        self.assertFalse(h5["stale"])
        quota = usage_api.build_quota("openai", "oauth", extra, NOW)
        self.assertTrue(quota["available"])
        windows = {w["key"]: w for w in quota["windows"]}
        self.assertEqual(windows["5h"]["used_percent"], 37)
        self.assertEqual(windows["7d"]["used_percent"], 63)
        self.assertEqual(windows["5h"]["window_minutes"], 300)
        self.assertEqual(quota["observed_at"], "2026-12-25T07:55:00Z")

    def test_grok_existing_fields_and_quota(self):
        extra = {
            "grok_billing_snapshot": {
                "period_type": "weekly",
                "period_start": "2026-12-24T05:03:38.292505+00:00",
                "period_end": "2026-12-31T05:03:38.292505+00:00",
                "updated_at": "2026-12-25T06:31:12Z",
                "usage_percent": 4,
                "monthly_limit": 0,
                "monthly_used": 0,
                "secret_token": "SHOULD_NOT_LEAK",
            },
            "grok_usage_snapshot": {
                "model": "grok-4.6",
                "updated_at": "2026-09-20T16:55:32Z",
                "requests": {"limit": 8300, "remaining": 8300},
                "tokens": {"limit": 53000000, "remaining": 53000000},
            },
        }
        billing = usage_api.build_grok_billing_period(extra)
        self.assertEqual(billing["usage_percent"], 4)
        self.assertEqual(billing["period_end"], "2026-12-31T05:03:38.292505+00:00")
        limits = usage_api.build_grok_limits(extra)
        self.assertEqual(len(limits), 2)
        quota = usage_api.build_quota("grok", "oauth", extra, NOW)
        self.assertTrue(quota["available"])
        self.assertEqual(len(quota["windows"]), 1)
        window = quota["windows"][0]
        self.assertEqual(window["key"], "weekly")
        self.assertEqual(window["label"], "7d")
        self.assertEqual(window["used_percent"], 4)
        self.assertEqual(window["reset_at"], "2026-12-31T05:03:38.292505+00:00")
        self.assertEqual(window["window_minutes"], 10080)
        self.assertEqual(len(quota["limits"]), 2)
        self.assertNotIn("SHOULD_NOT_LEAK", json.dumps(quota))

        r = {
            "id": 56, "name": "SuperGrok", "platform": "grok", "type": "oauth",
            "status": "active", "schedulable": True, "extra": extra, "last_used_at": None,
        }
        account = usage_api.build_group_account(r)
        self.assertEqual(account["billing_period"]["usage_percent"], 4)
        self.assertEqual(len(account["limits"]), 2)
        self.assertIn("quota", account)
        self.assertNotIn("extra", account)
        blob = json.dumps(account)
        self.assertNotIn("SHOULD_NOT_LEAK", blob)

    def test_cn_coding_plan_and_payg_balance(self):
        coding = {
            "kimi_5h_used_percent": 25,
            "kimi_5h_reset_at": "2026-12-25T12:00:00Z",
            "kimi_weekly_used_percent": 0,
            "kimi_weekly_reset_at": "2026-12-30T00:00:00Z",
            "kimi_usage_updated_at": "2026-12-25T07:55:00Z",
            "secret_token": "SHOULD_NOT_LEAK",
        }
        quota = usage_api.build_quota("kimi", "apikey", coding, NOW)
        self.assertTrue(quota["available"])
        windows = {w["key"]: w for w in quota["windows"]}
        self.assertEqual(windows["5h"]["used_percent"], 25)
        self.assertEqual(windows["weekly"]["used_percent"], 0)
        self.assertEqual(quota["balances"], [])
        self.assertNotIn("SHOULD_NOT_LEAK", json.dumps(quota))

        payg = {
            "deepseek_balance": 12.5,
            "deepseek_balance_currency": "CNY",
            "deepseek_balance_updated_at": "2026-12-25T07:58:00Z",
            "deepseek_balances": [
                {"currency": "CNY", "balance": 12.5, "secret": "SHOULD_NOT_LEAK"},
                {"currency": "USD", "balance": 1.75},
            ],
        }
        quota = usage_api.build_quota("deepseek", "apikey", payg, NOW)
        self.assertTrue(quota["available"])
        self.assertEqual(quota["windows"], [])
        self.assertEqual(quota["balances"], [
            {"currency": "CNY", "balance": 12.5},
            {"currency": "USD", "balance": 1.75},
        ])
        self.assertFalse(quota["stale"])
        self.assertNotIn("SHOULD_NOT_LEAK", json.dumps(quota))

        scalar = {
            "zhipu_balance": 0,
            "zhipu_balance_currency": "CNY",
            "zhipu_balance_updated_at": "2026-12-25T07:58:00Z",
        }
        quota = usage_api.build_quota("zhipu", "apikey", scalar, NOW)
        self.assertEqual(quota["balances"], [{"currency": "CNY", "balance": 0}])

    def test_unsupported_account_types_not_zero(self):
        types = ["apikey", "upstream", "bedrock", "service_account"]
        platforms = ["openai", "anthropic", "grok", "gemini", "antigravity"]
        for platform in platforms:
            for account_type in types:
                quota = usage_api.build_quota(
                    platform, account_type, {"codex_5h_used_percent": 50}, NOW
                )
                self.assertFalse(quota["available"], (platform, account_type))
                self.assertEqual(quota["unavailable_reason"], "unsupported_account_type")
                self.assertEqual(quota["windows"], [])
                self.assertEqual(quota["balances"], [])
                self.assertIsNone(quota["source"])

    def test_no_full_extra_in_group_or_legacy_payload(self):
        extra = {
            "codex_5h_used_percent": 10,
            "codex_5h_reset_at": "2026-12-25T12:00:00Z",
            "codex_usage_updated_at": "2026-12-25T07:55:00Z",
            "secret_token": "SHOULD_NOT_LEAK",
            "credentials": {"api_key": "ALSO_SECRET"},
        }
        r = {
            "id": 7, "name": "acc", "platform": "openai", "type": "oauth",
            "status": "active", "schedulable": True, "extra": extra, "last_used_at": None,
        }
        group_account = usage_api.build_group_account(r)
        self.assertNotIn("extra", group_account)
        self.assertEqual(group_account["h5"]["used_percent"], 10.0)
        blob = json.dumps(group_account)
        self.assertNotIn("SHOULD_NOT_LEAK", blob)
        self.assertNotIn("ALSO_SECRET", blob)

        h5 = usage_api.build_window(extra, "5h")
        d7 = usage_api.build_window(extra, "7d")
        self.assertTrue(usage_api.legacy_should_include(h5, d7))
        legacy = usage_api.build_legacy_account(r, extra, h5, d7)
        self.assertNotIn("extra", legacy)
        self.assertIn("quota", legacy)
        self.assertEqual(legacy["quota"]["windows"][0]["used_percent"], 10)
        blob = json.dumps(legacy)
        self.assertNotIn("SHOULD_NOT_LEAK", blob)
        self.assertNotIn("ALSO_SECRET", blob)

        # 旧接口的纳入条件仍只看 h5/d7；不会因 quota 缺失而隐藏账号，也不改原有兼容行为。
        self.assertTrue(usage_api.legacy_should_include(
            {"used_percent": 0.0}, {"used_percent": None}
        ))
        self.assertFalse(usage_api.legacy_should_include(
            {"used_percent": None}, {"used_percent": None}
        ))


if __name__ == "__main__":
    unittest.main()
