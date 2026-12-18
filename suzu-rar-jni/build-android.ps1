$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoDir = Split-Path -Parent $RootDir
$LibArchiveRoot = Join-Path $RootDir "third_party\libarchive-3.8.11"
$LibArchiveDir = Join-Path $LibArchiveRoot "libarchive"
$LibArchiveAndroidInc = Join-Path $LibArchiveRoot "contrib\android\include"
$JniDir = Join-Path $RootDir "jni"

$NdkRoot = $env:ANDROID_NDK_HOME
if ([string]::IsNullOrWhiteSpace($NdkRoot)) {
    $SdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { "C:\Android\sdk" }
    $NdkBase = Join-Path $SdkRoot "ndk"
    if (Test-Path $NdkBase) {
        $LatestNdk = Get-ChildItem -Path $NdkBase -Directory | Sort-Object Name -Descending | Select-Object -First 1
        if ($LatestNdk) {
            $NdkRoot = $LatestNdk.FullName
        }
    }
}
if ([string]::IsNullOrWhiteSpace($NdkRoot) -or !(Test-Path $NdkRoot)) {
    throw "Android NDK not found. Set ANDROID_NDK_HOME or install NDK under ANDROID_HOME\ndk."
}
$NdkBin = Join-Path $NdkRoot "toolchains\llvm\prebuilt\windows-x86_64\bin"
if (!(Test-Path $NdkBin)) {
    throw "Android NDK LLVM bin directory not found at $NdkBin"
}

if (!(Test-Path $LibArchiveDir)) {
    throw "libarchive source not found at $LibArchiveDir"
}

$Sources = @(
    "archive_acl.c",
    "archive_blake2s_ref.c",
    "archive_blake2sp_ref.c",
    "archive_check_magic.c",
    "archive_crc32.c",
    "archive_entry.c",
    "archive_entry_sparse.c",
    "archive_entry_stat.c",
    "archive_entry_strmode.c",
    "archive_entry_xattr.c",
    "archive_options.c",
    "archive_ppmd7.c",
    "archive_random.c",
    "archive_read.c",
    "archive_read_data_into_fd.c",
    "archive_read_set_options.c",
    "archive_read_support_filter_none.c",
    "archive_read_support_format_rar.c",
    "archive_read_support_format_rar5.c",
    "archive_string.c",
    "archive_string_sprintf.c",
    "archive_time.c",
    "archive_util.c",
    "archive_virtual.c"
) | Where-Object { $_ -like "*.c" } | ForEach-Object { Join-Path $LibArchiveDir $_ }

$Sources += (Join-Path $JniDir "suzu_rar_jni.c")

$Targets = @(
    @{ Abi = "arm64-v8a"; Compiler = (Join-Path $NdkBin "aarch64-linux-android26-clang.cmd") },
    @{ Abi = "x86_64"; Compiler = (Join-Path $NdkBin "x86_64-linux-android26-clang.cmd") }
)

$StripExe = Join-Path $NdkBin "llvm-strip.exe"

foreach ($t in $Targets) {
    $Abi = $t.Abi
    $Clang = $t.Compiler
    $OutDir = Join-Path $RepoDir "app\src\main\jniLibs\$Abi"
    New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
    $OutSo = Join-Path $OutDir "libsuzu_rar_jni.so"

    Write-Host "Building $Abi -> $OutSo"
    & $Clang `
        -shared `
        -fPIC `
        -O2 `
        -ffunction-sections `
        -fdata-sections `
        "-Wl,--no-undefined" `
        "-Wl,--gc-sections" `
        "-Wl,--exclude-libs,ALL" `
        "-Wl,-z,max-page-size=16384" `
        -DHAVE_CONFIG_H `
        -D__LIBARCHIVE_BUILD=1 `
        -I"$JniDir" `
        -I"$LibArchiveDir" `
        -I"$LibArchiveAndroidInc" `
        @Sources `
        -lz `
        -o "$OutSo"

    if ($LASTEXITCODE -ne 0) {
        throw "Failed to compile $Abi"
    }

    & $StripExe --strip-unneeded "$OutSo"
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to strip $Abi"
    }

    $sizeKb = [Math]::Round((Get-Item $OutSo).Length / 1024, 1)
    Write-Host "Built $OutSo ($sizeKb KB)"
}
