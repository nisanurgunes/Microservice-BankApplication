# Kullanim: .\load-tests\calistir.ps1 -Senaryo normal   (normal | yogun)
param([ValidateSet('normal', 'yogun')][string]$Senaryo = 'normal')

# Verilmezse gateway'in application-local.yml dosyasindaki yerel sifre kullanilir.
$env:KULLANICI = 'calisan'
$env:SIFRE = if ($env:BANK_USER_PASSWORD) { $env:BANK_USER_PASSWORD } else { 'yerel-calisan' }

function Invoke-K6([string]$Ad, [string]$Hesaplar) {
    docker run --rm -v "${PSScriptRoot}:/scripts:ro" -e "SENARYO=$Ad" -e "HESAPLAR=$Hesaplar" -e KULLANICI -e SIFRE `
        grafana/k6:2.4.0 run --quiet /scripts/banka.js
}

function Get-Hesaplar {
    # Yalnizca testin actigi musteriler. Sifre konteynerin icindeki degiskenden okunuyor.
    $sql = "SELECT a.accounts_id FROM accounts a JOIN customer c ON c.customer_id = a.customer_id WHERE c.customer_email = 'yuk@example.com' ORDER BY a.accounts_id LIMIT 20"
    $satirlar = $sql | docker exec -i accountsdb sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD mysql -uroot -N accountsdb'
    return ($satirlar -join ',')
}

$hesaplar = Get-Hesaplar
if (-not $hesaplar) {
    Write-Host 'Deneme musterisi yok, 20 tane aciliyor...'
    Invoke-K6 'hazirlik' ''
    $hesaplar = Get-Hesaplar
}
if (-not $hesaplar) { throw 'Musteri acilamadi. Gateway, accounts, loans, cards ve Kafka calisiyor mu?' }

Invoke-K6 $Senaryo $hesaplar
