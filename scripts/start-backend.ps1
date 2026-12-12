# 标镜后端源码启动脚本
# 自动选择项目约定的 JDK 和 Maven，然后执行 spring-boot:run。
# 日常开发入口：S:\food\local.cmd backend
# 也可以直接运行：powershell -ExecutionPolicy Bypass -File S:\food\scripts\start-backend.ps1

$ErrorActionPreference = 'Stop'

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
$BackendRoot = Join-Path $ProjectRoot 'backend'

# 优先使用项目约定的 JDK 21；找不到时退回当前 JAVA_HOME 或 PATH 里的 java。
$jdkCandidates = @('B:\Java\jdk-21', $env:JAVA_HOME)
$resolvedJavaHome = $null
foreach ($candidate in $jdkCandidates) {
    if (-not $candidate) { continue }
    $javaExe = Join-Path $candidate 'bin\java.exe'
    if (Test-Path -LiteralPath $javaExe) {
        $resolvedJavaHome = (Resolve-Path -LiteralPath $candidate).Path
        break
    }
}

if (-not $resolvedJavaHome) {
    $javaCommand = Get-Command 'java.exe' -ErrorAction SilentlyContinue
    if ($javaCommand -and $javaCommand.Source) {
        $resolvedJavaHome = Split-Path -Parent (Split-Path -Parent $javaCommand.Source)
    }
}

if (-not $resolvedJavaHome -or -not (Test-Path -LiteralPath (Join-Path $resolvedJavaHome 'bin\java.exe'))) {
    throw '找不到可用的 JDK。请安装 JDK 21，或设置 JAVA_HOME 后重试。'
}

$env:JAVA_HOME = $resolvedJavaHome

# 优先使用本机约定的 Maven，其次使用项目 Maven Wrapper，最后退回 PATH。
$mavenCandidates = @(
    'B:\Maven\apache-maven-3.9.14\bin\mvn.cmd',
    (Join-Path $BackendRoot 'mvnw.cmd')
)
$maven = $null
foreach ($candidate in $mavenCandidates) {
    if (Test-Path -LiteralPath $candidate) {
        $maven = (Resolve-Path -LiteralPath $candidate).Path
        break
    }
}
if (-not $maven) {
    $mavenCommand = Get-Command 'mvn.cmd' -ErrorAction SilentlyContinue
    if (-not $mavenCommand) { $mavenCommand = Get-Command 'mvn' -ErrorAction SilentlyContinue }
    if ($mavenCommand) { $maven = $mavenCommand.Source }
}
if (-not $maven) {
    throw '找不到 Maven。请安装 Maven，或保留 backend\mvnw.cmd 后重试。'
}

Write-Host ''
Write-Host "JAVA_HOME = $env:JAVA_HOME" -ForegroundColor DarkGray
Write-Host "Maven     = $maven" -ForegroundColor DarkGray
Write-Host '启动后端：http://127.0.0.1:8084' -ForegroundColor Cyan
Write-Host ''

Set-Location -LiteralPath $BackendRoot
& $maven 'spring-boot:run'
exit $LASTEXITCODE
