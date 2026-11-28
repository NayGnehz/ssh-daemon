[CmdletBinding()]
param([string]$InstanceId='layout-20261105')
$ErrorActionPreference='Stop'
$sourceRoot=Split-Path $PSScriptRoot
$ancestor=[IO.DirectoryInfo]$sourceRoot
while($ancestor -and -not(Test-Path -LiteralPath (Join-Path $ancestor.FullName '_env/bin/Invoke-Portable.ps1'))){$ancestor=$ancestor.Parent}
$entry=Join-Path $ancestor.FullName '_env/bin/Invoke-Portable.ps1'
$layout=& $entry -Action Resolve -ProjectId sshdaemon -InstanceId $InstanceId
Import-Module (Join-Path $layout.environmentRoot 'bin/PortableCache.psm1') -Force
$tokens=$null;$errors=$null
$ast=[Management.Automation.Language.Parser]::ParseFile((Join-Path $sourceRoot 'Build-Portable.ps1'),[ref]$tokens,[ref]$errors)
$blocks=@($ast.FindAll({param($node) $node -is [Management.Automation.Language.IfStatementAst] -and $node.Extent.Text.StartsWith('if(!$PrepareOffline -and $run.ExitCode -eq 0 -and $artifacts.Count)')},$true))
if($errors.Count -or $blocks.Count -ne 1){throw 'Expected one valid production publication branch.'}
$production=$blocks[0].Extent.Text
Invoke-PortableInstance -ProjectId sshdaemon -InstanceId $InstanceId -Mode Prepare -Body ({
 param($context)
 $sourceRoot=$context.projectRoot
 $fixture=Join-Path $context.instanceRoot ('temp/local-publication-test-'+[Guid]::NewGuid().ToString('N'))
 [void][IO.Directory]::CreateDirectory($fixture)
 $context=$context.PSObject.Copy();$context.releaseRoot=Join-Path $fixture 'releases'
 $PrepareOffline=$false
 $metadata=Join-Path $fixture 'output-metadata.json'
 $metadataJson='{"elements":[{"outputFile":"app-debug.apk","versionName":"2.1.49-fork.1","versionCode":68}]}'
 [IO.File]::WriteAllText($metadata,$metadataJson)
 $destination=Join-Path $context.releaseRoot 'android-current/SshDaemon-2.1.49-fork.1.apk'
 foreach($payload in @('SYNTHETIC FIRST PAYLOAD','SYNTHETIC LATEST PAYLOAD')){
  $inputPath=Join-Path $fixture 'app-debug.apk';[IO.File]::WriteAllText($inputPath,$payload)
  $artifacts=@([pscustomobject]@{path=$inputPath;bytes=(Get-Item -LiteralPath $inputPath).Length;sha256=(Get-FileHash -LiteralPath $inputPath -Algorithm SHA256).Hash.ToLowerInvariant()})
  $run=[pscustomobject]@{ExitCode=0}
  & ([scriptblock]::Create($production).GetNewClosure())
  if((Test-Path -LiteralPath $inputPath) -or [IO.File]::ReadAllText($destination) -cne $payload){throw 'Latest successful artifact was not moved exactly.'}
 }
 $inputPath=Join-Path $fixture 'unsigned.apk';[IO.File]::WriteAllText($inputPath,'SYNTHETIC INCOMPLETE')
 $artifacts=@([pscustomobject]@{path=$inputPath;bytes=20;sha256='synthetic'})
 $failed=$false;try{& ([scriptblock]::Create($production).GetNewClosure())}catch{$failed=$true}
 if(-not $failed -or [IO.File]::ReadAllText($destination) -cne 'SYNTHETIC LATEST PAYLOAD'){throw 'Incomplete output replaced the current package.'}
 $run=[pscustomobject]@{ExitCode=1}; & ([scriptblock]::Create($production).GetNewClosure())
 if([IO.File]::ReadAllText($destination) -cne 'SYNTHETIC LATEST PAYLOAD'){throw 'Failed build replaced the current package.'}
 $manifest=Join-Path $context.releaseRoot 'android-current/package.json'
 $lastReceipt=[IO.File]::ReadAllText($manifest)
 $inputPath=Join-Path $fixture 'app-debug.apk';[IO.File]::WriteAllText($inputPath,'SYNTHETIC ROLLBACK PAYLOAD')
 $artifacts=@([pscustomobject]@{path=$inputPath;bytes=(Get-Item -LiteralPath $inputPath).Length;sha256='synthetic'})
 $run=[pscustomobject]@{ExitCode=0}
 $receiptGuard=[IO.File]::Open($manifest,'Open','Read','Read')
 try{
  $failed=$false;try{& ([scriptblock]::Create($production).GetNewClosure())}catch{$failed=$true}
 }finally{$receiptGuard.Dispose()}
 if(!$failed -or [IO.File]::ReadAllText($destination) -cne 'SYNTHETIC LATEST PAYLOAD' -or
    [IO.File]::ReadAllText($manifest) -cne $lastReceipt -or
    [IO.File]::ReadAllText($inputPath) -cne 'SYNTHETIC ROLLBACK PAYLOAD'){
  throw 'A blocked package receipt did not restore the previous publication and the staged APK.'
 }
 $inputPath=Join-Path $fixture 'app-debug.apk';[IO.File]::WriteAllText($inputPath,'SYNTHETIC PREPARATION PAYLOAD')
 $artifacts=@([pscustomobject]@{path=$inputPath;bytes=(Get-Item -LiteralPath $inputPath).Length;sha256='synthetic'})
 $PrepareOffline=$true;$run=[pscustomobject]@{ExitCode=0}; & ([scriptblock]::Create($production).GetNewClosure())
 if(!(Test-Path -LiteralPath $inputPath) -or [IO.File]::ReadAllText($destination) -cne 'SYNTHETIC LATEST PAYLOAD'){throw 'Online preparation moved a staged package.'}
 $PrepareOffline=$false
 [IO.File]::WriteAllText($metadata,$metadataJson.Replace('fork.1','fork.2').Replace('"versionCode":68','"versionCode":69'))
 $nextName='SshDaemon-2.1.49-fork.2.apk'
 $nextPath=Join-Path (Split-Path $destination) $nextName
 $receiptGuard=[IO.File]::Open($manifest,'Open','Read','Read')
 try{
  $failed=$false;try{& ([scriptblock]::Create($production).GetNewClosure())}catch{$failed=$true}
 }finally{$receiptGuard.Dispose()}
 if(!$failed -or (Test-Path -LiteralPath $nextPath) -or !(Test-Path -LiteralPath $inputPath) -or
    [IO.File]::ReadAllText($destination) -cne 'SYNTHETIC LATEST PAYLOAD' -or
    [IO.File]::ReadAllText($manifest) -cne $lastReceipt){
  throw 'Failed versioned publication did not retain the current release.'
 }
 & ([scriptblock]::Create($production).GetNewClosure())
 $nextPackage=Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json
 if((Test-Path -LiteralPath $destination) -or $nextPackage.artifact -cne $nextName -or $nextPackage.versionCode -ne 69 -or
    [IO.File]::ReadAllText($nextPath) -cne 'SYNTHETIC PREPARATION PAYLOAD'){
  throw 'Versioned publication did not select the new APK and retire the old name.'
 }
 $fixture=Assert-PortablePlainPath $fixture
 if(-not $fixture.StartsWith(($layout.instanceRoot+'\temp\'),[StringComparison]::OrdinalIgnoreCase)){throw 'Fixture cleanup leaves own temp.'}
 Remove-Item -LiteralPath $fixture -Recurse -Force
 [pscustomobject]@{passed=8;scope='AST-extracted production publication with synthetic payloads and real lease';realReleaseWrites=0;builds=0;deviceCommands=0}
}.GetNewClosure())
