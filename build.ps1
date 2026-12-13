param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$GradleArgs
)

$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = 'D:\Android\jdk-17'
$env:ANDROID_HOME = 'D:\Android\Sdk'
$env:ANDROID_SDK_ROOT = 'D:\Android\Sdk'
$env:GRADLE_USER_HOME = 'D:\Android\gradle-home'
$env:ANDROID_USER_HOME = 'D:\Android\android-home'
$env:TEMP = 'D:\Temp'
$env:TMP = 'D:\Temp'
$env:Path = "D:\Android\jdk-17\bin;D:\Android\Sdk\platform-tools;D:\Android\gradle-dist\gradle-8.7\bin;$env:Path"

$gradleBat = 'D:\Android\gradle-dist\gradle-8.7\bin\gradle.bat'
if (-not (Test-Path $gradleBat)) {
    throw "Gradle not found at $gradleBat"
}

if (-not $GradleArgs -or $GradleArgs.Count -eq 0) {
    $GradleArgs = @('assembleRelease')
}

Push-Location 'D:\mwj\pure-reader'
try {
    & $gradleBat --no-daemon @GradleArgs
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
