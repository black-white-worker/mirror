# 标镜 本地开发 / 本地部署脚本（Windows）
#
# 两种模式：
#   源码开发：本机 MySQL 3306 + mvn spring-boot:run + vite，入口是 local.cmd dev / backend
#   本地部署：本机 MySQL 3306 + Docker 构建 backend/frontend，入口是 local.cmd / local.cmd app
#
# 用法：
#   .\local.cmd dev                      启动 backend(8084) 和 frontend(5173) 两个源码窗口
#   .\local.cmd backend                  只启动 backend 源码窗口
#   .\local.cmd                          构建并启动 Docker 应用容器
#   .\local.cmd -ForceBuild              强制重新构建 backend/frontend
#   .\local.cmd -SkipBuild               不构建，直接启动已有镜像
#   .\local.cmd -NoBrowser               启动后不自动打开浏览器
#   .\local.cmd -Action status           查看容器状态和后端健康
#   .\local.cmd -Action logs             跟踪 backend + frontend 日志
#   .\local.cmd -Action logs -Service backend
#   .\local.cmd -Action down             停止并删除容器（保留 data/upload）
#   .\local.cmd -Action clean            停止、删除本地应用镜像和构建产物
#   .\local.cmd -Action infra            只检查本机 MySQL 连接
#
# 说明：
#   1. 本地数据库不另起容器，沿用 README 第三节的本机 MySQL 9.6；
#   2. .env.local 只供 Docker 容器使用，源码模式使用 application.yml 的 localhost 默认值；
#   3. 本脚本不会删除 data/upload、数据库或 .env.local。

[CmdletBinding()]
param(
    [ValidateSet('app', 'dev', 'backend', 'status', 'logs', 'down', 'clean', 'infra')]
    [string]$Action = 'app',

    [string]$Service,

    [switch]$SkipBuild,
    [switch]$ForceBuild,
    [switch]$NoBrowser,

    [int]$HealthTimeout = 180
)

$ErrorActionPreference = 'Stop'

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
$ComposeFile = Join-Path $ProjectRoot 'docker-compose.yml'
$LocalComposeFile = Join-Path $ProjectRoot 'docker-compose.local.yml'
$EnvExample = Join-Path $ProjectRoot '.env.example'
$EnvFile = Join-Path $ProjectRoot '.env.local'
$StateFile = Join-Path $env:LOCALAPPDATA 'Biaojing\local-deploy-state.txt'
$ScriptStateVersion = 'v1'

$BackendPort = 8084
$FrontendPort = 8083
$BackendHealthUrl = "http://127.0.0.1:$BackendPort/api/meta"
$FrontendUrl = "http://127.0.0.1:$FrontendPort/"
$BackendImage = 'biaojing-backend:0.1.0'
$FrontendImage = 'biaojing-frontend:0.1.0'

$ComposeArgs = @(
    'compose',
    '--env-file', $EnvFile,
    '-f', $ComposeFile,
    '-f', $LocalComposeFile,
    '--profile', 'app'
)

function Write-Step {
    param([string]$Message)
    Write-Host ''
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Write-Ok {
    param([string]$Message)
    Write-Host "    $Message" -ForegroundColor Green
}

function Write-Warn {
    param([string]$Message)
    Write-Host "    $Message" -ForegroundColor Yellow
}

function Write-Note {
    param([string]$Message)
    Write-Host "    $Message" -ForegroundColor DarkGray
}

# 执行 docker 命令：兼容 Windows PowerShell 5.1。
# Docker 构建进度会写 stderr，不能因为 stderr 就中断脚本，只按退出码判断。
function Invoke-Docker {
    param([string[]]$DockerArgs)

    $oldEap = $ErrorActionPreference
    $oldNative = $null
    $nativeVar = Get-Variable -Name PSNativeCommandUseErrorActionPreference -ErrorAction SilentlyContinue
    if ($nativeVar) {
        $oldNative = $nativeVar.Value
        Set-Variable -Name PSNativeCommandUseErrorActionPreference -Value $false
    }

    $ErrorActionPreference = 'Continue'
    try {
        & docker @DockerArgs 2>&1 | ForEach-Object { Write-Host $_ }
        return $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $oldEap
        if ($nativeVar -and $null -ne $oldNative) {
            Set-Variable -Name PSNativeCommandUseErrorActionPreference -Value $oldNative
        }
    }
}

# 只取 docker 的 stdout，用于 inspect 这类查询；失败返回 $null。
function Get-DockerText {
    param([string[]]$DockerArgs)

    $oldEap = $ErrorActionPreference
    $oldNative = $null
    $nativeVar = Get-Variable -Name PSNativeCommandUseErrorActionPreference -ErrorAction SilentlyContinue
    if ($nativeVar) {
        $oldNative = $nativeVar.Value
        Set-Variable -Name PSNativeCommandUseErrorActionPreference -Value $false
    }

    $ErrorActionPreference = 'Continue'
    try {
        $output = & docker @DockerArgs 2>$null
        if ($LASTEXITCODE -ne 0) { return $null }
        return (($output | Out-String).Trim())
    }
    finally {
        $ErrorActionPreference = $oldEap
        if ($nativeVar -and $null -ne $oldNative) {
            Set-Variable -Name PSNativeCommandUseErrorActionPreference -Value $oldNative
        }
    }
}

function Test-TcpPort {
    param(
        [string]$HostName,
        [int]$Port,
        [int]$TimeoutMilliseconds = 1500
    )

    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect($HostName, $Port, $null, $null)
        if (-not $async.AsyncWaitHandle.WaitOne($TimeoutMilliseconds)) { return $false }
        $client.EndConnect($async)
        return $true
    }
    catch {
        return $false
    }
    finally {
        $client.Close()
    }
}

