#!/usr/bin/env python3
"""Sanitize Android `getprop` output for local offline ROM analysis.

Redacts per-device identifiers, hardware serials, network/ADB secrets, carrier/SIM info,
and personal device names while preserving ROM/framework/feature properties.

Usage:
    # Stream directly from rooted device (recommended; raw output never touches disk)
    adb shell "su -c getprop" | tr -d '\r' | python3 tools/sanitize_props.py --report > props.txt

    # Sanitize an existing file
    python3 tools/sanitize_props.py raw_prop.txt -o props.txt --report

    # Verify a sanitized file has no remaining unredacted sensitive entries
    python3 tools/sanitize_props.py --check props.txt
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

REDACTED = "REDACTED"

# Exact keys or prefixes known to be ROM-wide / non-personal and safe to keep.
SAFE_EXACT_KEYS = frozenset({
    "ro.adb.secure",
    "ro.boot.adbtradefed",
    "ro.boot.verifiedbootstate",
    "ro.boot.vbmeta.avb_version",
    "ro.boot.vbmeta.device_state",
    "ro.boot.vbmeta.hash_alg",
    "ro.boot.vbmeta.invalidate_on_error",
    "ro.boot.vbmeta.size",
    "ro.boot.vbmeta.digest",
    "ro.boot.vbmeta.public_key_digest",
    "ro.vendor.feature.show_secretzone_switch",
    "ro.vendor.feature.skip_password",
    "persist.sys.startcheckkeybox",
    "vendor.wlan.driver.version",
    "wifi.interface",
    "wifi.active.interface",
})

SAFE_PREFIXES = (
    "persist.device_config.",
    "init.svc.",
    "init.svc_debug_pid.",
    "ro.boottime.",
    "cache_key.",
    "ro.build.",
    "ro.system.build.",
    "ro.system_ext.build.",
    "ro.vendor.build.",
    "ro.vendor_dlkm.build.",
    "ro.product.build.",
    "ro.odm.build.",
    "ro.bootimage.build.",
)

# Ordered key-matching redaction rules: (rule_name, compiled_regex)
SENSITIVE_KEY_RULES: list[tuple[str, re.Pattern[str]]] = [
    (
        "device_serial",
        re.compile(
            r"(?:^|[._-])(?:serialno|serialnumber|serial|sno|psno|psn|bsn|msn|csn|ssn|dsn|pcba_?sn|pcb_?sn)(?:$|[._-])",
            re.I,
        ),
    ),
    (
        "hardware_uid",
        re.compile(
            r"(?:^|[._-])(?:emmcid|ufsid|cpuid|chipid|soc_?uid|dieid|efuse_?id|hwid|udid|oaid|vaid|aaid|gaid|adid|android_?id|device_?id)(?:$|[._-])",
            re.I,
        ),
    ),
    (
        "telephony_identity",
        re.compile(
            r"(?:^|[._-])(?:imei|meid|imsi|iccid|eid|msisdn|phone_?number)(?:$|[._-d])"
            r"|^gsm.(?:sim.)?operator."
            r"|^gsm.sim.state$"
            r"|^ril.iccid",
            re.I,
        ),
    ),
    (
        "network_or_adb_secret",
        re.compile(
            r"(?:^|[._-])(?:macaddr|btmac|wifimac|bdaddr|btaddr|bssid|mac|stable_secret|dhcp|ssid)(?:$|[._-d])"
            r"|^persist.adb.wifi.guid$"
            r"|^net.(?:hostname|bt.name|dnsd*)$"
            r"|^dhcp.",
            re.I,
        ),
    ),
    (
        "auth_or_personal_secret",
        re.compile(
            r"(?:^|[._-])(?:uuid|guid|token|secret|passwd|password|apikey|api_key|keybox|account|email)(?:$|[._-])",
            re.I,
        ),
    ),
]

# Value-based fallback detectors for unknown vendor keys.
SENSITIVE_VALUE_RULES: list[tuple[str, re.Pattern[str]]] = [
    ("value_mac", re.compile(r"(?<![0-9a-fA-F])(?:[0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}(?![0-9a-fA-F])")),
    ("value_uuid", re.compile(r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")),
    ("value_email", re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+.[A-Za-z]{2,}")),
    ("value_ipv6_secret", re.compile(r"^(?:[0-9a-fA-F]{4}:){7}[0-9a-fA-F]{4}$")),
    ("value_imei15", re.compile(r"^d{15}$")),
]


def parse_props(text: str) -> list[tuple[str | None, str, str]]:
    """Parse `getprop` output into a list of (key_or_None, value, raw_block).

    Preserves multi-line property values and passes through non-property lines untouched.
    """
    entries: list[tuple[str | None, str, str]] = []
    lines = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    if lines and lines[-1] == "":
        lines = lines[:-1]

    i = 0
    while i < len(lines):
        line = lines[i]
        m_single = re.match(r"^\[([^\]]+)\]: \[(.*)\]$", line)
        if m_single:
            entries.append((m_single.group(1), m_single.group(2), line))
            i += 1
            continue

        m_start = re.match(r"^\[([^\]]+)\]: \[(.*)$", line)
        if m_start:
            key = m_start.group(1)
            val_lines = [m_start.group(2)]
            raw_lines = [line]
            i += 1
            while i < len(lines):
                raw_lines.append(lines[i])
                if lines[i].endswith("]"):
                    val_lines.append(lines[i][:-1])
                    i += 1
                    break
                val_lines.append(lines[i])
                i += 1
            entries.append((key, "\n".join(val_lines), "\n".join(raw_lines)))
            continue

        entries.append((None, line, line))
        i += 1
    return entries


def match_redaction_rule(key: str, value: str) -> str | None:
    """Return the matched redaction rule name if (key, value) must be redacted, else None."""
    if not value or value == REDACTED:
        return None
    if key in SAFE_EXACT_KEYS or key.startswith(SAFE_PREFIXES):
        return None

    for rule_name, pattern in SENSITIVE_KEY_RULES:
        if pattern.search(key):
            return rule_name

    for rule_name, pattern in SENSITIVE_VALUE_RULES:
        if pattern.search(value):
            return rule_name

    return None


CROSS_SCRUB_RULES = frozenset({"device_serial", "hardware_uid"})
CROSS_SCRUB_KEYS = frozenset({"persist.adb.wifi.guid", "persist.netd.stable_secret"})


def sanitize_text(text: str) -> tuple[str, list[tuple[str, str]]]:
    """Sanitize `getprop` text; return (sanitized_text, list of (key, rule_name))."""
    entries = parse_props(text)
    out_items: list[tuple[str | None, str, str, bool]] = []
    redacted: list[tuple[str, str]] = []
    scrub_values: list[str] = []

    for key, value, raw in entries:
        if key is None:
            out_items.append((None, value, raw, False))
            continue
        rule = match_redaction_rule(key, value)
        if rule is not None:
            out_items.append((key, REDACTED, f"[{key}]: [{REDACTED}]", True))
            redacted.append((key, rule))
            if (rule in CROSS_SCRUB_RULES or key in CROSS_SCRUB_KEYS) and len(value) >= 8:
                scrub_values.append(value)
        else:
            out_items.append((key, value, raw, False))

    # Second pass: scrub high-entropy unique identifiers embedded in non-build properties.
    scrub_pats = [re.compile(re.escape(v), re.I) for v in dict.fromkeys(scrub_values)]
    final_lines: list[str] = []
    for key, value, raw, already_redacted in out_items:
        if key is None or already_redacted or not scrub_pats:
            final_lines.append(raw)
            continue
        if key in SAFE_EXACT_KEYS or key.startswith(SAFE_PREFIXES):
            final_lines.append(raw)
            continue
        if any(p.search(value) for p in scrub_pats):
            final_lines.append(f"[{key}]: [{REDACTED}]")
            redacted.append((key, "cross_prop_secret"))
        else:
            final_lines.append(raw)

    return "\n".join(final_lines) + ("\n" if final_lines else ""), redacted


def main() -> int:
    parser = argparse.ArgumentParser(description="Sanitize or audit Android getprop output.")
    parser.add_argument("input", nargs="?", help="Input prop file path (reads stdin if omitted).")
    parser.add_argument("-o", "--output", help="Output file path (writes stdout if omitted).")
    parser.add_argument("--in-place", action="store_true", help="Overwrite input file in place.")
    parser.add_argument("--report", action="store_true", help="Print redacted key summary to stderr (no raw values).")
    parser.add_argument("--check", action="store_true", help="Audit mode: exit 1 if any unredacted sensitive prop exists.")
    args = parser.parse_args()

    if args.in_place and (not args.input or args.output):
        parser.error("--in-place requires an input file and cannot be combined with -o/--output.")

    if args.input:
        raw_text = Path(args.input).read_text(encoding="utf-8", errors="replace")
    else:
        raw_text = sys.stdin.read()

    sanitized, hits = sanitize_text(raw_text)

    if args.check:
        if hits:
            print(f"FAIL: found {len(hits)} unredacted sensitive properties:", file=sys.stderr)
            for key, rule in hits:
                print(f"  - {key} ({rule})", file=sys.stderr)
            return 1
        print("OK: no unredacted sensitive properties detected.", file=sys.stderr)
        return 0

    if args.in_place:
        Path(args.input).write_text(sanitized, encoding="utf-8")
    elif args.output:
        Path(args.output).write_text(sanitized, encoding="utf-8")
    else:
        sys.stdout.write(sanitized)

    if args.report:
        print(f"Redacted {len(hits)} properties:", file=sys.stderr)
        for key, rule in hits:
            print(f"  - {key} ({rule})", file=sys.stderr)

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
