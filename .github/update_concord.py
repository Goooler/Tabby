"""Check the latest stable Android release and optionally update both Concord pins."""

import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
import subprocess


CATALOG = Path("gradle/libs.versions.toml")
SUMS = Path("core/concord/SHA256SUMS")
REPO = "Goooler/concord"
CONTRACT = {"concord.h", "api.json"}
FILES = CONTRACT | {"concord-android-arm64-v8a.zip", "concord-android-x86_64.zip"}
PIN = re.compile(r'^concord = "([^"]+)"$', re.MULTILINE)


def version(tag):
    match = re.fullmatch(r"android-v(\d+)\.(\d+)\.(\d+)(?:\+(\d+))?", tag)
    if not match:
        raise ValueError(f"Unexpected Android release tag {tag!r}")
    return tuple(map(int, match.groups("0")))


def hashes(data):
    result = {}
    for line in data.decode("ascii").splitlines():
        digest, name = line.split("  ")
        if name in result or not re.fullmatch("[0-9a-f]{64}", digest):
            raise ValueError(f"Invalid checksum entry for {name}")
        result[name] = digest
    if set(result) != FILES:
        raise ValueError("Expected exactly the two ABI archives, concord.h and api.json")
    return result


def latest():
    release = json.loads(subprocess.check_output(["gh", "api", f"repos/{REPO}/releases/latest"]))
    tag = release["tag_name"]
    version(tag)
    if release["draft"] or release["prerelease"]:
        raise ValueError("Expected a stable release")
    assets = {asset["name"]: asset["digest"] for asset in release["assets"]}
    data = subprocess.check_output(
        ["gh", "release", "download", tag, "-R", REPO, "-p", SUMS.name, "-O", "-"]
    )
    for name, digest in {SUMS.name: sha256(data).hexdigest(), **hashes(data)}.items():
        if assets.get(name) != "sha256:" + digest:
            raise ValueError(f"Missing asset or mismatched release digest for {name}")
    return tag, data


def update(tag, data, apply=False):
    catalog = CATALOG.read_text()
    current, = PIN.findall(catalog)
    before, after = hashes(SUMS.read_bytes()), hashes(data)
    if tag == current:
        if before != after:
            raise ValueError(f"Checksums changed for the already pinned {tag}")
        print(f"Concord is current at {tag}")
        return
    if version(tag) <= version(current):
        raise ValueError(f"Refusing to replace {current} with {tag}")
    print(f"Concord {current} -> {tag}")
    changed = sorted(name for name in CONTRACT if before[name] != after[name])
    if changed:
        raise ValueError(f"Manual compatibility review required for {', '.join(changed)}")
    if apply:
        SUMS.write_bytes(data)
        CATALOG.write_text(PIN.sub(f'concord = "{tag}"', catalog))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write verified pins to the checkout")
    args = parser.parse_args()
    update(*latest(), apply=args.apply)
