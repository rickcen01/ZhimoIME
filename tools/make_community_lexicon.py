"""Reproduce the bundled Wanxiang vocabulary, or refresh it with --update."""
import argparse
import gzip
import hashlib
import heapq
import io
import json
import re
import struct
import unicodedata
from datetime import datetime
from functools import cache
from pathlib import Path
from urllib.request import urlopen


ROOT = Path(__file__).resolve().parents[1]
ASSET = ROOT / "app/src/main/assets/community-lexicon.tsv.gz"
MANIFEST = ROOT / "updates/community-lexicon.json"
UPSTREAM = "amzxyz/rime-wanxiang-data"
SOURCE = "dicts/jichu.dict.yaml"
LIMIT = 24_000
# Reviewed notices for the original dictionary data. A scope change needs review.
NOTICES = {
    "LICENSE": "9e5f1b3c610b9c2da5c313bf81d577a7d1acec686bdb0384edefa6df0f90cd94",
    "LICENSE-SCOPE.md": "41ba4ac41b6a28a117c172dd22fc8cf31ff3902f79737cc22e22b9412af624f4",
    "NOTICE.md": "6c624b06a54d95ad2a33a3200481107f9f8d029dd3e7a224988653daa04bca13",
}
HAN_WORD = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff]{2,8}")
# These short stems reserve space for language used online. The words themselves,
# their readings and their weights all have to occur in the upstream dictionary.
TOPICS = frozenset("""
弹幕 直播 主播 短视频 短剧 短片 微博 热搜 热榜 话题 流量 粉丝 剪辑
带货 下单 网购 电商 秒杀 拼团 种草 拔草 网红 博主 达人 自媒体 网友
点赞 打卡 刷屏 转发 评论区 二创 整活 玩梗 破防 出圈 爆款 联名 同人
追剧 追番 追星 综艺 动漫 漫展 表情包 攻略 电竞 游戏 手游 开黑 联机
网游 直播间 智能 人工智能 算力 开源 算法 芯片 模型 大模型 智能体
多模态 云端 自动驾驶 新能源 数码 平台 推荐系统 虚拟现实 数字人 机器人
低空经济 大语言模型 生成式 情绪价值 打工人 搭子 松弛感 显眼包 内卷
躺平 摸鱼 社恐 反向消费 平替 沉浸式 烟火气 元宇宙 具身智能 谷子经济
""".split())
TOPIC_PATTERN = re.compile("|".join(sorted(TOPICS)))


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def download(url, max_bytes):
    with urlopen(url, timeout=120) as response:
        data = response.read(max_bytes + 1)
    if len(data) > max_bytes:
        raise ValueError(f"Source exceeds the download limit: {url}")
    return data


def upstream_file(commit, name, cache_dir, max_bytes):
    if not re.fullmatch("[0-9a-f]{40}", commit):
        raise ValueError("Expected a full upstream Git commit")
    cached = cache_dir / (commit + "-" + Path(name).name) if cache_dir else None
    if cached and cached.exists():
        if cached.stat().st_size > max_bytes:
            raise ValueError(f"Oversized cache file: {cached}")
        return cached.read_bytes()
    data = download(f"https://raw.githubusercontent.com/{UPSTREAM}/{commit}/{name}", max_bytes)
    if cached:
        cached.parent.mkdir(exist_ok=True, parents=True)
        cached.write_bytes(data)
    return data


@cache
def untoned(syllable):
    # Decompose ü tones first so lǜ and nüè retain the umlaut as v.
    decomposed = unicodedata.normalize("NFD", syllable).replace("u\u0308", "v")
    return "".join(ch for ch in decomposed if not unicodedata.combining(ch))


def native_vocabulary():
    # Same token table layout as sime::Dict::Load in third_party/sime/src/dict.cc.
    native = (ROOT / "third_party/sime/save/sime.dict").read_bytes()
    count, start, end, _, size = struct.unpack_from("<5I", native)
    if len(native) != size:
        raise ValueError("Invalid native dictionary header")
    tokens = native[start:end].decode("utf-32-le").split("\0")
    if len(tokens) < count or any(tokens[count:]):
        raise ValueError("Invalid native token table")
    return set(tokens[:count])


def top(heap, capacity, row):
    if len(heap) < capacity:
        heapq.heappush(heap, row)
    elif row > heap[0]:
        heapq.heapreplace(heap, row)


