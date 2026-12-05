#requires -Version 7.4
[CmdletBinding(DefaultParameterSetName='Receive')]
param(
    [Parameter(Mandatory,ParameterSetName='Receive')][string]$SaveAs,
    [Parameter(Mandatory,ParameterSetName='Receive')][ipaddress]$ListenAddress,
    [Parameter(Mandatory,ParameterSetName='Send')][string]$File
)
$ErrorActionPreference = 'Stop'
Add-Type -Path (Join-Path $PSScriptRoot 'Transfer.cs')
if ($PSCmdlet.ParameterSetName -eq 'Receive') {
    [InstantTransfer]::Receive($ListenAddress, $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($SaveAs))
} else {
    $invitation = Read-Host 'Paste the invitation from the receiving PC'
    [InstantTransfer]::Send((Resolve-Path -LiteralPath $File).ProviderPath, $invitation.Trim())
}
