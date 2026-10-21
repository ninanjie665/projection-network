param([string[]]$Tasks=@('build'))
$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
$previousOptions=$env:JAVA_TOOL_OPTIONS
try {
    if(-not $env:JAVA_HOME){
        $localJdk=Join-Path $projectRoot '.tools/jdk-25.0.5'
        if(Test-Path (Join-Path $localJdk 'bin/java.exe')){$env:JAVA_HOME=$localJdk}
    }
    $tempPath=Join-Path $projectRoot '.tools/tmp'
    New-Item -ItemType Directory -Force $tempPath | Out-Null
    $env:JAVA_TOOL_OPTIONS=($previousOptions+' -Djdk.net.unixdomain.tmpdir='+$tempPath.Replace('\','/')).Trim()
    Push-Location $projectRoot
    try { & .\gradlew.bat @Tasks --console plain; if($LASTEXITCODE -ne 0){throw "Gradle failed: $LASTEXITCODE"} }
    finally {Pop-Location}
} finally {$env:JAVA_TOOL_OPTIONS=$previousOptions}
