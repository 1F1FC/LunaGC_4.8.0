param([Parameter(ValueFromRemainingArguments = $true)][string[]]$ServerArguments)

$ErrorActionPreference = 'Stop'
$serverRoot = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $serverRoot
$checkOnly = $env:GC_CHECK_ONLY -eq '1' -or $ServerArguments -contains '--check'
$ServerArguments = @($ServerArguments | Where-Object { $_ -ne '--check' })

function Test-TcpPort([string]$Address, [int]$Port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $pending = $client.BeginConnect($Address, $Port, $null, $null)
        if (-not $pending.AsyncWaitHandle.WaitOne(1000)) { return $false }
        $client.EndConnect($pending)
        return $true
    } catch { return $false } finally { $client.Dispose() }
}

function Assert-ServerPort([string]$Address, [int]$Port, [string]$Protocol) {
    # Windows port exclusions do not appear in the list of listeners.
    $ip = [Net.IPAddress]::Any
    if ($Address -and ![Net.IPAddress]::TryParse($Address, [ref]$ip)) {
        $ip = [Net.Dns]::GetHostAddresses($Address)[0]
    }
    $type = if ($Protocol -eq 'TCP') { 'Stream' } else { 'Dgram' }
    $socket = [Net.Sockets.Socket]::new($ip.AddressFamily, $type, $Protocol)
    try {
        $socket.ExclusiveAddressUse = $true
        $socket.Bind([Net.IPEndPoint]::new($ip, $Port))
    } catch {
        $cause = $_.Exception.GetBaseException()
        $message = "Cannot bind $Protocol $Port on $ip. $($cause.Message)"
        if ($cause.NativeErrorCode -eq 10013) {
            $family = if ($ip.AddressFamily -eq 'InterNetworkV6') { 'ipv6' } else { 'ipv4' }
            $message += " Check Windows port exclusions with 'netsh interface $family show excludedportrange protocol=$Protocol'."
        }
        throw $message
    } finally {
        $socket.Dispose()
    }
}

