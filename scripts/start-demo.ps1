param(
    [string]$MySqlHome = 'C:\Program Files\MySQL\MySQL Server 8.0',
    [string]$JdkHome = $env:JAVA_HOME,
    [int]$DatabasePort = 3308,
    [switch]$Build
)
$ErrorActionPreference = 'Stop'
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)

# Windows PowerShell 5.1 builds the child environment for Start-Process with a
# case-sensitive dictionary. When both HTTPS_PROXY and https_proxy are present
# (common with local proxy clients), it throws "item has already been added" and
# the launcher dies before mysqld starts. Collapse each duplicate pair into one
# entry; Windows environment lookups are case-insensitive, so nothing is lost.
foreach ($proxyName in 'http_proxy', 'https_proxy', 'all_proxy', 'no_proxy') {
    $upper = $proxyName.ToUpperInvariant()
    $value = [Environment]::GetEnvironmentVariable($upper, 'Process')
    if (!$value) { continue }
    [Environment]::SetEnvironmentVariable($proxyName, $null, 'Process')
    [Environment]::SetEnvironmentVariable($upper, $null, 'Process')
    [Environment]::SetEnvironmentVariable($upper, $value, 'Process')
}

$repoRoot = Split-Path $PSScriptRoot -Parent
if ($PSVersionTable.PSVersion.Major -lt 6 -and $repoRoot -match '[^\x00-\x7F]') {
    throw "This project path contains non-ASCII characters, which Windows PowerShell 5.1 cannot pass to child processes. Launch via scripts\start-demo.cmd (uses PowerShell 7), or move the project to an ASCII-only path."
}
$runtime = Join-Path $env:LOCALAPPDATA 'ZuzuxiaDemo'
$dataPath = Join-Path $runtime 'mysql-data'
$configPath = Join-Path $runtime 'config.json'
$mysqlErrorLog = Join-Path $runtime 'mysql-server.err.log'
$mysqlConfigPath = Join-Path $runtime 'mysql-demo.ini'
$mysql = Join-Path $MySqlHome 'bin\mysql.exe'
$mysqld = Join-Path $MySqlHome 'bin\mysqld.exe'
$java = Join-Path $JdkHome 'bin\java.exe'
$node = (Get-Command node.exe -ErrorAction Stop).Source
$npm = Join-Path (Split-Path $node) 'npm.cmd'
foreach ($file in @($mysql,$mysqld,$java,$npm)) { if (!(Test-Path -LiteralPath $file)) { throw "Missing runtime: $file" } }
New-Item -ItemType Directory -Path $runtime -Force | Out-Null

