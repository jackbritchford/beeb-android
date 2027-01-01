# SPDX-License-Identifier: GPL-3.0-or-later
"""Check or warm the shared Gradle cache for Beeb Preview builds."""

import argparse
import hashlib
import json
from pathlib import PurePosixPath
import subprocess
import sys

from setup_development_signing import repository

WORKFLOW = "development-ci.yml"


def cache_input(name):
    # Match gradle/actions v6.5.0 sources/src/cache-service-basic.ts.
    path = PurePosixPath(name)
    return (".gradle" in path.name or path.name in ("gradle-wrapper.properties", "versions.properties")
            or (path.parts[0] == "buildSrc" and path.name in ("Versions.kt", "Dependencies.kt"))
            or (path.parent == PurePosixPath("gradle") and path.match("*.versions.toml")))


def cache_key(revision):
    # Read committed blobs, never the caller's local config, generated files or working tree.
    files = subprocess.check_output(["git", "ls-tree", "-rz", "--full-tree", "--name-only", revision]).decode().split("\0")
    digest = hashlib.sha256()
    for name in filter(cache_input, sorted(filter(None, files))):
        data = subprocess.check_output(["git", "show", f"{revision}:{name}"])
        digest.update(hashlib.sha256(data).digest())
    return "setup-java-Linux-x64-gradle-" + digest.hexdigest()


def api(path):
    return json.loads(subprocess.check_output(["gh", "api", "--hostname", "github.com", path]))


def check(repo, warm):
    if repo.lower() != repository("origin"):
        raise SystemExit("Expected the GitHub repository configured as origin.")
    root = f"repos/{repo}"
    revision = api(f"{root}/commits/main")["sha"]
    key = cache_key(revision)
    ref = "refs/heads/main"
    caches = api(f"{root}/actions/caches?ref={ref}&key={key}")["actions_caches"]
    for item in caches:
        if item["ref"] == ref and item["key"] == key:
            print(f"Found {key} on main ({item['size_in_bytes']:,} bytes).")
            return 0

    print(f"Missing {key} on main.")
    if not warm:
        print("Use --warm to request one full build on main.")
        return 1
    runs = api(f"{root}/actions/workflows/{WORKFLOW}/runs?branch=main&event=workflow_dispatch")
    for run in runs["workflow_runs"]:
        if run["status"] not in ("completed", "waiting"):
            print(f"A manual main build is already active: {run['html_url']}")
            return 1
    subprocess.run(["gh", "workflow", "run", WORKFLOW, "--repo", f"github.com/{repo}",
                    "--ref", "main", "-f", "verification=full"], check=True)
    print("Requested a main build. Check again after Verify Beeb Preview finishes.")
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True, help="GitHub owner/repository matching origin")
    parser.add_argument("--warm", action="store_true", help="dispatch a full build only on a cache miss")
    args = parser.parse_args()
    try:
        return check(args.repo, args.warm)
    except (OSError, subprocess.CalledProcessError, json.JSONDecodeError, KeyError) as error:
        sys.exit(f"Could not check the cache. Fetch origin main and check GitHub CLI access. {error}")


if __name__ == "__main__":
    sys.exit(main())
