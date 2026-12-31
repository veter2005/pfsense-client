# pfsense-client

Android-клиент для pfSense поверх пакета [pfREST](https://pfrest.org/) (`pfSense-pkg-RESTAPI`).

Клиент читает состояние pfSense. С версии 0.2 он умеет ещё шесть действий, если добавить отдельный ключ для них.
Без этого ключа приложение работает только на чтение и отправляет исключительно запросы GET.

## Что есть

- Обзор: нагрузка, память, диск, температура, шлюзы, остановленные службы.
- Сеть: интерфейсы и аренды DHCP.
- VPN: OpenVPN, IPsec, WireGuard.
- Файрвол: правила, алиасы, последние 200 записей журнала.
- Службы.

## Действия (0.2)

1. Включить или выключить правило файрвола.
2. Добавить адрес в алиас или убрать его (типы host, network, port).
3. Перезапустить службу.
4. Отключить клиента OpenVPN-сервера.
5. Отправить Wake-on-LAN устройству из аренд DHCP или по введённому MAC.
6. Включить или выключить интерфейс.

Как устроена защита:

- Каждое действие подтверждается в диалоге и строгой биометрией. Одно касание открывает ключ ровно на одно действие.
- Перед записью приложение заново читает объект и сверяет его: правило по tracker, алиас по имени и списку адресов,
  интерфейс по имени и устройству. Если что-то изменилось, действие отменяется.
- Если на pfSense уже есть неприменённые изменения файрвола или интерфейсов, действие отменяется: запрос apply применил
  бы и их.
- После записи приложение применяет изменение, ждёт, пока pfSense подтвердит применение, и читает объект ещё раз.
- Приложение определяет интерфейс, через адрес которого оно подключено к pfSense. Этот интерфейс выключить нельзя.
  Если его не удалось определить однозначно, нельзя выключить ни один интерфейс.
- WAN и LAN защищены по умолчанию. Снять защиту можно в настройках действий (значок шестерёнки).
- Перед выключением интерфейса приложение показывает шлюзы, правила и аренды DHCP на нём. Для шлюзов ключу чтения
  нужна привилегия `api-v2-routing-gateways-get`.
- Перед изменением правила, которое может отрезать доступ к pfSense, появляется предупреждение.
- Клиент ключа действий пропускает только запросы из списка ниже. Повтор запроса после обрыва связи выключен.

### Пользователь для действий

Создайте второго пользователя, не того, чей ключ для чтения, и выдайте ему только эти привилегии:

<!-- action-privileges -->
```
api-v2-firewall-rules-get
api-v2-firewall-rule-get
api-v2-firewall-rule-patch
api-v2-firewall-aliases-get
api-v2-firewall-alias-get
api-v2-firewall-alias-patch
api-v2-firewall-apply-get
api-v2-firewall-apply-post
api-v2-status-services-get
api-v2-status-service-post
api-v2-status-openvpn-servers-get
api-v2-status-openvpn-server-connection-delete
api-v2-services-wake-on-lan-send-post
api-v2-interfaces-get
api-v2-interface-get
api-v2-interface-patch
api-v2-interface-apply-get
api-v2-interface-apply-post
```

Ключ создаётся так же, как ключ для чтения (шаг 4 ниже). В приложении откройте шестерёнку → «Ключ для действий».
Приложение проверит ключ запросом без изменений и сохранит его под биометрией.

Важно: права pfREST не ограничивают поля. `api-v2-firewall-rule-patch` позволяет менять в правиле что угодно,
`api-v2-interface-patch` — адреса и назначение интерфейса. Приложение отправляет только поле `disabled` или `enable`,
но сам ключ может больше. Храните его только на телефоне и отзовите, если телефон потерян.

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
   api-v2-routing-gateways-get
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
  интерфейсами `FirewallBackend` и `FirewallActions`, чтобы позже можно было подключить другой API.
- `targetSdk` равен 36: для 37 доступ к локальной сети требует отдельного разрешения.
- Статус BGP/FRR не показывается: в pfREST нет таких методов.
