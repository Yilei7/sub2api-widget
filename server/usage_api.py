#!/usr/bin/env python3
"""sub2api 限额查询中间层 - 只读，供手机小组件轮询"""
import os
import math
import time
import threading
import urllib.request
import json as _json
import psycopg2
import psycopg2.extras
from datetime import datetime, timedelta, timezone
from flask import Flask, jsonify, request

DB_DSN = os.environ.get("SUB2API_DSN", "")
API_TOKEN = os.environ.get("WIDGET_TOKEN", "")

SUB2API_BASE = os.environ.get("SUB2API_BASE", "http://127.0.0.1:8080")
ADMIN_KEY = os.environ.get("SUB2API_ADMIN_KEY", "")
REFRESH_MIN_INTERVAL = 30
_last_refresh = {}
_refresh_lock = threading.Lock()


def parse_group_ids(raw):
    ids = set()
    for piece in (raw or "").split(","):
        piece = piece.strip()
        if not piece:
            continue
        try:
            group_id = int(piece)
        except (TypeError, ValueError):
            continue
        if group_id > 0:
            ids.add(group_id)
    return ids


# 允许通过分组接口查询的分组 ID（逗号分隔，例如 "7,20,21"）。
# 开源版本默认不开放任何分组，请在部署时通过环境变量显式配置。
ALLOWED_GROUP_IDS = parse_group_ids(os.environ.get("WIDGET_ALLOWED_GROUP_IDS", ""))

app = Flask(__name__)


def is_authorized():
    provided = request.headers.get("X-Widget-Token") or request.args.get("token")
    return bool(API_TOKEN) and provided == API_TOKEN


def conn():
    c = psycopg2.connect(DB_DSN)
    c.set_session(readonly=True, autocommit=True)
    return c


def iso(dt):
    if dt is None:
        return None
    if hasattr(dt, "tzinfo"):
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.isoformat()
    return str(dt)


def num(v):
    try:
        return float(v)
    except (TypeError, ValueError):
        return None


def parse_dt(v):
    if v is None:
        return None
    if isinstance(v, datetime):
        dt = v
    else:
        try:
            s = str(v).replace("Z", "+00:00")
            dt = datetime.fromisoformat(s)
        except Exception:
            return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt


def human_left(reset_at):
    dt = parse_dt(reset_at)
    if dt is None:
        return None
    secs = (dt - datetime.now(timezone.utc)).total_seconds()
    if secs <= 0:
        return "已重置"
    secs = int(secs)
    d, rem = divmod(secs, 86400)
    h, rem = divmod(rem, 3600)
    m = rem // 60
    if d > 0:
        return f"{d}天{h}小时" if h else f"{d}天"
    if h > 0:
        return f"{h}小时{m}分" if m else f"{h}小时"
    if m > 0:
        return f"{m}分"
    return "<1分"


def short_name(name, account_id):
    s = (name or "").strip()
    if "_" in s:
        s = s.split("_", 1)[0]
    if len(s) > 12:
        s = s[:12]
    if not s:
        s = f"acct{account_id}"
    return s


def trigger_refresh(account_id):
    """触发 sub2api 刷新单个账号的上游限额，30秒内不重复"""
    now = time.time()
    with _refresh_lock:
        last = _last_refresh.get(account_id, 0)
        if now - last < REFRESH_MIN_INTERVAL:
            return False
        _last_refresh[account_id] = now
    url = f"{SUB2API_BASE}/api/v1/admin/accounts/{account_id}/usage?source=active&force=true"
    req = urllib.request.Request(url, headers={"X-API-Key": ADMIN_KEY}, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=8) as resp:
            resp.read()
        return True
    except Exception as e:
        app.logger.warning(f"refresh account {account_id} failed: {e}")
        return False


def pick(extra, *names):
    for n in names:
        v = extra.get(n)
        if v is not None and v != "":
            return v
    return None


