"""Initialize the pinned Android simulator and apply the demo integration once."""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parent
SIM = ROOT / "android-time-machine"
UPSTREAM = "https://github.com/szabolevi98/android-time-machine.git"
PIN = "e20bcbf0b92398539e9e747e76bfea180bd39348"
PATCHES = [ROOT / "integration" / name for name in ("nougat.patch", "hindi-ime.patch")]


def git(*args, cwd=ROOT, **kwargs):
    return subprocess.run(["git", *args], cwd=cwd, **kwargs)


def setup():
    # Vercel can recreate an ignored directory as an empty upload placeholder.
    if SIM.is_dir() and not SIM.is_symlink() and not any(SIM.iterdir()):
        SIM.rmdir()
    if not SIM.exists():
        # Publish the checkout only after the pinned revision is fully available.
        with TemporaryDirectory(dir=ROOT, prefix=".saathi-simulator-") as staging:
            checkout = Path(staging) / SIM.name
            git("init", "--quiet", str(checkout), check=True)
            git("remote", "add", "origin", UPSTREAM, cwd=checkout, check=True)
            git("fetch", "--depth=1", "origin", PIN, cwd=checkout, check=True)
            git("checkout", "--quiet", "--detach", PIN, cwd=checkout, check=True)
            checkout.rename(SIM)
    if not (SIM / ".git").exists():
        raise SystemExit(f"{SIM} already exists and is not a Git checkout.")
    revision = git("rev-parse", "HEAD", cwd=SIM, capture_output=True, text=True, check=True).stdout.strip()
    if revision != PIN:
        raise SystemExit(f"Expected simulator {PIN}, found {revision}. Preserve local changes before switching revisions.")
    options = ["apply", "--ignore-space-change", "--whitespace=nowarn"]
    for patch in PATCHES:
        if git(*options, "--check", "--reverse", str(patch), cwd=SIM, capture_output=True).returncode == 0:
            continue
        git(*options, "--check", str(patch), cwd=SIM, check=True)
        git(*options, str(patch), cwd=SIM, check=True)
    print("Saathi simulator is ready.")


if __name__ == "__main__":
    setup()
