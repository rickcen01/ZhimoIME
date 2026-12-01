"""Publish the exact signed release under an immutable GitLab-only download tag."""
import argparse
import hashlib
import json
import os
import re
import subprocess
import urllib.parse
import urllib.request

from build_config import ROOT, VERSION


REMOTE = 'https://gitlab.com/rickcen01/ZhimoIME.git'
FILES = 'https://gitlab.com/api/v4/projects/rickcen01%2FZhimoIME/repository/files/'


def git(*args, data=None, env=None):
    options = ['git', '-c', 'http.version=HTTP/1.1', '-c', 'http.postBuffer=157286400']
    return subprocess.check_output(options + list(args), cwd=ROOT, input=data, env=env).decode().strip()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--version', default=VERSION, help='existing source tag v<version> and its signed APK')
    args = parser.parse_args()
    version = args.version
    if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.-]+)?', version):
        parser.error('Invalid release version')
    tag = 'v' + version
    filename = 'ZhimoIME-' + version + '.apk'
    apk = ROOT / 'dist' / filename
    feed = json.loads(git('show', tag + ':updates/android-single.json'))
    audit = json.loads(git('show', tag + ':docs/apk-audit.json'))
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    if (feed['versionName'] != version or audit['apk'] != filename or audit['sha256'] != digest
            or feed['keyboard'] != {'sha256': digest, 'size': apk.stat().st_size}):
        raise SystemExit('APK differs from the audited file in the source tag')
    blob = git('hash-object', '-w', '--no-filters', str(apk))
    tree = git('mktree', data=f'100644 blob {blob}\t{filename}\n'.encode())
    timestamp = git('show', '-s', '--format=%cI', tag + '^{}')
    env = os.environ.copy()
    for role in ('AUTHOR', 'COMMITTER'):
        env.update({f'GIT_{role}_NAME': 'ZhimoIME releases', f'GIT_{role}_EMAIL': 'releases@zhimo.invalid',
                    f'GIT_{role}_DATE': timestamp})
    commit = git('commit-tree', tree, '-m', f'Android {version}\n\nSHA-256 {digest}', env=env)
    ref = 'refs/tags/android-' + tag
    existing = git('ls-remote', '--refs', REMOTE, ref)
    if existing and existing.split()[0] != commit:
        raise SystemExit('Download tag already exists with different contents. Publish a new version.')
    if not existing:
        git('push', REMOTE, commit + ':' + ref)
    if git('ls-remote', '--refs', REMOTE, ref).split()[0] != commit:
        raise SystemExit('Download tag could not be verified')
    url = FILES + filename + '/raw?ref=android-' + tag
    request = urllib.request.Request(url, headers={'User-Agent': 'Zhimo-Software-Update/1'})
    downloaded = hashlib.sha256()
    length = 0
    with urllib.request.urlopen(request, timeout=90) as response:
        final = urllib.parse.urlsplit(response.geturl())
        if response.status != 200 or final.scheme != 'https' or final.netloc != 'gitlab.com':
            raise SystemExit('Public download did not stay on GitLab')
        for block in iter(lambda: response.read(256 * 1024), b''):
            length += len(block)
            if length > apk.stat().st_size:
                raise SystemExit('Public download exceeded the signed file size')
            downloaded.update(block)
    if length != apk.stat().st_size or downloaded.hexdigest() != digest:
        raise SystemExit('Public GitLab download differs from the signed file')
    print(url)
    print(f'Anonymous download verified, {length} bytes, SHA-256 {digest}')


if __name__ == '__main__':
    main()
