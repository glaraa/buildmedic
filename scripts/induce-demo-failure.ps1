$ErrorActionPreference = 'Stop'
$sourceFile = Join-Path $PSScriptRoot '..\examples\ci-fixture\src\main\java\dev\buildmedic\fixture\Calculator.java'
$testFile = Join-Path $PSScriptRoot '..\examples\ci-fixture\src\test\java\dev\buildmedic\fixture\CalculatorTest.java'
$source = [System.IO.File]::ReadAllText($sourceFile)
$test = [System.IO.File]::ReadAllText($testFile)
$correctImplementation = 'return left + right;'
$brokenImplementation = 'return left + right + 1;'
$correctAssertion = 'assertEquals(4, new Calculator().add(2, 2));'
$oldBrokenAssertion = 'assertEquals(5, new Calculator().add(2, 2));'

if (-not $source.Contains($correctImplementation)) {
    throw 'Expected correct Calculator implementation was not found. No files were changed.'
}
if (-not $test.Contains($correctAssertion) -and -not $test.Contains($oldBrokenAssertion)) {
    throw 'Expected Calculator test assertion was not found. No files were changed.'
}

$source = $source.Replace($correctImplementation, $brokenImplementation)
$test = $test.Replace($oldBrokenAssertion, $correctAssertion)
$encoding = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($sourceFile, $source, $encoding)
[System.IO.File]::WriteAllText($testFile, $test, $encoding)
Write-Output 'Introduced a deterministic production-code bug; the test still expects the correct sum. Review and push the demo branch.'
