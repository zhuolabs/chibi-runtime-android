"""Pin the latest upstream runtime and its compatible Hugging Face assets."""

import json
import os
from pathlib import Path
import re
import subprocess

UPSTREAM = "https://github.com/simulacra-inc/chibi-runtime.git"
CATALOG = "https://raw.githubusercontent.com/simulacra-inc/chibi-runtime"
ENGINES = {"tts": 3, "asr": 2}


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def read_catalog(raw):
    # The upstream module exports a JSON object preceded by a comment.
    _, prefix, data = raw.partition("export default ")
    if not prefix:
        raise ValueError("No catalog export in upstream js/catalog.mjs")
    return json.loads(data.strip().removesuffix(";"))["models"]


def update_models(current, catalog):
    by_repository = {model["repository"]: model for model in catalog}
    updated = []
    for entry in current:
        model = by_repository[entry["repository"]]
        asset, = (file for file in model["files"] if file["file"] == entry["path"])
        revision, sha256 = model["revision"], asset["sha256"]
        if not re.fullmatch(r"[0-9a-f]{40}", revision or ""):
            raise ValueError(f"Missing pinned model revision for {entry['repository']}")
        if not re.fullmatch(r"[0-9a-f]{64}", sha256 or ""):
            raise ValueError(f"Missing SHA-256 for {entry['path']}")
        updated.append(dict(entry, revision=revision, sha256=sha256))
    return updated


def next_version(tags):
    stable = [
        tuple(map(int, match.groups()))
        for tag in tags
        if (match := re.fullmatch(r"v(\d+)\.(\d+)\.(\d+)", tag))
    ]
    if not stable:
        return "0.1.0"
    major, minor, patch = max(stable)
    return f"{major}.{minor}.{patch + 1}"


def main():
    revision, ref = command("git", "ls-remote", "--exit-code", UPSTREAM, "HEAD").split()
    if ref != "HEAD" or not re.fullmatch(r"[0-9a-f]{40}", revision):
        raise ValueError("Unexpected chibi-runtime HEAD")
    catalog = read_catalog(command(
        "curl", "--fail", "--silent", "--show-error", "--location", "--retry", "3",
        f"{CATALOG}/{revision}/js/catalog.mjs",
    ))
    changed = False
    previous_revisions = set()
    pins = rf'(git = "{re.escape(UPSTREAM)}", rev = ")([0-9a-f]{{40}})(")'
    for engine, expected_deps in ENGINES.items():
        model_file = Path(f"chibi-{engine}-android/models.json")
        models = json.loads(model_file.read_text())
        updated = update_models(models, catalog)

        manifest_file = Path(f"chibi-{engine}-binding/Cargo.toml")
        original = manifest_file.read_text()
        previous_revisions.update(match.group(2) for match in re.finditer(pins, original))
        manifest, count = re.subn(pins, rf"\g<1>{revision}\g<3>", original)
        if count != expected_deps:
            raise ValueError(f"Expected {expected_deps} dependencies in {manifest_file}, found {count}")
        if manifest != original:
            manifest_file.write_text(manifest)
            subprocess.run(
                ["cargo", "metadata", "--format-version", "1", "--manifest-path", str(manifest_file)],
                stdout=subprocess.DEVNULL, check=True,
            )
            changed = True
        if updated != models:
            model_file.write_text(json.dumps(updated, indent=2) + "\n")
            changed = True

    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        print(f"changed={str(changed).lower()}", file=output)
        if changed:
            if len(previous_revisions) != 1:
                raise ValueError("Expected one current upstream revision across bindings")
            print(f"previous={previous_revisions.pop()}", file=output)
            print(f"revision={revision}", file=output)
            for engine in ENGINES:
                print(f"{engine}-models={command('git', 'hash-object', f'chibi-{engine}-android/models.json')}", file=output)
            print(f"version={next_version(command('git', 'tag', '--list').splitlines())}", file=output)


if __name__ == "__main__":
    main()
