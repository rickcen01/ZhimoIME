"""Build the optional Wanxiang dictionary as a read-only SQLite file for Android."""
import argparse
import gzip
import hashlib
import json
import re
import shutil
import sqlite3
import tempfile
import zlib
from contextlib import closing
from datetime import datetime
from pathlib import Path
from urllib.request import urlopen

from make_community_lexicon import NOTICES, ROOT, UPSTREAM, sha256, untoned


MANIFEST = ROOT / "updates/extended-lexicon.json"
PARTS = ROOT / "updates/extended-lexicon"
SOURCES = ("jichu", "duoyin", "diming", "mingren", "yiren", "huaxue", "yaopin",
           "yixue", "wuzhong", "shici", "fangyan", "taifeng")
PATHS = [f"dicts/{name}.dict.yaml" for name in SOURCES]
CHUNK = 8 * 1024 * 1024
WORD = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff]{2,16}")
KEYPAD = str.maketrans("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999")
APPLICATION_ID = 1515015500


def api(path):
    with urlopen(f"https://api.github.com/repos/{UPSTREAM}/{path}", timeout=60) as response:
        return json.load(response)


def read_source(commit, file, directory, limit):
    if directory:
        path = directory / file
        if path.stat().st_size > limit:
            raise ValueError(f"Oversized source: {file}")
        return path.read_bytes()
    with urlopen(f"https://raw.githubusercontent.com/{UPSTREAM}/{commit}/{file}", timeout=180) as response:
        data = response.read(limit + 1)
        if len(data) > limit:
            raise ValueError(f"Oversized source: {file}")
        return data


def syllables():
    java = (ROOT / "app/src/main/java/dev/zhimo/ime/core/Syllables.java").read_text(encoding="utf-8")
    return set(re.search(r'"([a-z ]+)"\.split', java)[1].split())


def rows(raw, inventory, stats, unweighted):
    # The source table begins after the Rime YAML header terminator.
    stream = iter(raw.splitlines())
    if not any(line == b"..." for line in stream):
        raise ValueError("Missing Rime dictionary header")
    for line in stream:
        if not line or line.startswith(b"#"):
            continue
        stats["rawRows"] += 1
        parts = line.decode("utf-8").split("\t")
        if len(parts) == 2 and unweighted:
            parts.append("1")
        if len(parts) != 3:
            continue
        word, reading, weight = parts
        if not WORD.fullmatch(word) or not weight.isdecimal() or int(weight) < 1:
            continue
        py = [untoned(s) for s in reading.split()]
        if len(py) != len(word) or any(s not in inventory for s in py):
            continue
        stats["acceptedRows"] += 1
        yield word, "'".join(py), min(int(weight), 1_000_000)


def source_database(folder, commit, directory, blobs, previous_inputs):
    workspace = folder / "readings.sqlite"
    inventory = syllables()
    provenance = []
    with closing(sqlite3.connect(workspace)) as staging:
        staging.execute("PRAGMA journal_mode=OFF")
        staging.execute("PRAGMA synchronous=OFF")
        staging.execute("PRAGMA cache_size=-65536")
        staging.execute("CREATE TABLE readings(term TEXT, py TEXT, weight INTEGER, PRIMARY KEY(term,py)) WITHOUT ROWID")
        for file in PATHS:
            raw = read_source(commit, file, directory, 120 * 1024 * 1024)
            blob = hashlib.sha1(f"blob {len(raw)}\0".encode())
            blob.update(raw)
            digest = sha256(raw)
            if blobs[file] != blob.hexdigest() or (previous_inputs and digest != previous_inputs[file]["sha256"]):
                raise ValueError(f"Source mismatch at {commit}: {file}")
            record = dict(path=file, gitBlob=blobs[file], sha256=digest, rawRows=0, acceptedRows=0)
            staging.executemany("INSERT INTO readings VALUES (?,?,?) ON CONFLICT(term,py) DO UPDATE "
                                "SET weight=max(weight,excluded.weight)",
                                rows(raw, inventory, record, file == "dicts/fangyan.dict.yaml"))
            provenance.append(record)
            print(file, record["acceptedRows"], flush=True)
        staging.commit()
    return workspace, provenance


def build_database(workspace, output):
    db = sqlite3.connect(output)
    try:
        db.execute("PRAGMA page_size=4096")
        db.execute("PRAGMA journal_mode=OFF")
        db.execute("PRAGMA synchronous=OFF")
        db.execute("PRAGMA cache_size=-65536")
        db.execute(f"PRAGMA application_id={APPLICATION_ID}")
        db.execute("PRAGMA user_version=1")
        db.execute("CREATE TABLE words(id INTEGER PRIMARY KEY, term TEXT NOT NULL, py TEXT NOT NULL, "
                   "weight INTEGER NOT NULL, flat TEXT NOT NULL, initials TEXT NOT NULL, t9 TEXT NOT NULL)")
        db.execute("ATTACH DATABASE ? AS input", (str(workspace),))
        db.create_function("heads", 1, lambda code: "".join(s[0] for s in code.split("'")))
        db.create_function("digits", 1, lambda flat: flat.translate(KEYPAD))
        db.execute("INSERT INTO words(term,py,weight,flat,initials,t9) "
                   "SELECT term,py,weight,replace(py,'''',''),heads(py),digits(replace(py,'''','')) "
                   "FROM input.readings ORDER BY term,py")
        entries = db.execute("SELECT count(*) FROM input.readings").fetchone()[0]
        unique = db.execute("SELECT count(DISTINCT term) FROM input.readings").fetchone()[0]
        for column in ("flat", "initials", "t9"):
            db.execute(f"CREATE INDEX idx_{column} ON words({column},weight DESC,id)")
        db.commit()
        assert db.execute("SELECT max(id) FROM words").fetchone()[0] == entries
        if db.execute("PRAGMA quick_check").fetchone() != ("ok",):
            raise ValueError("SQLite validation failed")
        return entries, unique
    finally:
        db.close()


