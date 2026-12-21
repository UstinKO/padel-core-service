"""Подтверждение прямой проверки конкретного слияния в PR Scoped."""
import re
import subprocess

from ci_reuse import SHA, check_policy


WORKFLOW = "pr-scoped.yml"
PATH = f".github/workflows/{WORKFLOW}"
REUSABLE = ".github/workflows/ci-scoped.yml"
PROFILE = "ci-scoped-v1"


def source(run, repo):
    if (
        (run.get("repository") or {}).get("full_name") != repo
        or (run.get("head_repository") or {}).get("full_name") != repo
        or run.get("event") != "pull_request"
        or run.get("path") != PATH
    ):
        return None
    candidates = []
    for ref in run.get("referenced_workflows") or []:
        sha = ref.get("sha", "")
        match = re.fullmatch(r"refs/pull/([1-9][0-9]*)/merge", ref.get("ref", ""))
        if match and SHA.fullmatch(sha) and ref.get("path") == f"{repo}/{REUSABLE}@{sha}":
            candidates.append((int(match[1]), sha))
    return candidates[0] if len(candidates) == 1 else None


def latest(api, repo, pr, head, revision):
    runs = api(f"actions/workflows/{WORKFLOW}/runs?event=pull_request&head_sha={head}&per_page=100")
    matching = (
        run for run in runs["workflow_runs"]
        if run.get("head_sha") == head and source(run, repo) == (pr, revision)
    )
    return max(matching, key=lambda run: run["id"], default=None)


def verified(api, run, revision, base):
    if not run or run["status"] != "completed" or run["conclusion"] != "success":
        return False
    attempt = run["run_attempt"]
    response = api(f"actions/runs/{run['id']}/attempts/{attempt}/jobs?per_page=100")
    jobs = response["jobs"]
    if response["total_count"] != len(jobs):
        return False
    if any(job.get("run_attempt") != attempt or job["conclusion"] not in ("success", "skipped")
           for job in jobs):
        return False
    builds = [job for job in jobs if job["name"] == "build" and job["conclusion"] == "success"]
    return len(builds) == 1 and any(
        step["name"] == f"{PROFILE} {revision} {base}" and step["conclusion"] == "success"
        for step in builds[0]["steps"]
    )


def reusable(api, repo, pr, base, head, revision, control):
    # Изменённый PR не может сам разрешить зачёт своего регламента.
    try:
        policy = check_policy(control)
        if any(check_policy(ref) != policy for ref in (base, head, revision)):
            return False
        run = latest(api, repo, pr, head, revision)
        return verified(api, run, revision, base)
    except (KeyError, ValueError, TypeError, subprocess.SubprocessError):
        return False
