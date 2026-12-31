param(
    [string]$SdkRoot = "$env:LOCALAPPDATA\Android\Sdk",
    [string]$NdkVersion = "28.2.13676358",
    [int]$ApiLevel = 24,
    [string]$Profile = "release"
)

$ErrorActionPreference = "Stop"

if ($Profile -ne "release") {
    throw "sticker_core native libraries must always be built with -Profile release (got '$Profile')."
}

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = Split-Path -Parent $ScriptDir
$JniLibsDir = Join-Path $RepoRoot "app\src\main\jniLibs"

$NdkRoot = Join-Path $SdkRoot "ndk\$NdkVersion"
if (-not (Test-Path $NdkRoot)) {
    # Fallback to newest installed NDK directory if exact version differs
    $NdkBase = Join-Path $SdkRoot "ndk"
    if (-not (Test-Path $NdkBase)) {
        throw "Android NDK not found under $NdkBase. Install via sdkmanager."
    }
    $Newest = Get-ChildItem -Path $NdkBase -Directory | Sort-Object Name -Descending | Select-Object -First 1
    if ($null -eq $Newest) {
        throw "No NDK versions installed under $NdkBase."
    }
    $NdkRoot = $Newest.FullName
}

$LlvmBin = Join-Path $NdkRoot "toolchains\llvm\prebuilt\windows-x86_64\bin"
if (-not (Test-Path $LlvmBin)) {
    throw "NDK LLVM toolchain bin not found at $LlvmBin"
}

Write-Host "Using NDK: $NdkRoot"

$Targets = @(
    @{
        RustTarget = "aarch64-linux-android"
        Abi = "arm64-v8a"
        ClangPrefix = "aarch64-linux-android$ApiLevel-clang"
        CcEnv = "CC_aarch64_linux_android"
        CxxEnv = "CXX_aarch64_linux_android"
        ArEnv = "AR_aarch64_linux_android"
        LinkerEnv = "CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"
        FlagsEnv = "CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS"
        CFlagsEnv = "CFLAGS_aarch64_linux_android"
    },
    @{
        RustTarget = "armv7-linux-androideabi"
        Abi = "armeabi-v7a"
        ClangPrefix = "armv7a-linux-androideabi$ApiLevel-clang"
        CcEnv = "CC_armv7_linux_androideabi"
        CxxEnv = "CXX_armv7_linux_androideabi"
        ArEnv = "AR_armv7_linux_androideabi"
        LinkerEnv = "CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER"
        FlagsEnv = "CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_RUSTFLAGS"
        CFlagsEnv = "CFLAGS_armv7_linux_androideabi"
    }
)

$LlvmAr = Join-Path $LlvmBin "llvm-ar.exe"
$LlvmRanlib = Join-Path $LlvmBin "llvm-ranlib.exe"

Push-Location $ScriptDir
try {
    $env:ANDROID_NDK_HOME = $NdkRoot
    $env:ANDROID_NDK_ROOT = $NdkRoot
    $env:RANLIB = $LlvmRanlib

    foreach ($t in $Targets) {
        $ClangCmd = Join-Path $LlvmBin "$($t.ClangPrefix).cmd"
        $ClangPlusPlusCmd = Join-Path $LlvmBin "$($t.ClangPrefix)++.cmd"
        if (-not (Test-Path $ClangCmd)) {
            throw "Clang wrapper not found: $ClangCmd"
        }

        [Environment]::SetEnvironmentVariable($t.CcEnv, $ClangCmd, "Process")
        [Environment]::SetEnvironmentVariable($t.CxxEnv, $ClangPlusPlusCmd, "Process")
        [Environment]::SetEnvironmentVariable($t.ArEnv, $LlvmAr, "Process")
        [Environment]::SetEnvironmentVariable($t.LinkerEnv, $ClangCmd, "Process")
        # Ensure 16KB ELF page-size alignment for Android 15/16+ devices.
        [Environment]::SetEnvironmentVariable($t.FlagsEnv, "-C link-arg=-Wl,-z,max-page-size=16384", "Process")
        [Environment]::SetEnvironmentVariable($t.CFlagsEnv, "-D__ANDROID_API__=$ApiLevel", "Process")

        Write-Host "Building sticker_core ($Profile) for $($t.RustTarget) -> $($t.Abi)..."
        $CargoArgs = @("build", "--lib", "--target", $t.RustTarget)
        if ($Profile -eq "release") {
            $CargoArgs += "--release"
        }
        & cargo @CargoArgs
        if ($LASTEXITCODE -ne 0) {
            throw "cargo build failed for $($t.RustTarget) with exit code $LASTEXITCODE"
        }

        $SrcSo = Join-Path $ScriptDir "target\$($t.RustTarget)\$Profile\libsticker_core.so"
        if (-not (Test-Path $SrcSo)) {
            throw "Expected output library missing: $SrcSo"
        }

        $DstDir = Join-Path $JniLibsDir $t.Abi
        New-Item -ItemType Directory -Force -Path $DstDir | Out-Null
        $DstSo = Join-Path $DstDir "libsticker_core.so"
        Copy-Item -Force $SrcSo $DstSo

        $Size = (Get-Item $DstSo).Length
        Write-Host "Copied $DstSo ($Size bytes)"
    }
}
finally {
    Pop-Location
}