function Get-EnvValue {
    param([string]$Key)

    if (-not (Test-Path -LiteralPath $EnvFile)) { return $null }
    $line = Get-Content -LiteralPath $EnvFile |
        Where-Object { $_ -match "^\s*$([regex]::Escape($Key))\s*=" } |
        Select-Object -First 1
    if (-not $line) { return $null }
    return (($line -split '=', 2)[1]).Trim()
}

function Ensure-LocalEnv {
    if (Test-Path -LiteralPath $EnvFile) {
        $dbUrl = Get-EnvValue 'DB_URL'
        if ($dbUrl -match 'localhost|127\.0\.0\.1|\[::1\]') {
            throw ".env.local 的 DB_URL 仍指向 localhost。后端在容器内不能访问宿主机的 localhost，请把 host 改成 host.docker.internal，或删除 .env.local 让脚本重新生成。"
        }
        return
    }

    if (-not (Test-Path -LiteralPath $EnvExample)) {
        throw "找不到 .env.example：$EnvExample"
    }

    Write-Step '生成本地环境文件 .env.local'
    $lines = Get-Content -LiteralPath $EnvExample -Encoding UTF8
    $newLines = foreach ($line in $lines) {
        if ($line -match '^\s*DB_URL\s*=') {
            $line = $line -replace 'localhost', 'host.docker.internal'
            $line = $line -replace '127\.0\.0\.1', 'host.docker.internal'
            $line = $line -replace '\[::1\]', 'host.docker.internal'
        }
        $line
    }

    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [IO.File]::WriteAllLines($EnvFile, [string[]]$newLines, $utf8NoBom)
    Write-Ok '.env.local 已生成，DB_URL 使用 host.docker.internal:3306'
}

function Assert-Preflight {
    if (-not (Test-Path -LiteralPath $ComposeFile)) { throw "找不到 docker-compose.yml：$ComposeFile" }
    if (-not (Test-Path -LiteralPath $LocalComposeFile)) { throw "找不到 docker-compose.local.yml：$LocalComposeFile" }
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        throw '找不到 docker 命令。请安装 Docker Desktop，并重新打开终端。'
    }
}

