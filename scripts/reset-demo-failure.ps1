$ErrorActionPreference = 'Stop'
$file = Join-Path $PSScriptRoot '..\examples\ci-fixture\src\test\java\dev\buildmedic\fixture\CalculatorTest.java'
$content = [System.IO.File]::ReadAllText($file)
$before = 'assertEquals(5, new Calculator().add(2, 2));'
$after = 'assertEquals(4, new Calculator().add(2, 2));'
if (-not $content.Contains($before)) {
    throw 'Intentional failing assertion was not found. No file was changed.'
}
$encoding = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($file, $content.Replace($before, $after), $encoding)
Write-Output 'Restored the passing fixture assertion.'
