#!/usr/bin/env python3
"""Check the cache-saved indicator hook in a patched APK.

Usage: python3 tests/check_cache_indicator.py PATCHED_APK EXPECTED

EXPECTED is "on" when the ym_morphe patch was applied with cacheSavedIndicator=true and "off"
otherwise. The indicator draws into the player page's ViewOverlay, so this only inspects DEX:
the extension class must always ship in the bundle, while the attach call exists exactly once
when the option was enabled.
"""
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
sdk = Path(os.environ.get('ANDROID_HOME', root / 'tools/android-sdk'))
dexdump = sdk / 'build-tools/36.0.0/dexdump'
attach = 'Lapp/morphe/extension/ym/CacheSavedIndicator;.attach:(Landroid/view/View;)V'
indicator = 'Lapp/morphe/extension/ym/CacheSavedIndicator;'
inflate = "onFinishInflate"
lookup = 'WatchWhileLayout;.findViewById:(I)Landroid/view/View;'
instruction = re.compile(r'\|[0-9a-f]{4}: ')

apk, expected = Path(sys.argv[1]), sys.argv[2]
assert expected in ('on', 'off'), sys.argv

classes = []
with zipfile.ZipFile(apk) as archive, tempfile.TemporaryDirectory() as directory:
    for name in archive.namelist():
        if not re.fullmatch(r'classes\d*\.dex', name):
            continue
        path = Path(directory) / name
        path.write_bytes(archive.read(name))
        dump = subprocess.run([dexdump, '-d', path], capture_output=True, check=True) \
            .stdout.decode('utf-8', 'replace')
        classes.append((name, dump))
        path.unlink()

assert any(indicator in dump for _, dump in classes), f'{apk}: extension class missing'

hooks = [(name, dump) for name, dump in classes if attach in dump]
calls = sum(dump.count(attach) for _, dump in classes)
if expected == 'off':
    assert not hooks, f'{apk}: attach call must not exist when the option is disabled'
    print('OK: indicator class ships but no attach call is installed')
    sys.exit(0)

assert len(hooks) == 1 and calls == 1, f'{apk}: expected exactly one attach call, found {calls}'
name, dump = hooks[0]
# The call must be the last statement of WatchWhileLayout.onFinishInflate: immediately before
# the method's single return, after every native lookup, store and listener registration.
lines = dump.splitlines()
index = next(i for i, line in enumerate(lines) if attach in line)
# The immediately enclosing method header, whatever it is: this is what must be onFinishInflate.
function = next(i for i in range(index, -1, -1) if re.search(r"name\s+: '", lines[i]))
assert re.search(r"name\s+: 'onFinishInflate'", lines[function]), \
    f'{apk}: attach is inside {lines[function].strip()}, not onFinishInflate'
klass = next(i for i in range(function, -1, -1) if 'Class descriptor' in lines[i])
assert 'Lcom/google/android/apps/youtube/music/watchpage/ui/WatchWhileLayout;' in lines[klass], \
    f'{apk}: attach must run inside WatchWhileLayout'
assert not any('Class descriptor' in line for line in lines[function:index]), \
    f'{apk}: attach must stay inside the one class' 
end = next((i for i in range(index, len(lines)) if 'Class descriptor' in lines[i]
            or re.search(r"name\s+: '", lines[i])), len(lines))
body = '\n'.join(lines[function:index])
assert body.count(lookup) >= 2, f'{apk}: attach must follow the native lookups'
assert 'return-void' not in body, f'{apk}: attach must run after the method body, not in the middle'
tail = [line for line in lines[index + 1:end] if instruction.search(line)]
assert len(tail) == 1 and 'return-void' in tail[0], f'{apk}: attach must be the last statement'
assert sum('setOnClickListener' in line for line in lines[function:index]) >= 2, \
    f'{apk}: attach must run after the native registrations, not before them'
print(f'OK: {name} attaches the indicator once as the last statement of WatchWhileLayout.{inflate}')