def build_window(extra, kind, group_mode=False):
    if kind == "5h":
        pct = pick(extra, "codex_5h_used_percent", "codex_primary_used_percent")
        reset = pick(extra, "codex_5h_reset_at", "codex_primary_reset_at")
        left = pick(extra, "codex_5h_reset_after_seconds", "codex_primary_reset_after_seconds")
        win = pick(extra, "codex_5h_window_minutes", "codex_primary_window_minutes")
    else:
        pct = pick(extra, "codex_7d_used_percent", "codex_secondary_used_percent")
        reset = pick(extra, "codex_7d_reset_at", "codex_secondary_reset_at")
        left = pick(extra, "codex_7d_reset_after_seconds", "codex_secondary_reset_after_seconds")
        win = pick(extra, "codex_7d_window_minutes", "codex_secondary_window_minutes")

    p = num(pct)
    stale = False
    # 窗口已过 reset_at 即视为已重置：percent 归零，避免"剩 6% 但已重置"的自相矛盾。
    # 新版按组接口：若 reset_at 已过但快照时间早于 reset_at（还没有新快照），
    # 不把旧用量伪装成 0%，返回 used_percent=null 并标记 stale=true。
    if p is not None and reset is not None:
        rdt = parse_dt(reset)
        if rdt is not None and rdt <= datetime.now(timezone.utc):
            snap_raw = extra.get("codex_usage_updated_at")
            snap_dt = parse_dt(snap_raw) if snap_raw else None
            if group_mode and (snap_dt is None or snap_dt <= rdt):
                stale = True
                p = None
            else:
                p = 0.0
    window = {
        "used_percent": round(p, 1) if p is not None else None,
        "remaining_percent": round(100 - p, 1) if p is not None else None,
        "reset_at": reset,
        "reset_in": human_left(reset),
        "reset_after_seconds": int(left) if num(left) is not None else None,
        "window_minutes": int(win) if num(win) is not None else None,
    }
    if group_mode:
        window["stale"] = stale
    return window


def number(v):
    if v is None or isinstance(v, bool):
        return None
    try:
        f = float(v)
    except (TypeError, ValueError):
        return None
    if not math.isfinite(f):
        return None
    return int(f) if f.is_integer() else f


def codex_snapshot_at(extra):
    v = extra.get("codex_usage_updated_at")
    if isinstance(v, str) and v.strip():
        return v
    return None


def build_grok_limits(extra):
    snap = extra.get("grok_usage_snapshot")
    if not isinstance(snap, dict):
        return []
    model = snap.get("model")
    observed = snap.get("updated_at")
    out = []
    for kind in ("requests", "tokens"):
        item = snap.get(kind)
        if not isinstance(item, dict):
            continue
        limit = number(item.get("limit"))
        remaining = number(item.get("remaining"))
        if limit is None and remaining is None:
            continue
        used = None
        if limit is not None and remaining is not None:
            used = number(limit - remaining)
        out.append({
            "kind": kind,
            "model": model,
            "used": used,
            "limit": limit,
            "remaining": remaining,
            "observed_at": observed,
        })
    return out


def build_grok_billing_period(extra):
    billing = extra.get("grok_billing_snapshot")
    if not isinstance(billing, dict):
        return None
    return {
        "period_type": billing.get("period_type"),
        "period_start": billing.get("period_start"),
        "period_end": billing.get("period_end"),
        "updated_at": billing.get("updated_at"),
        "usage_percent": number(billing.get("usage_percent")),
        "monthly_limit": number(billing.get("monthly_limit")),
        "monthly_used": number(billing.get("monthly_used")),
    }


SNAPSHOT_STALE_MINUTES = 15
CN_PLATFORMS = {"kimi", "zhipu", "deepseek"}
UNSUPPORTED_ACCOUNT_TYPES = {"apikey", "upstream", "bedrock", "service_account"}


def has_value(v):
    return v is not None and v != ""


def normalize_timestamp(v):
    if not has_value(v) or isinstance(v, bool):
        return None
    if isinstance(v, (int, float)):
        return iso(datetime.fromtimestamp(v, tz=timezone.utc)) if v > 0 else None
    s = str(v).strip()
    if not s:
        return None
    if parse_dt(s) is not None:
        return s
    try:
        n = float(s)
    except (TypeError, ValueError):
        return s
    if not math.isfinite(n) or n <= 0:
        return None
    return iso(datetime.fromtimestamp(n, tz=timezone.utc))