def select_rows(raw):
    java = (ROOT / "app/src/main/java/dev/zhimo/ime/core/Syllables.java").read_text(encoding="utf-8")
    alphabet = set(re.search(r'"([a-z ]+)"\.split', java)[1].split())
    known = native_vocabulary()
    common, gaps, topical, topic_roots = [], [], [], []
    for line in io.TextIOWrapper(io.BytesIO(raw), encoding="utf-8"):
        columns = line.rstrip("\r\n").split("\t")
        if len(columns) != 3:
            continue
        word, reading, number = columns
        if not HAN_WORD.fullmatch(word) or not number.isdecimal():
            continue
        syllables = [untoned(s) for s in reading.split()]
        if len(word) != len(syllables) or any(s not in alphabet for s in syllables):
            continue
        weight = int(number)
        if weight <= 0:
            continue
        row = weight, word, "'".join(syllables)
        top(common, LIMIT, row)
        if word not in known:
            top(gaps, LIMIT, row)
        if word in TOPICS:
            topic_roots.append(row)
        elif TOPIC_PATTERN.search(word):
            top(topical, 4_000, row)

    selected = {}

    def take(pool, total):
        for weight, word, reading in sorted(pool, reverse=True):
            if len(selected) >= total:
                break
            selected.setdefault((word, reading), min(weight, 1_000_000))

    take(topic_roots + topical, 4_100)
    # Keep high-frequency everyday spellings available to the typo matcher too.
    take(common, 10_000)
    take(gaps, LIMIT)
    take(common, LIMIT)
    if len(selected) != LIMIT:
        raise ValueError(f"Unexpected vocabulary coverage: {len(selected)}")
    ordered = sorted(selected.items(), key=lambda item: (-item[1], item[0]))
    return "".join(f"{word}\t{code}\t{weight}\n" for (word, code), weight in ordered).encode()


def package(data):
    stream = io.BytesIO()
    with gzip.GzipFile(fileobj=stream, mode="wb", compresslevel=9, mtime=0) as zipped:
        zipped.write(data)
    return stream.getvalue()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--update", action="store_true", help="track the latest upstream dictionary revision")
    parser.add_argument("--cache-dir", type=Path, help="reuse downloaded files at immutable commits")
    args = parser.parse_args()
    previous = json.loads(MANIFEST.read_bytes()) if MANIFEST.exists() else {}
    if args.update:
        url = f"https://api.github.com/repos/{UPSTREAM}/commits?sha=wanxiang&path={SOURCE}&per_page=1"
        latest = json.loads(download(url, 1_000_000))[0]
        commit = latest["sha"]
        date = latest["commit"]["committer"]["date"]
    else:
        commit, date = previous["sourceCommit"], previous["sourceDate"]
    if previous and sha256(ASSET.read_bytes()) != previous["sha256"]:
        raise ValueError("The checked-in pack does not match its manifest")
    if args.update and previous.get("sourceCommit") == commit:
        print(f"Up to date at {commit}")
        return
    for name, digest in NOTICES.items():
        if sha256(upstream_file(commit, name, args.cache_dir, 128_000)) != digest:
            raise ValueError(f"Review upstream licensing changes in {name}")
    raw = upstream_file(commit, SOURCE, args.cache_dir, 96 * 1024 * 1024)
    raw_hash = sha256(raw)
    if args.update:
        url = f"https://api.github.com/repos/{UPSTREAM}/contents/{SOURCE}?ref={commit}"
        info = json.loads(download(url, 1_000_000))
        blob = hashlib.sha1(f"blob {len(raw)}\0".encode())
        blob.update(raw)
        if blob.hexdigest() != info["sha"] or len(raw) != info["size"]:
            raise ValueError("Downloaded dictionary does not match the upstream commit")
    elif raw_hash != previous["sourceSha256"]:
        raise ValueError("Upstream dictionary digest mismatch")
    data = select_rows(raw)
    packed = package(data)
    manifest = {
        "schema": 1,
        "version": int(datetime.fromisoformat(date.replace("Z", "+00:00")).timestamp()),
        "entries": LIMIT,
        "bytes": len(packed),
        "sha256": sha256(packed),
        "source": f"https://github.com/{UPSTREAM}/blob/{commit}/{SOURCE}",
        "sourceCommit": commit,
        "sourceDate": date,
        "sourceSha256": raw_hash,
        "attribution": "amzxyz 与万象拼音贡献者，知墨筛选、去声调及权重限幅",
        "license": "CC-BY-4.0",
    }
    if not args.update:
        if manifest != previous or packed != ASSET.read_bytes():
            raise ValueError("Generated pack differs from the checked-in release")
        print(f"Reproduced {LIMIT} entries at {commit}")
        return
    if previous and gzip.decompress(ASSET.read_bytes()) == data:
        print("No selected words or weights changed")
        return
    if manifest["version"] <= previous.get("version", 0):
        raise ValueError("Refusing to publish a non-increasing data version")
    ASSET.write_bytes(packed)
    MANIFEST.write_bytes((json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode())
    print(f"Published {LIMIT} entries in {len(packed)} bytes at {commit}")


if __name__ == "__main__":
    main()
