"""Regenerate the offline English trie from the pinned AOSP LatinIME dictionary."""
import argparse
import base64
import gzip
import hashlib
from pathlib import Path
import re
import struct
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
REVISION = '127336e9f29d69607eab55982324b210279ae8c5'
URL = ('https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/'
       + REVISION + '/dictionaries/en_US_wordlist.combined.gz?format=TEXT')
SHA = '0f78dd455b532be169a23f233227b811fabced4b5bd7fc9c40cc05839793bcbd'

# Current product names, case-sensitive spellings and frequently typed chat words.
EXTRA = """
185 hello thanks OK AI
176 world please love good morning yes sorry happy today welcome friend work great time people like
170 help home night really thank tomorrow message English China money computer phone music video school
166 beautiful amazing email information photo birthday game family problem learning meeting weekend travel
161 keyboard language dictionary internet programming developer software technology download design project office
155 camera business update account network awesome together address shopping password available application
151 Android iPhone iPad macOS iOS Windows Google Microsoft WeChat GitHub ChatGPT OpenAI DeepSeek
148 WiFi Bluetooth Java Python JavaScript TypeScript Linux Gmail YouTube Instagram WhatsApp TikTok Telegram
146 GitLab Studio Kotlin Docker Flutter React Vue Chrome Safari Zoom Discord Facebook Twitter Netflix
143 API URL HTML HTTP HTTPS USB CPU GPU PDF JSON SQL VPN APK PC Mac GPT SDK ID
140 Spotify LinkedIn Steam Code Codex Claude Gemini Copilot Huawei Xiaomi Samsung Tencent Alibaba
138 QQ Taobao Alipay Douyin Weibo Bilibili Excel Word PowerPoint App Store
"""

def vocabulary(source):
    if hashlib.sha256(source).hexdigest() != SHA:
        raise ValueError('Unexpected AOSP dictionary revision')
    words = {}
    for line in gzip.decompress(source).decode('utf8').splitlines():
        match = re.fullmatch(r' word=([A-Za-z]{2,24}),f=(\d+),flags=([^,]*)(?:,.*)?', line)
        if not match:
            continue
        word, freq, flags = match.groups()
        if int(freq) < 12 or flags not in ('', 'hand-added', 'technical', 'abbreviation'):
            continue
        key = word.lower()
        if key not in words or int(freq) > words[key][0]:
            words[key] = (int(freq), word)
    for line in EXTRA.strip().splitlines():
        freq, *values = line.split()
        for word in values:
            key = word.lower()
            if key not in words or int(freq) > words[key][0]:
                words[key] = (int(freq), word)
    for word in 'ChatGPT GitHub GitLab iPhone Android WeChat WiFi Google OpenAI Python'.split():
        words[word.lower()] = (max(158, words[word.lower()][0]), word)
    words['apple'] = (170, 'apple')
    return words


def build(words):
    # Pre-order numbering permits pruning an entire prefix with one integer.
    root = {}
    names = bytearray(b'\x00')
    for key, (freq, name) in sorted(words.items()):
        node = root
        for c in key:
            node = node.setdefault(c, {})
        node[''] = len(names)
        names.extend(bytes([freq, len(name)]) + name.encode('ascii'))
    nodes = []

    def emit(letter, node):
        index = len(nodes)
        nodes.append(None)
        exact = node.get('', 0)
        winner = exact
        for child in sorted(node):
            if not child:
                continue
            other = emit(ord(child), node[child])
            if not winner or names[other] - 7 * names[other + 1] > names[winner] - 7 * names[winner + 1]:
                winner = other
        nodes[index] = (letter << 24 | len(nodes), exact, winner)
        return winner

    emit(0, root)
    assert len(nodes) < 1 << 24
    output = bytearray(struct.pack('>4sIII', b'ZEN1', len(words), len(nodes), len(names)))
    for node in nodes:
        output.extend(struct.pack('>III', *node))
    output.extend(names)
    return output


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, help='Local copy of en_US_wordlist.combined.gz')
    args = parser.parse_args()
    source = args.source.read_bytes() if args.source else base64.b64decode(urllib.request.urlopen(URL, timeout=60).read())
    words = vocabulary(source)
    target = ROOT / 'app/src/main/assets/english.trie.gz'
    with target.open('wb') as raw, gzip.GzipFile(filename='', fileobj=raw, mode='wb', mtime=0, compresslevel=6) as out:
        out.write(build(words))
    print(len(words), 'words,', target.stat().st_size, 'bytes, sha256', hashlib.sha256(target.read_bytes()).hexdigest())
