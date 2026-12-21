# Optional Windows x64 probe dependencies. Keep SDKs project-local and verify before extracting.
# Run from the repository root. No PATH, registry or machine-wide toolchain changes.
if (!(Test-Path 'tools/hil/test-compiler-fixtures.cjs')) { throw 'Start in the Halo repository root.' }
$ErrorActionPreference='Stop'
$root=Join-Path (Get-Location) '.local-android/wasi-tools'
New-Item $root -ItemType Directory -Force | Out-Null
function Get-HaloToolArchive([string]$uri,[string]$hash){
 $file=Join-Path $root ($uri.Split('/')[-1])
 if (!(Test-Path $file) -or ((Get-FileHash $file).Hash -ne $hash)) {
  & curl.exe -fsSL --retry 2 -o $file $uri
  if ($LASTEXITCODE){throw "download failed $uri"}
 }
 if((Get-FileHash $file).Hash -ne $hash){throw "tool digest failure $uri"}
 "verified $file"
 & tar -xf $file -C $root
 if ($LASTEXITCODE){throw "tool extract failed $uri"}
}
Get-HaloToolArchive 'https://go.dev/dl/go1.27.5.windows-amd64.zip' 'd32fac0b088b92c35df5c230fd5e8a71f3b68c5196c5c53dd349cbcb989e1847'
Get-HaloToolArchive 'https://static.rust-lang.org/dist/2026-11-27/rustc-1.100.1-x86_64-pc-windows-gnu.tar.xz' 'd22d212fae56034ed225dc690816add8c5c66e79ef9b1bf2099487abec7a7e35'
Get-HaloToolArchive 'https://static.rust-lang.org/dist/2026-11-27/rust-std-1.100.1-wasm32-wasip1.tar.xz' 'e5510b89296c6a546228f5b7355226774cb25591109682249b649215e844760f'
Get-HaloToolArchive 'https://github.com/WebAssembly/wasi-sdk/releases/download/wasi-sdk-35/wasi-sdk-35.0-x86_64-windows.tar.gz' '1b7b1a913800d15a033e70ec0d2ea5809023e683e08d0d57fd88c752545935ab'
