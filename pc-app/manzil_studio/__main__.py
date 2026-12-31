"""Manzil Studio entry point.

  ManzilStudio.exe                 tray icon + panel opens in the browser
  ManzilStudio.exe --background    tray icon only (used at Windows startup)
  python -m manzil_studio status | run-once | publish | add-file PATH SUBJECT | add-link URL SUBJECT | seed
"""
from __future__ import annotations

import argparse
import socket
import sys
import threading
import time
import webbrowser
from pathlib import Path

from .config import APP_NAME, Settings, home_dir


def _port_busy(port: int) -> bool:
    with socket.socket() as s:
        s.settimeout(0.5)
        return s.connect_ex(("127.0.0.1", port)) == 0


def panel_url(s: Settings) -> str:
    return f"http://127.0.0.1:{s.port}/#t={s.token}"


def _console_streams() -> None:
    """The installed program has no console, so sys.stdout/stderr are None and uvicorn's
    log setup fails inside its thread (the panel then never opens). Send output to a log file."""
    if sys.stdout is not None and sys.stderr is not None:
        return
    log = open(home_dir() / "studio.log", "a", encoding="utf-8", buffering=1)
    if sys.stdout is None:
        sys.stdout = log
    if sys.stderr is None:
        sys.stderr = log


def _startup_failed() -> None:
    import traceback
    log = home_dir() / "studio.log"
    with log.open("a", encoding="utf-8") as f:
        f.write(f"\n--- {time.ctime()} start-up failed ---\n{traceback.format_exc()}")
    msg = ("Manzil Studio could not start.\n\n"
           f"Details were saved in:\n{log}\n\nRestart the PC and try again. If it still fails, send that file to the owner.")
    if sys.platform == "win32":
        import ctypes
        ctypes.windll.user32.MessageBoxW(None, msg, APP_NAME, 0x10)
    else:
        print(msg, file=sys.stderr)


def serve(background: bool) -> None:
    _console_streams()
    s = Settings.load()
    if _port_busy(s.port):            # already running: just show it
        if not background:
            webbrowser.open(panel_url(s))
        return
    import uvicorn

    from .server import create_app
    from .worker import Worker
    worker = Worker(s)
    app = create_app(worker)
    config = uvicorn.Config(app, host="127.0.0.1", port=s.port, log_level="warning", access_log=False)
    server = uvicorn.Server(config)
    threading.Thread(target=server.run, name="studio-server", daemon=True).start()
    worker.start()
    for _ in range(50):
        if _port_busy(s.port):
            break
        time.sleep(0.1)
    if not background:
        webbrowser.open(panel_url(s))
    try:
        tray(s, worker, server)
    except Exception:  # noqa: BLE001 - no tray (e.g. no desktop): keep running headless
        try:
            while True:
                time.sleep(3600)
        except KeyboardInterrupt:
            pass
    worker.stop()
    server.should_exit = True


def tray(s: Settings, worker, server) -> None:
    import pystray
    from PIL import Image

    icon_path = Path(__file__).with_name("manzil.png")
    image = Image.open(icon_path) if icon_path.is_file() else Image.new("RGB", (64, 64), "#144D36")

    def title() -> str:
        return f"{APP_NAME}: {worker.status}" + (f" ({worker.detail[:60]})" if worker.detail else "")

    def toggle(_icon, _item):
        s.paused = not s.paused
        s.save()
        worker.poke()

    def upload(_icon, _item):
        worker.store.enqueue("pack_release", "release", {}, priority=0, replace_done=True)
        worker.store.db.execute("UPDATE jobs SET not_before=0 WHERE key='release' AND state='queued'")
        worker.poke()

    def quit_(icon, _item):
        icon.stop()

    icon = pystray.Icon("ManzilStudio", image, title(), menu=pystray.Menu(
        pystray.MenuItem("Open Manzil Studio", lambda: webbrowser.open(panel_url(s)), default=True),
        pystray.MenuItem(lambda _: "Resume" if s.paused else "Pause", toggle),
        pystray.MenuItem("Upload to phones now", upload),
        pystray.Menu.SEPARATOR,
        pystray.MenuItem("Quit", quit_)))
    worker.listeners.append(lambda *_: setattr(icon, "title", title()[:120]))
    icon.run()


def cli(argv: list[str]) -> int:
    p = argparse.ArgumentParser(prog="manzil_studio")
    p.add_argument("--background", action="store_true")
    sub = p.add_subparsers(dest="cmd")
    sub.add_parser("status")
    sub.add_parser("seed")
    sub.add_parser("packs")
    sub.add_parser("publish")
    r = sub.add_parser("run-once")
    r.add_argument("--n", type=int, default=1)
    f = sub.add_parser("add-file")
    f.add_argument("path")
    f.add_argument("subject")
    lk = sub.add_parser("add-link")
    lk.add_argument("url")
    lk.add_argument("subject")
    a = p.parse_args(argv)
    if a.cmd is None:
        try:
            serve(a.background)
        except Exception:  # noqa: BLE001 - never show a raw traceback: log it and explain
            _startup_failed()
            return 1
        return 0
    from .worker import Worker
    w = Worker()
    if a.cmd == "status":
        import json
        print(json.dumps(w.snapshot(), indent=1))
    elif a.cmd == "seed":
        from .catalog import seed_v3
        for n in seed_v3(w.s.content_dir):
            print(n)
    elif a.cmd == "packs":
        from .packs import compile_all
        for n in compile_all(w.s.content_dir / "v3"):
            print(n)
    elif a.cmd == "publish":
        from .packs import compile_all
        from .publisher import publish
        compile_all(w.s.content_dir / "v3")
        print(publish(w.s))
    elif a.cmd == "run-once":
        w.pipeline.schedule_all()
        for _ in range(a.n):
            if not w.run_once():
                print("Nothing ready.")
                break
            print(w.status, w.detail)
    elif a.cmd == "add-file":
        print(w.pipeline.add_book(a.path, a.subject))
    elif a.cmd == "add-link":
        print(w.pipeline.add_book(a.url, a.subject))
    return 0


if __name__ == "__main__":
    sys.exit(cli(sys.argv[1:]))
