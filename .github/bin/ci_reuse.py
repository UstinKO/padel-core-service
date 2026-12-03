"""План CI по дереву Git и результатам реально исполненных проверок GitHub Actions."""
import hashlib
import json
import os
import re
import subprocess
from datetime import datetime, timedelta, timezone

SCOPES = ("frontend", "backend", "browser", "preview", "automation")
SHA = re.compile(r"[0-9a-f]{40}")
BROWSER_WORKFLOW = ".github/workflows/browser-check-group.yml"
PROFILE = "ci-v1"


def git(*args):
    return subprocess.check_output(["git", *args], stderr=subprocess.DEVNULL).decode().strip()


def api(path):
    return json.loads(subprocess.check_output(
        ["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/{path}"],
        stderr=subprocess.DEVNULL, timeout=20))


def fingerprints(revision, image):
    # По умолчанию каждая запись влияет на каждую проверку, в том числе новый путь.
    digests = {name: hashlib.sha256(f"{PROFILE}/{name}/{image}\0".encode()) for name in SCOPES}
    entries = subprocess.check_output(["git", "ls-tree", "-rz", "--full-tree", revision])
    for entry in entries.split(b"\0"):
        if not entry:
            continue
        path = entry.split(b"\t", 1)[1]
        scopes = SCOPES
        if path.startswith((b"specs/features/", b"specs/done/")) and path.endswith(b".md"):
            scopes = ("automation",)
        elif path.startswith((b"automation/telegram-relay/", b"automation/codex-worker/")):
            scopes = ("automation",)
        elif path.startswith(b"frontend/e2e/"):
            scopes = ("frontend", "automation")
        elif re.fullmatch(rb"(?:padel-[^/]+/)?src/main/java/.+\.java", path):
            scopes = ("backend", "browser", "preview", "automation")
        elif re.fullmatch(rb"(?:padel-[^/]+/)?src/test/java/.+\.java", path):
            scopes = ("backend", "browser", "automation")
        for scope in scopes:
            digests[scope].update(entry + b"\0")
    return {name: digest.hexdigest() for name, digest in digests.items()}


def merge_source(run, repo):
    """SHA и ref приходят из метаданных вызова локального reusable workflow в Actions."""
    if (run["repository"]["full_name"] != repo or run["head_repository"]["full_name"] != repo
            or run["event"] != "pull_request" or run["path"] != ".github/workflows/pr-check.yml"):
        return None
    refs = run.get("referenced_workflows") or []
    if len(refs) != 1:
        return None
    ref = refs[0]
    sha = ref.get("sha", "")
    match = re.fullmatch(r"refs/pull/([1-9][0-9]*)/merge", ref.get("ref", ""))
    if not match or not SHA.fullmatch(sha) or ref["path"] != f"{repo}/{BROWSER_WORKFLOW}@{sha}":
        return None
    return int(match[1]), sha


WORKERS = {
    "frontend": ("assemble", "frontend-tests"),
    "backend": ("assemble", "package", "backend-tests (bootstrap)", "backend-tests (libraries)"),
    "browser": ("assemble", "browser-registration / browser", "browser-playoff / browser",
                "browser-help / browser", "browser-admin / browser"),
    "preview": ("assemble", "preview (environment)", "preview (playoff)", "preview (round-robin)"),
    "automation": ("automation",),
}


def executed(jobs, keys, attempt, runtime):
    # Маркеры публикует отдельный build без checkout, только после исполнения направления.
    builds = [job for job in jobs if job["name"] == "build"]
    if len(builds) != 1 or any(job["run_attempt"] != attempt for job in jobs):
        return set()
    if any(job["conclusion"] not in ("success", "skipped") for job in jobs):
        return set()
    gates = {job["name"] for job in jobs if job["conclusion"] == "success"}
    if not {"build", "frontend", "backend", "browser-marketing", "ui-v2"} <= gates:
        return set()
    steps = {step["name"] for step in builds[0]["steps"] if step["conclusion"] == "success"}
    workers = {}
    for job in jobs:
        if job["conclusion"] == "success":
            # У браузерного задания полностью закреплён userspace контейнера, включая JDK.
            pinned_container = job["name"].endswith(" / browser")
            workers[job["name"]] = pinned_container or any(
                step["name"] == f"runtime {runtime}" and step["conclusion"] == "success" for step in job["steps"])
    return {scope for scope, key in keys.items() if f"{PROFILE} {scope} {key}" in steps
            and all(workers.get(name) for name in WORKERS[scope])}


def present(sha):
    if not SHA.fullmatch(sha):
        raise ValueError("Некорректный SHA")
    if subprocess.run(["git", "cat-file", "-e", sha + "^{commit}"], stderr=subprocess.DEVNULL).returncode:
        git("fetch", "--quiet", "--no-tags", "origin", sha)


