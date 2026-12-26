[CmdletBinding()]
param(
    [string]$Version = '0.7.1',
    [string]$Ndk = $env:ANDROID_NDK_HOME,
    [string]$BuildToolsVersion = '36.0.0',
    [string]$AndroidPlatform,
    [string]$OutputDirectory
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Resolve-AndroidTools.ps1')
Initialize-FoldSpaceRust
$projectRoot = Split-Path -Parent $PSScriptRoot
[xml]$sourceManifest = Get-Content -LiteralPath (Join-Path $projectRoot 'foldspace\AndroidManifest.xml') -Raw
$manifestVersion = $sourceManifest.manifest.GetAttribute('versionName','http://schemas.android.com/apk/res/android')
if ($Version -ne $manifestVersion) { throw 'Requested output version does not match the source manifest.' }
$dependencyRecords = Get-Content -LiteralPath (Join-Path $projectRoot 'foldspace\libs\dependencies.json') -Raw | ConvertFrom-Json
$rootBootstrap = @($dependencyRecords | Where-Object { $_.file -ceq 'assets/main.jar' })
if ($rootBootstrap.Count -ne 1) { throw 'Expected one pinned libsu assets/main.jar.' }
foreach ($dependency in $dependencyRecords) {
    $actual = (Get-FileHash -LiteralPath (Join-Path $projectRoot ('foldspace\libs\' + $dependency.file)) -Algorithm SHA256).Hash
    if ($actual -ne $dependency.sha256) { throw ('Dependency hash mismatch: ' + $dependency.file) }
}
$glassSource=Get-Content -LiteralPath (Join-Path $projectRoot 'foldspace/libs/liquid-glass-source.json') -Raw | ConvertFrom-Json
foreach($entry in @(@{path=$glassSource.sourcePath;hash=$glassSource.sha256},@{path=$glassSource.licensePath;hash=$glassSource.licenseSha256})) {
    if((Get-FileHash -LiteralPath (Join-Path $projectRoot $entry.path) -Algorithm SHA256).Hash -ne $entry.hash){throw 'Liquid glass source or license hash mismatch.'}
}
$sdkPath = Resolve-FoldSpaceAndroidSdk
if (!$Ndk) { $Ndk = Join-Path $sdkPath 'ndk/28.2.13676358' }
$Ndk = (Resolve-Path -LiteralPath $Ndk).Path
$buildTools = Join-Path $sdkPath ('build-tools/' + $BuildToolsVersion)
if (!(Test-Path -LiteralPath (Join-Path $buildTools 'aapt2.exe'))) { throw 'Requested Android Build Tools version not found.' }
$androidJar = Resolve-FoldSpaceAndroidJar $sdkPath $AndroidPlatform
$javaBin = Resolve-FoldSpaceJavaBin
$env:JAVA_HOME = Split-Path -Parent $javaBin
$env:PATH = $javaBin + ';' + $env:PATH
if (!$OutputDirectory) { $OutputDirectory = Join-Path $projectRoot 'output' }
elseif (![IO.Path]::IsPathRooted($OutputDirectory)) { $OutputDirectory = Join-Path $projectRoot $OutputDirectory }
$OutputDirectory = [IO.Path]::GetFullPath($OutputDirectory)
$outputPath = Join-Path $OutputDirectory ('foldspace-' + $Version + '-signed.apk')
if (Test-Path -LiteralPath $outputPath) { throw 'Signed output already exists.' }
$stagePath = Join-Path $env:TEMP ('foldspace-build-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stagePath | Out-Null
& (Join-Path $PSScriptRoot 'Build-Rust.ps1') -Stage $stagePath -Ndk $Ndk -Version $manifestVersion
Copy-Item -LiteralPath (Join-Path $projectRoot 'foldspace\res') -Destination $stagePath -Recurse
Copy-Item -LiteralPath (Join-Path $projectRoot 'foldspace\src') -Destination $stagePath -Recurse
Copy-Item -LiteralPath (Join-Path $projectRoot 'foldspace\AndroidManifest.xml') -Destination $stagePath
New-Item -ItemType Directory -Path (Join-Path $stagePath 'libs'),(Join-Path $stagePath 'assets') | Out-Null
# libsu loads its pre-dexed bootstrap through AssetManager. Only the pinned
# top-level JARs belong on the javac classpath and in the app's D8 inputs.
foreach ($dependency in $dependencyRecords) {
    $file = $dependency.file
    $destination = if ($file -ceq 'assets/main.jar') { 'assets' }
                   elseif ($file -cmatch '^[A-Za-z0-9_.-]+\.jar$') { 'libs' }
                   else { throw ('Unexpected dependency path: ' + $file) }
    Copy-Item -LiteralPath (Join-Path $projectRoot "foldspace/libs/$file") -Destination (Join-Path $stagePath $destination)
}
Get-ChildItem -LiteralPath (Join-Path $projectRoot 'foldspace\libs') -Filter *.txt | Copy-Item -Destination (Join-Path $stagePath 'assets')
$rustLicense = Join-Path (& rustc --print sysroot) 'share/doc/rust/COPYRIGHT-library.html'
if (Test-Path -LiteralPath $rustLicense) {
    Copy-Item -LiteralPath $rustLicense -Destination (Join-Path $stagePath 'assets/Rust-std-COPYRIGHT.html')
}
Push-Location $stagePath
try {
    & "$buildTools\aapt2.exe" compile --dir res -o compiled.zip
    if ($LASTEXITCODE) { throw 'Resource compilation failed' }
    & "$buildTools\aapt2.exe" link -I $androidJar --manifest AndroidManifest.xml --java gen -A assets --min-sdk-version 30 --target-sdk-version 35 -o resources.apk compiled.zip
    if ($LASTEXITCODE) { throw 'Resource link failed' }
    New-Item -ItemType Directory -Path classes,dex | Out-Null
    $sourceFiles = @(Get-ChildItem -Path src,gen -Filter *.java -Recurse | ForEach-Object { $_.FullName })
    $dependencies = @(Get-ChildItem -LiteralPath (Join-Path $stagePath 'libs') -Filter *.jar | ForEach-Object { $_.FullName })
    $compilePath = (@($androidJar) + $dependencies) -join ';'
    & "$javaBin\javac.exe" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -classpath $compilePath -h headers -d classes $sourceFiles
    if ($LASTEXITCODE) { throw 'Java compilation failed' }
    & "$javaBin\jar.exe" cf classes.jar -C classes .
    if ($LASTEXITCODE) { throw 'Class archive failed' }
    & "$buildTools\d8.bat" classes.jar $dependencies --lib $androidJar --min-api 30 --output dex
    if ($LASTEXITCODE) { throw 'Dex compilation failed' }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::Open((Join-Path $stagePath 'resources.apk'),[IO.Compression.ZipArchiveMode]::Update)
    try {
        $bootstrap = $zip.GetEntry('assets/main.jar')
        if (!$bootstrap) { throw 'Missing libsu bootstrap in APK assets.' }
        $stream = $bootstrap.Open()
        try {
            if ((Get-FileHash -InputStream $stream -Algorithm SHA256).Hash -ne $rootBootstrap[0].sha256) {
                throw 'libsu bootstrap hash mismatch in APK assets.'
            }
        } finally { $stream.Dispose() }
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,(Join-Path $stagePath 'dex\classes.dex'),'classes.dex') | Out-Null
        foreach ($library in Get-ChildItem -LiteralPath (Join-Path $stagePath 'lib') -Recurse -Filter 'libfoldspace.so') {
            $entry = 'lib/' + $library.Directory.Name + '/libfoldspace.so'
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $library.FullName, $entry, [IO.Compression.CompressionLevel]::Optimal) | Out-Null
        }
    } finally { $zip.Dispose() }
    $nativeReport = & (Join-Path $PSScriptRoot 'Test-RustApk.ps1') -Apk (Join-Path $stagePath 'resources.apk') -Ndk $Ndk -Headers (Join-Path $stagePath 'headers')
    New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
    & (Join-Path $PSScriptRoot 'Sign-Apk.ps1') -InputApk (Join-Path $stagePath 'resources.apk') -OutputApk $outputPath -BuildTools $buildTools
    if (!(Test-Path -LiteralPath $outputPath)) { throw 'Signed APK missing' }
    [ordered]@{
        package='com.mkf.foldspace'; version=$manifestVersion
        versionCode=$sourceManifest.manifest.GetAttribute('versionCode','http://schemas.android.com/apk/res/android')
        sha256=(Get-FileHash -LiteralPath $outputPath -Algorithm SHA256).Hash
        source='FoldSpace Rust core with Android bindings'; requires='User-authorized Shizuku (default) or optional Root access via libsu for video/game hosting'
        rustCompiler=(& rustc -V)
        cargoLockSha256=(Get-FileHash -LiteralPath (Join-Path $projectRoot 'foldspace/rust/Cargo.lock')).Hash
        nativeLibraries=$nativeReport
        deviceValidation='Not performed by this build script; fullscreen UI and upper-host interactions require device validation.'
        dependencies=$dependencyRecords
        liquidGlassSource=$glassSource
    } | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath ($outputPath + '.build.json') -Encoding utf8
    Write-Output "Native project build complete: $outputPath"
    Write-Output "Build staging directory retained: $stagePath"
} finally { Pop-Location }
