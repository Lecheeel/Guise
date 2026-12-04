#!/usr/bin/env python3
"""Build Guise's searchable offline catalog from a pinned device list."""

import argparse
from contextlib import closing
import csv
import gzip
import hashlib
import io
from pathlib import Path
import shutil
import sqlite3
import tempfile
import unicodedata
from urllib.request import urlopen


SOURCE_URL = "https://storage.googleapis.com/play_public/supported_devices.csv"
SOURCE_DATE = "2026-12-03"
SOURCE_SHA256 = "ca6452657b09ce40b23aead090aedd479ee9c41691afbac4c02a7592f9a6aca5"
SOURCE_COLUMNS = ["Retail Branding", "Marketing Name", "Device", "Model"]
ASSET_NAME = f"catalog-v1-{SOURCE_DATE}.db.gz"
ASSET = Path(__file__).resolve().parents[1] / "app/src/main/assets/device-catalog" / ASSET_NAME


def search_key(text):
    return unicodedata.normalize("NFKD", text.casefold())


def load_rows(path):
    if path is None:
        with urlopen(SOURCE_URL, timeout=30) as response:
            source = response.read()
    else:
        source = path.read_bytes()
    if hashlib.sha256(source).hexdigest() != SOURCE_SHA256:
        raise ValueError("The input does not match the pinned device list")

    reader = csv.DictReader(io.StringIO(source.decode("utf-16")))
    if reader.fieldnames != SOURCE_COLUMNS:
        raise ValueError("The device list columns have changed")

    rows = set()
    for row in reader:
        retail_brand, marketing, codename, model = (row[key].strip() for key in SOURCE_COLUMNS)
        if not retail_brand or not model or not codename:
            continue
        rows.add((retail_brand, marketing or model, model, codename))
    return sorted(rows, key=lambda row: (search_key(row[1]), search_key(row[2]), row))


def build(path, rows):
    with closing(sqlite3.connect(path)) as db, db:
        db.executescript("""
            PRAGMA user_version = 1;
            CREATE TABLE devices (
                id INTEGER PRIMARY KEY,
                retail_brand TEXT NOT NULL,
                marketing_name TEXT NOT NULL,
                model TEXT NOT NULL,
                codename TEXT NOT NULL
            );
            CREATE INDEX devices_by_brand ON devices(retail_brand, id);
            CREATE VIRTUAL TABLE device_search USING fts4(
                retail_brand, marketing_name, model, codename,
                content='devices', tokenize=unicode61, prefix='2,3'
            );
        """)
        db.executemany("INSERT INTO devices VALUES (?, ?, ?, ?, ?)", ((i, *row) for i, row in enumerate(rows, 1)))
        db.execute("INSERT INTO device_search(device_search) VALUES ('rebuild')")
        db.execute("INSERT INTO device_search(device_search) VALUES ('optimize')")
        db.execute("ANALYZE")


def check(path, rows):
    with closing(sqlite3.connect(path)) as db:
        assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)
        actual = db.execute("SELECT retail_brand, marketing_name, model, codename FROM devices ORDER BY id").fetchall()
        assert actual == rows, "Published catalog data differs from the pinned source"
        assert db.execute("SELECT count(*) FROM device_search WHERE device_search MATCH 'rubens'").fetchone()[0] > 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, help="Path to the pinned UTF-16 CSV instead of downloading it")
    parser.add_argument("--check", action="store_true", help="Verify the bundled asset against the source")
    args = parser.parse_args()
    rows = load_rows(args.source)

    with tempfile.TemporaryDirectory() as directory:
        database = Path(directory) / "catalog.db"
        if args.check:
            with gzip.open(ASSET, "rb") as source, database.open("wb") as destination:
                shutil.copyfileobj(source, destination)
        else:
            build(database, rows)
            ASSET.parent.mkdir(parents=True, exist_ok=True)
            with ASSET.open("wb") as destination, gzip.GzipFile(filename="", fileobj=destination, mode="wb", mtime=0) as archive:
                with database.open("rb") as source:
                    shutil.copyfileobj(source, archive)
        check(database, rows)
    print(f"{len(rows):,} device variants across {len({row[0] for row in rows}):,} retail brands")


if __name__ == "__main__":
    main()
