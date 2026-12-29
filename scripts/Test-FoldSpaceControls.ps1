[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Resolve-AndroidTools.ps1')
Initialize-FoldSpaceRust
$projectRoot = Split-Path -Parent $PSScriptRoot
$javaBin = Resolve-FoldSpaceJavaBin
$manifest = Join-Path $projectRoot 'foldspace/rust/Cargo.toml'
$testStage = Join-Path $env:TEMP ('foldspace-controls-test-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testStage | Out-Null
$cache = if ($env:CARGO_TARGET_DIR) { [IO.Path]::GetFullPath($env:CARGO_TARGET_DIR) } else { Join-Path $env:LOCALAPPDATA 'FoldSpace/rust-target' }
& cargo test --manifest-path $manifest --locked --target-dir $cache
if ($LASTEXITCODE) { throw 'Rust unit tests failed' }
& cargo build --manifest-path $manifest --locked --target-dir $cache
if ($LASTEXITCODE) { throw 'Desktop JNI build failed' }
$native = Join-Path $cache 'debug'
if (!(Test-Path -LiteralPath (Join-Path $native 'foldspace.dll'))) { throw 'Missing desktop library' }
$source = Join-Path $projectRoot 'foldspace/src/com/mkf/foldspace'
$files = @(Get-ChildItem -LiteralPath $source -Filter '*.java' | Where-Object {
    # Compile the same platform-independent adapters used by D8, without Android stubs.
    !(Select-String -LiteralPath $_.FullName -Pattern '^\s*import\s+(android\.|rikka\.|org\.json\.)' -Quiet)
} | ForEach-Object { $_.FullName })
$tests = @(Get-ChildItem -LiteralPath (Join-Path $projectRoot 'foldspace/tests') -Filter '*Test.java')
$files += @($tests.FullName)
& "$javaBin\javac.exe" -encoding UTF-8 -d $testStage $files
if ($LASTEXITCODE) { throw 'Test compilation failed' }
foreach ($test in $tests) {
    $class = 'com.mkf.foldspace.' + $test.BaseName
    $search = if ($test.BaseName -eq 'ServiceLoaderTest') { $testStage } else { $native }
    & "$javaBin\java.exe" -Xcheck:jni "-Djava.library.path=$search" -cp $testStage $class $native
    if ($LASTEXITCODE) { throw "Test failed: $class" }
}
Write-Output "Passed $($tests.Count) JVM test suites with JNI checks."

# Run client-side authorization against local substitutes only, in an isolated
# classpath. No Android device, privileged shell or real permission request.
$fixtureRoot = Join-Path $projectRoot 'foldspace/tests/root'
$fixtureStage = Join-Path $testStage 'root'
New-Item -Path $fixtureStage -ItemType Directory | Out-Null
$fixtures = @(Get-ChildItem -LiteralPath $fixtureRoot -Recurse -Filter '*.java')
$clients = @('RootAccess.java','HostBinding.java','HostProtocol.java') | ForEach-Object { Join-Path $source $_ }
& "$javaBin\javac.exe" -encoding UTF-8 -d $fixtureStage $fixtures.FullName $clients
if ($LASTEXITCODE) { throw 'Root client fixture compilation failed' }
$cases = @(
    'default','granted','dual','toRoot','denied','nosu','wrongUid','wrongVersion','noCallback',
    'cancelBefore','cancelLate','timeout','retry','disconnect','idle','secondary','oldSession',
    'disconnectedReconnect','nullBinding','dead','launchFail','doubleCancel','queuedRetry',
    'pendingRetry','earlyRetry','deniedRetry','duplicateConnection','leaveDuringPrompt',
    'sharedShizuku','lateShizuku','preflight'
)
foreach ($case in $cases) {
    & "$javaBin\java.exe" -cp $fixtureStage com.mkf.foldspace.Check $case
    if ($LASTEXITCODE) { throw "Root client test failed: $case" }
}
Write-Output "Passed $($cases.Count) offline authorization scenarios with simulated system services."
