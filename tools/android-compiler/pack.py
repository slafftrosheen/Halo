"""Assemble the Android-only compiler inputs from locked Termux packages."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import tarfile
import zipfile

lock = json.loads(Path(__file__).with_name('packages.json').read_text())
root = Path('.local-android/compiler')
executables = {'bin/clang-21': 'clang', 'bin/lld': 'lld', 'bin/rustc': 'rustc', 'lib/go/bin/go': 'go'}


def pack(arch):
    folder = root / arch
    native = folder / 'native'
    native.mkdir(exist_ok=True)
    links = []
    items = set()
    with zipfile.ZipFile(folder / 'payload.zip', 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=2) as payload:
        for name, (_, digest) in lock[arch].items():
            file = folder / (name + '.deb')
            assert hashlib.file_digest(file.open('rb'), 'sha256').hexdigest() == digest
            print(arch, name, flush=True)
            with subprocess.Popen(['tar.exe', '-xOf', str(file), 'data.tar.xz'], stdout=subprocess.PIPE) as proc:
                with tarfile.open(fileobj=proc.stdout, mode='r|xz') as archive:
                    for part in archive:
                        if part.isdir():
                            continue
                        prefix = './data/data/com.termux/files/usr/'
                        assert part.name.startswith(prefix)
                        key = part.name[len(prefix):]
                        assert '..' not in key.split('/') and '\\' not in key and not key.startswith('/')
                        tool = re.fullmatch(r'lib/go/pkg/tool/android_\w+/(asm|compile|link)', key)
                        binary = executables.get(key) or (tool and 'go_' + tool[1])
                        shared = re.fullmatch(r'lib/(?:rustlib/[^/]+/lib/)?(lib[^/]+\.so(?:\.[0-9.]+)?)', key)
                        if shared and shared[1].startswith(('libLTO.', 'libclang.', 'libRemarks.', 'libarcher.')):
                            continue
                        if shared and name == 'rust' and not shared[1].startswith(('librustc_driver-', 'libstd-')):
                            continue
                        if binary or shared:
                            if not part.isfile():
                                print('alias', key, part.linkname)
                                if shared:
                                    links.append((shared[1], Path(part.linkname).name))
                                continue
                            dest = ('libtool_' + binary + '.so') if binary else shared[1]
                            if not dest.endswith('.so'):
                                links.append((dest, dest + '.so'))
                                dest += '.so'
                            (native / dest).write_bytes(archive.extractfile(part).read())
                            items.add(dest)
                            continue
                        wanted = (key.startswith(('lib/clang/21/include/', 'lib/clang/21/lib/wasm32-unknown-wasip1/',
                                                  'share/wasi-sysroot/include/', 'lib/rustlib/wasm32-wasip1/lib/',
                                                  'lib/go/pkg/include/', 'share/doc/', 'share/licenses/'))
                                  or (key.startswith('share/wasi-sysroot/lib/wasm32-wasip1/') and '/llvm-lto/' not in key and '/eh/' not in key)
                                  or (key.startswith('lib/go/src/') and '/testdata/' not in key and not key.endswith('_test.go'))
                                  or key in ('lib/go/VERSION', 'lib/go/go.env', 'lib/go/LICENSE', 'lib/go/PATENTS'))
                        if wanted and part.isfile() and key not in payload.NameToInfo:
                            payload.writestr(key, archive.extractfile(part).read())
                        elif wanted and not part.isfile():
                            print('link', key, part.linkname)
                proc.stdout.read()
                assert proc.wait() == 0
        # The Android package manager only extracts lib*.so executable files.
        aliases = dict(links)
        for alias, target in aliases.items():
            for _ in range(8):
                if target in items:
                    break
                target = aliases.get(target, '')
            if target in items and alias not in items:
                payload.writestr('aliases/' + alias, target)
    (folder / 'native.json').write_text(json.dumps(sorted(items)))
    print('packaged', sorted(items), flush=True)


if __name__ == '__main__':
    for selected in sys.argv[1:] or lock:
        pack(selected)
