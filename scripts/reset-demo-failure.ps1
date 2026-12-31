$ErrorActionPreference = 'Stop'
$sourceFile = Join-Path $PSScriptRoot '..\examples\ci-fixture\src\main\java\dev\buildmedic\fixture\Calculator.java'
$testFile = Join-Path $PSScriptRoot '..\examples\ci-fixture\src\test\java\dev\buildmedic\fixture\CalculatorTest.java'
$source = [System.IO.File]::ReadAllText($sourceFile)
$test = [System.IO.File]::ReadAllText($testFile)
$brokenImplementation = 'return left + right + 1;'
$correctImplementation = 'return left + right;'
$oldBrokenAssertion = 'assertEquals(5, new Calculator().add(2, 2));'
$correctAssertion = 'assertEquals(4, new Calculator().add(2, 2));'
$changed = $false

if ($source.Contains($brokenImplementation)) {
    $source = $source.Replace($brokenImplementation, $correctImplementation)
    $changed = $true
}
if ($test.Contains($oldBrokenAssertion)) {
    $test = $test.Replace($oldBrokenAssertion, $correctAssertion)
    $changed = $true
}
if (-not $changed) {
    throw 'Intentional demo failure was not found. No files were changed.'
}

$encoding = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($sourceFile, $source, $encoding)
[System.IO.File]::WriteAllText($testFile, $test, $encoding)
Write-Output 'Restored the Calculator implementation and passing assertion.'
