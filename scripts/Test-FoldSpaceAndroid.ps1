[CmdletBinding()]
param(
    [string]$GradleCache = "$(if($env:GRADLE_USER_HOME){$env:GRADLE_USER_HOME}else{Join-Path $HOME '.gradle'})/caches/modules-2/files-2.1",
    [string]$MavenCache = (Join-Path $HOME '.m2/repository'),
    [string]$TestClasspath = $env:FOLDSPACE_ROBOLECTRIC_CP,
    [switch]$Capture
)
# Optional, offline Android 14 UI and Binder-client tests. No adb or device required.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Resolve-AndroidTools.ps1')
Initialize-FoldSpaceRust
$root = Split-Path -Parent $PSScriptRoot
$test = Join-Path $root 'foldspace/tests/android'
$sdk = Resolve-FoldSpaceAndroidSdk
$platform = Resolve-FoldSpaceAndroidJar $sdk
$aapt = Join-Path $sdk 'build-tools/36.0.0/aapt2.exe'
$java = Resolve-FoldSpaceJavaBin
$work = Join-Path $env:TEMP ('foldspace-android-' + [Guid]::NewGuid().ToString('N'))
$classes = Join-Path $work 'classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null

# Only resolve pinned coordinates, and only from a developer's local caches.
function Resolve-OfflineFixture([string]$spec) {
    $group,$name,$version,$ext = $spec.Split(':')
    if (!$ext) { $ext = 'jar' }
    $file = "$name-$version.$ext"
    $maven = Join-Path $MavenCache "$($group.Replace('.','/'))/$name/$version/$file"
    if (Test-Path -LiteralPath $maven) { return $maven }
    $folder = Join-Path $GradleCache "$group/$name/$version"
    if (Test-Path -LiteralPath $folder) {
        $jar = Get-ChildItem -LiteralPath $folder -Recurse -File -Filter $file | Select-Object -First 1
        if ($jar) { return $jar.FullName }
    }
    throw "Offline test dependency not found: $spec. See docs/VALIDATION.md."
}
$android = Resolve-OfflineFixture 'org.robolectric:android-all-instrumented:14-robolectric-10818077-i6'
$androidDir = Split-Path -Parent $android
if (!$TestClasspath) {
    $resolved = foreach ($spec in Get-Content -LiteralPath (Join-Path $test 'dependencies.txt')) {
        $archive = Resolve-OfflineFixture $spec
        if ($archive.EndsWith('.aar')) {
            $dir = Join-Path $work ([IO.Path]::GetFileNameWithoutExtension($archive))
            Expand-Archive -LiteralPath $archive -DestinationPath $dir
            Join-Path $dir 'classes.jar'
        } else { $archive }
    }
    $TestClasspath = $resolved -join ';'
}
$cache = if ($env:CARGO_TARGET_DIR) { [IO.Path]::GetFullPath($env:CARGO_TARGET_DIR) } else { Join-Path $env:LOCALAPPDATA 'FoldSpace/rust-target' }
& cargo build --locked --manifest-path (Join-Path $root 'foldspace/rust/Cargo.toml') --target-dir $cache
if ($LASTEXITCODE) { throw 'Desktop JNI build failed' }
$native = Join-Path $cache 'debug'
$deps = Get-Content (Join-Path $root 'foldspace/libs/dependencies.json') -Raw | ConvertFrom-Json
$libs = foreach ($entry in $deps) {
    if ($entry.file -notmatch '^[A-Za-z0-9_.-]+\.jar$') { continue }
    $path = Join-Path $root ('foldspace/libs/' + $entry.file)
    if ((Get-FileHash $path).Hash -ne $entry.sha256) { throw "Dependency mismatch: $path" }
    $path
}
# aapt2 on Windows requires a staging path with no non-ASCII characters.
Copy-Item -LiteralPath (Join-Path $root 'foldspace/res') -Destination $work -Recurse
Copy-Item -LiteralPath (Join-Path $root 'foldspace/AndroidManifest.xml') -Destination $work
Push-Location $work
try {
    & $aapt compile --dir res -o compiled.zip
    if ($LASTEXITCODE) { throw 'Resource compilation failed' }
    & $aapt link -I $platform --manifest AndroidManifest.xml --java gen -o test-resources.apk compiled.zip
    if ($LASTEXITCODE) { throw 'Resource linking failed' }
    $src = (Get-ChildItem -Path (Join-Path $root 'foldspace/src'),gen -Recurse -Filter '*.java').FullName
    $compile = (@($platform) + $libs) -join ';'
    & "$java/javac.exe" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -cp $compile -d $classes $src
    if ($LASTEXITCODE) { throw 'Android code compilation failed' }
    $cp = (@($classes,$TestClasspath,$android) + $libs) -join ';'
    & "$java/javac.exe" -encoding UTF-8 -cp $cp -d $classes -Xlint:-options -source 11 -target 11 (Join-Path $test 'LayoutTest.java')
    if ($LASTEXITCODE) { throw 'UI test compilation failed' }
    $snapshots = $Capture.IsPresent.ToString().ToLowerInvariant()
    & "$java/java.exe" -Xmx1900m "-Dfoldspace.capture=$snapshots" "-Djava.library.path=$native" "-Drobolectric.offline=true" "-Drobolectric.dependency.dir=$androidDir" -cp $cp org.junit.runner.JUnitCore com.mkf.foldspace.LayoutTest
    if ($LASTEXITCODE) { throw 'Android UI tests failed' }
    if ($Capture) { Write-Output "Android test renders: $work" }
} finally { Pop-Location }
