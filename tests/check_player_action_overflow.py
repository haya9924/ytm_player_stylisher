#!/usr/bin/env python3
"""Check 9.30.53's player row and stock listener in all three bundle configurations.

Usage: python3 tests/check_player_action_overflow.py ORIGINAL OVERFLOW STYLING BOTH
"""
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

sdk = Path(os.environ.get('ANDROID_HOME', Path(__file__).resolve().parents[1] / 'tools/android-sdk'))
tools = sdk / 'build-tools/36.0.0'
row_type = 'app.morphe.extension.ym.PlayerActionRow'
hook = 'Lapp/morphe/extension/ym/PlayerActionMenu;.bind:'
stock = 'Landroid/widget/ImageView;.setOnClickListener:'


def check_apk(apk, enabled):
    resources = subprocess.check_output(
        [tools / 'aapt2', 'dump', 'resources', apk], text=True)
    layout = re.search(r'\blayout/watch_while_layout\n\s+\(\) \(file\) (\S+)', resources)[1]
    xml = subprocess.check_output(
        [tools / 'aapt2', 'dump', 'xmltree', apk, '--file', layout], text=True)
    # Resource-ID stability matters: both the host and the injected code use these IDs.
    for name, expected in [('player_page', '08fc'), ('contextual_menu', '02db'),
                           ('video_action_bar', '0df2')]:
        assert re.search(rf'resource 0x7f0b{expected} id/{name}\b', resources), (apk, name)
    lines = xml.splitlines()
    indices = [i for i, line in enumerate(lines) if 'id(0x010100d0)=@0x7f0b0df2' in line]
    assert len(indices) == 1, (apk, indices)
    i = indices[0]
    assert lines[i - 1].strip().startswith(f'E: {row_type if enabled else "FrameLayout"} '), apk
    attributes = lines[i:i + 4]

    targets, hooks = [], 0
    with zipfile.ZipFile(apk) as archive, tempfile.TemporaryDirectory() as directory:
        for name in archive.namelist():
            if not re.fullmatch(r'classes\d*\.dex', name):
                continue
            data = archive.read(name)
            if b'Lrxx;' not in data or b'Lrwg;' not in data:
                continue
            path = Path(directory) / name
            path.write_bytes(data)
            with subprocess.Popen([tools / 'dexdump', '-d', path], stdout=subprocess.PIPE,
                                  encoding='utf-8', errors='replace') as dump:
                prev = ''
                for line in dump.stdout:
                    if hook in line:
                        hooks += 1
                    init = re.search(r'invoke-direct \{(v\d+), v\d+\}, Lrwg;\.<init>:\(Lrxx;\)V', prev)
                    if init:
                        assert f'{{v6, {init[1]}}}' in line, line
                        targets.append(line)
                    prev = line
                assert dump.wait() == 0, apk
            path.unlink()
    assert len(targets) == 1 and hooks == int(enabled), (apk, len(targets), hooks)
    assert (hook if enabled else stock) in targets[0], targets[0]
    return [line.strip() for line in attributes]


if __name__ == '__main__':
    original, overflow, styling, both = sys.argv[1:]
    original_attrs = check_apk(original, False)
    for path, enabled in ((overflow, True), (styling, False), (both, True)):
        assert check_apk(path, enabled) == original_attrs, path
    print('OK: only the overflow patch replaces the native row class and its contextual-menu setter')
