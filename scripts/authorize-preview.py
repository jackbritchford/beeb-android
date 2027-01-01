# SPDX-License-Identifier: GPL-3.0-or-later
"""Validate GitHub-owned run metadata before requesting a Preview signature."""
import json
import os
import re
import subprocess
import time
from pathlib import Path


def require(condition):
    if not condition:
        raise ValueError("Preview signing policy rejected this build")


def authorize(repo, run, pr, allowed, merge, build_result):
    require(isinstance(allowed, list) and all(
        isinstance(i, str) and re.fullmatch("[1-9][0-9]*", i) for i in allowed))
    require(build_result == "success" and run["run_attempt"] == 1)
    require(run["path"] == ".github/workflows/development-ci.yml")
    require(repo["id"] == run["head_repository"]["id"])
    require(re.fullmatch("[0-9a-f]{40}", merge))
    actors = [run["actor"], run["triggering_actor"]]
    if run["event"] == "workflow_dispatch":
        require(pr is None and run["head_branch"] and run["head_branch"] != "main")
        require(run["head_sha"] == merge)
    else:
        require(run["event"] == "pull_request" and pr is not None)
        require(repo["id"] == pr["head"]["repo"]["id"] == pr["base"]["repo"]["id"])
        require(pr["state"] == "open" and pr["base"]["ref"] == "main")
        require(run["head_branch"] == pr["head"]["ref"] and run["head_sha"] == pr["head"]["sha"])
        require(pr["merge_commit_sha"] == merge)
        actors.append(pr["user"])
    for actor in actors:
        require(actor["type"] == "User" and str(actor["id"]) in allowed)
    require(run["actor"]["id"] == run["triggering_actor"]["id"])


def verified_input_ready(job):
    steps = {step["name"]: step.get("conclusion") for step in job["steps"]}
    required = ("Build and verify debug variant", "Verify APK for signing",
                "Transfer verified APK to isolated signer")
    if any(steps.get(name) in ("failure", "cancelled", "skipped") for name in required):
        raise ValueError("Preview verification or artifact transfer failed")
    return all(steps.get(name) == "success" for name in required)


def main():
    env = os.environ
    event = json.loads(Path(env["GITHUB_EVENT_PATH"]).read_text())
    run = event["workflow_run"]
    repo = event["repository"]
    root = "repos/" + repo["full_name"]

    def api(path):
        return subprocess.check_output(["gh", "api", "-H", "Accept: application/vnd.github.raw+json", root + path])

    # The source run waits for its signed download after the verification and input upload steps succeed.
    run_id = int(run["id"])
    for _ in range(108):
        jobs = json.loads(api(f"/actions/runs/{run_id}/attempts/1/jobs"))["jobs"]
        build = [job for job in jobs if job["name"] == "Verify Beeb Preview"]
        if len(build) == 1 and verified_input_ready(build[0]):
            break
        require(json.loads(api(f"/actions/runs/{run_id}"))["status"] != "completed")
        time.sleep(20)
    else:
        raise ValueError("Timed out waiting for Preview verification")
    number = 0
    pr = None
    if run["event"] == "pull_request":
        number, = [int(item["number"]) for item in run["pull_requests"]]
        pr = json.loads(api(f"/pulls/{number}"))
    else:
        from urllib.parse import quote
        branch = quote(run["head_branch"], safe="")
        require(json.loads(api(f"/branches/{branch}"))["commit"]["sha"] == run["head_sha"])
    artifacts = json.loads(api(f"/actions/runs/{int(run['id'])}/artifacts"))["artifacts"]
    artifact, = [item for item in artifacts if item["name"].startswith("signing-input-")]
    match = re.fullmatch(f"signing-input-{run['id']}-([0-9a-f]{{40}})-([0-9a-f]{{64}})-(full|with-tests|apk-only)", artifact["name"])
    require(match and not artifact["expired"])
    merge, digest, verification = match.groups()
    require(pr is None or verification == "full")
    authorize(repo, run, pr, json.loads(env["ALLOWED"]), merge, "success")
    workflow = ".github/workflows/development-ci.yml"
    require(api(f"/contents/{workflow}?ref={merge}") == Path(workflow).read_bytes())
    with open(env["GITHUB_OUTPUT"], "a") as output:
        print(f"artifact={int(artifact['id'])}", file=output)
        print(f"digest={digest}", file=output)
        print(f"merge={merge}", file=output)
        print(f"verification={verification}", file=output)
        print(f"number={number}", file=output)


if __name__ == "__main__":
    main()
