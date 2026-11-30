"""Serve or export the public demo. Never serve the checkout as a directory."""
import argparse
import shutil
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parent
FILES = {"index.html", "landing.js", "landing.css", "saathi-handshake.png"}
NOTICES = {"android-time-machine/LICENSE", "android-time-machine/THIRD_PARTY_NOTICES.md"}
ASSETS = {"fonts", "saathi", "android-time-machine"}
EXTENSIONS = set(".html .js .css .png .jpg .jpeg .svg .webp .gif .avif .ico .ttf .woff .woff2 .json .webmanifest .ogg .mp3 .wav .m4a .aac .mp4 .webm .bin .dict .gz .xml .txt".split())


def public(name):
    parts = name.split("/")
    if any(not p or p.startswith(".") or "\\" in p or ":" in p for p in parts):
        return None
    file = ROOT.joinpath(*parts)
    if file.resolve() != file or not file.is_file():
        return None
    if name in FILES or name in NOTICES:
        return file
    if parts[0] not in ASSETS or file.suffix.lower() not in EXTENSIONS:
        return None
    if parts[0] == "android-time-machine" and len(parts) > 2:
        if parts[1] not in {"assets", "versions", "store-apps"}:
            return None
    return file


class Handler(SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def send_head(self):
        path = unquote(urlsplit(self.path).path).lstrip("/")
        if not path or path.endswith("/"):
            path += "index.html"
        self.asset = public(path)
        if self.asset is None:
            self.send_error(404)
            return None
        return super().send_head()

    def translate_path(self, path):
        return str(self.asset)


class DemoServer(ThreadingHTTPServer):
    # The Nougat page imports hundreds of modules, often from several tabs at once.
    request_queue_size = 256


def export():
    dist = ROOT / "dist"
    marker = dist / ".saathi-export"
    if dist.resolve() != dist or marker.is_symlink():
        raise SystemExit("Choose a local dist directory for the export.")
    if dist.exists() and any(dist.iterdir()):
        if not marker.is_file() or marker.read_text() != "Saathi static export\n":
            raise SystemExit("The existing dist directory contains files from another build.")
        shutil.rmtree(dist)
    dist.mkdir(exist_ok=True)
    marker.write_text("Saathi static export\n")
    roots = [ROOT / d for d in ASSETS if d != "android-time-machine"]
    simulator = ROOT / "android-time-machine"
    roots.extend(simulator / d for d in ("assets", "versions", "store-apps"))
    files = [ROOT / f for f in FILES]
    files.extend(p for p in simulator.iterdir() if p.is_file())
    for root in roots:
        files.extend(p for p in root.rglob("*") if p.is_file())
    for file in files:
        name = file.relative_to(ROOT).as_posix()
        if public(name):
            target = dist / name
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(file, target)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--export", action="store_true")
    parser.add_argument("--port", type=int, default=5173)
    args = parser.parse_args()
    if args.export:
        export()
    else:
        with DemoServer(("127.0.0.1", args.port), partial(Handler, directory=str(ROOT))) as server:
            server.serve_forever()
