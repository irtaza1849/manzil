"""GitHub over HTTPS, so Studio needs no Git or GitHub CLI on the PC.

Connecting, once per PC (Key and settings):
- "Sign in with GitHub": the GitHub App "Manzil Studio" (installed only on the manzil repository)
  shows a short code; the owner enters it at github.com/login/device and clicks Authorize.
  The sign-in lasts 8 hours and renews itself with its refresh token (valid 6 months, renewed
  on every use), so in practice it stays connected.
- Or paste a fine-grained token (advanced).
Both are kept in Windows Credential Manager, never in a file.

- publish(): uploads changed content files as one commit (blobs -> tree -> commit -> ref)
- set_secret(): the Gemini key for the news job (encrypted with the repository's public key)
- set_variable(): the model name for the news job
- run_workflow(): starts the news job now
"""
from __future__ import annotations

import base64
import json
import re
import time

import httpx
import keyring
from keyring.errors import PasswordDeleteError

from .config import REPO_SLUG

SERVICE = "ManzilStudio"
USER = "github-token"            # a pasted token
APP_USER = "github-app-login"    # the "Sign in with GitHub" login (JSON: access, refresh, expiry)
API = "https://api.github.com"
LOGIN = "https://github.com/login"
CLIENT_ID = "Iv23liUpqlJaOrYK6vtR"   # the owner's GitHub App "Manzil Studio" (public, not a secret)
NEW_TOKEN_URL = "https://github.com/settings/personal-access-tokens/new"


class GitHubProblem(RuntimeError):
    """A clear, owner-readable reason (no token, wrong permissions, offline)."""


def clean(token: str) -> str:
    t = (token or "").strip().strip('"').strip("'")
    if not re.fullmatch(r"(github_pat_|ghp_|gho_|ghu_)[A-Za-z0-9_]{20,250}", t):
        raise ValueError("That does not look like a GitHub token. It starts with github_pat_ or ghp_.")
    return t


# ---------------------------------------------------------------- sign in with GitHub (device flow)
def _login_post(path: str, data: dict, transport: httpx.BaseTransport | None = None) -> dict:
    try:
        with httpx.Client(timeout=30, transport=transport) as c:
            r = c.post(LOGIN + path, data=data, headers={"Accept": "application/json", "User-Agent": "ManzilStudio"})
        return r.json()
    except (httpx.HTTPError, ValueError) as e:
        raise GitHubProblem(f"Could not reach GitHub ({e.__class__.__name__}). Check the internet and try again.") from e


def device_start(transport=None) -> dict:
    """Step 1: GitHub gives a short code for the owner to enter at github.com/login/device."""
    d = _login_post("/device/code", {"client_id": CLIENT_ID}, transport)
    if "device_code" not in d:
        raise GitHubProblem("GitHub did not start the sign-in: " + str(d.get("error_description") or d.get("error") or d))
    return d


def device_poll(device_code: str, transport=None) -> str:
    """Step 2, called every few seconds: 'pending', 'slow_down' or 'done' (login saved). Raises on refusal."""
    d = _login_post("/oauth/access_token", {"client_id": CLIENT_ID, "device_code": device_code,
                                            "grant_type": "urn:ietf:params:oauth:grant-type:device_code"}, transport)
    err = d.get("error")
    if err == "authorization_pending":
        return "pending"
    if err == "slow_down":
        return "slow_down"
    if err == "expired_token":
        raise GitHubProblem("The code expired (15 minutes). Press Sign in with GitHub again.")
    if err == "access_denied":
        raise GitHubProblem("The sign-in was cancelled on GitHub.")
    if err or "access_token" not in d:
        raise GitHubProblem("GitHub refused the sign-in: " + str(d.get("error_description") or err))
    _save_login(d)
    return "done"


def _save_login(d: dict) -> None:
    now = time.time()
    login = {"access": d["access_token"], "refresh": d.get("refresh_token", ""),
             "expires": now + float(d.get("expires_in") or 0) if d.get("expires_in") else 0}
    keyring.set_password(SERVICE, APP_USER, json.dumps(login))


def _load_login() -> dict:
    try:
        return json.loads(keyring.get_password(SERVICE, APP_USER) or "{}")
    except ValueError:
        return {}


def _app_token(transport=None) -> str:
    """The signed-in token, renewed with the refresh token when it is near expiry."""
    login = _load_login()
    if not login.get("access"):
        return ""
    if not login.get("expires") or login["expires"] - time.time() > 300:
        return login["access"]
    if not login.get("refresh"):
        return ""
    d = _login_post("/oauth/access_token", {"client_id": CLIENT_ID, "grant_type": "refresh_token",
                                            "refresh_token": login["refresh"]}, transport)
    if "access_token" not in d:            # refresh token expired or the app was removed: sign in again
        _forget(APP_USER)
        raise GitHubProblem("The GitHub sign-in ended. Press Sign in with GitHub again in Key and settings.")
    _save_login(d)
    return d["access_token"]


def _forget(user: str) -> None:
    try:
        keyring.delete_password(SERVICE, user)
    except PasswordDeleteError:
        pass


def get(transport=None) -> str:
    """A usable GitHub token: the sign-in first, else a pasted token."""
    return _app_token(transport) or keyring.get_password(SERVICE, USER) or ""


def has() -> bool:
    return bool(_load_login().get("access") or keyring.get_password(SERVICE, USER))


def how() -> str:
    return "signed in" if _load_login().get("access") else "token" if keyring.get_password(SERVICE, USER) else ""


def save(token: str) -> None:
    keyring.set_password(SERVICE, USER, clean(token))


def forget() -> None:
    _forget(USER)
    _forget(APP_USER)


class GitHub:
    def __init__(self, token: str | None = None, slug: str = REPO_SLUG, transport: httpx.BaseTransport | None = None):
        self.token = token if token is not None else get()
        if not self.token:
            raise GitHubProblem("GitHub is not connected. Press Sign in with GitHub in Key and settings.")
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
            raise GitHubProblem("GitHub refused the sign-in (expired or removed). Sign in with GitHub again in Key and settings.")
        if r.status_code == 403 or (r.status_code == 404 and not allow404):
            raise GitHubProblem(f"GitHub did not allow this ({r.status_code}). Make sure the Manzil Studio GitHub App is "
                                f"installed on {self.slug} with Contents, Secrets, Variables and Actions set to Read and write.")
        return r

    def check(self) -> str:
        """Can this login reach the repository and its Actions secrets (proves the app is installed there)?"""
        r = self._call("GET", f"/repos/{self.slug}")
        if r.status_code != 200:
            raise GitHubProblem(f"GitHub answered {r.status_code} for {self.slug}.")
        r = self._call("GET", f"/repos/{self.slug}/actions/secrets/public-key")
        if r.status_code != 200:
            raise GitHubProblem(f"GitHub answered {r.status_code} when checking secrets.")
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

    def get_variable(self, name: str) -> str | None:
        r = self._call("GET", f"/repos/{self.slug}/actions/variables/{name}", allow404=True)
        if r.status_code == 404:
            return None
        if r.status_code != 200:
            raise GitHubProblem(f"GitHub did not give {name} ({r.status_code}).")
        return r.json().get("value")

    def run_workflow(self, file: str, branch: str = "main") -> str:
        r = self._call("POST", f"/repos/{self.slug}/actions/workflows/{file}/dispatches", json={"ref": branch})
        if r.status_code != 204:
            raise GitHubProblem(f"GitHub did not start the job ({r.status_code}).")
        return "News job started on GitHub. Phones get it in a few minutes."