def unix_reset_iso(v):
    n = number(v)
    if n is None or n <= 0:
        return None
    try:
        return iso(datetime.fromtimestamp(n, tz=timezone.utc))
    except (OverflowError, OSError, ValueError):
        return None


def percent_direct(v):
    n = number(v)
    if n is None:
        return None
    return number(round(n, 4))


def percent_fraction(v):
    n = number(v)
    if n is None:
        return None
    return number(round(n * 100.0, 4))


def latest_timestamp(values):
    best = None
    for raw in values:
        norm = normalize_timestamp(raw)
        if norm is None:
            continue
        dt = parse_dt(norm)
        if dt is not None and (best is None or dt > best[0]):
            best = (dt, norm)
    return best[1] if best is not None else None


def empty_quota(reason):
    return {
        "available": False,
        "source": None,
        "observed_at": None,
        "stale": False,
        "windows": [],
        "limits": [],
        "balances": [],
        "models": [],
        "unavailable_reason": reason,
    }


def quota_is_stale(observed_at, now, reset_stale=False):
    if reset_stale:
        return True
    observed_dt = parse_dt(observed_at) if observed_at else None
    if observed_dt is None:
        return True
    return (now - observed_dt) > timedelta(minutes=SNAPSHOT_STALE_MINUTES)


def make_quota_window(key, label, used_percent, reset_at, window_minutes, observed_at, now):
    used = percent_direct(used_percent)
    stale = False
    if reset_at:
        reset_dt = parse_dt(reset_at)
        if reset_dt is not None and reset_dt <= now:
            observed_dt = parse_dt(observed_at) if observed_at else None
            if observed_dt is None or observed_dt <= reset_dt:
                stale = True
                used = None
    remaining = number(round(100.0 - used, 4)) if used is not None else None
    minutes = number(window_minutes)
    return {
        "key": key,
        "label": label,
        "used_percent": used,
        "remaining_percent": remaining,
        "reset_at": reset_at,
        "reset_in": human_left(reset_at),
        "window_minutes": int(minutes) if minutes is not None else None,
    }, stale


def available_quota(observed_at, windows, limits, balances, models, now, reset_stale=False):
    return {
        "available": True,
        "source": "extra_snapshot",
        "observed_at": observed_at,
        "stale": quota_is_stale(observed_at, now, reset_stale),
        "windows": windows,
        "limits": limits,
        "balances": balances,
        "models": models,
        "unavailable_reason": None,
    }


def build_openai_quota(extra, now):
    observed = normalize_timestamp(extra.get("codex_usage_updated_at"))
    specs = [
        ("5h", "5h", "codex_5h_used_percent", "codex_5h_reset_at", "codex_5h_window_minutes", 300),
        ("7d", "7d", "codex_7d_used_percent", "codex_7d_reset_at", "codex_7d_window_minutes", 10080),
    ]
    windows = []
    reset_stale = False
    for key, label, used_key, reset_key, minutes_key, default_minutes in specs:
        used = percent_direct(extra.get(used_key))
        reset_at = normalize_timestamp(extra.get(reset_key))
        minutes = number(extra.get(minutes_key))
        if minutes is None:
            minutes = default_minutes
        window, stale = make_quota_window(key, label, used, reset_at, minutes, observed, now)
        windows.append(window)
        reset_stale = reset_stale or stale
    if not any(w["used_percent"] is not None or w["reset_at"] is not None for w in windows):
        return empty_quota("no_snapshot")
    return available_quota(observed, windows, [], [], [], now, reset_stale)


def build_anthropic_quota(extra, now):
    observed = normalize_timestamp(extra.get("passive_usage_sampled_at"))
    specs = [
        ("5h", "5h", "session_window_utilization", None, 300),
        ("7d", "7d", "passive_usage_7d_utilization", "passive_usage_7d_reset", 10080),
        ("7d_oi", "7d OI", "passive_usage_7d_oi_utilization", "passive_usage_7d_oi_reset", 10080),
    ]
    windows = []
    reset_stale = False
    for key, label, used_key, reset_key, default_minutes in specs:
        used = percent_fraction(extra.get(used_key))
        reset_at = unix_reset_iso(extra.get(reset_key)) if reset_key else None
        window, stale = make_quota_window(key, label, used, reset_at, default_minutes, observed, now)
        windows.append(window)
        reset_stale = reset_stale or stale
    if not any(w["used_percent"] is not None or w["reset_at"] is not None for w in windows):
        return empty_quota("no_snapshot")
    return available_quota(observed, windows, [], [], [], now, reset_stale)


