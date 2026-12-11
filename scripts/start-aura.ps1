param(
    [string] $PhoneSerial,
    [string] $Jar = 'target/hotel-booking-web-1.0.0.jar',
    [switch] $GmailTest
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
Set-Location -LiteralPath $root
$local = Join-Path $root '.local'
$health = 'http://127.0.0.1:8081/api/mobile/v1/health'

function Test-Aura {
    try { return (Invoke-RestMethod $health -TimeoutSec 2).status -eq 'ok' }
    catch { return $false }
}

if (!(Test-Aura)) {
    if (!(Test-Path -LiteralPath $Jar -PathType Leaf)) { throw 'Build the Spring JAR with Maven verify first.' }
    $gmailSmtp = Join-Path $local 'aura-smtp.xml'
    if ($GmailTest -and !(Test-Path -LiteralPath $gmailSmtp -PathType Leaf)) {
        throw 'Gmail credentials have not been saved for this Windows user.'
    }
    $docker = Get-Command docker -ErrorAction Stop
    $existing = & $docker.Source ps -a --filter 'name=^/hotel-coursework-postgres-1$' --format '{{.Names}}'
    if ($LASTEXITCODE -ne 0 -or $existing -ne 'hotel-coursework-postgres-1') {
        throw 'Start the existing project database in Docker Desktop.'
    }
    & $docker.Source start 'hotel-coursework-postgres-1' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Docker database could not start.' }

    $env:HOTEL_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/hotel_coursework?currentSchema=web_hotel,public'
    $env:HOTEL_DB_SCHEMA = 'web_hotel'
    $env:HOTEL_DB_USER = 'hotel_web'
    $env:HOTEL_DB_PASSWORD = (Get-Content -LiteralPath (Join-Path $local 'docker-web-password') -Raw).Trim()
    $env:HOTEL_PORT = '8081'
    $env:HOTEL_BIND = '127.0.0.1'
    $yandexSmtp = Join-Path $local 'aura-yandex-smtp.xml'
    $useYandex = !$GmailTest -and (Test-Path -LiteralPath $yandexSmtp -PathType Leaf)
    $smtp = if ($useYandex) { $yandexSmtp } else { $gmailSmtp }
    if (Test-Path -LiteralPath $smtp) {
        $credential = Import-Clixml -LiteralPath $smtp
        if ($useYandex) {
            $env:HOTEL_SMTP_HOST = 'smtp.yandex.ru'
            $env:HOTEL_SMTP_PORT = '465'
            $env:HOTEL_SMTP_SSL = 'true'
            $env:HOTEL_SMTP_TLS = 'false'
            $env:HOTEL_SMTP_USER = $credential.UserName.Split('@')[0]
        } else {
            $env:HOTEL_SMTP_HOST = 'smtp.gmail.com'
            $env:HOTEL_SMTP_PORT = '587'
            $env:HOTEL_SMTP_SSL = 'false'
            $env:HOTEL_SMTP_TLS = 'true'
            $env:HOTEL_SMTP_USER = $credential.UserName
        }
        $env:HOTEL_SMTP_AUTH = 'true'
        $env:HOTEL_SMTP_PASSWORD = $credential.GetNetworkCredential().Password
        $env:HOTEL_MAIL_FROM = $credential.UserName
        $env:HOTEL_MAIL_ENABLED = if ($GmailTest) { 'false' } else { 'true' }
    }

    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { (Get-Command java -ErrorAction Stop).Source }
    $boot = Join-Path $local ("aura-run-{0:yyyyMMdd-HHmmss}.jar" -f (Get-Date))
    Copy-Item -LiteralPath $Jar -Destination $boot
    $launch = @{
        FilePath = $java
        WorkingDirectory = $root
        WindowStyle = 'Hidden'
        ArgumentList = @('-jar', ('"' + $boot + '"'))
        PassThru = $true
        RedirectStandardOutput = (Join-Path $local 'aura-run.stdout.log')
        RedirectStandardError = (Join-Path $local 'aura-run.stderr.log')
    }
    try { $app = Start-Process @launch }
    finally { Remove-Item Env:HOTEL_DB_PASSWORD,Env:HOTEL_SMTP_PASSWORD -ErrorAction SilentlyContinue }
    Set-Content -LiteralPath (Join-Path $local 'app-pid') $app.Id
    for ($i = 0; $i -lt 30 -and !$app.HasExited -and !(Test-Aura); $i++) { Start-Sleep -Seconds 1 }
    if (!(Test-Aura)) { throw 'Spring startup did not pass the health check. See .local/aura-run.stderr.log.' }
} elseif ($GmailTest) {
    throw 'Stop the running Spring instance before starting a Gmail test.'
}

if ($PhoneSerial) {
    $adb = if ($env:ANDROID_HOME) { Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe' }
           else { Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe' }
    & $adb -s $PhoneSerial reverse tcp:8081 tcp:8081
    if ($LASTEXITCODE -ne 0) { throw 'USB forwarding failed.' }
}
'http://127.0.0.1:8081/'