function Ensure-Docker {
    Write-Step '检查 Docker Engine'
    & docker info *> $null
    if ($LASTEXITCODE -eq 0) {
        Write-Ok 'Docker Engine 可用'
        return
    }

    $desktopCandidates = @(
        "$env:ProgramFiles\Docker\Docker\Docker Desktop.exe",
        "$env:LOCALAPPDATA\Programs\DockerDesktop\Docker Desktop.exe",
        "$env:LOCALAPPDATA\Docker\Docker Desktop.exe",
        "$env:ProgramFiles\DockerDesktop\Docker Desktop.exe"
    )
    $dockerDesktop = $desktopCandidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1

    if (-not $dockerDesktop) {
        $dockerCmd = Get-Command docker -ErrorAction SilentlyContinue
        if ($dockerCmd -and $dockerCmd.Source) {
            $binDir = Split-Path -Parent $dockerCmd.Source
            $candidate = Join-Path (Split-Path -Parent $binDir) 'Docker Desktop.exe'
            if (Test-Path -LiteralPath $candidate) { $dockerDesktop = $candidate }
        }
    }

    if (-not $dockerDesktop) {
        throw 'Docker Engine 未启动，且找不到 Docker Desktop.exe。请先启动 Docker Desktop，并确认使用 Linux containers。'
    }

    if (-not (Get-Process -Name 'Docker Desktop' -ErrorAction SilentlyContinue)) {
        Write-Warn 'Docker Engine 未就绪，正在启动 Docker Desktop ...'
        Start-Process -FilePath $dockerDesktop | Out-Null
    }
    else {
        Write-Warn 'Docker Engine 未就绪，Docker Desktop 已在运行，等待引擎恢复 ...'
    }

    for ($i = 0; $i -lt 40; $i++) {
        Start-Sleep -Seconds 3
        & docker info *> $null
        if ($LASTEXITCODE -eq 0) {
            Write-Ok 'Docker Engine 已就绪'
            return
        }
        Write-Host "    等待 Docker 就绪 $($i * 3 + 3)s / 120s"
    }

    throw 'Docker Engine 120 秒内未就绪，请手动检查 Docker Desktop。'
}

function Assert-HostDatabase {
    Write-Step '检查本机 MySQL'
    if (-not (Test-TcpPort -HostName '127.0.0.1' -Port 3306)) {
        throw '本机 MySQL 3306 端口不可连接。请先启动 MySQL 服务，并按 README 第三节创建 biaojing 库和 biaojing 用户。'
    }

    $dbUrl = Get-EnvValue 'DB_URL'
    if (-not $dbUrl) { throw '.env.local 缺少 DB_URL。' }
    Write-Ok 'MySQL 3306 可连接'
    Write-Note "后端容器连接串：$dbUrl"
}

function Assert-PortsAvailable {
    $conflicts = @()
    foreach ($port in @($FrontendPort, $BackendPort)) {
        $connection = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
        if (-not $connection) { continue }

        $owner = Get-Process -Id $connection.OwningProcess -ErrorAction SilentlyContinue
        if (-not $owner) { continue }

        # Docker Desktop 发布的端口由 Docker 进程持有；其余进程都视为端口冲突。
        if ($owner.ProcessName -notmatch 'docker|com\.docker|vpnkit') {
            $conflicts += "$port 被 $($owner.ProcessName)（PID $($owner.Id)）占用"
        }
    }

    if ($conflicts.Count -gt 0) {
        throw ("本地端口被非 Docker 进程占用，Docker 无法绑定：`n    " + ($conflicts -join "`n    ") + "`n请先停止对应的 Spring Boot / Vite 进程，或修改 docker-compose.yml 的端口映射后再运行。")
    }
}

function Test-Image {
    param([string]$ImageName)
    $result = Get-DockerText -DockerArgs @('image', 'inspect', $ImageName)
    return ($null -ne $result -and $result.Length -gt 0)
}

function Assert-Images {
    if (-not (Test-Image -ImageName $BackendImage)) {
        throw "找不到后端镜像 $BackendImage。请去掉 -SkipBuild 重新构建。"
    }
    if (-not (Test-Image -ImageName $FrontendImage)) {
        throw "找不到前端镜像 $FrontendImage。请去掉 -SkipBuild 重新构建。"
    }
}

# 源码指纹：只包含会影响镜像的文件；排除 target、node_modules、dist、.vite。
function Get-SourceHash {
    $files = @()
    foreach ($name in @('docker-compose.yml', 'docker-compose.local.yml', '.env.local')) {
        $path = Join-Path $ProjectRoot $name
        if (Test-Path -LiteralPath $path) { $files += $path }
    }

    $backendFiles = @(Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'backend') -Recurse -File -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -notmatch '[\\/]target[\\/]' })
    $frontendFiles = @(Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'frontend') -Recurse -File -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -notmatch '[\\/](node_modules|dist|\.vite)[\\/]' })

    foreach ($file in @($backendFiles + $frontendFiles)) { $files += $file.FullName }
    $files = @($files | Sort-Object -Unique)

    $digestLines = @($ScriptStateVersion)
    foreach ($file in $files) {
        try {
            $digestLines += (Get-FileHash -LiteralPath $file -Algorithm SHA256 -ErrorAction Stop).Hash
        }
        catch {
            # 被锁定的文件跳过，不因为一个临时文件中断部署。
        }
    }

    $sha256 = [Security.Cryptography.SHA256]::Create()
    try {
        $bytes = [Text.Encoding]::UTF8.GetBytes(($digestLines -join "`n"))
        return ([BitConverter]::ToString($sha256.ComputeHash($bytes))).Replace('-', '')
    }
    finally {
        $sha256.Dispose()
    }
}

