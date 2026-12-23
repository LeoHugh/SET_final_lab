# Enable repository-tracked Git hooks (PowerShell mirror of script/xgit-init.sh).
$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $repo
try {
    & git config core.hooksPath script/git-hooks
    if ($LASTEXITCODE -ne 0) { throw 'git config core.hooksPath failed' }
    $val = & git config --get core.hooksPath
    Write-Host "Git hooks enabled: core.hooksPath=$val"
}
finally {
    Pop-Location
}
