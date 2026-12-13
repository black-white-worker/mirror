# 本机构建 jar + dist，只把产物和少量部署文件上传到服务器。
# 服务器只执行 COPY 型镜像构建，不在服务器跑 Maven / Node。
#
# 用法：
#   cd S:\food
#   .\deploy.cmd
#
# 可选：
#   .\deploy.cmd -RunTests                 # 部署前跑后端全量测试，慢，且本机要能连 MySQL/Redis
#   .\deploy.cmd -SkipBuild                # 复用 backend\target\*.jar 和 frontend\dist
#   .\deploy.cmd -SkipUpload               # 不上传，直接用服务器上已有的产物重建
#   .\deploy.cmd -Server 1.2.3.4 -RemoteDir /opt/apps/biaojing
param(
    [string]$Server = "101.201.208.223",
    [string]$RemoteUser = "root",
    [string]$RemoteDir = "/opt/apps/biaojing",
    [string]$IdentityFile,
    [switch]$RunTests,
    [switch]$SkipBuild,
    [switch]$SkipUpload
)

$ErrorActionPreference = "Stop"

$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$Target = "$RemoteUser@$Server"
$Stage = Join-Path $env:TEMP "biaojing-deploy-stage"
$Archive = Join-Path $env:TEMP "biaojing-deploy.tar.gz"

$SshArgs = @('-o', 'ConnectTimeout=15')
if ($IdentityFile) {
    $SshArgs += @('-i', (Resolve-Path -LiteralPath $IdentityFile).Path)
}

function Invoke-OnServer {
    param([string]$Command)
    & ssh @SshArgs $Target $Command
    if ($LASTEXITCODE -ne 0) {
        throw "Remote command failed (exit $LASTEXITCODE): $Command"
    }
}

Write-Host "Target : $Target"
Write-Host "Remote : $RemoteDir"
Write-Host ""

# ---------------------------------------------------------------------
# 0) 连接与 Docker 检查
# ---------------------------------------------------------------------
& ssh @SshArgs $Target "echo CONNECT_OK" | Out-Null
if ($LASTEXITCODE -ne 0) {
    throw "Cannot connect to $Target (check SSH key and security group)."
}

$DockerOk = ((& ssh @SshArgs $Target "command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1 && echo YES || echo NO") | Out-String).Trim()
if ($DockerOk -ne "YES") {
    throw "Docker / docker compose v2 is not available on the server."
}

Invoke-OnServer "mkdir -p '$RemoteDir'"

$EnvOk = ((& ssh @SshArgs $Target "test -f '$RemoteDir/.env' && echo YES || echo NO") | Out-String).Trim()
if ($EnvOk -ne "YES") {
    throw "$RemoteDir/.env is missing. Create it on the server before deploying."
}

$Total = [Diagnostics.Stopwatch]::StartNew()

# ---------------------------------------------------------------------
# 1) 本机构建后端 jar
# ---------------------------------------------------------------------
if (-not $SkipBuild) {
    Write-Host "[1/5] build backend jar locally"

    $Maven = $null
    foreach ($candidate in @('mvn.cmd', 'mvn')) {
        if (Get-Command $candidate -ErrorAction SilentlyContinue) { $Maven = $candidate; break }
    }
    if (-not $Maven) {
        $wrapper = Join-Path $ProjectRoot "backend\mvnw.cmd"
        if (Test-Path -LiteralPath $wrapper) { $Maven = $wrapper }
    }
    if (-not $Maven) { throw "Maven not found. Install Maven or keep backend\mvnw.cmd." }

    $sw = [Diagnostics.Stopwatch]::StartNew()
    $MavenArgs = @("-B", "-f", (Join-Path $ProjectRoot "backend\pom.xml"), "clean", "package")
    if (-not $RunTests) { $MavenArgs += "-DskipTests" }
    & $Maven @MavenArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Backend package failed (exit code $LASTEXITCODE)"
    }
    Write-Host ("      jar  done in {0:N0}s" -f $sw.Elapsed.TotalSeconds)

    # -------------------------------------------------------------
    # 2) 本机构建前端 dist
    # -------------------------------------------------------------
    Write-Host "[2/5] build frontend dist locally"
    $sw.Restart()

    $Npm = $null
    foreach ($candidate in @('npm.cmd', 'npm')) {
        if (Get-Command $candidate -ErrorAction SilentlyContinue) { $Npm = $candidate; break }
    }
    if (-not $Npm) { throw "npm not found." }

    $FrontendDir = Join-Path $ProjectRoot "frontend"
    if (-not (Test-Path (Join-Path $FrontendDir "node_modules\.bin\vite.cmd"))) {
        & $Npm --prefix $FrontendDir ci --no-audit --no-fund --registry https://registry.npmmirror.com
        if ($LASTEXITCODE -ne 0) { throw "npm ci failed (exit $LASTEXITCODE)" }
    }

    & $Npm --prefix $FrontendDir run build
    if ($LASTEXITCODE -ne 0) { throw "Frontend build failed (exit $LASTEXITCODE)" }
    Write-Host ("      dist done in {0:N0}s" -f $sw.Elapsed.TotalSeconds)
}
else {
    Write-Host "[1/5] -SkipBuild: reuse existing jar"
    Write-Host "[2/5] -SkipBuild: reuse existing dist"
}

