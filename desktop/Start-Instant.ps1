#requires -Version 7.4
$ErrorActionPreference = 'Stop'
if (!$IsWindows) { throw 'This launcher requires Windows.' }
if ([Threading.Thread]::CurrentThread.GetApartmentState() -ne 'STA') {
    & pwsh -NoProfile -STA -File $PSCommandPath
    exit $LASTEXITCODE
}
Add-Type -AssemblyName System.Windows.Forms
$launcher = Join-Path $PSScriptRoot 'Instant.ps1'
$action = Read-Host 'NearLane | Send or receive? Enter S or R'
switch ($action.Trim()) {
    'S' {
        $picker = [Windows.Forms.OpenFileDialog]::new()
        try {
            $picker.Title = 'Choose the file to send'
            if ($picker.ShowDialog() -ne 'OK') { return }
            & $launcher -File $picker.FileName
        } finally { $picker.Dispose() }
    }
    'R' {
        $addresses = @(Get-NetIPAddress -AddressFamily IPv4 -AddressState Preferred |
            Where-Object { $_.IPAddress -ne '127.0.0.1' -and !$_.SkipAsSource } |
            Sort-Object InterfaceAlias, IPAddress)
        if (!$addresses.Count) { throw 'Connect to Wi-Fi or Ethernet and try again.' }
        $index = 0
        if ($addresses.Count -gt 1) {
            for ($i = 0; $i -lt $addresses.Count; $i++) {
                Write-Host "$($i + 1). $($addresses[$i].InterfaceAlias) ($($addresses[$i].IPAddress))"
            }
            $number = 0
            $choice = Read-Host 'Choose the connection shared with the sending PC'
            if (![int]::TryParse($choice, [ref]$number) -or $number -lt 1 -or $number -gt $addresses.Count) {
                throw 'Choose one of the listed connection numbers.'
            }
            $index = $number - 1
        }
        $picker = [Windows.Forms.SaveFileDialog]::new()
        try {
            $picker.Title = 'Choose a new filename for the incoming file'
            if ($picker.ShowDialog() -ne 'OK') { return }
            & $launcher -ListenAddress $addresses[$index].IPAddress -SaveAs $picker.FileName
        } finally { $picker.Dispose() }
    }
    default { throw 'Enter S to send or R to receive.' }
}
