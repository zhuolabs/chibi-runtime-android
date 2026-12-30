"""Validate the staged candidate before exporting, executing or publishing it."""
import os
import re
import subprocess

def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()

def main():
    revision = os.environ["REVISION"]
    if not re.fullmatch(r"[0-9a-f]{40}", revision):
        raise ValueError("Invalid upstream revision")
    allowed = re.compile(
        r"(?:README\.md|docs/chibi-upstream-update\.md|"
        r"chibi-(?:tts|asr)-binding/(?:Cargo\.(?:toml|lock)|(?:src|tests)/.+\.rs)|"
        r"chibi-(?:tts|asr)-android/(?:models\.json|src/.+\.(?:kt|java))|"
        r"app/src/.+\.(?:kt|java|xml))"
    )
    records = subprocess.check_output(
        ["git", "diff", "--cached", "--raw", "-z", "--no-renames", "--no-abbrev"]
    ).decode().split("\0")
    if not records[0]:
        raise ValueError("Empty candidate")
    if records[-1] != "" or len(records) % 2 != 1:
        raise ValueError("Malformed staged diff")
    for header, path in zip(records[0::2], records[1::2]):
        old_mode, new_mode, _, _, status = header[1:].split()
        if (not allowed.fullmatch(path) or status not in ("A", "M", "D")
                or old_mode not in ("000000", "100644")
                or new_mode not in ("000000", "100644")):
            raise ValueError(f"Disallowed candidate change: {status} {path}")
    for engine, expected in {"tts": 3, "asr": 2}.items():
        manifest = git("show", f":chibi-{engine}-binding/Cargo.toml")
        pins = re.findall(r'git = "https://github\.com/simulacra-inc/chibi-runtime\.git", rev = "([0-9a-f]{40})"', manifest)
        if pins != [revision] * expected:
            raise ValueError(f"Unexpected upstream pins in {engine} manifest")
        # Ensure the lockfile references the candidate, not an older Git checkout.
        lock = git("show", f":chibi-{engine}-binding/Cargo.lock")
        refs = re.findall(r'git\+https://github\.com/simulacra-inc/chibi-runtime\.git\?rev=([0-9a-f]{40})#([0-9a-f]{40})', lock)
        if not refs or any(pair != (revision, revision) for pair in refs):
            raise ValueError(f"Unexpected upstream pins in {engine} lockfile")
        blob = git("rev-parse", f":chibi-{engine}-android/models.json")
        if blob != os.environ[f"{engine.upper()}_MODELS"]:
            raise ValueError(f"Model pins changed in {engine}")
    print("Candidate paths, runtime revisions and model pins verified.")

if __name__ == "__main__":
    main()