function Listener([int]$port) { Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue | Select-Object -First 1 }
function Wait-Port([int]$port) {
    $until = (Get-Date).AddSeconds(45)
    while (!(Listener $port)) { if ((Get-Date) -gt $until) { throw "Port $port did not start. Inspect $runtime logs." }; Start-Sleep -Milliseconds 300 }
}
function Assert-Owned([int]$port,[string]$marker) {
    $listener = Listener $port
    if ($listener) {
        $process = Get-CimInstance Win32_Process -Filter "ProcessId=$($listener.OwningProcess)"
        # MySQL 的 --defaults-file 可能写成正斜杠，统一分隔符后忽略大小写比对
        $commandLine = if ($process.CommandLine) { $process.CommandLine.Replace('/','\') } else { '' }
        $expected = $marker.Replace('/','\')
        $owned = $commandLine -and ($commandLine.IndexOf($expected, [System.StringComparison]::OrdinalIgnoreCase) -ge 0)
        if (!$owned) {
            throw ("Port {0} is used by another process (PID {1}, {2}).`nCommandLine: {3}`nExpected marker: {4}`nNothing was stopped." -f $port, $listener.OwningProcess, $process.Name, $commandLine, $expected)
        }
        return $true
    }
    return $false
}
function Sql([string]$sql,[string]$password) {
    $previous=$env:MYSQL_PWD
    try {
        $env:MYSQL_PWD=$password
        $sql | & $mysql '--host=127.0.0.1' "--port=$DatabasePort" '--user=root' '--default-character-set=utf8mb4'
        if ($LASTEXITCODE -ne 0) { throw 'Database setup failed; existing data was not reset.' }
    } finally { $env:MYSQL_PWD=$previous }
}

$fresh = !(Test-Path -LiteralPath $configPath)
$mysqlConfig = @(
    '[mysqld]'
    "basedir=`"$MySqlHome`""
    "datadir=`"$dataPath`""
    "port=$DatabasePort"
    'bind-address=127.0.0.1'
    'mysqlx=0'
    "log-error=`"$mysqlErrorLog`""
)
$mysqlConfig | Set-Content -LiteralPath $mysqlConfigPath -Encoding ASCII
if ($fresh) {
    if ((Test-Path -LiteralPath $dataPath) -or (Listener $DatabasePort)) { throw 'Existing database directory or port detected without configuration. Refusing to overwrite.' }
    $config = @{ port=$DatabasePort; rootPassword=[guid]::NewGuid().ToString('N'); password=[guid]::NewGuid().ToString('N'); jwtSecret=([guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')); initialized=$false }
    $config | ConvertTo-Json | Set-Content -LiteralPath $configPath -Encoding UTF8
    & $mysqld "--defaults-file=$mysqlConfigPath" '--initialize-insecure' '--console'
    if ($LASTEXITCODE -ne 0) { throw 'Isolated MySQL initialization failed. Inspect runtime logs.' }
} else {
    $config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
    $DatabasePort = [int]$config.port
}
if (!(Assert-Owned $DatabasePort $mysqlConfigPath)) {
    $mysqlArguments = "--defaults-file=`"$mysqlConfigPath`""
    Start-Process -FilePath $mysqld -ArgumentList $mysqlArguments -WorkingDirectory $runtime -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runtime 'mysql.out.log') -RedirectStandardError (Join-Path $runtime 'mysql.err.log') | Out-Null
    Wait-Port $DatabasePort
}
if (!$config.initialized) {
    if (!$fresh) { throw 'Incomplete first-time setup detected. Preserve runtime files and inspect logs before retrying.' }
    # This is a new, isolated instance. Neither the original destructive SQL nor system MySQL is used.
    $schema = Get-Content (Join-Path $repoRoot 'docs\db\schema.sql') -Raw -Encoding UTF8
    $schema = $schema.Replace('DROP DATABASE IF EXISTS `zuzuxia`;','')
    Sql $schema ''
    $seed = Get-Content (Join-Path $repoRoot 'docs\db\data.sql') -Raw -Encoding UTF8
    $seed = [regex]::Replace($seed,'(?m)^TRUNCATE TABLE.*;\r?\n','')
    Sql $seed ''
    Sql "CREATE USER 'demo'@'127.0.0.1' IDENTIFIED BY '$($config.password)'; GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,ALTER ON zuzuxia.* TO 'demo'@'127.0.0.1'; ALTER USER 'root'@'localhost' IDENTIFIED BY '$($config.rootPassword)';" ''
    $config.initialized=$true
    $config | ConvertTo-Json | Set-Content -LiteralPath $configPath -Encoding UTF8
}
# 旧运行库也需要建表权限，供后端的增量结构升级补齐 v2.1 数据表。
Sql "GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,ALTER,INDEX ON zuzuxia.* TO 'demo'@'127.0.0.1';" $config.rootPassword

$jar = Join-Path $repoRoot 'backend\target\zuzuxia-backend-1.0.0.jar'
if ($Build -or !(Test-Path -LiteralPath $jar)) {
    if (Listener 8080) { throw 'Stop the running backend before rebuilding.' }
    Push-Location (Join-Path $repoRoot 'backend')
    try { & .\mvnw.cmd package -DskipTests -q; if ($LASTEXITCODE -ne 0) { throw 'Backend build failed.' } } finally { Pop-Location }
}
$env:SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:$DatabasePort/zuzuxia?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
$env:MYSQL_USERNAME='demo';$env:MYSQL_PASSWORD=$config.password;$env:JWT_SECRET=$config.jwtSecret
# The JVM launcher resolves -jar through the ANSI code page, so a non-ASCII repo
# path must never appear in the arguments. Launch from inside backend with a
# relative jar path instead.
$backendDir = Join-Path $repoRoot 'backend'
$jarRelative = 'target\zuzuxia-backend-1.0.0.jar'
if (!(Assert-Owned 8080 'zuzuxia-backend-1.0.0.jar')) {
    Start-Process -FilePath $java -ArgumentList @('-Dfile.encoding=UTF-8','-jar',$jarRelative,'--server.address=127.0.0.1') -WorkingDirectory $backendDir -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runtime 'backend.out.log') -RedirectStandardError (Join-Path $runtime 'backend.err.log') | Out-Null
    Wait-Port 8080
}
$frontend = Join-Path $repoRoot 'frontend'
if (!(Test-Path (Join-Path $frontend 'node_modules'))) {
    Push-Location $frontend
    try { & $npm ci --no-audit --no-fund; if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' } } finally { Pop-Location }
}
$viteRelative = 'node_modules\vite\bin\vite.js'
if (!(Assert-Owned 5173 'vite\bin\vite.js')) {
    Start-Process -FilePath $node -ArgumentList @($viteRelative,'--host','127.0.0.1','--port','5173','--strictPort') -WorkingDirectory $frontend -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runtime 'frontend.out.log') -RedirectStandardError (Join-Path $runtime 'frontend.err.log') | Out-Null
    Wait-Port 5173
}
$until=(Get-Date).AddSeconds(30)
do { try {$result=Invoke-RestMethod 'http://127.0.0.1:8080/api/categories';if($result.code -eq 200){break}}catch{};if((Get-Date)-gt $until){throw 'Backend database health check failed.'};Start-Sleep -Milliseconds 300 } while ($true)
Write-Output 'Ready: http://127.0.0.1:5173'
Write-Output 'Accounts: admin / admin123; demo01 / 123456; demo02 / 123456'
Write-Output "Runtime data and logs: $runtime"

