[CmdletBinding()]
param(
    [string]$InstanceId='main',
    [string[]]$Tasks=@('assembleDebug'),
    [switch]$PrepareOffline
)
$ErrorActionPreference='Stop'
$sourceRoot=$PSScriptRoot
$ancestor=[IO.DirectoryInfo]$sourceRoot
while($ancestor -and !(Test-Path -LiteralPath (Join-Path $ancestor.FullName '_env\bin\Invoke-Portable.ps1'))){$ancestor=$ancestor.Parent}
if(!$ancestor){throw 'Restore the shared _env beside the workspace.'}
$entry=Join-Path $ancestor.FullName '_env\bin\Invoke-Portable.ps1'
$context=& $entry -Action Resolve -ProjectId sshdaemon -InstanceId $InstanceId
Import-Module (Join-Path $context.environmentRoot 'bin\PortableCache.psm1') -Force
$lock=Get-Content -LiteralPath (Join-Path $sourceRoot 'portable-build.lock.json') -Raw|ConvertFrom-Json
if(!$PrepareOffline -and (!$lock.offlineSeedManifest -or !$lock.offlineSeedManifestSha256)){
 throw 'A fixed offline dependency seed for this source version is pending shared maintenance. -PrepareOffline explicitly resolves project dependencies online.'
}
function Get-PinnedSharedChild([string]$Relative){
 if([IO.Path]::IsPathRooted($Relative) -or $Relative -match '(^|[\\/])\.\.([\\/]|$)'){throw 'Invalid shared relative path'}
 $full=[IO.Path]::GetFullPath((Join-Path $context.environmentRoot $Relative))
 if(!$full.StartsWith($context.environmentRoot.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'Path leaves shared environment'}
 return Assert-PortablePlainPath $full
}
$toolManifest=Get-PinnedSharedChild $lock.toolchainManifest
if((Get-FileHash -LiteralPath $toolManifest -Algorithm SHA256).Hash.ToLowerInvariant() -cne $lock.toolchainSha256){throw 'Pinned Android toolchain manifest changed; restore matching fixed tools/lock.'}
$toolchain=Get-Content -LiteralPath $toolManifest -Raw|ConvertFrom-Json
if($toolchain.gradle.version -cne $lock.gradle){throw 'Pinned Gradle version differs from the build lock.'}
$java=Get-PinnedSharedChild $toolchain.jdk.java
$jdk=Get-PinnedSharedChild $toolchain.jdk.root
$sdk=Get-PinnedSharedChild $toolchain.androidSdk.root
$gradle=Get-PinnedSharedChild $toolchain.gradle.root
$nativeModule=Get-PinnedSharedChild 'bin/AndroidPortableProcess.psm1'
if((Get-FileHash -LiteralPath $nativeModule -Algorithm SHA256).Hash.ToLowerInvariant() -cne $lock.processHelperSha256){throw 'Portable process helper differs from the pinned source'}
$cli=Join-Path $gradle ('lib\gradle-gradle-cli-main-'+$toolchain.gradle.version+'.jar')
$agent=Join-Path $gradle ('lib\agents\gradle-instrumentation-agent-'+$toolchain.gradle.version+'.jar')
foreach($path in @($java,$cli,$agent,(Join-Path $sdk 'platforms\android-37.0\android.jar'))){if(!(Test-Path -LiteralPath $path -PathType Leaf)){throw 'Pinned Android build payload missing'}}
function Complete-SshOwnedBuild {
    param([Parameter(Mandatory)]$Context,[Parameter(Mandatory)][string]$NativeRoot,[bool]$Succeeded)
    # Called only after the entire build/sign/validation body has returned.
    # This entry generates no image set. Unrelated owners' preview trees are not ours.
    # Any future owned image stage must finish under the outer workflow's image policy.
    Import-Module (Join-Path $Context.environmentRoot 'bin/PortableCache.psm1')
    $parent=Assert-PortablePlainPath (Join-Path $Context.instanceRoot 'temp/native')
    $current=Assert-PortablePlainPath ([IO.Path]::GetFullPath($NativeRoot))
    if([IO.Path]::GetDirectoryName($current) -ine $parent -or [IO.Path]::GetFileName($current) -notmatch '^gradle-[0-9a-f]{32}$'){throw 'Build finish refuses an unowned native log root.'}
    function Test-OwnedNativeRootClosed($Entries,[string]$Path){
        if($Entries.Count-eq0){return $true}
        $proofs=@($Entries|Where-Object {!$_.PSIsContainer -and $_.Name-eq'proof.json'})
        if(!$proofs.Count){return $false}
        foreach($proof in $proofs){
            try{$record=Get-Content -LiteralPath $proof.FullName -Raw|ConvertFrom-Json}catch{return $false}
            $properties=@($record.PSObject.Properties.Name)
            foreach($name in @('jobActive','stdoutDrained','stderrDrained','outputsFlushed')){if($name-notin$properties){return $false}}
            if($record.jobActive-ne0 -or !$record.stdoutDrained -or !$record.stderrDrained -or !$record.outputsFlushed){return $false}
        }
        foreach($step in @($Entries|Where-Object PSIsContainer)){
            if($step.Parent.FullName-ieq$Path -and !(Test-Path -LiteralPath (Join-Path $step.FullName 'proof.json'))){return $false}
        }
        return $true
    }
    $currentEntries=@(Get-ChildItem -LiteralPath $current -Force -Recurse)
    if(@($currentEntries|Where-Object {($_.Attributes-band[IO.FileAttributes]::ReparsePoint) -or $_.Name-eq'.git'}).Count){throw 'Build finish refuses a link or source history.'}
    if(!(Test-OwnedNativeRootClosed $currentEntries $current)){
        # No cleanup at all, including older staging, until this build is terminal.
        return [pscustomobject]@{nativeSettled=$false;nativeLogTreesRemoved=0;retainedDiagnosticTrees=1;incrementalAndDependencyCachesRemoved=$false;previewDirectoriesSelected=$false}
    }
    $settled=$true;$removed=0;$retained=0
    foreach($directory in @(Get-ChildItem -LiteralPath $parent -Directory -ErrorAction Stop)){
        if($directory.Name -notmatch '^gradle-[0-9a-f]{32}$'){continue}
        $path=Assert-PortablePlainPath $directory.FullName
        $entries=@(Get-ChildItem -LiteralPath $path -Force -Recurse)
        if(@($entries|Where-Object {($_.Attributes-band[IO.FileAttributes]::ReparsePoint) -or $_.Name-eq'.git'}).Count){throw 'Build finish refuses a link or source history.'}
        $closed=Test-OwnedNativeRootClosed $entries $path
        if(!$closed){if($path-ieq$current){$settled=$false};$retained++;continue}
        if($path-ieq$current -and !$Succeeded){
            # Keep only this failure's bounded log tails; no owned image stage exists here.
            foreach($log in @($entries|Where-Object {!$_.PSIsContainer -and $_.Name-in@('stdout.log','stderr.log') -and $_.Length-gt65536})){
                $stream=[IO.File]::Open($log.FullName,'Open','ReadWrite','None')
                try{$tail=[byte[]]::new(65536);[void]$stream.Seek(-65536,'End');$stream.ReadExactly($tail);$stream.Position=0;$stream.Write($tail);$stream.SetLength($tail.Length);$stream.Flush($true)}finally{$stream.Dispose()}
            }
            $retained++;continue
        }
        # Exact generated native-log tree, under the still-held original instance lease.
        Remove-Item -LiteralPath $path -Recurse -Force
        $removed++
    }
    return [pscustomobject]@{nativeSettled=$settled;nativeLogTreesRemoved=$removed;retainedDiagnosticTrees=$retained;incrementalAndDependencyCachesRemoved=$false;previewDirectoriesSelected=$false}
}

# The instance callback runs in a dynamic module; capture the helper explicitly.
$getPinnedSharedChild=${function:Get-PinnedSharedChild}.GetNewClosure()
$finishOwnedBuild=${function:Complete-SshOwnedBuild}.GetNewClosure()
$callback={
 param($context)
 $ErrorActionPreference='Stop'
 Import-Module $nativeModule -Force
 $values=& $entry -Action Environment -ProjectId sshdaemon -InstanceId $InstanceId
 $temporary=Join-Path $context.instanceRoot 'temp'
 $gradleHome=Join-Path $context.instanceRoot 'gradle-home'
 $userHome=Join-Path $context.instanceRoot 'user-home'
 foreach($path in @($temporary,$gradleHome,$userHome,(Join-Path $context.instanceRoot 'android-home'))){$null=Assert-PortablePlainPath $path;[void][IO.Directory]::CreateDirectory($path)}
 $saved=@{};$logRoot=$null;$buildSucceeded=$false
 try {
  $overrides=[ordered]@{}
  foreach($property in $values.PSObject.Properties){$overrides[$property.Name]=[string]$property.Value}
  $overrides.JAVA_HOME=$jdk;$overrides.ANDROID_HOME=$sdk;$overrides.ANDROID_SDK_ROOT=$sdk
  # Replace the caller PATH tail after merging shared defaults; use only the
  # selected fixed Android tools and Windows runtime commands.
  $overrides.PATH=@((Join-Path $jdk 'bin'),(Join-Path $gradle 'bin'),(Join-Path $sdk ('build-tools\'+$toolchain.androidSdk.buildTools)),(Join-Path $sdk 'platform-tools'),[Environment]::GetFolderPath('System'),[Environment]::GetFolderPath('Windows')) -join [IO.Path]::PathSeparator
  $overrides.NUGET_SCRATCH=Join-Path $temporary 'nuget-scratch'
  [void][IO.Directory]::CreateDirectory($overrides.NUGET_SCRATCH)
  $overrides.GRADLE_USER_HOME=$gradleHome;$overrides.ANDROID_USER_HOME=Join-Path $context.instanceRoot 'android-home'
  $overrides.PORTABLE_BUILD_ROOT=Join-Path $context.instanceRoot 'build'
  foreach($name in @('TEMP','TMP','TMPDIR')){$overrides[$name]=$temporary}
  $overrides.JAVA_TOOL_OPTIONS='-Duser.home="'+$userHome+'" -Djava.io.tmpdir="'+$temporary+'" -Dfile.encoding=UTF-8'
  foreach($name in @('_JAVA_OPTIONS','JDK_JAVA_OPTIONS','JAVA_OPTS','GRADLE_OPTS')){$overrides[$name]=$null}
  foreach($name in $overrides.Keys){$saved[$name]=@{present=(Test-Path -LiteralPath ('Env:'+$name));value=[Environment]::GetEnvironmentVariable($name,'Process')};if($null -eq $overrides[$name]){Remove-Item -LiteralPath ('Env:'+$name) -ErrorAction SilentlyContinue}else{[Environment]::SetEnvironmentVariable($name,$overrides[$name],'Process')}}
  $seedRestored=$false
  if(!$PrepareOffline){
   $seedPath=& $getPinnedSharedChild $lock.offlineSeedManifest
   if((Get-FileHash -LiteralPath $seedPath -Algorithm SHA256).Hash.ToLowerInvariant() -cne $lock.offlineSeedManifestSha256){throw 'Offline dependency manifest changed'}
   $seed=Get-Content -LiteralPath $seedPath -Raw|ConvertFrom-Json
   if($seed.project -cne 'sshdaemon' -or $seed.gradle -cne $lock.gradle -or $seed.androidGradlePlugin -cne $lock.androidGradlePlugin){
    throw 'Offline dependency seed differs from the locked project or build tool versions.'
   }
   $archive=& $getPinnedSharedChild $seed.archive
   if((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant() -cne $seed.archiveSha256){throw 'Offline dependency archive mismatch'}
   $expected=[Collections.Generic.Dictionary[string,object]]::new([StringComparer]::OrdinalIgnoreCase)
   foreach($file in $seed.files){if(!$file.path.StartsWith('modules-2/')){throw 'Unexpected seed layout'};$expected.Add($file.path,$file)}
   $zip=[IO.Compression.ZipFile]::OpenRead($archive);$seen=0
   try {
    foreach($item in $zip.Entries){
     if($item.FullName.EndsWith('/')){continue}
     $relative=$item.FullName.Replace('\','/')
     if($relative.Contains(':') -or $relative -match '(^|/)\.\.(/|$)' -or !$expected.ContainsKey($relative)){throw 'Unsafe or undeclared offline dependency entry'}
     $file=$expected[$relative];if($item.Length -ne $file.bytes){throw 'Offline seed size mismatch'}
     $target=[IO.Path]::GetFullPath((Join-Path (Join-Path $gradleHome 'caches') $relative))
     if(!$target.StartsWith($gradleHome+'\caches\',[StringComparison]::OrdinalIgnoreCase)){throw 'Seed leaves project cache'}
     $null=Assert-PortablePlainPath $target
     $isMatching=(Test-Path -LiteralPath $target -PathType Leaf) -and (Get-Item -LiteralPath $target).Length -eq $file.bytes -and (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant() -ceq $file.sha256
     if(!$isMatching){
      [void][IO.Directory]::CreateDirectory((Split-Path $target));$sourceStream=$item.Open();$output=[IO.File]::Open($target,'Create','Write','None')
      try{$sourceStream.CopyTo($output);$output.Flush($true)}finally{$sourceStream.Dispose();$output.Dispose()}
      if((Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant() -cne $file.sha256){throw 'Restored dependency hash mismatch'}
     }
     $seen++
    }
   }finally{$zip.Dispose()}
   if($seen -ne $expected.Count){throw 'Incomplete offline dependency archive'}
   $seedRestored=$true
  }
  $arguments=[Collections.Generic.List[string]]::new()
  foreach($arg in @('-Xmx64m','-Xms64m',('-javaagent:'+$agent),'-Dorg.gradle.appname=gradle',('-Dorg.gradle.java.home='+$jdk),('-Dorg.gradle.java.installations.paths='+$jdk),'-Dorg.gradle.java.installations.auto-detect=false','-Dorg.gradle.java.installations.auto-download=false','-jar',$cli,'--no-daemon','--no-watch-fs','--no-configuration-cache','--console=plain','--max-workers=2','-Pandroid.overridePathCheck=true','-Pandroid.builder.sdkDownload=false','--project-cache-dir',(Join-Path $context.instanceRoot 'gradle-project-cache'),'-p',$sourceRoot)){$arguments.Add($arg)}
  $arguments.Add('-Psshdaemon.localInstall=true')
  if(!$PrepareOffline){$arguments.Add('--offline')}
  foreach($task in $Tasks){$arguments.Add($task)}
  $logRoot=Join-Path $temporary ('native\gradle-'+[Guid]::NewGuid().ToString('N'))
  $run=Invoke-AndroidPortableProcess -FilePath $java -Arguments $arguments.ToArray() -WorkingDirectory $sourceRoot -LogRoot $logRoot
  $buildRoot=Join-Path $context.instanceRoot 'build';[void][IO.Directory]::CreateDirectory($buildRoot)
  $artifacts=@(Get-ChildItem -LiteralPath $buildRoot -Recurse -File -Filter '*.apk'|ForEach-Object {[pscustomobject]@{path=$_.FullName;bytes=$_.Length;sha256=(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()}})
  $localPublished=$false
  if(!$PrepareOffline -and $run.ExitCode -eq 0 -and $artifacts.Count){
   $published=@($artifacts|Sort-Object { (Get-Item -LiteralPath $_.path).LastWriteTimeUtc } -Descending)[0]
   if([IO.Path]::GetFileName($published.path) -cne 'app-debug.apk'){throw 'A non-debug APK requires its project signing/completeness finish before publication.'}
   $outputMetadata=Get-Content -LiteralPath (Join-Path (Split-Path $published.path) 'output-metadata.json') -Raw | ConvertFrom-Json
   $outputs=@($outputMetadata.elements | Where-Object outputFile -ceq 'app-debug.apk')
   if($outputs.Count -ne 1 -or $outputs[0].versionName -cnotmatch '^[0-9][A-Za-z0-9.+-]{0,63}$'){
    throw 'The built APK has no supported version in its output metadata.'
   }
   $versionName=[string]$outputs[0].versionName
   $versionCode=$outputs[0].versionCode
   $artifactName='SshDaemon-'+$versionName+'.apk'
   $sourceContext=$context
   $sourceLicense=Join-Path $sourceRoot 'LICENSE'
   $publish={
    param($publicationContext)
    $target=Assert-PortablePlainPath (Join-Path $sourceContext.releaseRoot 'android-current')
    [void][IO.Directory]::CreateDirectory($target)
    $destination=Assert-PortablePlainPath (Join-Path $target $artifactName)
    $manifest=Assert-PortablePlainPath (Join-Path $target 'package.json')
    $oldDestination=$null
    if([IO.File]::Exists($manifest)){
     $oldArtifact=(Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json).artifact
     if($oldArtifact -cne $artifactName -and $oldArtifact -cmatch '^(app-debug|SshDaemon-[0-9][A-Za-z0-9.+-]{0,63})\.apk$'){
      $oldDestination=Assert-PortablePlainPath (Join-Path $target $oldArtifact)
     }
    }
    [IO.File]::Copy($sourceLicense,(Join-Path $target 'LICENSE'),$true)
    [IO.File]::WriteAllText((Join-Path $target 'README.md'),"# SshDaemon Android package`n`nLatest successful local APK, with debugging disabled and the existing debug signing configuration. Development status. No automatic installation or device testing. Source and GPL license are backed up with the project. Only the latest complete local package is retained.`n",[Text.UTF8Encoding]::new($false))
    $package=[ordered]@{projectId='sshdaemon';productLine='android-app';status='development';artifact=$artifactName;versionName=$versionName;versionCode=$versionCode;bytes=$published.bytes;sha256=$published.sha256;sourceInstance=$sourceContext.instanceId;completedAt=[DateTimeOffset]::Now.ToString('o');installed=$false;deviceTested=$false}
    $transactionId=[Guid]::NewGuid().ToString('N')
    $stagedManifest=$published.path+'.manifest-'+$transactionId
    $previousApk=$published.path+'.previous-'+$transactionId
    try{
     [IO.File]::WriteAllText($stagedManifest,($package|ConvertTo-Json),[Text.UTF8Encoding]::new($false))
     $hadCurrent=[IO.File]::Exists($destination)
     if($hadCurrent){[IO.File]::Replace($published.path,$destination,$previousApk)}
     else{[IO.File]::Move($published.path,$destination)}
     try{[IO.File]::Move($stagedManifest,$manifest,$true)}
     catch{
      if($hadCurrent){[IO.File]::Replace($previousApk,$destination,$published.path)}
      else{[IO.File]::Move($destination,$published.path)}
      throw
     }
     $published.path=$destination
     [IO.File]::Delete($previousApk)
     if($oldDestination){
      try{[IO.File]::Delete($oldDestination)}
      catch{Write-Warning ('The previous APK is still in use: '+[IO.Path]::GetFileName($oldDestination))}
     }
    }finally{[IO.File]::Delete($stagedManifest)}
   }.GetNewClosure()
   Invoke-PortableInstance -ProjectId sshdaemon -InstanceId local-publication -Mode Prepare -Body $publish
   $localPublished=$true
  }
  $result=[ordered]@{status=if($run.ExitCode -eq 0){'built'}else{'failed'};project='sshdaemon';instance=$InstanceId;tasks=$Tasks;gradle=$toolchain.gradle.version;androidGradlePlugin=$lock.androidGradlePlugin;networkPreparation=[bool]$PrepareOffline;offline=(!$PrepareOffline);fixedSeedRestored=$seedRestored;gradleUserHome=$gradleHome;nativeRun=$run;artifacts=$artifacts;systemToolsUsed=$false;realKeysOrDataAccessed=$false;phoneAccessed=$false;installed=$false;localPublished=$localPublished;published=$false;completedAt=[DateTimeOffset]::Now.ToString('o')}
  [IO.File]::WriteAllText((Join-Path $buildRoot 'portable-build-result.json'),($result|ConvertTo-Json -Depth 7),[Text.UTF8Encoding]::new($false))
  if($run.ExitCode -ne 0){throw ('Gradle build failed; inspect '+$logRoot)}
  $buildSucceeded=$true
  $result|ConvertTo-Json -Depth 7
 }finally{
  try {
   if($logRoot -and (Test-Path -LiteralPath $logRoot)){
    $finish= & $finishOwnedBuild -Context $context -NativeRoot $logRoot -Succeeded $buildSucceeded
    [void][IO.Directory]::CreateDirectory((Assert-PortablePlainPath (Join-Path $context.instanceRoot 'build')))
    [IO.File]::WriteAllText((Join-Path $context.instanceRoot 'build/portable-cleanup-result.json'),($finish|ConvertTo-Json),[Text.UTF8Encoding]::new($false))
   }
  } finally {foreach($name in $saved.Keys){if($saved[$name].present){[Environment]::SetEnvironmentVariable($name,$saved[$name].value,'Process')}else{Remove-Item -LiteralPath ('Env:'+$name) -ErrorAction SilentlyContinue}}}
 }
}.GetNewClosure()
Invoke-PortableInstance -ProjectId sshdaemon -InstanceId $InstanceId -Mode Prepare -Body $callback
