import base64
import json
import os
import urllib.request
from typing import Any, Dict


class PullRequestUpgrader:
    """Proposes code upgrades ONLY as a GitHub Pull Request for human approval."""

    def __init__(self) -> None:
        self.token = (os.getenv("GITHUB_TOKEN") or "").strip()
        self.repo = os.getenv("GITHUB_REPO", "iyoushaaa/Ai-agent").strip()
        self.base_branch = os.getenv("GITHUB_BASE_BRANCH", "main").strip()
        self.enabled = os.getenv("EWANA_AUTO_UPGRADE", "false").strip().lower() == "true"

    def status(self) -> Dict[str, Any]:
        return {
            "enabled": self.enabled,
            "repo": self.repo,
            "base_branch": self.base_branch,
            "token_configured": bool(self.token),
            "policy": "PR_ONLY_HUMAN_MERGE",
        }

    def _gh(self, method: str, path: str, body: Any = None) -> Any:
        url = "https://api.github.com" + path
        headers = {
            "Authorization": "Bearer " + self.token,
            "Accept": "application/vnd.github+json",
            "User-Agent": "Ewana-PR-Upgrader",
            "Content-Type": "application/json",
        }
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        with urllib.request.urlopen(req, timeout=15) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw else None

    def propose_file_pr(self, file_path: str, new_content: str, title: str, summary: str) -> Dict[str, Any]:
        if not self.enabled:
            return {"ok": False, "error": "EWANA_AUTO_UPGRADE is false (kill switch active)."}
        if not self.token:
            return {"ok": False, "error": "GITHUB_TOKEN is not configured on Render."}

        branch = "ewana-self-upgrade"
        ref_info = self._gh("GET", "/repos/" + self.repo + "/git/ref/heads/" + self.base_branch)
        base_sha = ref_info["object"]["sha"]

        try:
            self._gh(
                "POST",
                "/repos/" + self.repo + "/git/refs",
                {"ref": "refs/heads/" + branch, "sha": base_sha},
            )
        except Exception:
            pass

        existing = None
        try:
            existing = self._gh("GET", "/repos/" + self.repo + "/contents/" + file_path + "?ref=" + branch)
        except Exception:
            existing = None

        put_body: Dict[str, Any] = {
            "message": title,
            "content": base64.b64encode(new_content.encode("utf-8")).decode("ascii"),
            "branch": branch,
        }
        if existing and "sha" in existing:
            put_body["sha"] = existing["sha"]

        self._gh("PUT", "/repos/" + self.repo + "/contents/" + file_path, put_body)
        pr = self._gh(
            "POST",
            "/repos/" + self.repo + "/pulls",
            {
                "title": title,
                "body": summary + "\n\n_Created by Ewana PR-Only Upgrader. Review diff and CI before merging._",
                "head": branch,
                "base": self.base_branch,
            },
        )
        return {"ok": True, "pr_url": pr.get("html_url"), "number": pr.get("number")}
