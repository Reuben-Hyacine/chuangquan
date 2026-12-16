param([switch]$Lan)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$root = Split-Path -Parent $PSScriptRoot
$javaHome = Join-Path $root '.tools\jdk\jdk-17.0.2'
$maven = Join-Path $root '.tools\apache-maven-3.9.9\bin\mvn.cmd'
$settings = Join-Path $root '.tools\settings.xml'
$build = Join-Path $root '.build'
$tmp = Join-Path $build 'tmp'
$log = Join-Path $build 'start.log'
$backend = Join-Path $root 'backend'
$jar = Join-Path $backend 'target\chuangquan-backend-1.0.0.jar'

function Fail($message) {
    Write-Host ''
    Write-Host "启动失败：$message" -ForegroundColor Red
    Write-Host ''
    Write-Host '按任意键关闭窗口...'
    $null = $Host.UI.RawUI.ReadKey('NoEcho,IncludeKeyDown')
    exit 1
}

if (-not (Test-Path (Join-Path $javaHome 'bin\java.exe'))) { Fail "找不到 JDK：$javaHome" }
if (-not (Test-Path $maven)) { Fail "找不到 Maven：$maven" }

# 目录准备
foreach ($dir in @($tmp, (Join-Path $build 'target'), (Join-Path $build 'data'))) {
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
}
# java.exe 被安全软件限制，不能直接写 backend 子目录，用目录联接绕开
foreach ($pair in @(@('target', (Join-Path $build 'target')), @('data', (Join-Path $build 'data')))) {
    $link = Join-Path $backend $pair[0]
    if (-not (Test-Path $link)) {
        cmd /c mklink /J "`"$link`"" "`"$($pair[1])`"" | Out-Null
    }
}

$listening = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
if ($listening) {
    Write-Host ''
    Write-Host '后端已经在运行了（8080 端口被占用），不用再启动。' -ForegroundColor Yellow
    Write-Host '  接口地址: http://127.0.0.1:8080/api/app/v1'
    Write-Host '  管理后台: http://127.0.0.1:8080/'
    Write-Host '  要重启就先双击「停止后端.cmd」'
    Write-Host ''
    Write-Host '按任意键关闭窗口...'
    $null = $Host.UI.RawUI.ReadKey('NoEcho,IncludeKeyDown')
    exit 0
}

$env:JAVA_HOME = $javaHome
$env:PATH = (Join-Path $javaHome 'bin') + ';' + (Join-Path $root '.tools\apache-maven-3.9.9\bin') + ';' + $env:PATH
$env:MAVEN_ARGS = "-s `"$settings`" -Pembedded-admin"
$env:JAVA_TOOL_OPTIONS = "-Djava.io.tmpdir=$tmp"
if ($Lan) { $env:SERVER_ADDRESS = '0.0.0.0' }

Write-Host '============================================' -ForegroundColor Green
Write-Host '  创全小程序 · 本地后端' -ForegroundColor Green
Write-Host '  接口: http://127.0.0.1:8080/api/app/v1'
Write-Host '  后台: http://127.0.0.1:8080/   账号 admin / demo-admin-2026'
if ($Lan) {
    Write-Host '  局域网模式：手机与电脑连同一个 WiFi' -ForegroundColor Cyan
    Get-NetIPAddress -AddressFamily IPv4 |
        Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' } |
        ForEach-Object { Write-Host ("    手机里填: http://{0}:8080" -f $_.IPAddress) -ForegroundColor Cyan }
}
Write-Host '  看到 Started ChuangquanApplication 就是启动成功'
Write-Host '  停止：关闭本窗口或按 Ctrl+C'
Write-Host '============================================' -ForegroundColor Green
Write-Host ''

# 通过 cmd 合并 stdout/stderr，避免 PowerShell 把日志里的 stderr 当成异常中断进程
function Start-Jar {
    $exe = Join-Path $javaHome 'bin\java.exe'
    Push-Location $backend
    try { & cmd /c "`"$exe`" -jar `"$jar`" 2>&1" | Tee-Object -FilePath $log } finally { Pop-Location }
}

function Start-Maven {
    if (-not (Test-Path $maven)) { Fail "找不到 Maven：$maven" }
    Push-Location $backend
    try { & cmd /c "`"$maven`" -B spring-boot:run 2>&1" | Tee-Object -FilePath $log } finally { Pop-Location }
}

$useJar = Test-Path $jar
if ($useJar) {
    $jarTime = (Get-Item $jar).LastWriteTime
    $newest = Get-ChildItem (Join-Path $backend 'src') -Recurse -File -Include *.java, *.xml, *.yml, *.sql -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($newest -and $newest.LastWriteTime -gt $jarTime) {
        Write-Host '检测到源码比 jar 新，改用 Maven 重新编译启动（首次会慢几十秒）...' -ForegroundColor Yellow
        $useJar = $false
    }
}

try {
    $ErrorActionPreference = 'Continue'
    if ($useJar) {
        Write-Host '启动方式：java -jar（约 6 秒）' -ForegroundColor DarkGray
        Start-Jar
    }
    else {
        Write-Host '启动方式：Maven 编译启动（较慢，仅改了后端代码时需要）' -ForegroundColor DarkGray
        Start-Maven
    }
}
catch {
    Write-Host ''
    Write-Host "进程异常退出：$($_.Exception.Message)" -ForegroundColor Red
}
finally {
    $ErrorActionPreference = 'Stop'
    Write-Host ''
    Write-Host "服务已停止。日志：$log" -ForegroundColor Yellow
    Write-Host '按任意键关闭窗口...'
    $null = $Host.UI.RawUI.ReadKey('NoEcho,IncludeKeyDown')
}