function Get-LastBuildHash {
    if (-not (Test-Path -LiteralPath $StateFile)) { return $null }
    return (Get-Content -LiteralPath $StateFile -Raw).Trim()
}

function Save-BuildHash {
    $stateDir = Split-Path -Parent $StateFile
    if (-not (Test-Path -LiteralPath $stateDir)) {
        New-Item -ItemType Directory -Path $stateDir -Force | Out-Null
    }
    [IO.File]::WriteAllText($StateFile, (Get-SourceHash), [Text.Encoding]::UTF8)
}

function Wait-Backend {
    Write-Step "等待后端就绪（最长 ${HealthTimeout}s，检测 $BackendHealthUrl）"
    $deadline = (Get-Date).AddSeconds($HealthTimeout)
    while ((Get-Date) -lt $deadline) {
        try {
            $resp = Invoke-WebRequest -Uri $BackendHealthUrl -UseBasicParsing -TimeoutSec 3
            if ($resp.StatusCode -eq 200) {
                Write-Ok '后端健康检查通过'
                return
            }
        }
        catch {
            # 启动阶段连接被拒绝是正常现象。
        }
        Start-Sleep -Seconds 3
        Write-Host '    后端未就绪，继续等待 ...'
    }

    Write-Warn '后端未在超时时间内就绪，打印最近日志：'
    $null = Invoke-Docker -DockerArgs ($ComposeArgs + @('ps'))
    $null = Invoke-Docker -DockerArgs ($ComposeArgs + @('logs', '--tail=80', 'backend'))
    throw '后端启动失败，请根据上面的日志排查数据库连接或端口占用。'
}

function Wait-Frontend {
    Write-Step '等待前端就绪'
    $deadline = (Get-Date).AddSeconds(60)
    while ((Get-Date) -lt $deadline) {
        try {
            $resp = Invoke-WebRequest -Uri $FrontendUrl -UseBasicParsing -TimeoutSec 3
            if ($resp.StatusCode -eq 200) {
                Write-Ok '前端页面可访问'
                return
            }
        }
        catch {
        }
        Start-Sleep -Seconds 2
    }
    Write-Warn '前端 60 秒内未响应，容器可能仍在启动；可执行 -Action logs 查看。'
}

function Open-Browser {
    if ($NoBrowser) { return }

    $edgeCandidates = @(
        "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
        "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe"
    )
    $edge = $edgeCandidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    if ($edge) {
        Start-Process -FilePath $edge -ArgumentList $FrontendUrl | Out-Null
    }
    else {
        Start-Process $FrontendUrl | Out-Null
    }
}

function Invoke-App {
    if ($SkipBuild -and $ForceBuild) {
        throw '-SkipBuild 和 -ForceBuild 不能同时使用。'
    }

    Ensure-LocalEnv
    Assert-HostDatabase
    Ensure-Docker
    Assert-PortsAvailable

    $currentHash = Get-SourceHash
    $lastHash = Get-LastBuildHash
    $needBuild = $ForceBuild -or ($lastHash -ne $currentHash) -or (-not (Test-Image -ImageName $BackendImage)) -or (-not (Test-Image -ImageName $FrontendImage))

    if ($SkipBuild) {
        Write-Step '跳过构建，使用已有镜像'
        Assert-Images
        $needBuild = $false
    }
    elseif ($needBuild) {
        Write-Step '构建 backend + frontend 镜像'
        $buildArgs = $ComposeArgs + @('build')
        if ($ForceBuild) { $buildArgs += '--no-cache' }
        $buildArgs += @('backend', 'frontend')
        $code = Invoke-Docker -DockerArgs $buildArgs
        if ($code -ne 0) { throw '镜像构建失败，请查看上面的构建日志。' }
    }
    else {
        Write-Step '源码没有变化，跳过镜像构建'
    }

    Write-Step '启动 backend + frontend 容器'
    $code = Invoke-Docker -DockerArgs ($ComposeArgs + @('up', '-d', 'backend', 'frontend'))
    if ($code -ne 0) { throw 'docker compose up 失败。' }

    if ($needBuild) { Save-BuildHash }

    Wait-Backend
    Wait-Frontend

    Write-Host ''
    Write-Host '========================================' -ForegroundColor Green
    Write-Host '  标镜本地部署已启动' -ForegroundColor Green
    Write-Host '========================================' -ForegroundColor Green
    Write-Host "  前端页面 : $FrontendUrl" -ForegroundColor Green
    Write-Host "  后端健康 : $BackendHealthUrl" -ForegroundColor Green
    Write-Host '  数据库   : 本机 MySQL 127.0.0.1:3306（容器内走 host.docker.internal）'
    Write-Host '  上传目录 : S:\food\data\upload（容器内 /app/data/upload）'
    Write-Host '  常用命令 : .\local.cmd -Action logs'
    Write-Host '             .\local.cmd -Action down'
    Write-Host '========================================' -ForegroundColor Green

    Open-Browser
}