def build_cn_balances(extra, provider):
    out = []
    raw = extra.get(f"{provider}_balances")
    if isinstance(raw, list):
        for item in raw:
            if not isinstance(item, dict):
                continue
            currency = item.get("currency")
            if not isinstance(currency, str) or not currency.strip():
                currency = None
            balance = number(item.get("balance"))
            if currency is None and balance is None:
                continue
            out.append({"currency": currency, "balance": balance})
    if not out:
        balance = number(extra.get(f"{provider}_balance"))
        if balance is not None:
            currency = extra.get(f"{provider}_balance_currency")
            if not isinstance(currency, str) or not currency.strip():
                currency = None
            out.append({"currency": currency, "balance": balance})
    return out


def build_cn_quota(platform, extra, now):
    observed = latest_timestamp([
        extra.get(f"{platform}_usage_updated_at"),
        extra.get(f"{platform}_balance_updated_at"),
    ])
    windows = []
    reset_stale = False
    coding_specs = [
        ("5h", "5h", f"{platform}_5h_used_percent", f"{platform}_5h_reset_at", 300),
        ("weekly", "7d", f"{platform}_weekly_used_percent", f"{platform}_weekly_reset_at", 10080),
    ]
    for key, label, used_key, reset_key, default_minutes in coding_specs:
        used = percent_direct(extra.get(used_key))
        reset_at = normalize_timestamp(extra.get(reset_key))
        window, stale = make_quota_window(key, label, used, reset_at, default_minutes, observed, now)
        windows.append(window)
        reset_stale = reset_stale or stale
    if not any(w["used_percent"] is not None or w["reset_at"] is not None for w in windows):
        windows = []
        reset_stale = False
    balances = build_cn_balances(extra, platform)
    if not windows and not balances:
        return empty_quota("no_snapshot")
    return available_quota(observed, windows, [], balances, [], now, reset_stale)