def check_policy(revision):
    paths = [".github", ".mvn", "mvnw", "frontend/package.json", "frontend/pnpm-lock.yaml",
             "automation/openapi-probe", "automation/ui-preview", "automation/releases"]
    poms = [f for f in git("ls-tree", "-r", "--name-only", revision).splitlines()
            if f == "pom.xml" or f.endswith("/pom.xml")]
    return git("ls-tree", "-r", revision, "--", *paths, *poms)


def lookup(candidate, keys, pr, mode, control):
    repo = os.environ["GITHUB_REPOSITORY"]
    workflow = "actions/workflows/pr-check.yml"
    own = int(os.environ["GITHUB_RUN_ID"])
    actual_attempt = int(os.environ["GITHUB_RUN_ATTEMPT"])
    limit = datetime.now(timezone.utc) - timedelta(days=3)
    policy = check_policy(control)
    if check_policy(candidate) != policy:
        return {}
    runs = api(f"{workflow}/runs?event=pull_request&per_page=50")["workflow_runs"]
    hits = {}
    seen = set()
    for run in runs:
        source = merge_source(run, repo)
        if not source or datetime.fromisoformat(run["created_at"].replace("Z", "+00:00")) < limit:
            continue
        source_pr, revision = source
        if mode == "merge" and (source_pr != pr or revision != candidate):
            continue
        run_id = run["id"]
        attempt = run["run_attempt"]
        if run_id == own:
            if actual_attempt == 1:
                continue
            attempt = actual_attempt - 1
            run = api(f"actions/runs/{own}/attempts/{attempt}")
        if (source_pr, revision) in seen:
            continue
        if run["status"] != "completed" or run["conclusion"] != "success":
            seen.add((source_pr, revision))
            # Последний отказ/незавершённый прогон этого PR требует свежего исполнения.
            if source_pr == pr:
                break
            continue
        associated = run.get("pull_requests") or []
        # Вложенный pull_requests.head изменяется после push. Неизменяемый head этого
        # запуска ниже сверяется со вторым родителем слияния из referenced_workflows.
        if associated and not any(p["number"] == source_pr for p in associated):
            continue
        if source_pr == pr and not associated:
            continue
        if source_pr != pr:
            previous = api(f"pulls/{source_pr}")
            merged = previous.get("merge_commit_sha") or ""
            if not previous.get("merged_at") or not SHA.fullmatch(merged):
                continue
            if subprocess.run(["git", "merge-base", "--is-ancestor", merged, candidate],
                              stderr=subprocess.DEVNULL).returncode:
                continue
        present(revision)
        parents = git("show", "-s", "--format=%P", revision).split()
        if len(parents) != 2 or parents[1] != run["head_sha"]:
            continue
        if check_policy(revision) != policy or check_policy(parents[1]) != policy:
            continue
        if mode in ("release", "merge") and check_policy(parents[0]) != policy:
            continue
        if source_pr != pr and git("rev-parse", f"{revision}^{{tree}}") != git("rev-parse", f"{merged}^{{tree}}"):
            continue
        jobs = api(f"actions/runs/{run_id}/attempts/{attempt}/jobs?per_page=100")
        if jobs["total_count"] != len(jobs["jobs"]):
            continue
        matches = executed(jobs["jobs"], keys, attempt, os.environ["CI_RUNTIME"])
        if mode == "merge" and matches != set(SCOPES):
            continue
        for scope in matches:
            hits.setdefault(scope, f"{run_id}/attempts/{attempt}")
        if len(hits) == len(keys):
            break
    return hits


def main():
    candidate = git("rev-parse", "FETCH_HEAD^{commit}")
    keys = fingerprints(candidate, os.environ["CI_RUNTIME"])
    mode = os.environ["CI_MODE"]
    pr = int(os.environ.get("CI_PR") or 0)
    hits = {}
    if mode != "full" and os.environ["CI_RUNTIME"] and (pr or mode == "release"):
        try:
            hits = lookup(candidate, keys, pr, mode, git("rev-parse", "HEAD"))
        except (KeyError, ValueError, TypeError, subprocess.SubprocessError) as error:
            print(f"Данные предыдущего CI недоступны ({type(error).__name__}), запускаю проверки.")
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        print(f"revision={candidate}", file=out)
        print(f"keys={json.dumps(keys)}", file=out)
        print(f"hits={json.dumps(hits)}", file=out)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
        print(f"Проверяемая ревизия `{candidate}`\n\n| Проверка | SHA-256 входов | Результат |\n|---|---|---|", file=summary)
        for scope, key in keys.items():
            source = hits.get(scope)
            result = f"[успех]({os.environ['GITHUB_SERVER_URL']}/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{source})" if source else "запустить"
            print(f"| {scope} | `{key}` | {result} |", file=summary)


if __name__ == "__main__":
    main()