def file_digest(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def compress(db, zipped):
    with zipped.open("wb") as out, gzip.GzipFile(filename="", mode="wb", fileobj=out, compresslevel=6, mtime=0) as gz:
        with db.open("rb") as raw:
            shutil.copyfileobj(raw, gz, length=1024 * 1024)


def part_name(i):
    return f"part-{i:03d}"


def split(zipped, folder):
    folder.mkdir(exist_ok=True)
    result = []
    with zipped.open("rb") as stream:
        while piece := stream.read(CHUNK):
            (folder / part_name(len(result))).write_bytes(piece)
            result.append(dict(bytes=len(piece), sha256=sha256(piece)))
    return result


def publish_parts(source, count):
    PARTS.mkdir(exist_ok=True)
    for i in range(count):
        name = part_name(i)
        tmp = PARTS / (name + ".tmp")
        shutil.copyfile(source / name, tmp)
        tmp.replace(PARTS / name)
    for path in PARTS.glob("part-[0-9][0-9][0-9]"):
        if int(path.name[-3:]) >= count:
            path.unlink()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--update", action="store_true", help="check the approved upstream and build a changed release")
    mode.add_argument("--materialize", action="store_true", help="regenerate the pinned manifest's verified parts")
    parser.add_argument("--source-dir", type=Path, help="existing checkout/export of the pinned upstream dictionary")
    args = parser.parse_args()
    old = json.loads(MANIFEST.read_bytes()) if MANIFEST.exists() else {}
    previous_inputs = {item["path"]: item for item in old.get("inputs", [])}
    if args.update:
        latest = api("commits?sha=wanxiang&path=dicts&per_page=1")[0]
        commit, date = latest["sha"], latest["commit"]["committer"]["date"]
    else:
        commit, date = old["sourceCommit"], old["sourceDate"]
    if not re.fullmatch("[0-9a-f]{40}", commit):
        raise ValueError("Invalid source commit")
    if args.update and old.get("sourceCommit") == commit:
        print(f"Already at {commit}")
        return
    for file, expected in NOTICES.items():
        if sha256(read_source(commit, file, args.source_dir, 128_000)) != expected:
            raise ValueError(f"Review upstream license changes in {file}")
    if args.update:
        tree = {entry["path"]: entry["sha"] for entry in api(f"contents/dicts?ref={commit}")}
        blobs = {file: tree[file] for file in PATHS}
        if blobs == {file: info["gitBlob"] for file, info in previous_inputs.items()}:
            print("Selected source files unchanged")
            return
    else:
        blobs = {file: item["gitBlob"] for file, item in previous_inputs.items()}
    version = int(datetime.fromisoformat(date.replace("Z", "+00:00")).timestamp())
    if args.update and version <= old.get("version", 0):
        raise ValueError("Refusing to publish a non-increasing version")
    with tempfile.TemporaryDirectory(prefix="zhimo-extended-") as tmp:
        folder = Path(tmp)
        staging, inputs = source_database(folder, commit, args.source_dir, blobs,
                                          previous_inputs if args.materialize else {})
        db, archive = folder / "words.sqlite", folder / "words.gz"
        entries, unique = build_database(staging, db)
        if unique < 1_000_000:
            raise ValueError("Unexpected reduction in dictionary coverage")
        compress(db, archive)
        parts = split(archive, folder / "parts")
        manifest = dict(schema=1, version=version, sourceDate=date, sourceCommit=commit,
                        entries=entries, uniqueWords=unique, bytes=archive.stat().st_size,
                        sha256=file_digest(archive), expandedBytes=db.stat().st_size,
                        expandedSha256=file_digest(db), parts=parts, inputs=inputs,
                        sqliteVersion=sqlite3.sqlite_version, zlibVersion=zlib.ZLIB_RUNTIME_VERSION,
                        source=f"https://github.com/{UPSTREAM}/tree/{commit}/dicts",
                        attribution="amzxyz 与万象拼音贡献者，知墨筛选、去声调、去重并构建索引",
                        license="CC-BY-4.0")
        if args.materialize and manifest != old:
            raise ValueError(f"Pinned output differs. Use SQLite {old['sqliteVersion']} / zlib {old['zlibVersion']}.")
        publish_parts(folder / "parts", len(parts))
        if args.update:
            temp_manifest = MANIFEST.with_suffix(".json.tmp")
            temp_manifest.write_bytes((json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode())
            temp_manifest.replace(MANIFEST)
        print(f"{entries:,} readings, {unique:,} distinct terms, {manifest['bytes']:,} compressed bytes")


if __name__ == "__main__":
    main()
