[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Stage,
    [Parameter(Mandatory)][string]$Ndk,
    [Parameter(Mandatory)][string]$Version
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Resolve-AndroidTools.ps1')
Initialize-FoldSpaceRust
$project = Split-Path -Parent $PSScriptRoot
$manifest = Join-Path $project 'foldspace/rust/Cargo.toml'
$llvm = Join-Path $Ndk 'toolchains/llvm/prebuilt/windows-x86_64/bin'
$clang = Join-Path $llvm 'clang.exe'
if (!(Test-Path -LiteralPath $clang)) { throw "NDK clang missing at $clang. Set ANDROID_NDK_HOME." }
$metadata = & cargo metadata --format-version 1 --no-deps --locked --manifest-path $manifest | ConvertFrom-Json
if ($LASTEXITCODE -or $metadata.packages[0].version -ne $Version) { throw 'Cargo and Android versions must match.' }
# Keep build outputs off non-ASCII paths for the MinGW linker on Windows.
$cache = if ($env:CARGO_TARGET_DIR) { $metadata.target_directory } else { Join-Path $env:LOCALAPPDATA 'FoldSpace/rust-target' }
$cargoHome = if ($env:CARGO_HOME) { [IO.Path]::GetFullPath($env:CARGO_HOME) } else { Join-Path $HOME '.cargo' }
# Keep Rust panic locations useful without shipping absolute build paths.
$pathFlags = @("--remap-path-prefix=$project=/foldspace", "--remap-path-prefix=$cargoHome=/cargo", "--remap-path-prefix=$cache=/target")
$targets = [ordered]@{
    'arm64-v8a' = 'aarch64-linux-android'
    'armeabi-v7a' = 'armv7-linux-androideabi'
    'x86_64' = 'x86_64-linux-android'
    'x86' = 'i686-linux-android'
}
foreach ($abi in $targets.Keys) {
    $triple = $targets[$abi]
    $key = 'CARGO_TARGET_' + $triple.ToUpperInvariant().Replace('-', '_')
    $linker = $key + '_LINKER'
    # Encoded flags also support project and user directories containing spaces.
    $flags = 'CARGO_ENCODED_RUSTFLAGS'
    $oldLinker = [Environment]::GetEnvironmentVariable($linker)
    $oldFlags = [Environment]::GetEnvironmentVariable($flags)
    try {
        [Environment]::SetEnvironmentVariable($linker, $clang)
        $clangTriple = if ($abi -eq 'armeabi-v7a') { 'armv7a-linux-androideabi' } else { $triple }
        $argsForTarget = ($pathFlags + @("-Clink-arg=--target=$($clangTriple)30", '-Clink-arg=-Wl,-z,max-page-size=16384', '-Clink-arg=-Wl,-soname,libfoldspace.so')) -join [char]31
        [Environment]::SetEnvironmentVariable($flags, $argsForTarget)
        & cargo build --manifest-path $manifest --release --locked --target $triple --target-dir $cache
        if ($LASTEXITCODE) { throw "Rust build failed for $abi. Check rustup target add $triple." }
    } finally {
        [Environment]::SetEnvironmentVariable($linker, $oldLinker)
        [Environment]::SetEnvironmentVariable($flags, $oldFlags)
    }
    $dest = Join-Path $Stage "lib/$abi"
    New-Item -ItemType Directory -Path $dest -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $cache "$triple/release/libfoldspace.so") -Destination $dest
}