function Invoke-Status {
    Ensure-LocalEnv
    Ensure-Docker
    Write-Step '容器状态'
    $code = Invoke-Docker -DockerArgs ($ComposeArgs + @('ps'))

    $runningNames = Get-DockerText -DockerArgs @('ps', '--format', '{{.Names}}')
    $backendRunning = ($runningNames -match '(?m)^\s*bj-backend\s*$')

    Write-Host ''
    if ($backendRunning) {
        Write-Host "后端健康（$BackendHealthUrl）：" -NoNewline
        try {
            $resp = Invoke-WebRequest -Uri $BackendHealthUrl -UseBasicParsing -TimeoutSec 3
            Write-Host " $($resp.StatusCode)" -ForegroundColor Green
        }
        catch {
            Write-Host ' 不通（容器可能还在启动）' -ForegroundColor Yellow
        }
    }
    else {
        Write-Host 'bj-backend 容器未运行。' -ForegroundColor Yellow
        if (Test-TcpPort -HostName '127.0.0.1' -Port $BackendPort) {
            Write-Host "8084 端口仍有响应，可能是 IDE 里运行的 Spring Boot；执行 .\local.cmd 前先停掉它。" -ForegroundColor Yellow
        }
    }
    return $code
}

function Invoke-Logs {
    Ensure-LocalEnv
    Ensure-Docker
    $logArgs = $ComposeArgs + @('logs', '-f', '--tail=200')
    if ($Service) { $logArgs += $Service } else { $logArgs += @('backend', 'frontend') }
    return (Invoke-Docker -DockerArgs $logArgs)
}

function Invoke-Down {
    Ensure-LocalEnv
    Ensure-Docker
    Write-Step '停止并删除本地容器（保留 data/upload 和数据库）'
    return (Invoke-Docker -DockerArgs ($ComposeArgs + @('down', '--remove-orphans')))
}

function Invoke-Clean {
    Ensure-LocalEnv
    Ensure-Docker
    Write-Host ''
    Write-Host '将删除：本地容器、本地应用镜像、backend/target、frontend/dist。' -ForegroundColor Yellow
    Write-Host '不会删除：data/upload、数据库、.env.local。' -ForegroundColor Yellow
    $answer = Read-Host '确认请输入 YES'
    if ($answer -ne 'YES') {
        Write-Warn '已取消。'
        return 0
    }

    $code = Invoke-Docker -DockerArgs ($ComposeArgs + @('down', '--remove-orphans', '--rmi', 'local'))
    foreach ($path in @((Join-Path $ProjectRoot 'backend\target'), (Join-Path $ProjectRoot 'frontend\dist'))) {
        if (Test-Path -LiteralPath $path) {
            Remove-Item -LiteralPath $path -Recurse -Force -ErrorAction SilentlyContinue
            Write-Ok "已删除 $path"
        }
    }
    if (Test-Path -LiteralPath $StateFile) { Remove-Item -LiteralPath $StateFile -Force -ErrorAction SilentlyContinue }
    Write-Ok '本地构建产物已清理'
    return $code
}

function Invoke-Infra {
    Ensure-LocalEnv
    Assert-HostDatabase
    Write-Ok '本机 MySQL 已就绪。'
    Write-Note '本脚本不再启动第二套 MySQL；直接运行 .\local.cmd 即可启动应用容器。'
    return 0
}

