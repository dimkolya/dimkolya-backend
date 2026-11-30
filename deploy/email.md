# Почта для подтверждения адреса и восстановления пароля

Отправка включается параметром `ACCOUNT_MAIL_ENABLED=true`. По умолчанию он выключен. Для примера ниже сайт открывается по адресу `https://dimkolya.ru`, а письма приходят от `noreply@dimkolya.ru`.

## Подключить Yandex Cloud Postbox

1. Войдите в Yandex Cloud, выберите облако с активным платёжным аккаунтом и откройте каталог для проекта. [Создание платёжного аккаунта](https://yandex.cloud/ru/docs/billing/quickstart/)
2. В этом каталоге откройте **Cloud Postbox → Создать адрес**, укажите `dimkolya.ru` и выберите простую настройку DKIM. Откройте созданный адрес. В настройках подписи появятся две записи `CNAME`, которыми вы подтвердите владение доменом. [Быстрый старт Postbox](https://yandex.cloud/ru/docs/postbox/quickstart)
3. Домен обслуживают `ns1.reg.ru` и `ns2.reg.ru`. В личном кабинете Рег.ру откройте `dimkolya.ru` → **DNS-серверы и управление зоной → Изменить → Добавить запись**. Добавьте обе записи типа `CNAME`. В поле **Subdomain** вставьте имя из Postbox без окончания `.dimkolya.ru`, в **Canonical name** — полное целевое имя из той же строки Postbox. Дождитесь статуса `Success` у адреса в Postbox. [Панель DNS Рег.ру](https://help.reg.ru/support/dns-servery-i-nastroyka-zony/nastroyka-resursnykh-zapisey-dns/nastroyka-resursnykh-zapisey-v-lichnom-kabinete) · [Проверка DKIM в Postbox](https://yandex.cloud/ru/docs/postbox/operations/check-domain)
4. Для доставки Postbox также рекомендует SPF и DMARC. Если домен отправляет письма только через Postbox, начните с TXT-записи `@` со значением `v=spf1 include:spf.postbox.yandexcloud.net ~all` и TXT-записи `_dmarc` со значением `v=DMARC1; p=none`. Если уже используется SPF, включите механизм Postbox в существующую запись. [DNS-записи Postbox](https://yandex.cloud/ru/docs/postbox/concepts/dns-records)
5. В том же каталоге создайте сервисный аккаунт для приложения, дайте ему роль `postbox.sender` и создайте для него **API-ключ** с областью `yc.postbox.send`. Сохраните идентификатор ключа и его секретную часть. Это имя пользователя и пароль для SMTP. [Авторизация и настройки SMTP](https://yandex.cloud/ru/docs/postbox/operations/send-email)

## Включить отправку на сервере

В существующем файле `/root/dimkolya/.env` задайте параметры ниже. Вместо значений в угловых скобках впишите данные ключа. Храните секретную часть в серверном файле с правами `600`.

```dotenv
ACCOUNT_MAIL_ENABLED=true
ACCOUNT_PUBLIC_BASE_URL=https://dimkolya.ru
ACCOUNT_MAIL_FROM=noreply@dimkolya.ru
SPRING_MAIL_HOST=postbox.cloud.yandex.net
SPRING_MAIL_PORT=587
SPRING_MAIL_USERNAME=<идентификатор API-ключа>
SPRING_MAIL_PASSWORD=<секретная часть API-ключа>
SMTP_AUTH=true
SMTP_STARTTLS=true
SMTP_SSL=false
```

На порту 587 приложение требует перехода на TLS через STARTTLS. Для SMTP-провайдера с TLS с начала соединения укажите `SPRING_MAIL_PORT=465`, `SMTP_STARTTLS=false` и `SMTP_SSL=true`.

Эти команды применяют параметры к текущему образу бэкенда, развёрнутому через CI. Выполните их в сеансе SSH на сервере.

```sh
set -e
cd /root/dimkolya
chmod 600 .env
docker compose config --quiet
image=$(docker inspect --format '{{.Config.Image}}' "$(docker compose ps -q backend)")
IMAGE_TAG="${image##*:}" docker compose up -d --no-deps --no-build --wait backend
```

Проверьте полный путь на своём тестовом ящике. Зарегистрируйтесь на сайте, откройте ссылку подтверждения и проверьте статус адреса в профиле. Затем выйдите, запросите восстановление пароля и войдите с новым паролем. Если письмо не пришло, проверьте папку «Спам», статус DKIM и раздел отправленных писем Postbox. [Проверка отправки](https://yandex.cloud/ru/docs/postbox/quickstart)