def build_grok_quota(extra, now):
    billing = extra.get("grok_billing_snapshot")
    if not isinstance(billing, dict):
        billing = {}
    limits = build_grok_limits(extra)
    windows = []
    reset_stale = False
    billing_obs = normalize_timestamp(billing.get("updated_at"))
    if has_value(billing.get("usage_percent")) or has_value(billing.get("period_end")):
        period_type = billing.get("period_type")
        key = period_type if isinstance(period_type, str) and period_type.strip() else "billing"
        if str(period_type).lower() == "weekly":
            label = "7d"
        elif str(period_type).lower() == "monthly":
            label = "monthly"
        else:
            label = key
        period_start = parse_dt(billing.get("period_start"))
        period_end = parse_dt(billing.get("period_end"))
        minutes = None
        if period_start is not None and period_end is not None and period_end > period_start:
            minutes = int((period_end - period_start).total_seconds() // 60)
        reset_at = normalize_timestamp(billing.get("period_end"))
        used = percent_direct(billing.get("usage_percent"))
        window, stale = make_quota_window(key, label, used, reset_at, minutes, billing_obs, now)
        windows.append(window)
        reset_stale = stale
    obs_values = [billing_obs]
    for item in limits:
        obs_values.append(item.get("observed_at"))
    observed = latest_timestamp(obs_values)
    if not windows and not limits:
        return empty_quota("no_snapshot")
    return available_quota(observed, windows, limits, [], [], now, reset_stale)


def build_quota(platform, account_type, extra, now=None):
    if not isinstance(extra, dict):
        extra = {}
    if now is None:
        now = datetime.now(timezone.utc)
    if platform in CN_PLATFORMS:
        if account_type in {"apikey", "oauth", "setup-token"}:
            return build_cn_quota(platform, extra, now)
        return empty_quota("unsupported_account_type")
    if account_type in UNSUPPORTED_ACCOUNT_TYPES:
        return empty_quota("unsupported_account_type")
    if platform == "openai" and account_type == "oauth":
        return build_openai_quota(extra, now)
    if platform == "anthropic" and account_type in {"oauth", "setup-token"}:
        return build_anthropic_quota(extra, now)
    if platform == "grok" and account_type == "oauth":
        return build_grok_quota(extra, now)
    if platform in {"gemini", "antigravity"} and account_type == "oauth":
        return empty_quota("no_snapshot")
    return empty_quota("unsupported_account_type")


def build_group_account(r):
    extra = r["extra"] or {}
    if not isinstance(extra, dict):
        extra = {}
    account = {
        "id": r["id"],
        "name": r["name"],
        "short": short_name(r["name"], r["id"]),
        "platform": r["platform"],
        "type": r["type"],
        "status": r["status"],
        "schedulable": r["schedulable"],
        "last_used_at": iso(r["last_used_at"]),
        "h5": build_window(extra, "5h", group_mode=True),
        "d7": build_window(extra, "7d", group_mode=True),
        "quota_snapshot_at": codex_snapshot_at(extra),
        "quota": build_quota(r["platform"], r.get("type"), extra),
    }
    if r["platform"] == "grok":
        account["limits"] = build_grok_limits(extra)
        account["billing_period"] = build_grok_billing_period(extra)
        account["quota"]["limits"] = account["limits"]
    return account


@app.route("/api/groups")
def groups():
    if not is_authorized():
        return jsonify({"error": "unauthorized"}), 401

    out = {"generated_at": iso(datetime.now(timezone.utc)), "groups": []}
    if not ALLOWED_GROUP_IDS:
        return jsonify(out)

    c = conn()
    try:
        with c.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            cur.execute("""
                SELECT g.id, g.name, g.platform, g.sort_order,
                       COUNT(a.id) FILTER (
                           WHERE a.deleted_at IS NULL
                             AND a.status = 'active'
                             AND a.schedulable = true
                       ) AS account_count
                FROM groups g
                LEFT JOIN account_groups ag ON ag.group_id = g.id
                LEFT JOIN accounts a ON a.id = ag.account_id
                WHERE g.deleted_at IS NULL
                  AND g.status = 'active'
                  AND g.id = ANY(%s)
                GROUP BY g.id, g.name, g.platform, g.sort_order
                ORDER BY g.sort_order ASC, g.id ASC
            """, (sorted(ALLOWED_GROUP_IDS),))
            for r in cur.fetchall():
                out["groups"].append({
                    "id": r["id"],
                    "name": r["name"],
                    "platform": r["platform"],
                    "sort_order": r["sort_order"],
                    "account_count": int(r["account_count"] or 0),
                })
    finally:
        c.close()
    return jsonify(out)


def legacy_should_include(h5, d7):
    return not (h5["used_percent"] is None and d7["used_percent"] is None)


def build_legacy_account(r, extra, h5, d7):
    return {
        "id": r["id"],
        "name": r["name"],
        "short": short_name(r["name"], r["id"]),
        "platform": r["platform"],
        "status": r["status"],
        "schedulable": r["schedulable"],
        "h5": h5,
        "d7": d7,
        "last_used_at": iso(r["last_used_at"]),
        "quota": build_quota(r["platform"], r.get("type"), extra),
    }


def legacy_accounts_response():
    out = {"generated_at": iso(datetime.now(timezone.utc)), "accounts": []}
    # 只对「5h 窗口已真正开始（已用 > 0）」的账号触发刷新；
    # 5h 用量为 0 的空闲账号不探测：上游对空闲窗口恒返回满 5h，
    # 每轮探测会把 reset_at 顶回 now+5h，导致倒计时永远卡在 4h59m。
    try:
        _c = conn()
        with _c.cursor() as _cur:
            _cur.execute("SELECT id, extra FROM accounts WHERE deleted_at IS NULL")
            _rows = _cur.fetchall()
        _c.close()
        for _aid, _extra in _rows:
            if not isinstance(_extra, dict):
                continue
            _pct = _extra.get("codex_5h_used_percent", _extra.get("codex_primary_used_percent"))
            try:
                _active = _pct is not None and float(_pct) > 0
            except (TypeError, ValueError):
                _active = False
            if _active:
                trigger_refresh(_aid)
    except Exception as e:
        app.logger.warning(f"pre-refresh failed: {e}")
    c = conn()
    try:
        with c.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            cur.execute("""
                SELECT id, name, platform, type, status, schedulable, extra, last_used_at
                FROM accounts
                WHERE deleted_at IS NULL
                ORDER BY (last_used_at IS NULL), last_used_at DESC, id
            """)
            for r in cur.fetchall():
                extra = r["extra"] or {}
                if not isinstance(extra, dict):
                    continue
                h5 = build_window(extra, "5h")
                d7 = build_window(extra, "7d")
                if not legacy_should_include(h5, d7):
                    continue
                out["accounts"].append(build_legacy_account(r, extra, h5, d7))
    finally:
        c.close()

    return jsonify(out)


def group_accounts_response(raw_group_id):
    try:
        group_id = int(raw_group_id)
    except (TypeError, ValueError):
        return jsonify({"error": "invalid_group_id"}), 400
    if group_id <= 0:
        return jsonify({"error": "invalid_group_id"}), 400
    if group_id not in ALLOWED_GROUP_IDS:
        return jsonify({"error": "group_not_found"}), 404

    out = {
        "generated_at": iso(datetime.now(timezone.utc)),
        "group": None,
        "accounts": [],
    }
    c = conn()
    try:
        with c.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            cur.execute("""
                SELECT id, name, platform, status, sort_order
                FROM groups
                WHERE id = %s AND deleted_at IS NULL AND status = 'active'
            """, (group_id,))
            group = cur.fetchone()
            if group is None:
                return jsonify({"error": "group_not_found"}), 404
            out["group"] = {
                "id": group["id"],
                "name": group["name"],
                "platform": group["platform"],
            }
            cur.execute("""
                SELECT a.id, a.name, a.platform, a.type, a.status, a.schedulable,
                       a.extra, a.last_used_at
                FROM account_groups ag
                JOIN accounts a ON a.id = ag.account_id
                WHERE ag.group_id = %s
                  AND a.deleted_at IS NULL
                  AND a.status = 'active'
                  AND a.schedulable = true
                ORDER BY (a.last_used_at IS NULL), a.last_used_at DESC, a.id
            """, (group_id,))
            out["accounts"] = [build_group_account(r) for r in cur.fetchall()]
    finally:
        c.close()
    return jsonify(out)


@app.route("/api/accounts")
def accounts():
    if not is_authorized():
        return jsonify({"error": "unauthorized"}), 401
    group_id = request.args.get("group_id")
    if group_id is None:
        return legacy_accounts_response()
    return group_accounts_response(group_id)


@app.route("/api/usage")
def usage():
    if not is_authorized():
        return jsonify({"error": "unauthorized"}), 401

    out = {"generated_at": iso(datetime.now(timezone.utc)), "keys": []}
    c = conn()
    try:
        with c.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            cur.execute("""
                SELECT id, key, name, quota, quota_used,
                       rate_limit_5h, rate_limit_7d, usage_5h, usage_7d,
                       window_5h_start, window_7d_start, last_used_at
                FROM api_keys
                WHERE deleted_at IS NULL AND status = 'active'
                ORDER BY id
            """)
            for r in cur.fetchall():
                out["keys"].append({
                    "id": r["id"],
                    "name": r["name"] or (r["key"][:12] if r["key"] else str(r["id"])),
                    "quota": float(r["quota"] or 0),
                    "quota_used": float(r["quota_used"] or 0),
                    "h5": {
                        "limit": float(r["rate_limit_5h"] or 0),
                        "used": float(r["usage_5h"] or 0),
                        "window_start": iso(r["window_5h_start"]),
                    },
                    "d7": {
                        "limit": float(r["rate_limit_7d"] or 0),
                        "used": float(r["usage_7d"] or 0),
                        "window_start": iso(r["window_7d_start"]),
                    },
                    "last_used_at": iso(r["last_used_at"]),
                })
    finally:
        c.close()

    return jsonify(out)


@app.route("/healthz")
def healthz():
    return "ok"


if __name__ == "__main__":
    app.run(host="127.0.0.1", port=8099)