function Resolve-Npm {
    $command = Get-Command 'npm.cmd' -ErrorAction SilentlyContinue
    if (-not $command) { $command = Get-Command 'npm' -ErrorAction SilentlyContinue }
    if ($command) { return $command.Source }
    return $null
}

function Assert-DevDatabase {
    Write-Step '检查本机 MySQL'
    if (-not (Test-TcpPort -HostName '127.0.0.1' -Port 3306)) {
        throw '本机 MySQL 3306 不可连接。请先启动 MySQL 服务，并确认 biaojing 库和 biaojing 账号可用。'
    }
    Write-Ok 'MySQL 3306 可连接（源码模式使用 localhost/biaojing）'
}

function Ensure-FrontendDependencies {
    $frontend = Join-Path $ProjectRoot 'frontend'
    if (Test-Path -LiteralPath (Join-Path $frontend 'node_modules\.bin\vite.cmd')) { return }

    $npm = Resolve-Npm
    if (-not $npm) { throw '找不到 npm。请安装 Node.js，并重新打开终端。' }

    Write-Step '首次运行，安装前端依赖（npm ci）'
    & $npm '--prefix' $frontend 'ci' '--no-audit' '--no-fund'
    if ($LASTEXITCODE -ne 0) { throw 'npm ci 失败，请查看上面的输出。' }
}

function Start-BackendWindow {
    if (Test-TcpPort -HostName '127.0.0.1' -Port $BackendPort) {
        Write-Warn "8084 已有进程在运行，跳过后端启动。"
        return
    }

    $backendScript = Join-Path $ProjectRoot 'scripts\start-backend.ps1'
    if (-not (Test-Path -LiteralPath $backendScript)) { throw "找不到 $backendScript" }

    Write-Step '打开后端窗口（mvn spring-boot:run）'
    Start-Process -FilePath 'powershell.exe' -ArgumentList @(
        '-NoExit', '-NoProfile', '-ExecutionPolicy', 'Bypass',
        '-File', "`"$backendScript`""
    ) | Out-Null
}

function Start-FrontendWindow {
    if (Test-TcpPort -HostName '127.0.0.1' -Port 5173) {
        Write-Warn "5173 已有 Vite 在运行，跳过前端启动。"
        return
    }

    Ensure-FrontendDependencies
    $npm = Resolve-Npm
    if (-not $npm) { throw '找不到 npm。请安装 Node.js，并重新打开终端。' }

    $frontend = Join-Path $ProjectRoot 'frontend'
    Write-Step '打开前端窗口（vite dev server）'
    $command = "Set-Location -LiteralPath '$frontend'; & '$npm' run dev"
    Start-Process -FilePath 'powershell.exe' -ArgumentList @(
        '-NoExit', '-NoProfile', '-ExecutionPolicy', 'Bypass',
        '-Command', "`"$command`""
    ) | Out-Null
}

function Invoke-Dev {
    Assert-DevDatabase
    Start-BackendWindow
    Start-FrontendWindow

    Write-Host ''
    Write-Ok 'backend : http://127.0.0.1:8084'
    Write-Ok 'frontend: http://127.0.0.1:5173'
    Write-Note '改 Java/Vue 源码后由 IDE / Vite 热更新，不需要重建 Docker 镜像。'
    return 0
}

function Invoke-Backend {
    Assert-DevDatabase
    Start-BackendWindow

    Write-Host ''
    Write-Ok 'backend : http://127.0.0.1:8084'
    Write-Note '前端另开终端运行：cd S:\food\frontend; npm run dev'
    return 0
}

# ---------------------------------------------------------------------
# dispatch
# ---------------------------------------------------------------------
try {
    if ($Action -in @('app', 'status', 'logs', 'down', 'clean')) { Assert-Preflight }
    switch ($Action) {
        'app'     { Invoke-App; exit 0 }
        'dev'     { $code = Invoke-Dev; exit $code }
        'backend' { $code = Invoke-Backend; exit $code }
        'status'  { $code = Invoke-Status; exit $code }
        'logs'    { $code = Invoke-Logs; exit $code }
        'down'    { $code = Invoke-Down; exit $code }
        'clean'   { $code = Invoke-Clean; exit $code }
        'infra'   { $code = Invoke-Infra; exit $code }
        default   { throw "未知 Action：$Action" }
    }
}
catch {
    Write-Host ''
    Write-Host "部署失败：$($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
