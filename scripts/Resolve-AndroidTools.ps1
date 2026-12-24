function Initialize-FoldSpaceRust {
    if (Get-Command cargo.exe -ErrorAction SilentlyContinue) { return }
    # A project-local fallback for machines without Rust on PATH. No system-wide setup.
    $tools = Join-Path $env:LOCALAPPDATA 'FoldSpace'
    $bin = Join-Path $tools 'rust-1.90.0-gnu/bin'
    if (!(Test-Path -LiteralPath (Join-Path $bin 'cargo.exe'))) {
        throw 'Rust 1.90+ and Cargo are required. See the Android targets in README.md.'
    }
    $env:PATH = $bin + ';' + $env:PATH
    if (!$env:CARGO_HOME) { $env:CARGO_HOME = Join-Path $tools 'cargo-home' }
}

function Resolve-FoldSpaceJavaBin {
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/javac.exe'))) {
        return (Join-Path $env:JAVA_HOME 'bin')
    }
    $compiler = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($compiler) { return (Split-Path -Parent $compiler.Source) }
    throw 'JDK not found. Set JAVA_HOME to a JDK 17+ installation or add its bin directory to PATH.'
}

function Resolve-FoldSpaceAndroidSdk {
    foreach ($candidate in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android/Sdk'))) {
        if ($candidate -and (Test-Path -LiteralPath (Join-Path $candidate 'build-tools'))) { return $candidate }
    }
    throw 'Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT.'
}

function Resolve-FoldSpaceAndroidJar([string]$SdkPath, [string]$Platform) {
    $platformNames = if ($Platform) { @($Platform) } else { @('android-37', 'android-37.0') }
    foreach ($name in $platformNames) {
        $jar = Join-Path $SdkPath ('platforms/' + $name + '/android.jar')
        if (Test-Path -LiteralPath $jar) { return $jar }
    }
    throw 'Android API 37 platform not found. Install it or pass -AndroidPlatform with an installed compatible platform directory name.'
}
