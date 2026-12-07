param(
    [Parameter(Mandatory = $true)][string]$Java,
    [string]$PluginJar,
    [switch]$Serve
)

$ErrorActionPreference = 'Stop'
$run = Join-Path (Split-Path -Parent $PSScriptRoot) 'run'
$plugins = Join-Path $run 'plugins'
$state = Join-Path $run '.moderation-plus-dev'
$data = Join-Path $plugins 'Moderation-Plus'
$stopFile = Join-Path $state 'stop'
$serverLock = Join-Path $state 'server.lock'
$serverLog = Join-Path $state 'server.log'
$errorLog = Join-Path $state 'server-error.log'

function Assert-NotLink($Path) {
    if ((Test-Path -LiteralPath $Path) -and
        ((Get-Item -LiteralPath $Path -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Symbolic links and junctions are not supported here: $Path"
    }
}

function Open-Lock($Path) {
    [IO.File]::Open($Path, [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None)
}

foreach ($directory in @($run, $plugins, $state, $data)) { Assert-NotLink $directory }
$paper = @(Get-ChildItem -LiteralPath $run -File -Filter 'paper-*.jar')
if ($paper.Count -ne 1) { throw 'Expected exactly one paper-*.jar in run/.' }
$paper = $paper[0]
Assert-NotLink $paper.FullName

if ($Serve) {
    $lock = Open-Lock $serverLock
    try {
        $server = New-Object Diagnostics.Process
        $server.StartInfo = New-Object Diagnostics.ProcessStartInfo
        $server.StartInfo.FileName = $Java
        $server.StartInfo.Arguments = '-jar "' + $paper.FullName + '" nogui'
        $server.StartInfo.WorkingDirectory = $run
        $server.StartInfo.UseShellExecute = $false
        $server.StartInfo.RedirectStandardInput = $true
        [void]$server.Start()
        while (-not $server.WaitForExit(500)) {
            if (Test-Path -LiteralPath $stopFile) {
                $server.StandardInput.WriteLine('stop')
                $server.StandardInput.Flush()
                $server.WaitForExit()
                break
            }
        }
        exit $server.ExitCode
    } finally {
        $lock.Dispose()
    }
}

if (-not (Test-Path -LiteralPath $PluginJar -PathType Leaf)) { throw "Plugin JAR not found: $PluginJar" }
[void][IO.Directory]::CreateDirectory($state)
$deployment = Open-Lock (Join-Path $state 'deploy.lock')
try {
    $serverGuard = $null
    $deadline = (Get-Date).AddSeconds(90)
    do {
        try {
            $serverGuard = Open-Lock $serverLock
        } catch [IO.IOException] {
            [IO.File]::WriteAllText($stopFile, '')
            Start-Sleep -Milliseconds 500
        }
    } while ($null -eq $serverGuard -and (Get-Date) -lt $deadline)
    if ($null -eq $serverGuard) { throw 'Paper did not stop in 90 seconds. Check the server log.' }

    try {
        $portLine = Select-String -LiteralPath (Join-Path $run 'server.properties') -Pattern '^server-port=(\d+)$'
        $port = 25565
        if ($portLine) { $port = [int]$portLine.Matches[0].Groups[1].Value }
        $listener = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
            Where-Object Port -eq $port
        $externalPaper = Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" |
            Where-Object { $_.CommandLine -match [regex]::Escape($paper.Name) }
        if ($listener -or $externalPaper) {
            throw "A server is already running outside this task (Paper or port $port). Enter 'stop' in its console once, then rerun the IntelliJ configuration."
        }

        [void][IO.Directory]::CreateDirectory($plugins)
        $backupRoot = Join-Path $state 'backups'
        Assert-NotLink $backupRoot
        if (Test-Path -LiteralPath $data -PathType Container) {
            [void][IO.Directory]::CreateDirectory($backupRoot)
            $backup = Join-Path $backupRoot ('Moderation-Plus-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
            Move-Item -LiteralPath $data -Destination $backup
            Write-Host "Saved previous plugin data to $backup"
        }
        $target = Join-Path $plugins 'Moderation-Plus.jar'
        Assert-NotLink $target
        Copy-Item -LiteralPath $PluginJar -Destination $target -Force
        Get-ChildItem -LiteralPath $plugins -File -Filter 'Moderation-Plus-*.jar' |
            Where-Object Name -Match '^Moderation-Plus-\d.*\.jar$' |
            ForEach-Object { Remove-Item -LiteralPath $_.FullName }
        if (Test-Path -LiteralPath $stopFile) { Remove-Item -LiteralPath $stopFile }
    } finally {
        $serverGuard.Dispose()
    }

    $workerArguments = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Serve -Java "{1}"' -f $PSCommandPath, $Java
    $worker = Start-Process -FilePath (Join-Path $PSHOME 'powershell.exe') -ArgumentList $workerArguments `
        -WindowStyle Hidden -RedirectStandardOutput $serverLog -RedirectStandardError $errorLog -PassThru
    $deadline = (Get-Date).AddSeconds(120)
    do {
        if ($worker.WaitForExit(500)) { throw "Paper quit during startup. See $serverLog and $errorLog." }
        if (Select-String -LiteralPath $serverLog -Pattern 'Done \([^)]+\)!' -Quiet) {
            Write-Host "Paper ready on port $port. Console output: $serverLog"
            exit 0
        }
    } while ((Get-Date) -lt $deadline)
    throw "Paper did not report readiness in 120 seconds. See $serverLog and $errorLog."
} finally {
    $deployment.Dispose()
}
