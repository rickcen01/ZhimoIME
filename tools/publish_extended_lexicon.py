"""Check or publish immutable extended-lexicon parts without changing the main branch."""
import argparse
import base64
import hashlib
import http.client
import json
import os
import re
import subprocess
import time
import urllib.error
import urllib.request
import zlib
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlsplit


ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "updates/extended-lexicon.json"
REPO = "rickcen01/ZhimoIME"
GH_API = f"https://api.github.com/repos/{REPO}"
GL_REMOTE = f"https://gitlab.com/{REPO}.git"
GL_FILES = "https://gitlab.com/api/v4/projects/rickcen01%2FZhimoIME/repository/files"
PART_BYTES = 8 * 1024**2


def git(*args, data=None, env=None):
    return subprocess.check_output(["git", *args], cwd=ROOT, input=data, env=env).decode().strip()


def positive(value):
    return type(value) is int and value > 0


def digest(value):
    return isinstance(value, str) and bool(re.fullmatch("[a-f0-9]{64}", value))


def part_bytes(path, part):
    size = part["bytes"]
    if not positive(size) or size > PART_BYTES or not digest(part["sha256"]):
        raise ValueError(f"Invalid part metadata: {path.name}")
    with path.open("rb") as stream:
        data = stream.read(size + 1)
    if len(data) != size or hashlib.sha256(data).hexdigest() != part["sha256"]:
        raise ValueError(f"Corrupt local part: {path.name}")
    return data


def validate(manifest):
    m = json.loads(manifest.read_bytes())
    parts = m["parts"]
    if (m["schema"] != 1 or not all(positive(m[k]) for k in ("version", "entries", "uniqueWords", "bytes", "expandedBytes"))
            or m["uniqueWords"] > m["entries"] or not digest(m["sha256"]) or not digest(m["expandedSha256"])
            or not isinstance(parts, list) or not 1 <= len(parts) <= 1000):
        raise ValueError("Invalid lexicon manifest")
    inflater = zlib.decompressobj(31)
    compressed, expanded = hashlib.sha256(), hashlib.sha256()
    packed_size, plain_size = 0, 0
    paths = []
    header = bytearray()
    for index, part in enumerate(parts):
        path = manifest.with_suffix("") / f"part-{index:03d}"
        data = part_bytes(path, part)
        compressed.update(data)
        packed_size += len(data)
        while data:
            block = inflater.decompress(data, 256 * 1024)
            data = inflater.unconsumed_tail
            if inflater.unused_data:
                raise ValueError("Trailing data after gzip stream")
            header.extend(block[:16 - len(header)])
            plain_size += len(block)
            if plain_size > m["expandedBytes"]:
                raise ValueError("Expanded lexicon exceeds declared size")
            expanded.update(block)
        paths.append(path)
    if (packed_size != m["bytes"] or compressed.hexdigest() != m["sha256"] or not inflater.eof
            or header != b"SQLite format 3\0" or plain_size != m["expandedBytes"] or expanded.hexdigest() != m["expandedSha256"]):
        raise ValueError("Gzip or SQLite payload differs from manifest")
    return m, paths


class SafeRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if urlsplit(newurl).scheme != "https":
            raise ValueError("Expected HTTPS")
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected and urlsplit(req.full_url).netloc != urlsplit(newurl).netloc:
            redirected.remove_header("Authorization")
        return redirected


opener = urllib.request.build_opener(SafeRedirect)


def github_token():
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if token:
        return token
    raw = git("-c", "credential.interactive=never", "credential", "fill",
              data=b"protocol=https\nhost=github.com\nusername=rickcen01\n\n")
    return dict(line.split("=", 1) for line in raw.splitlines() if "=" in line)["password"]


def api(token, url, body=None):
    if urlsplit(url).hostname not in {"api.github.com", "uploads.github.com"}:
        raise ValueError("Unrecognized GitHub API host")
    binary = isinstance(body, bytes)
    headers = {"Authorization": "Bearer " + token, "Accept": "application/vnd.github+json",
               "User-Agent": "Zhimo-Lexicon-Publisher", "Content-Type": "application/octet-stream" if binary else "application/json"}
    data = body if body is None or binary else json.dumps(body).encode()
    req = urllib.request.Request(url, headers=headers, data=data)
    with opener.open(req, timeout=120) as response:
        return json.load(response)


def github(m, paths, tag):
    token = github_token()
    try:
        release = api(token, f"{GH_API}/releases/tags/{tag}")
    except urllib.error.HTTPError as e:
        if e.code != 404:
            raise
        body = (f"知墨可选离线扩展词库，{m['entries']:,} 条词形与拼音记录。\n\n"
                f"词库来自 amzxyz 与万象拼音贡献者，以 CC BY 4.0 许可发布。知墨筛选汉字词形、去除声调并生成 SQLite 索引。"
                f"\n\n[原始词表](https://github.com/amzxyz/rime-wanxiang-data/tree/{m['sourceCommit']}/dicts) · "
                f"[许可](https://creativecommons.org/licenses/by/4.0/)\n\n整包 SHA-256 `{m['sha256']}`")
        release = api(token, f"{GH_API}/releases", {"tag_name": tag, "target_commitish": git("rev-parse", "HEAD"),
                      "name": f"扩展拼音词库 {m['version']}", "body": body, "prerelease": True, "make_latest": "false"})
    if release["tag_name"] != tag or release["draft"] or not release["prerelease"]:
        raise ValueError("Release is not a public lexicon prerelease")
    asset_url = f"{GH_API}/releases/{release['id']}/assets"
    known = {}
    for page in range(1, 12):
        assets = api(token, f"{asset_url}?per_page=100&page={page}")
        known.update((asset["name"], asset) for asset in assets)
        if len(assets) < 100:
            break
    if set(known) - {path.name for path in paths}:
        raise ValueError("Release has unexpected assets")
    for path, part in zip(paths, m["parts"]):
        existing = known.get(path.name)
        if existing:
            expected = "sha256:" + part["sha256"]
            if (existing["size"] != part["bytes"] or existing["state"] != "uploaded"
                    or existing.get("digest") not in (None, expected)):
                raise ValueError(f"Conflicting immutable GitHub asset: {path.name}")
            continue
        url = f"https://uploads.github.com/repos/{REPO}/releases/{release['id']}/assets?name={path.name}"
        api(token, url, part_bytes(path, part))


