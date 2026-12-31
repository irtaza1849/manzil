"""GitHub over HTTPS, so Studio needs no Git or GitHub CLI on the PC.

The owner pastes a fine-grained GitHub token once (Key and settings). It is kept in
Windows Credential Manager, never in a file. The token only needs the manzil repository:
Contents, Secrets, Variables and Actions (read and write).

- publish(): uploads changed content files as one commit (blobs -> tree -> commit -> ref)
- set_secret(): the Gemini key for the news job (encrypted with the repository's public key)
- set_variable(): the model name for the news job
- run_workflow(): starts the news job now
"""
from __future__ import annotations

import base64
import re
import time

import httpx
import keyring
from keyring.errors import PasswordDeleteError

from .config import REPO_SLUG

SERVICE = "ManzilStudio"
USER = "github-token"
API = "https://api.github.com"
NEW_TOKEN_URL = "https://github.com/settings/personal-access-tokens/new"


class GitHubProblem(RuntimeError):
    """A clear, owner-readable reason (no token, wrong permissions, offline)."""


def clean(token: str) -> str:
    t = (token or "").strip().strip('"').strip("'")
    if not re.fullmatch(r"(github_pat_|ghp_|gho_)[A-Za-z0-9_]{20,250}", t):
        raise ValueError("That does not look like a GitHub token. It starts with github_pat_ or ghp_.")
    return t


def get() -> str:
    return keyring.get_password(SERVICE, USER) or ""


def has() -> bool:
    return bool(get())


def save(token: str) -> None:
    keyring.set_password(SERVICE, USER, clean(token))


def forget() -> None:
    try:
        keyring.delete_password(SERVICE, USER)
    except PasswordDeleteError:
        pass


class GitHub:
    def __init__(self, token: str | None = None, slug: str = REPO_SLUG, transport: httpx.BaseTransport | None = None):
        self.token = token if token is not None else get()
        if not self.token:
            raise GitHubProblem("GitHub is not connected. Add a GitHub token in Key and settings.")
        self.slug = slug
        self.http = httpx.Client(base_url=API, timeout=60, transport=transport, headers={
            "Authorization": f"Bearer {self.token}", "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "ManzilStudio"})

    def _call(self, method: str, path: str, allow404: bool = False, **kw) -> httpx.Response:
        try:
            r = self.http.request(method, path, **kw)
        except httpx.HTTPError as e:
            raise GitHubProblem(f"Could not reach GitHub ({e.__class__.__name__}). Will try again later.") from e
        if r.status_code == 401:
            raise GitHubProblem("GitHub refused the token (expired or wrong). Make a new one in Key and settings.")
        if r.status_code == 403 or (r.status_code == 404 and not allow404):
            raise GitHubProblem(f"The GitHub token cannot do this ({r.status_code}). Give it access to {self.slug} "
                                "with Contents, Secrets, Variables and Actions set to Read and write.")
        return r

    def check(self) -> str:
        r = self._call("GET", f"/repos/{self.slug}")
        if r.status_code != 200:
            raise GitHubProblem(f"GitHub answered {r.status_code} for {self.slug}.")
        if not r.json().get("permissions", {}).get("push", True):
            raise GitHubProblem("The token can read the repository but not upload. Set Contents to Read and write.")
        return f"Connected to GitHub ({self.slug})."

    # ------------------------------------------------------------ content upload
    def publish(self, files: dict[str, bytes], removed: list[str], message: str, branch: str = "main") -> str:
        """One commit with every changed file. Retries once if someone else pushed meanwhile."""
        blobs = {}
        for path, data in files.items():
            r = self._call("POST", f"/repos/{self.slug}/git/blobs",
                           json={"content": base64.b64encode(data).decode(), "encoding": "base64"})
            if r.status_code != 201:
                raise GitHubProblem(f"Upload of {path} failed ({r.status_code}).")
            blobs[path] = r.json()["sha"]
        for attempt in range(3):
            r = self._call("GET", f"/repos/{self.slug}/git/ref/heads/{branch}")
            if r.status_code != 200:
                raise GitHubProblem(f"Could not read the {branch} branch ({r.status_code}).")
            head = r.json()["object"]["sha"]
            base_tree = self._call("GET", f"/repos/{self.slug}/git/commits/{head}").json()["tree"]["sha"]
            tree = [{"path": p, "mode": "100644", "type": "blob", "sha": s} for p, s in blobs.items()]
            tree += [{"path": p, "mode": "100644", "type": "blob", "sha": None} for p in removed]
            r = self._call("POST", f"/repos/{self.slug}/git/trees", json={"base_tree": base_tree, "tree": tree})
            if r.status_code != 201:
                raise GitHubProblem(f"Could not prepare the upload ({r.status_code}).")
            r = self._call("POST", f"/repos/{self.slug}/git/commits",
                           json={"message": message, "tree": r.json()["sha"], "parents": [head]})
            if r.status_code != 201:
                raise GitHubProblem(f"Could not make the upload commit ({r.status_code}).")
            commit = r.json()["sha"]
            r = self._call("PATCH", f"/repos/{self.slug}/git/refs/heads/{branch}", json={"sha": commit, "force": False})
            if r.status_code == 200:
                return commit
            if r.status_code == 422 and attempt < 2:      # the branch moved: rebuild on the new head
                time.sleep(2)
                continue
            raise GitHubProblem(f"Could not move the {branch} branch ({r.status_code}).")
        raise GitHubProblem("Upload kept clashing with other changes; will try again later.")

    # ------------------------------------------------------------ news job settings
    def set_secret(self, name: str, value: str) -> str:
        from nacl import encoding, public
        r = self._call("GET", f"/repos/{self.slug}/actions/secrets/public-key")
        k = r.json()
        box = public.SealedBox(public.PublicKey(k["key"].encode(), encoding.Base64Encoder()))
        sealed = base64.b64encode(box.encrypt(value.encode())).decode()
        r = self._call("PUT", f"/repos/{self.slug}/actions/secrets/{name}",
                       json={"encrypted_value": sealed, "key_id": k["key_id"]})
        if r.status_code not in (201, 204):
            raise GitHubProblem(f"GitHub did not save the secret ({r.status_code}).")
        return "GitHub secret updated."

    def set_variable(self, name: str, value: str) -> str:
        r = self._call("PATCH", f"/repos/{self.slug}/actions/variables/{name}", allow404=True,
                       json={"name": name, "value": value})
        if r.status_code == 404:                       # not made yet
            r = self._call("POST", f"/repos/{self.slug}/actions/variables", json={"name": name, "value": value})
        if r.status_code not in (201, 204):
            raise GitHubProblem(f"GitHub did not save {name} ({r.status_code}).")
        return "GitHub model setting updated."

    def run_workflow(self, file: str, branch: str = "main") -> str:
        r = self._call("POST", f"/repos/{self.slug}/actions/workflows/{file}/dispatches", json={"ref": branch})
        if r.status_code != 204:
            raise GitHubProblem(f"GitHub did not start the job ({r.status_code}).")
        return "News job started on GitHub. Phones get it in a few minutes."
