param([switch]$CheckOnly)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jar = [regex]::Escape((Join-Path $root 'grasscutter-login48-v'))
$pattern = '\s-jar\s+"?' + $jar + '\d+\.jar"?(?:\s|$)'
$servers = @(Get-CimInstance Win32_Process -Filter "Name='java.exe'" |
    Where-Object { $_.CommandLine -match $pattern })
if ($servers.Count -ne 1) {
    throw "Expected one running Grasscutter server in $root, found $($servers.Count)."
}
$server = $servers[0]
Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
public static class GrasscutterConsoleWindow {
    [DllImport("kernel32.dll")] public static extern bool FreeConsole();
    [DllImport("kernel32.dll", SetLastError=true)] public static extern bool AttachConsole(uint pid);
    [DllImport("kernel32.dll")] public static extern IntPtr GetConsoleWindow();
    [DllImport("user32.dll")] public static extern bool IsWindow(IntPtr handle);
    [DllImport("user32.dll")] public static extern bool ShowWindowAsync(IntPtr handle, int mode);
}
"@
Write-Output "Grasscutter PID $($server.ProcessId)"
[void][GrasscutterConsoleWindow]::FreeConsole()
if (![GrasscutterConsoleWindow]::AttachConsole($server.ProcessId)) { exit 2 }
try {
    $window = [GrasscutterConsoleWindow]::GetConsoleWindow()
    if (![GrasscutterConsoleWindow]::IsWindow($window)) { exit 3 }
    if (!$CheckOnly) { [void][GrasscutterConsoleWindow]::ShowWindowAsync($window, 9) }
} finally {
    [void][GrasscutterConsoleWindow]::FreeConsole()
}
exit 0
