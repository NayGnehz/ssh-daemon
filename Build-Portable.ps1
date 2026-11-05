[CmdletBinding()]
param(
    [string]$Jdk,
    [string]$AndroidSdk,
    [string]$GradlePath,
    [string[]]$Tasks = @('assembleDebug')
)
$ErrorActionPreference = 'Stop'
if (-not $Jdk -or -not $AndroidSdk -or -not $GradlePath) {
    throw 'The shared JDK 17, SDK 37, Gradle 9.7.0 and AGP/Maven offline closure is not installed yet. Supply explicit -Jdk, -AndroidSdk and -GradlePath; no global fallback or download is attempted.'
}
$directory = [IO.DirectoryInfo]$PSScriptRoot
while ($directory -and -not (Test-Path -LiteralPath (Join-Path $directory.FullName '_开发环境\bin\Invoke-Portable.ps1'))) { $directory = $directory.Parent }
if (-not $directory) { throw 'Restore the shared _开发环境 beside the workspace.' }
$entry = Join-Path $directory.FullName '_开发环境\bin\Invoke-Portable.ps1'
Import-Module (Join-Path $directory.FullName '_开发环境\bin\PortableCache.psm1') -Force
$sourceRoot = $PSScriptRoot
$callback = {
    param($context)
    $values = & $entry -Action Environment -ProjectId sshdaemon -InstanceId main
    $saved = @{}
    try {
        foreach ($property in $values.PSObject.Properties) {
            $saved[$property.Name] = [Environment]::GetEnvironmentVariable($property.Name, 'Process')
            [Environment]::SetEnvironmentVariable($property.Name, [string]$property.Value, 'Process')
        }
        $overrides = @{
            JAVA_HOME = $Jdk
            ANDROID_HOME = $AndroidSdk
            ANDROID_SDK_ROOT = $AndroidSdk
            GRADLE_USER_HOME = (Join-Path $context.instanceRoot 'gradle-home')
            PORTABLE_BUILD_ROOT = (Join-Path $context.instanceRoot 'build')
            TEMP = (Join-Path $context.instanceRoot 'temp')
            TMP = (Join-Path $context.instanceRoot 'temp')
            TMPDIR = (Join-Path $context.instanceRoot 'temp')
        }
        foreach ($name in $overrides.Keys) {
            if (-not $saved.ContainsKey($name)) { $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
            [Environment]::SetEnvironmentVariable($name, [string]$overrides[$name], 'Process')
        }
        [void][IO.Directory]::CreateDirectory($overrides.TEMP)
        & $GradlePath --offline --no-daemon '-Dorg.gradle.java.installations.auto-download=false' --project-cache-dir (Join-Path $context.instanceRoot 'gradle-project-cache') -p $sourceRoot @Tasks
        if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit $LASTEXITCODE" }
    } finally {
        foreach ($name in $saved.Keys) { [Environment]::SetEnvironmentVariable($name, $saved[$name], 'Process') }
    }
}.GetNewClosure()
Invoke-PortableInstance -ProjectId sshdaemon -InstanceId main -Mode Prepare -Body $callback