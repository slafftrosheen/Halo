"""Assemble a local, debug-signed APK per Android ABI. Run pack.py first."""
import json
import os
from pathlib import Path
import subprocess
import sys
import zipfile

src = Path(__file__).parent
sdk = Path('.local-android/sdk')
root = Path('.local-android/compiler')
build = sdk / 'build-tools/37.0.0'
jar = sdk / 'platforms/android-36/android.jar'
key = Path.home() / '.android/debug.keystore'
classes = root / 'classes'
classes.mkdir(exist_ok=True)
java = Path(os.environ['JAVA_HOME']) / 'bin'
abis = {'x86_64': 'x86_64', 'aarch64': 'arm64-v8a'}


def run(*args):
    subprocess.run(list(map(str, args)), check=True)


run(java / 'javac.exe', '--release', '11', '-classpath', jar, '-d', classes, src / 'CompileService.java')
run(build / 'd8.bat', '--lib', jar, '--min-api', 29, '--output', root, *classes.rglob('*.class'))
for arch in sys.argv[1:] or abis:
    folder = root / arch
    unsigned = folder / 'unsigned.apk'
    aligned = folder / 'aligned.apk'
    output = Path('releases') / ('halo-compiler-' + abis[arch] + '.apk')
    run(build / 'aapt2.exe', 'link', '--manifest', src / 'AndroidManifest.xml', '-I', jar, '-o', unsigned)
    with zipfile.ZipFile(unsigned, 'a', compression=zipfile.ZIP_DEFLATED, compresslevel=2) as apk:
        apk.write(root / 'classes.dex', 'classes.dex')
        apk.write(folder / 'payload.zip', 'assets/payload.zip', compress_type=zipfile.ZIP_STORED)
        libraries = json.loads((folder / 'native.json').read_text())
        assert any(item.startswith('librustc_driver-') for item in libraries)
        for lib in libraries:
            apk.write(folder / 'native' / lib, 'lib/' + abis[arch] + '/' + lib)
    run(build / 'zipalign.exe', '-f', '-P', 16, '4', unsigned, aligned)
    run(build / 'apksigner.bat', 'sign', '--ks', key, '--ks-pass', 'pass:android',
        '--key-pass', 'pass:android', '--out', output, aligned)
    run(build / 'apksigner.bat', 'verify', '--print-certs', output)
    print(output, output.stat().st_size)
