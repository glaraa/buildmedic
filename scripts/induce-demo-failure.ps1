$ErrorActionPreference = 'Stop'
$file = Join-Path $PSScriptRoot '..\examples\ci-fixture\src\test\java\dev\buildmedic\fixture\CalculatorTest.java'
$content = [System.IO.File]::ReadAllText($file)
$before = 'assertEquals(4, new Calculator().add(2, 2));'
$after = 'assertEquals(5, new Calculator().add(2, 2));'
if (-not $content.Contains($before)) {
    throw 'Expected passing assertion was not found. The fixture may already be modified.'
}
$encoding = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($file, $content.Replace($before, $after), $encoding)
Write-Output 'Injected one deterministic test failure. Review the diff, then commit and push this demo branch.'