def gitlab_env():
    env = os.environ.copy()
    token = env.get("LEXICON_GITLAB_TOKEN")
    if token:
        auth = base64.b64encode(("oauth2:" + token).encode()).decode()
        index = int(env.get("GIT_CONFIG_COUNT", 0))
        env.update({"GIT_CONFIG_COUNT": str(index + 1), f"GIT_CONFIG_KEY_{index}": "http.https://gitlab.com/.extraheader",
                    f"GIT_CONFIG_VALUE_{index}": "Authorization: Basic " + auth})
    return env


def gitlab(m, paths, tag):
    lines = []
    for path, part in zip(paths, m["parts"]):
        blob = git("hash-object", "-w", "--stdin", data=part_bytes(path, part))
        lines.append(f"100644 blob {blob}\t{path.name}\n")
    tree = git("mktree", data="".join(lines).encode())
    env = gitlab_env()
    timestamp = datetime.fromtimestamp(m["version"], timezone.utc).isoformat()
    for role in ("AUTHOR", "COMMITTER"):
        env.update({f"GIT_{role}_NAME": "ZhimoIME releases", f"GIT_{role}_EMAIL": "releases@zhimo.invalid",
                    f"GIT_{role}_DATE": timestamp})
    commit = git("commit-tree", tree, "-m", f"{tag}\n\nSHA-256 {m['sha256']}", env=env)
    ref = "refs/tags/" + tag
    existing = git("ls-remote", "--refs", GL_REMOTE, ref, env=env)
    if existing and existing.split()[0] != commit:
        raise ValueError("GitLab part tag already exists with different contents")
    if not existing:
        git("-c", "http.version=HTTP/1.1", "-c", "http.postBuffer=157286400",
            "push", GL_REMOTE, commit + ":" + ref, env=env)


def verify_remote(m, paths, tag, target):
    for path, part in zip(paths, m["parts"]):
        url = (f"https://github.com/{REPO}/releases/download/{tag}/{path.name}" if target == "github"
               else f"{GL_FILES}/{path.name}/raw?ref={tag}")
        request = urllib.request.Request(url, headers={"User-Agent": "Zhimo-Lexicon-Verifier/1"})
        for attempt in range(4):
            delay = 2 ** attempt
            try:
                with opener.open(request, timeout=90) as reply:
                    if reply.status != 200:
                        raise ValueError(f"Expected full public object: {url}")
                    data = reply.read(part["bytes"] + 1)
                break
            except urllib.error.HTTPError as e:
                if attempt == 3 or e.code not in {404, 429, 500, 502, 503, 504}:
                    raise
                retry_after = e.headers.get("Retry-After", "")
                if retry_after.isdecimal():
                    delay = min(120, max(delay, int(retry_after)))
            except (urllib.error.URLError, TimeoutError, ConnectionError, http.client.IncompleteRead):
                if attempt == 3:
                    raise
            time.sleep(delay)
        if len(data) != part["bytes"] or hashlib.sha256(data).hexdigest() != part["sha256"]:
            raise ValueError(f"Public bytes differ: {url}")
    print(f"{target}: verified {len(paths)} public parts at {tag}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", type=Path, default=MANIFEST)
    parser.add_argument("--target", choices=["github", "gitlab", "both"], default="both")
    actions = parser.add_mutually_exclusive_group()
    actions.add_argument("--publish", action="store_true", help="publish missing parts, then verify anonymous downloads")
    actions.add_argument("--verify-remote", action="store_true", help="verify existing anonymous downloads")
    actions.add_argument("--mirror-main", action="store_true", help="push current source HEAD to GitLab after verifying its exact manifest and parts")
    args = parser.parse_args()
    m, paths = validate(args.manifest)
    tag = "lexicon-" + str(m["version"])
    print(f"Checked {tag}: {m['entries']} readings, {len(paths)} parts")
    if args.mirror_main:
        if json.loads(git("show", "HEAD:updates/extended-lexicon.json")) != m:
            raise ValueError("HEAD manifest differs from local dataset")
        verify_remote(m, paths, tag, "gitlab")
        git("push", GL_REMOTE, "HEAD:refs/heads/main", env=gitlab_env())
        return
    if args.publish or args.verify_remote:
        targets = ("gitlab", "github") if args.target == "both" else (args.target,)
        for target in targets:
            if args.publish:
                (github if target == "github" else gitlab)(m, paths, tag)
            verify_remote(m, paths, tag, target)


if __name__ == "__main__":
    main()
