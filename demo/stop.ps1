$file=Join-Path $PSScriptRoot '../logs/portfolio/processes.txt'
if(Test-Path $file){
    foreach($line in Get-Content $file){
        $procId,$ticks=$line.Split(' ')
        $proc=Get-Process -Id $procId -ErrorAction SilentlyContinue
        if($proc -and $proc.StartTime.ToUniversalTime().Ticks -eq [long]$ticks){
            taskkill.exe /PID $procId /T /F | Out-Null
            if($LASTEXITCODE){throw "Cannot stop demo process $procId"}
        }
    }
    Clear-Content $file
}
