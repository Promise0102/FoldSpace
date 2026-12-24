[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$Ndk,
    [Parameter(Mandatory)][string]$Headers
)
$ErrorActionPreference = 'Stop'
$llvm = Join-Path $Ndk 'toolchains/llvm/prebuilt/windows-x86_64/bin'
$expected = @(Get-ChildItem -LiteralPath $Headers -Filter '*.h' | ForEach-Object {
    $contents = Get-Content -LiteralPath $_.FullName -Raw
    foreach ($match in [regex]::Matches($contents, 'JNICALL\s+(Java_com_mkf_foldspace_\w+)')) {
        $match.Groups[1].Value
    }
} | Sort-Object -Unique)
if (!$expected.Count) { throw 'No JNI declarations found in javac headers.' }
$machines = [ordered]@{
    'arm64-v8a' = 'AArch64'
    'armeabi-v7a' = 'ARM'
    'x86_64' = 'Advanced Micro Devices X86-64'
    'x86' = 'Intel 80386'
}
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
try {
    foreach ($abi in $machines.Keys) {
        $entry = $zip.GetEntry("lib/$abi/libfoldspace.so")
        if (!$entry -or $entry.Length -lt 1024) { throw "Missing native library for $abi" }
        $file = Join-Path $env:TEMP ('foldspace-elf-' + [Guid]::NewGuid().ToString('N') + '.so')
        try {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $file)
            $elf = & "$llvm\llvm-readelf.exe" -h -l -d -W $file
            if ($LASTEXITCODE -or !($elf -match ('Machine:\s+' + [regex]::Escape($machines[$abi]) + '\s*$'))) {
                throw "Wrong ELF architecture for $abi"
            }
            $segments = @($elf -match '^\s*LOAD\s')
            if (!$segments.Count -or ($segments -notmatch '\s0x4000\s*$')) {
                throw "Invalid 16 KiB LOAD alignment for $abi"
            }
            if (($elf -match 'TEXTREL') -or !($elf -match 'SONAME.*\[libfoldspace\.so\]')) {
                throw "Unexpected SONAME or text relocation for $abi"
            }
            $symbols = & "$llvm\llvm-nm.exe" -D --defined-only --format=just-symbols $file
            if ($LASTEXITCODE) { throw "Failed to inspect native exports for $abi" }
            $jni = @($symbols -cmatch '^Java_' | Sort-Object -Unique)
            $missing = Compare-Object -ReferenceObject $expected -DifferenceObject $jni -CaseSensitive
            if ($missing) { throw "JNI declarations and exports differ for $abi. $($missing.InputObject -join ', ')" }
            [pscustomobject]@{ abi=$abi; symbols=$jni.Count; alignment=16384; sha256=(Get-FileHash -LiteralPath $file).Hash }
        } finally {
            if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
        }
    }
} finally { $zip.Dispose() }
