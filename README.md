# pfsense-client

Android-клиент для pfSense поверх пакета [pfREST](https://pfrest.org/) (`pfSense-pkg-RESTAPI`).

Версия 0.1 только читает данные: клиент отправляет исключительно запросы GET.

## Что есть

- Обзор: нагрузка, память, диск, температура, шлюзы, остановленные службы.
- Сеть: интерфейсы и аренды DHCP.
- VPN: OpenVPN, IPsec, WireGuard.
- Файрвол: правила, алиасы, последние 200 записей журнала.
- Службы.

## Настройка pfSense

1. Установите pfREST. Поля API сверены со спецификацией версии 2.11.2.
2. Создайте отдельного пользователя и дайте ему только эти привилегии:

   ```
   api-v2-system-version-get
   api-v2-status-system-get
   api-v2-status-interfaces-get
   api-v2-status-gateways-get
   api-v2-status-services-get
   api-v2-status-dhcp-server-leases-get
   api-v2-status-openvpn-servers-get
   api-v2-status-openvpn-clients-get
   api-v2-status-ipsec-sas-get
   api-v2-status-wireguard-tunnels-get
   api-v2-firewall-rules-get
   api-v2-firewall-aliases-get
   api-v2-status-logs-firewall-get
   ```

   Лишние можно не выдавать: соответствующий раздел покажет, какой привилегии не хватает.
   Для WireGuard нужен пакет `pfSense-pkg-WireGuard`.
3. В System → REST API → Settings добавьте способ аутентификации API Key, не убирая уже включённые.
4. Ключ всегда принадлежит тому, кто его создал. Чтобы не выдавать новому пользователю доступ к веб-интерфейсу, временно добавьте
   ему привилегию `api-v2-auth-key-post` и создайте ключ запросом (curl спросит пароль этого пользователя):

   ```sh
   curl -u ИМЯ_ПОЛЬЗОВАТЕЛЯ -X POST -H "Content-Type: application/json" \
     -d '{"descr":"Android"}' https://pfsense.example.com/api/v2/auth/key
   ```

   Ключ придёт в поле `data.key` и больше нигде не покажется. После этого уберите `api-v2-auth-key-post`.

Нужен HTTPS с сертификатом, которому доверяет Android (например, Let's Encrypt).
Не открывайте API в интернет, подключайтесь из локальной сети или через VPN.

## Безопасность

- Ключ API зашифрован AES-GCM, ключ шифрования хранится в Android Keystore. Вход по биометрии включается при подключении.
- Биометрия запрашивается при подключении. После него приложение остаётся открытым, пока жив процесс или пока вы не отключитесь.
- После ответа 401 запросы прекращаются, чтобы Login Protection не заблокировал телефон.
- Редиректы отключены, чтобы ключ не ушёл на другой адрес.
- Резервное копирование данных приложения отключено.

## Сборка

Нужны JDK 17 и Android SDK 37.1.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Release подписывается, если есть `~/android/keys/pfsense-keystore.properties` с полями `storeFile`,
`storePassword`, `keyAlias`, `keyPassword`. Другой путь задаёт `PFSENSE_KEYSTORE_PROPS`. Без файла APK будет неподписанным.

После выхода новой версии pfREST обновите контракт и запустите тесты:

```sh
tools/extract_contract.py openapi.json v2.11.2 > app/src/test/resources/pfrest-contract.json
```

## Ограничения

- pfREST находится [в режиме поддержки](https://github.com/pfrest/pfSense-pkg-RESTAPI/discussions/962). Экраны отделены от API
  интерфейсом `FirewallBackend`, чтобы позже можно было подключить другой API.
- `targetSdk` равен 36: для 37 доступ к локальной сети требует отдельного разрешения.
- Статус BGP/FRR не показывается: в pfREST нет таких методов.
