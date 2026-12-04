#!/usr/bin/env python3
"""Build the offline carrier catalog from the pinned MCC/MNC dataset."""

import argparse
import hashlib
import json
from pathlib import Path
import re
from urllib.request import urlopen


REVISION = "97bc165252bb9bb5b37946898ec556c29a38feb8"
SOURCE = f"https://raw.githubusercontent.com/pbakondy/mcc-mnc-list/{REVISION}/mcc-mnc-list.json"
SOURCE_SHA256 = "42b5a970ce0fe1046428bc6aeadc3ae0459abccaec6efb907dc7a00ecaa5fa45"
CATALOG = Path(__file__).resolve().parents[1] / "app/src/main/assets/carrier/operators.json"
ACTIVE_STATUS = {"Operational": 0, "Temporary operational": 1}


def convert(source):
    if hashlib.sha256(source).hexdigest() != SOURCE_SHA256:
        raise ValueError("The input does not match the pinned carrier dataset")
    operators = {}
    for record in json.loads(source):
        status = ACTIVE_STATUS.get(record["status"])
        if record["type"] != "National" or status is None:
            continue
        mcc, mnc = record["mcc"] or "", record["mnc"] or ""
        if not re.fullmatch(r"[0-9]{3}", mcc) or not re.fullmatch(r"[0-9]{2,3}", mnc):
            continue
        brand = (record["brand"] or "").strip()
        name = brand or (record["operator"] or "").strip()
        if not name:
            continue
        for country in (record["countryCode"] or "").split("/"):
            if re.fullmatch(r"[A-Z]{2}", country):
                key = country.lower(), mcc + mnc
                choice = status, not bool(brand), name.casefold(), name
                existing = operators.get(key)
                if existing is None or choice < existing:
                    operators[key] = choice
    return [dict(country=country, plmn=plmn, name=choice[-1]) for (country, plmn), choice in sorted(operators.items())]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, help="local copy of the pinned source document")
    parser.add_argument("--check", action="store_true", help="verify the bundled catalog without changing it")
    args = parser.parse_args()
    if args.source:
        source = args.source.read_bytes()
    else:
        with urlopen(SOURCE, timeout=25) as response:
            source = response.read()
    operators = convert(source)
    records = ",\n".join("  " + json.dumps(row, ensure_ascii=False, separators=(",", ":")) for row in operators)
    snapshot = f"[\n{records}\n]\n"
    if args.check:
        if CATALOG.read_text(encoding="utf-8") != snapshot:
            parser.exit(1, "Bundled carrier data differs from the pinned source.\n")
    else:
        CATALOG.write_text(snapshot, encoding="utf-8", newline="\n")
    print(f"{len(operators)} operators across {len({row['country'] for row in operators})} regions")


if __name__ == "__main__":
    main()
