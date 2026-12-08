# Общая база с Android-приложением

[Реализация веб-приложения](README.md) · [Репозиторий Android](https://github.com/AbdullaArzimurotov/Hotel-Booking-Android)

В совместном режиме Android и Spring используют одну базу `hotel_coursework` в существующем Docker PostgreSQL 18. Android-каталог, клиенты, брони и услуги находятся в `public`. Раздел **Android** в веб-панели получает именно эти записи через существующий Ktor API и выполняет операции в той же транзакционной системе, что и телефон. Дублирование мобильных броней и каталога отсутствует.

Учебный веб-процесс одной гостиницы сохраняется в схеме `web_hotel` той же базы. Он содержит пять ролей, заселение, выезд, уборку, отчетность и почтовую очередь. Его номера, учетные записи и брони относятся к собственной учебной модели. Для управления данными телефона выберите раздел **Android**. В нем доступны поиск клиентов и броней, отмена брони, изменение номера и доступности комнаты, цены и доступности услуги.

## Подготовка Docker PostgreSQL

Из корня Android-проекта запустите `python scripts/dev.py docker-server`. Команда поднимает Docker PostgreSQL на `55432`, Ktor на `8080` и настраивает USB-подключение. Если телефон переподключен, используйте `python scripts/dev.py usb`.

Из корня веб-проекта выполните разовую подготовку. `HOTEL_WEB_PASSWORD` задает пароль новой роли PostgreSQL. При повторной установке используйте тот же пароль роли, сохраненный локально.

```powershell
$env:HOTEL_WEB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Пароль роли hotel_web' -AsSecureString)).Password
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)
Get-Content database/setup_web_hotel.sql -Raw |
    docker exec --env HOTEL_WEB_PASSWORD -i hotel-coursework-postgres-1 psql -U hotel_admin -d hotel_coursework -X
$env:PGHOST = '127.0.0.1'
$env:PGPORT = '55432'
$env:PGUSER = 'hotel_web'
$env:PGPASSWORD = $env:HOTEL_WEB_PASSWORD
psql -X -d hotel_coursework -v ON_ERROR_STOP=1 -f database/01_schema.sql
psql -X -d hotel_coursework -v ON_ERROR_STOP=1 -f database/02_demo_data.sql
psql -X -d hotel_coursework -v ON_ERROR_STOP=1 -f database/06_application.sql
```

Данные в Docker сохраняются в имеющемся томе Android-проекта. Скрипт создает отдельную роль Spring и схему. Роль Spring не имеет прямого доступа к таблицам Android.

## Запуск и проверка

Запустите Spring через Maven или IntelliJ IDEA со следующими параметрами окружения.

| Переменная | Значение |
|---|---|
| `HOTEL_DB_URL` | `jdbc:postgresql://127.0.0.1:55432/hotel_coursework?currentSchema=web_hotel,public` |
| `HOTEL_DB_SCHEMA` | `web_hotel` |
| `HOTEL_DB_USER` | `hotel_web` |
| `HOTEL_DB_PASSWORD` | Локальный пароль роли PostgreSQL |
| `HOTEL_PORT` | `8081` |
| `HOTEL_MOBILE_API` | `http://127.0.0.1:8080` |

При первом запуске задайте также `HOTEL_ADMIN_EMAIL` и `HOTEL_ADMIN_PASSWORD` для администратора Spring. Откройте [веб-панель Android](http://127.0.0.1:8081/admin/mobile), войдите в веб-приложение и в разделе Android используйте учетную запись администратора Ktor. Токен Android остается в серверном сеансе Spring.

Доступность телефона зависит от запущенного Ktor и USB-туннеля, поскольку debug-версия Android обращается к `127.0.0.1:8080` на телефоне. Docker обеспечивает хранение данных. Для работы сайта отдельно запускается Spring.

## Проверка общей брони

Для учебного клиента была создана бронь через Android API. Она появилась в веб-панели по тому же номеру. После команды отмены в веб-панели Android API вернул для той же записи статус `CANCELLED`.

![Рисунок 4.7 — Бронь Android после отмены через веб-панель](screenshots/07-android-admin.png)
*Рисунок 4.7 — Бронь Android после отмены через веб-панель*
