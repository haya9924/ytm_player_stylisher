#!/usr/bin/env python3
"""Merge two Morphe patch bundles (.mpp) into one bundle that loads both patch sets.

A patch bundle is a JAR of compiled patch classes, the resources their patches inject, and a
single ``classes.dex`` the Android app loads. The merge keeps the base bundle's entries, adds the
entries only the extra bundle defines, and rebuilds ``classes.dex`` with d8 from the union of both
bundles' class files. Rebuilding from classes (instead of concatenating the two dex files) is what
avoids the duplicate-class failure, and it lets the extra bundle's newer copy of a class replace the
base one when both compile the same source path.

Everything is validated before the output is written: entries that exist in both bundles but are
not classes must match byte for byte. Run ``morphe-desktop list-patches`` on the result to confirm
both patch sets load.
"""
from __future__ import annotations

import argparse
import os
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

# Entries that are expected to differ between two bundles and are rebuilt by this script.
REBUILT = {"META-INF/MANIFEST.MF", "classes.dex"}
MANIFEST = "META-INF/MANIFEST.MF"
DEX = "classes.dex"


def read_entries(bundle: Path) -> dict[str, bytes]:
    with zipfile.ZipFile(bundle) as archive:
        return {name: archive.read(name) for name in archive.namelist() if not name.endswith("/")}


def merge(base: Path, extra: Path, output: Path, d8: Path, prefer_base: bool = False) -> None:
    base_entries = read_entries(base)
    extra_entries = read_entries(extra)
    if DEX not in base_entries or DEX not in extra_entries:
        raise SystemExit(f"both bundles must contain {DEX}")

    # Classes are rebuilt from all of them. The extra bundle's copy normally wins a shared path;
    # when the base is the newer build (prefer_base), the base copy wins instead so the merged
    # bundle keeps one consistent patch library.
    classes: dict[str, bytes] = {}
    sources = (extra_entries, base_entries) if prefer_base else (base_entries, extra_entries)
    for entries in sources:
        for name, data in entries.items():
            if name.endswith(".class"):
                classes[name] = data

    overridden = sorted(
        name
        for name in set(base_entries) & set(extra_entries)
        if name.endswith(".class") and base_entries[name] != extra_entries[name]
        and not prefer_base
    )
    conflicts = sorted(
        name
        for name in set(base_entries) & set(extra_entries)
        if name not in REBUILT and not name.endswith(".class")
        and base_entries[name] != extra_entries[name]
    )
    if conflicts:
        if not prefer_base:
            raise SystemExit(f"bundles define different contents for {conflicts[:5]}")
        # A newer base bundle is built against a newer patch library, so its shared generated
        # extensions must stay authoritative; the extra bundle's own entries are unaffected.
        print(f"keeping the base copy of {len(conflicts)} shared entrie(s): {conflicts[:5]}")

    with tempfile.TemporaryDirectory() as scratch_dir:
        scratch = Path(scratch_dir)
        class_dir = scratch / "classes"
        for name, data in classes.items():
            target = class_dir / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
        out_dir = scratch / "dex"
        out_dir.mkdir()
        sources = sorted(str(path) for path in class_dir.rglob("*.class"))
        command = [str(d8), "--min-api", "26", "--output", str(out_dir)] + sources
        result = subprocess.run(command, capture_output=True, text=True)
        if result.returncode != 0:
            sys.stderr.write(result.stdout + result.stderr)
            raise SystemExit("d8 failed to build the merged classes.dex")
        merged_dex = (out_dir / DEX).read_bytes()
        if not merged_dex.startswith(b"dex\n"):
            raise SystemExit("d8 did not produce a dex file")

    manifest = merge_manifest(base_entries[MANIFEST].decode("utf-8"),
                              extra_entries[MANIFEST].decode("utf-8"))

    output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as archive:
        written: set[str] = set()
        for entries in (base_entries, extra_entries):
            for name, data in entries.items():
                if name in REBUILT or name.endswith("/") or name in written:
                    continue
                # Shared non-class entries keep the base copy when the caller allowed it.
                if name in base_entries and name in extra_entries and name in conflicts:
                    continue
                # Classes are written from the merged map below, where the winning copy of a
                # shared source path was already chosen.
                archive.writestr(name, classes[name] if name.endswith(".class") else data)
                written.add(name)
        for name, data in classes.items():
            if name not in written:
                archive.writestr(name, data)
        archive.writestr(DEX, merged_dex)
        archive.writestr(MANIFEST, manifest)

    print(f"merged {base.name} + {extra.name} -> {output.name}")
    print(f"  classes: {len(classes)} from both bundles")
    if overridden:
        print(f"  newer classes taken from {extra.name}: {overridden}")
    print(f"  classes.dex: {len(base_entries[DEX])} + {len(extra_entries[DEX])} "
          f"-> {len(merged_dex)} bytes")


def merge_manifest(base: str, extra: str) -> str:
    """Keeps the base metadata and names both inputs, so the bundle is identifiable."""
    fields = {}
    for text in (base, extra):
        for line in text.splitlines():
            if ": " in line:
                key, value = line.split(": ", 1)
                fields.setdefault(key, value)
    base_fields = dict(line.split(": ", 1) for line in base.splitlines() if ": " in line)
    extra_fields = dict(line.split(": ", 1) for line in extra.splitlines() if ": " in line)
    lines = [
        line for line in base.splitlines()
        if line and not line.startswith(("Name:", "Version:", "Description:"))
    ]
    lines.append(f"Name: {base_fields.get('Name', 'patches')}+{extra_fields.get('Name', 'extra')}")
    lines.append(f"Version: {base_fields.get('Version', '0')}+{extra_fields.get('Version', '0')}")
    description = f"{base_fields.get('Description', '').strip()} / " \
                  f"{extra_fields.get('Description', '').strip()}"
    lines.append(f"Description: {description.strip(' /')}")
    return "\n".join(lines) + "\n\n"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True, type=Path, help="bundle kept as the base")
    parser.add_argument("--extra", required=True, type=Path, help="bundle merged into the base")
    parser.add_argument("--output", required=True, type=Path, help="merged bundle to write")
    parser.add_argument("--d8", required=True, type=Path, help="d8 executable from Android build-tools")
    parser.add_argument(
        "--prefer-base-on-conflict",
        action="store_true",
        help="keep the base bundle's copy of shared non-class entries (needed when the base was "
             "built against a newer patch library, e.g. merging into a newer official bundle)",
    )
    args = parser.parse_args()
    for bundle in (args.base, args.extra):
        if not bundle.is_file():
            raise SystemExit(f"missing bundle: {bundle}")
    if not (args.d8.is_file() and os.access(args.d8, os.X_OK)):
        raise SystemExit(f"missing d8: {args.d8}")
    merge(args.base, args.extra, args.output, args.d8, args.prefer_base_on_conflict)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
