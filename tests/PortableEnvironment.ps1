[CmdletBinding()]
param([string]$InstanceId='main')
$ErrorActionPreference='Stop'
$sourceRoot=Split-Path $PSScriptRoot
$ancestor=[IO.DirectoryInfo]$sourceRoot
while($ancestor -and -not(Test-Path -LiteralPath (Join-Path $ancestor.FullName '_env/bin/Invoke-Portable.ps1'))){$ancestor=$ancestor.Parent}
if(-not $ancestor){throw 'Restore the shared environment.'}
$entry=Join-Path $ancestor.FullName '_env/bin/Invoke-Portable.ps1'
$layout=& $entry -Action Resolve -ProjectId sshdaemon -InstanceId $InstanceId
Import-Module (Join-Path $layout.environmentRoot 'bin/PortableCache.psm1') -Force
$lock=Get-Content -LiteralPath (Join-Path $sourceRoot 'portable-build.lock.json') -Raw|ConvertFrom-Json
$toolchain=Get-Content -LiteralPath (Join-Path $layout.environmentRoot $lock.toolchainManifest) -Raw|ConvertFrom-Json
$jdk=Join-Path $layout.environmentRoot $toolchain.jdk.root
$sdk=Join-Path $layout.environmentRoot $toolchain.androidSdk.root
$gradle=Join-Path $layout.environmentRoot $toolchain.gradle.root
$values=& $entry -Action Environment -ProjectId sshdaemon -InstanceId $InstanceId
$names=@(@($values.PSObject.Properties.Name)+@('TEMP','TMP','TMPDIR','PORTABLE_BUILD_ROOT','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','JAVA_OPTS','GRADLE_OPTS') | Select-Object -Unique)
# Extract only production setup and finally; never execute seed restoration,
# Gradle invocation, APK inventory or build-result creation.
$tokens=$null;$problems=$null
$ast=[Management.Automation.Language.Parser]::ParseFile((Join-Path $sourceRoot 'Build-Portable.ps1'),[ref]$tokens,[ref]$problems)
if($problems.Count){throw 'Entry syntax error.'}
$callbacks=@($ast.FindAll({param($node)
    $node -is [Management.Automation.Language.ScriptBlockAst] -and $node.ParamBlock -and
    @($node.ParamBlock.Parameters).Count -eq 1 -and $node.ParamBlock.Parameters[0].Name.VariablePath.UserPath -eq 'context' -and
    $node.Extent.Text.Contains('$seedRestored=$false')
},$true))
if($callbacks.Count -ne 1){throw 'Expected one production callback.'}
$statements=@($callbacks[0].EndBlock.Statements)
$try=@($statements | Where-Object {$_ -is [Management.Automation.Language.TryStatementAst]})
if($try.Count -ne 1 -or -not $try[0].Finally){throw 'Expected production environment finally.'}
$prefix=@($statements | Where-Object {$_ -ne $try[0] -and $_.Extent.Text -notmatch '^Import-Module\s'} | ForEach-Object {$_.Extent.Text}) -join "`n"
$setup=[Collections.Generic.List[string]]::new()
foreach($statement in $try[0].Body.Statements){
    if($statement -is [Management.Automation.Language.AssignmentStatementAst] -and $statement.Left.Extent.Text -ceq '$seedRestored'){break}
    $setup.Add($statement.Extent.Text)
}
if(-not $setup.Count){throw 'Production setup missing.'}
$callbackText='param($context)' + "`n" + $prefix + "`ntry {`n" + ($setup -join "`n") + "`n& `$assertEnvironment `$context`n} finally " + $try[0].Finally.Extent.Text
$original=@{}
foreach($name in $names){$original[$name]=@{present=(Test-Path -LiteralPath ('Env:'+$name));value=[Environment]::GetEnvironmentVariable($name,'Process')}}
$passed=0
try {
    foreach($state in @('absent','empty','value')) {
        foreach($throws in @($false,$true)) {
            foreach($name in $names) {
                if($state -eq 'absent'){Remove-Item -LiteralPath ('Env:'+$name) -ErrorAction SilentlyContinue}
                else{[Environment]::SetEnvironmentVariable($name,$(if($state -eq 'empty'){''}else{'SYNTHETIC_ENV_CANARY'}),'Process')}
            }
            $assertEnvironment={
                param($context)
                foreach($name in @('TEMP','TMP','TMPDIR')){if([Environment]::GetEnvironmentVariable($name,'Process') -cne (Join-Path $context.instanceRoot 'temp')){throw 'Temporary path was not isolated.'}}
                if($env:NUGET_SCRATCH -cne (Join-Path $context.instanceRoot 'temp/nuget-scratch')){throw 'NuGet scratch was not instance-local.'}
                if($env:GRADLE_USER_HOME -cne (Join-Path $context.instanceRoot 'gradle-home') -or $env:ANDROID_USER_HOME -cne (Join-Path $context.instanceRoot 'android-home')){throw 'Android/Gradle state was not instance-local.'}
                foreach($name in @('_JAVA_OPTIONS','JDK_JAVA_OPTIONS','JAVA_OPTS','GRADLE_OPTS')){if(Test-Path -LiteralPath ('Env:'+$name)){throw 'Inherited Java injection survived.'}}
                $systemPaths=@([Environment]::GetFolderPath('System'),[Environment]::GetFolderPath('Windows'))
                foreach($directory in $env:PATH.Split([IO.Path]::PathSeparator)){
                    if(-not $directory.StartsWith(($context.environmentRoot+'\'),[StringComparison]::OrdinalIgnoreCase) -and $directory -notin $systemPaths){throw 'Inherited global/private PATH entry survived.'}
                }
                if($throws){throw 'SYNTHETIC_BODY_FAILURE'}
            }.GetNewClosure()
            $callback=[scriptblock]::Create($callbackText).GetNewClosure()
            $caught=$false
            try{Invoke-PortableInstance -ProjectId sshdaemon -InstanceId $InstanceId -Mode Prepare -Body $callback}
            catch{if(-not $throws -or $_.Exception.Message -cne 'SYNTHETIC_BODY_FAILURE'){throw};$caught=$true}
            if($caught -ne $throws){throw 'Synthetic failure was not propagated.'}
            foreach($name in $names){
                $present=Test-Path -LiteralPath ('Env:'+$name)
                $value=[Environment]::GetEnvironmentVariable($name,'Process')
                if($present -ne ($state -ne 'absent')){throw ('Environment existence was not restored: '+$name)}
                if($state -eq 'empty' -and $value -cne ''){throw ('Empty environment value was not restored: '+$name)}
                if($state -eq 'value' -and $value -cne 'SYNTHETIC_ENV_CANARY'){throw ('Environment value was not restored: '+$name)}
            }
            $passed++
        }
    }
} finally {
    foreach($name in $original.Keys){if($original[$name].present){[Environment]::SetEnvironmentVariable($name,$original[$name].value,'Process')}else{Remove-Item -LiteralPath ('Env:'+$name) -ErrorAction SilentlyContinue}}
}
[pscustomobject]@{passed=$passed;variables=$names.Count;scope='AST-extracted production environment setup/finally; real instance lease';nativeToolsStarted=0;seedRestoration=0;builds=0;devicesAccessed=0}