# ---------------------------------------------------------------------
# 3) 校验并整理产物
# ---------------------------------------------------------------------
$Jar = Get-ChildItem (Join-Path $ProjectRoot "backend\target") -Filter "*.jar" -File -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notmatch '(-sources|-javadoc|\.original)$' } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $Jar) { throw "backend\target\*.jar not found. Run again without -SkipBuild." }

$Dist = Join-Path $ProjectRoot "frontend\dist"
if (-not (Test-Path -LiteralPath (Join-Path $Dist "index.html"))) {
    throw "frontend\dist\index.html not found. Run again without -SkipBuild."
}

Write-Host ("[3/5] stage artifacts (jar {0:N1} MB)" -f ($Jar.Length / 1MB))

if (Test-Path $Stage) { Remove-Item $Stage -Recurse -Force }
foreach ($dir in @("backend", "frontend", "deploy\server")) {
    New-Item -ItemType Directory -Force -Path (Join-Path $Stage $dir) | Out-Null
}

Copy-Item $Jar.FullName (Join-Path $Stage "backend\app.jar") -Force
Copy-Item $Dist (Join-Path $Stage "frontend\dist") -Recurse -Force
Copy-Item (Join-Path $ProjectRoot "backend\Dockerfile.artifact") (Join-Path $Stage "backend\Dockerfile.artifact") -Force
Copy-Item (Join-Path $ProjectRoot "frontend\Dockerfile.dist") (Join-Path $Stage "frontend\Dockerfile.dist") -Force
Copy-Item (Join-Path $ProjectRoot "frontend\nginx.conf") (Join-Path $Stage "frontend\nginx.conf") -Force
Copy-Item (Join-Path $ProjectRoot "docker-compose.server.yml") (Join-Path $Stage "docker-compose.server.yml") -Force
Copy-Item (Join-Path $ProjectRoot "deploy\server\redeploy.sh") (Join-Path $Stage "deploy\server\redeploy.sh") -Force

# ---------------------------------------------------------------------
# 4) 打包并上传
# ---------------------------------------------------------------------
if ($SkipUpload) {
    Write-Host "[4/5] -SkipUpload: nothing uploaded"
}
else {
    Write-Host "[4/5] upload artifacts"
    if (Test-Path $Archive) { Remove-Item $Archive -Force }
    Push-Location $Stage
    try {
        & tar -czf $Archive .
        if ($LASTEXITCODE -ne 0) { throw "Packaging failed." }
    }
    finally {
        Pop-Location
    }

    $ArchiveMb = [math]::Round((Get-Item $Archive).Length / 1MB, 1)
    Write-Host "      archive $ArchiveMb MB"

    $sw = [Diagnostics.Stopwatch]::StartNew()
    & scp @SshArgs $Archive "${Target}:/tmp/biaojing-deploy.tar.gz"
    if ($LASTEXITCODE -ne 0) { throw "Upload failed." }

    $remoteCommand = "set -e; mkdir -p '$RemoteDir'; tar -xzf /tmp/biaojing-deploy.tar.gz -C '$RemoteDir'; rm -f /tmp/biaojing-deploy.tar.gz; sed -i 's/\r$//' '$RemoteDir/deploy/server/redeploy.sh'; chmod +x '$RemoteDir/deploy/server/redeploy.sh'"
    Invoke-OnServer $remoteCommand
    Write-Host ("      uploaded and extracted in {0:N0}s" -f $sw.Elapsed.TotalSeconds)
}

# ---------------------------------------------------------------------
# 5) 服务器重建并启动
# ---------------------------------------------------------------------
Write-Host "[5/5] rebuild on the server (COPY only)"
& ssh @SshArgs $Target "bash '$RemoteDir/deploy/server/redeploy.sh'"
if ($LASTEXITCODE -eq 3) {
    Write-Host ""
    Write-Host "Deploy aborted by the memory gate - nothing was changed." -ForegroundColor Yellow
    Write-Host "Free some memory, or re-run with the gate disabled:" -ForegroundColor Yellow
    Write-Host "  ssh $Target 'MIN_FREE_MB=0 bash $RemoteDir/deploy/server/redeploy.sh'" -ForegroundColor Yellow
    throw "Remote deploy stopped by memory gate (exit 3)"
}
if ($LASTEXITCODE -ne 0) {
    throw "Remote deploy failed (exit $LASTEXITCODE)"
}

# ---------------------------------------------------------------------
# 6) 清理本机临时产物；失败时保留，方便排查
# ---------------------------------------------------------------------
if (Test-Path $Stage) { Remove-Item $Stage -Recurse -Force -ErrorAction SilentlyContinue }
if (Test-Path $Archive) { Remove-Item $Archive -Force -ErrorAction SilentlyContinue }

Write-Host ""
Write-Host ("Done in {0:N1} min: http://{1}:8083/" -f $Total.Elapsed.TotalMinutes, $Server)
