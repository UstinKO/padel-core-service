"""Проверки GitHub для последовательной интеграции фазы 6 в недельную ветку."""

from datetime import datetime
import os
import re
from zoneinfo import ZoneInfo

from release_calendar import active

REQUIRED_JOBS = {"frontend", "backend", "browser-marketing", "build"}


class ReleaseIntegration:
    def __init__(self, github):
        self.github = github
        self.root = f"/repos/{github.repo}/"

    def get(self, path):
        return self.github._get(self.root + path)

    def active_release(self):
        prefix = "refs/heads/"
        refs = {r["ref"].removeprefix(prefix): r["object"]["sha"]
                for r in self.get("git/matching-refs/heads/realese-")}
        name = active(refs, datetime.now(ZoneInfo("Europe/Moscow")).date())
        return name, refs[name]

    def latest_pr_run(self, pull):
        head = pull["head"]["sha"]
        runs = self.get("actions/workflows/pr-check.yml/runs"
                        f"?event=pull_request&head_sha={head}&per_page=100")["workflow_runs"]
        return max((run for run in runs if self.matches_pull(run, pull)), key=lambda r: r["id"], default=None)

    def merge_busy(self):
        # У Pipeline Merge одна общая очередь. Старый активный прогон может
        # находиться далеко за первой страницей завершённых запусков.
        for workflow in ("pipeline-merge.yml", "production-release.yml"):
            for status in ("in_progress", "queued", "pending", "waiting", "requested"):
                page = self.get(f"actions/workflows/{workflow}/runs?status={status}&per_page=1")
                if page["total_count"]:
                    return True
        return False

    def dependencies_in_base(self, pull, tip):
        for number in re.findall(r"^[ \t]*Depends-On:[ \t]*#([0-9]+)", pull.get("body") or "", re.MULTILINE):
            dependency = self.github.pull(int(number))
            merged = dependency.get("merge_commit_sha")
            if not dependency.get("merged_at") or not merged or not self.github.contains_revision(tip, merged):
                return False
        return True

    def has_no_jobs(self, pull):
        run = self.latest_pr_run(pull)
        if run is None:
            suite = self.get(f"commits/{pull['head']['sha']}/check-runs?filter=latest&per_page=100")
            return suite["total_count"] == len(suite["check_runs"]) and not any(
                check["name"] in REQUIRED_JOBS and (check.get("app") or {}).get("slug") == "github-actions"
                for check in suite["check_runs"])
        if run["status"] not in ("queued", "requested", "pending", "in_progress"):
            return False
        jobs = self.get(f"actions/runs/{run['id']}/jobs?filter=latest&per_page=1")
        return jobs["total_count"] == 0 and jobs["jobs"] == []

    def green_check(self, pull):
        head = pull["head"]["sha"]
        run = self.latest_pr_run(pull)
        if not run or run["status"] != "completed" or run["conclusion"] != "success":
            return None
        jobs = self.get(f"actions/runs/{run['id']}/jobs?filter=latest&per_page=100")
        passed = {j["name"] for j in jobs["jobs"] if j["status"] == "completed" and j["conclusion"] == "success"}
        if jobs["total_count"] != len(jobs["jobs"]) or not REQUIRED_JOBS <= passed:
            return None
        suite = self.get(f"commits/{head}/check-runs?filter=latest&per_page=100")
        own_run = os.environ.get("GITHUB_RUN_ID")
        current_job = f"https://github.com/{self.github.repo}/actions/runs/{own_run}/job/"
        if suite["total_count"] != len(suite["check_runs"]) or any(
                check["status"] != "completed" or check["conclusion"] not in ("success", "skipped")
                for check in suite["check_runs"] if not (own_run and (check.get("details_url") or "").startswith(current_job))):
            return None
        status = self.get(f"commits/{head}/status?per_page=1")
        if status["total_count"] and status["state"] != "success":
            return None
        return run

    def matches_pull(self, run, pull):
        head = pull["head"]
        if run["head_sha"] != head["sha"] or (run.get("head_repository") or {}).get("full_name") != self.github.repo:
            return False
        # После удаления влитой ветки GitHub очищает pull_requests у прогона.
        if not run["pull_requests"]:
            return bool(pull.get("merged_at")) and run["head_branch"] == head["ref"]
        return any(pr["number"] == pull["number"] and pr["base"]["ref"] == pull["base"]["ref"]
                   and pr["head"]["sha"] == head["sha"] for pr in run["pull_requests"])