function Read-ServerConfig([string]$Path) {
    # Gson permits literal newlines inside strings in existing local config files.
    # Normalize those characters in memory; leave the saved config untouched.
    $text = [IO.File]::ReadAllText($Path)
    $builder = New-Object System.Text.StringBuilder
    $inside = $false
    $escaped = $false
    foreach ($character in $text.ToCharArray()) {
        if ($inside -and [int]$character -lt 32) {
            [void]$builder.Append(('\u{0:x4}' -f [int]$character))
        } else {
            [void]$builder.Append($character)
        }
        if ($character -eq '"' -and -not $escaped) { $inside = -not $inside }
        if ($inside -and $character -eq '\' -and -not $escaped) { $escaped = $true }
        else { $escaped = $false }
    }
    return $builder.ToString() | ConvertFrom-Json
}

try {
    $javaExe = $env:GC_JAVA_EXE
    if (-not $javaExe -or -not (Test-Path -LiteralPath $javaExe -PathType Leaf)) {
        throw 'Java 17 is missing. Set GC_JAVA_EXE to its java.exe.'
    }
    $jarPath = Join-Path $env:SERVER_JAR_PATH $env:SERVER_JAR_NAME
    if (-not (Test-Path -LiteralPath $jarPath -PathType Leaf)) {
        throw "Server JAR not found: $jarPath"
    }
    Write-Host "[INFO] Java: $javaExe"
    Write-Host "[INFO] Server JAR: $jarPath"
    if ($ServerArguments -contains '-version' -or $ServerArguments -contains '--version' -or
            $ServerArguments -contains '-help' -or $ServerArguments -contains '--help') {
        # Help is handled here; the application only has a -version handler.
        # Unknown information switches must never fall through into server startup.
        if ($ServerArguments -contains '-help' -or $ServerArguments -contains '--help') {
            Write-Host 'Usage: start.cmd [--check] [--version] [--help] [server arguments]'
            Write-Host '  --check    Check Java, JAR, ports and MongoDB without starting the server.'
            Write-Host '  --version  Print the selected JAR version and exit.'
            Write-Host '  --help     Print this help and exit.'
            exit 0
        }
        & $javaExe '-Dfile.encoding=UTF-8' '-Dgrasscutter.console.plain=true' -jar $jarPath '-version'
        exit $LASTEXITCODE
    }

    $configPath = Join-Path $serverRoot 'config.json'
    if (-not (Test-Path -LiteralPath $configPath -PathType Leaf)) { throw 'config.json is missing.' }
    $config = Read-ServerConfig $configPath
    $busy = @()
    if ($config.server.runMode -ne 'GAME_ONLY') {
        $httpPort = [int]$config.server.http.bindPort
        $listeners = @(Get-NetTCPConnection -State Listen -LocalPort $httpPort -ErrorAction SilentlyContinue |
            ForEach-Object { "TCP $httpPort (PID $($_.OwningProcess))" })
        if (!$listeners.Count) { Assert-ServerPort $config.server.http.bindAddress $httpPort 'TCP' }
        $busy += $listeners
    }
    if ($config.server.runMode -ne 'DISPATCH_ONLY') {
        $gamePort = [int]$config.server.game.bindPort
        $listeners = @(Get-NetUDPEndpoint -LocalPort $gamePort -ErrorAction SilentlyContinue |
            ForEach-Object { "UDP $gamePort (PID $($_.OwningProcess))" })
        if (!$listeners.Count) { Assert-ServerPort $config.server.game.bindAddress $gamePort 'UDP' }
        $busy += $listeners
    }
    if ($busy.Count -gt 0) {
        $message = 'Server port already in use: ' + ($busy -join ', ') + '. Stop the existing server first.'
        if ($checkOnly) { Write-Host "[WARN] $message" } else { throw $message }
    }

    $connections = @($config.databaseInfo.game.connectionUri, $config.databaseInfo.server.connectionUri) |
        Select-Object -Unique
    foreach ($connection in $connections) {
        if ($connection -notmatch '^mongodb://(?:[^/@]+@)?(?<address>\[[^\]]+\]|[^,:/?]+)(?::(?<port>\d+))?(?:[/?]|$)') {
            throw 'Automatic MongoDB checks require a single-host mongodb:// URI in config.json.'
        }
        $dbAddress = $Matches.address.Trim('[', ']')
        $dbPort = 27017
        if ($Matches.port) { $dbPort = [int]$Matches.port }
        if (Test-TcpPort $dbAddress $dbPort) {
            Write-Host "[INFO] Reusing MongoDB at ${dbAddress}:$dbPort"
            continue
        }
        if ($checkOnly) { throw "MongoDB is not reachable at ${dbAddress}:$dbPort. Start MongoDB and retry." }
        if ($dbAddress -notin @('localhost', '127.0.0.1', '::1')) {
            throw "MongoDB is not reachable at ${dbAddress}:$dbPort."
        }
        $mongoExe = Join-Path $env:MONGODB_PATH 'mongod.exe'
        if (-not (Test-Path -LiteralPath $mongoExe -PathType Leaf)) {
            $mongoService = Get-Service -Name MongoDB -ErrorAction SilentlyContinue
            if ($mongoService -and $dbPort -eq 27017) {
                Start-Service -InputObject $mongoService
                Write-Host '[INFO] Started the MongoDB Windows service.'
            } else {
                throw 'MongoDB is unavailable. Start its Windows service or set MONGODB_PATH in start_config.cmd.'
            }
        } else {
            $databasePath = $env:DATABASE_STORAGE_PATH
            [void][IO.Directory]::CreateDirectory($databasePath)
            [void][IO.Directory]::CreateDirectory((Join-Path $serverRoot 'logs'))
            $mongoLog = Join-Path $serverRoot 'logs\mongodb.log'
            $mongoArguments = '--dbpath "{0}" --bind_ip 127.0.0.1 --port {1} --logpath "{2}" --logappend' -f $databasePath, $dbPort, $mongoLog
            $mongoProcess = Start-Process -FilePath $mongoExe -ArgumentList $mongoArguments -WorkingDirectory $serverRoot -WindowStyle Hidden -PassThru
            Write-Host "[INFO] Started MongoDB (PID $($mongoProcess.Id)). Log: $mongoLog"
        }
        $ready = $false
        for ($attempt = 0; $attempt -lt 30; $attempt++) {
            if (Test-TcpPort $dbAddress $dbPort) { $ready = $true; break }
            Start-Sleep -Milliseconds 500
        }
        if (-not $ready) { throw "MongoDB did not become ready at ${dbAddress}:$dbPort." }
    }

    if ($env:GC_JAVA_XMS -notmatch '^\d+[mMgG]$' -or $env:GC_JAVA_XMX -notmatch '^\d+[mMgG]$') {
        throw 'GC_JAVA_XMS and GC_JAVA_XMX must be memory sizes such as 512m and 4g.'
    }
    if ($checkOnly) {
        Write-Host '[INFO] Startup checks passed. No server was started.'
        exit 0
    }
    Write-Host '[INFO] Starting Grasscutter. Enter stop in its console to save and exit.'
    & $javaExe "-Xms$($env:GC_JAVA_XMS)" "-Xmx$($env:GC_JAVA_XMX)" '-Dfile.encoding=UTF-8' '-Dgrasscutter.console.plain=true' -jar $jarPath @ServerArguments
    $serverExitCode = $LASTEXITCODE
    Write-Host "[INFO] Server exited with code $serverExitCode."
    exit $serverExitCode
} catch {
    [Console]::Error.WriteLine('[ERROR] ' + $_.Exception.Message)
    exit 1
}
