param([string]$MySqlHome='C:\Program Files\MySQL\MySQL Server 8.0')
$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
$runtime=Join-Path $env:LOCALAPPDATA 'ZuzuxiaDemo'
foreach($target in @(@{port=5173;marker=(Join-Path $repoRoot 'frontend\node_modules\vite\bin\vite.js')},@{port=8080;marker=(Join-Path $repoRoot 'backend\target\zuzuxia-backend-1.0.0.jar')})){
    $listener=Get-NetTCPConnection -State Listen -LocalPort $target.port -ErrorAction SilentlyContinue | Select-Object -First 1
    if($listener){$process=Get-CimInstance Win32_Process -Filter "ProcessId=$($listener.OwningProcess)";if($process.CommandLine -and $process.CommandLine.Contains($target.marker)){Stop-Process -Id $process.ProcessId}else{Write-Warning "Skipped unrelated process on port $($target.port)"}}
}
$configPath=Join-Path $runtime 'config.json'
if(Test-Path -LiteralPath $configPath){
    $config=Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
    $listener=Get-NetTCPConnection -State Listen -LocalPort $config.port -ErrorAction SilentlyContinue | Select-Object -First 1
    if($listener){
        $process=Get-CimInstance Win32_Process -Filter "ProcessId=$($listener.OwningProcess)"
        if($process.CommandLine -and $process.CommandLine.Contains((Join-Path $runtime 'mysql-demo.ini'))){
            $previous=$env:MYSQL_PWD
            try{$env:MYSQL_PWD=$config.rootPassword;& (Join-Path $MySqlHome 'bin\mysqladmin.exe') '--host=127.0.0.1' "--port=$($config.port)" '--user=root' shutdown;if($LASTEXITCODE -ne 0){throw 'Database shutdown failed.'}}finally{$env:MYSQL_PWD=$previous}
        }else{Write-Warning 'Skipped unrelated database process.'}
    }
}
Write-Output 'Project services stopped; database data retained.'
