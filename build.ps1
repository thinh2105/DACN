param([switch]$Test, [switch]$MySqlTest)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$schema = Join-Path $PSScriptRoot 'src\dacn\data\schema.sql'
if (-not (Test-Path -LiteralPath $schema -PathType Leaf)) {
    throw 'Missing src/dacn/data/schema.sql. MySQL cannot start without this resource.'
}
$classes = Join-Path $PSScriptRoot 'build\classes'
$distribution = Join-Path $PSScriptRoot 'dist'
New-Item -ItemType Directory -Force -Path $classes, $distribution | Out-Null
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.java' -Recurse | ForEach-Object { $_.FullName })
& javac -encoding UTF-8 --release 21 -cp 'lib\*' -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
$sourceRoot = Join-Path $PSScriptRoot 'src'
Get-ChildItem -LiteralPath $sourceRoot -File -Recurse | Where-Object { $_.Extension -ne '.java' } | ForEach-Object {
    $resourcePath = Join-Path $classes $_.FullName.Substring($sourceRoot.Length + 1)
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $resourcePath) | Out-Null
    Copy-Item -LiteralPath $_.FullName -Destination $resourcePath -Force
}
$driver = Join-Path $PSScriptRoot 'lib\mysql-connector-j-9.7.0.jar'
if (-not (Test-Path -LiteralPath $driver)) { throw 'Missing lib/mysql-connector-j-9.7.0.jar (MySQL Connector/J).' }
$qrLibrary = Join-Path $PSScriptRoot 'lib\zxing-core-3.5.4.jar'
if (-not (Test-Path -LiteralPath $qrLibrary)) { throw 'Missing lib/zxing-core-3.5.4.jar (VietQR).' }
$distLib = Join-Path $distribution 'lib'
New-Item -ItemType Directory -Force -Path $distLib | Out-Null
Copy-Item -LiteralPath $driver -Destination $distLib -Force
Copy-Item -LiteralPath $qrLibrary -Destination $distLib -Force
$packageManifest = Join-Path $PSScriptRoot 'build\package-manifest.mf'
[System.IO.File]::WriteAllText($packageManifest, "Manifest-Version: 1.0`r`nClass-Path: lib/mysql-connector-j-9.7.0.jar lib/zxing-core-3.5.4.jar`r`n`r`n", [System.Text.Encoding]::ASCII)
& jar --create --file (Join-Path $distribution 'DACN.jar') --main-class dacn.DACN --manifest $packageManifest -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'JAR packaging failed.' }
Write-Output 'Built dist\DACN.jar'
if ($Test -or $MySqlTest) {
    $testClasses = Join-Path $PSScriptRoot 'build\test-classes'
    New-Item -ItemType Directory -Force -Path $testClasses | Out-Null
    $testSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'test') -Filter '*.java' -Recurse | ForEach-Object { $_.FullName })
    & javac -encoding UTF-8 --release 21 -cp 'build\classes;lib\*' -d $testClasses @testSources
    if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed.' }
    & java -cp 'build\classes;build\test-classes;lib\*' dacn.PackagingTest
    if ($LASTEXITCODE -ne 0) { throw 'JAR packaging checks failed.' }
}
if ($Test) {
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.VietQrTest
    if ($LASTEXITCODE -ne 0) { throw 'VietQR tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.StoreServiceTest
    if ($LASTEXITCODE -ne 0) { throw 'Business tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.SampleProductsTest
    if ($LASTEXITCODE -ne 0) { throw 'Sample product tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.SamplePromotionsTest
    if ($LASTEXITCODE -ne 0) { throw 'Sample promotion tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.LoyaltyServiceTest
    if ($LASTEXITCODE -ne 0) { throw 'Loyalty business tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.PromotionServiceTest
    if ($LASTEXITCODE -ne 0) { throw 'Promotion business tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.CartQuantityTest
    if ($LASTEXITCODE -ne 0) { throw 'Cart quantity business tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ProductSearchTest
    if ($LASTEXITCODE -ne 0) { throw 'Product search tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.MonthlyInventoryTest
    if ($LASTEXITCODE -ne 0) { throw 'Monthly inventory business tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ShiftServiceTest
    if ($LASTEXITCODE -ne 0) { throw 'Shift business tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.UiRegressionTest
    if ($LASTEXITCODE -ne 0) { throw 'UI interaction tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.LoyaltyUiTest
    if ($LASTEXITCODE -ne 0) { throw 'Loyalty UI tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.PromotionUiTest
    if ($LASTEXITCODE -ne 0) { throw 'Promotion UI tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.CartQuantityUiTest
    if ($LASTEXITCODE -ne 0) { throw 'Cart quantity UI tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.ProductSearchUiTest
    if ($LASTEXITCODE -ne 0) { throw 'Product search UI tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.MonthlyInventoryUiTest
    if ($LASTEXITCODE -ne 0) { throw 'Monthly inventory UI tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.ShiftUiTest
    if ($LASTEXITCODE -ne 0) { throw 'Shift UI tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.FormLayoutTest
    if ($LASTEXITCODE -ne 0) { throw 'Form layout tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ui.CompactLayoutTest
    if ($LASTEXITCODE -ne 0) { throw 'Compact screen layout tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.UiSmokeTest
    if ($LASTEXITCODE -ne 0) { throw 'UI smoke tests failed.' }
}
if ($MySqlTest) {
    # Only the migration fixture opts in to importing its own temporary legacy store.
    $previousImport = $env:MINIMART_DB_IMPORTLEGACY
    try {
        $env:MINIMART_DB_IMPORTLEGACY = 'true'
        & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.MySqlIntegrationTest
        if ($LASTEXITCODE -ne 0) { throw 'MySQL integration tests failed.' }
    } finally {
        $env:MINIMART_DB_IMPORTLEGACY = $previousImport
    }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.SampleProductsMySqlTest
    if ($LASTEXITCODE -ne 0) { throw 'MySQL sample product tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.SamplePromotionsMySqlTest
    if ($LASTEXITCODE -ne 0) { throw 'MySQL sample promotion tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.LoyaltyMigrationTest
    if ($LASTEXITCODE -ne 0) { throw 'MySQL loyalty migration tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.LoyaltyCheckoutMySqlTest
    if ($LASTEXITCODE -ne 0) { throw 'MySQL loyalty checkout tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.PromotionMySqlTest
    if ($LASTEXITCODE -ne 0) { throw 'MySQL promotion tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.CartQuantityMySqlTest
    if ($LASTEXITCODE -ne 0) { throw 'MySQL cart quantity tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.MonthlyInventoryMySqlTest
    if ($LASTEXITCODE -ne 0) { throw 'MySQL monthly inventory tests failed.' }
    & java '-Djava.awt.headless=true' -cp 'build\classes;build\test-classes;lib\*' dacn.ShiftMySqlTest
    if ($LASTEXITCODE -ne 0) { throw 'MySQL shift tests failed.' }
}
