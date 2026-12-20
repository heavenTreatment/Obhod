# Аудит безопасности и надёжности проекта Obhod

Дата: 2026-12-20

Код в рамках аудита не изменялся.

## Область проверки

Проверены:

- Android-приложение на Kotlin/Java: VPN-сервис, движок ByeDPI, обновления, root-режим, настройки, диагностика, сетевые резолверы, UI-потоки и уведомления.
- Нативный код: JNI-обёртки `byedpi_jni.c`, `telegram_proxy_jni.c`, `tun2socks_bridge.cpp`.
- Rust-крейты `native/tgwsproxy` и `native/probe`.
- Конфигурация сборки: `app/build.gradle.kts`, `core/CMakeLists.txt`, Gradle wrapper, `.gitignore`.
- CI/CD: `.github/workflows/android.yml`, `.github/workflows/notify.yml`.
- Манифест, backup-правила, ProGuard, список отслеживаемых файлов.
- Юнит-тесты в `app/src/test`.

Исключены из детального ревью: `build/`, `third_party/`, `other_sources/`.

## Сводка

| № | Серьёзность | Область | Кратко |
|---|---|---|---|
| 1 | Критическая | Rust TLS | Отключена проверка TLS-сертификатов |
| 2 | Критическая | Rust WebSocket | По умолчанию используется plaintext HTTP/порт 80 |
| 3 | Высокая | Android + native | Блокирующая остановка native на главном потоке, ANR/зависание |
| 4 | Высокая | Android | Гонки жизненного цикла `ObhodVpnService` |
| 5 | Высокая | Android + JNI | Несогласованный старт/стоп `ByeDpiEngineService` |
| 6 | Высокая | Rust FakeTLS | Повреждение потока при частичной записи TLS-записи |
| 7 | Средняя | Rust `cfproxy` | Неограниченное чтение ответа и кэша |
| 8 | Средняя | Rust FFI | Слабая валидация, блокирующий `StopProxy`, утечки строк |
| 9 | Средняя | Root | Инъекция через путь `ksud` |
| 10 | Средняя | Root | Автоустановка стороннего root-модуля |
| 11 | Средняя | CI/CD | Изменяемые теги actions, сторонний OIDC-webhook, отсутствие pinning |
| 12 | Средняя | Репозиторий | В git закоммичены артефакты `native/probe/target` |
| 13 | Низкая | Сборка | Не заданы явные hardening-флаги native |
| 14 | Низкая | Тесты | Опасные участки почти не покрыты тестами |
| 15 | Низкая | Хранение | Секрет MTProxy хранится в обычных SharedPreferences |

---

## Критические

### 1. Отключена проверка TLS-сертификатов для WebSocket-соединений

**Файлы:**

- `native/tgwsproxy/src/ws.rs:32-77`
- `native/tgwsproxy/src/ws.rs:82-91`
- `native/tgwsproxy/src/ws.rs:773-785`

**Описание:**

`NoVerify` реализует `ServerCertVerifier` и возвращает `Ok(ServerCertVerified::assertion())` для любого сертификата, а также `Ok` для проверки подписи TLS 1.2/TLS 1.3. Этот верификатор устанавливается через `.dangerous().with_custom_certificate_verifier(...)`. Тот же конфиг используется для `TLS_CONFIG_FRONTING`.

**Последствия:**

Активный MITM-атакующий в Wi-Fi или мобильной сети может подменить сертификат Telegram/Cloudflare-хоста. TLS-аутентификация сервера отсутствует, соединения уязвимы для перехвата и модификации трафика.

**Рекомендация:**

- Убрать `NoVerify` и `.dangerous()` из production-кода.
- Использовать `WebPkiServerVerifier` с корневым хранилищем (`webpki-roots` или `rustls-native-certs`).
- Проверять соответствие SNI/server name.
- Добавить тест, подтверждающий отклонение самоподписанного сертификата.

---

### 2. WebSocket по умолчанию работает без TLS, через порт 80

**Файлы:**

- `native/tgwsproxy/src/config.rs:60`
- `native/tgwsproxy/src/ws.rs:731-768`
- `native/tgwsproxy/src/proxy.rs:602-612`
- `native/tgwsproxy/src/proxy.rs:1245-1249`
- `native/tgwsproxy/src/cfproxy.rs:556-586`
- `core/src/jni/telegram_proxy_jni.c:27-35`

**Описание:**

`DISABLE_SECURE` инициализируется значением `true`. Из-за этого:

- `ws_connect_once` выбирает `secure = false` и подключается к порту 80;
- `proxy.rs` выбирает plaintext-порт и для CF Worker, и для fallback;
- `cf_connect_domain` также использует `ws_connect_once` и уходит в plaintext.

JNI-обёртка загружает только `StartProxy`, `StopProxy`, `SetPoolSize`, `SetCfProxyCacheDir`. Функция `SetDisableSecure` из `native/tgwsproxy/src/lib.rs:239` нигде не вызывается, поэтому приложение не переключает прокси в защищённый режим.

**Последствия:**

Трафик к Telegram/Cloudflare Worker передаётся открытым текстом. Возможны перехват, инъекция и подмена ответов. В сочетании с отсутствием проверки сертификатов (пункт 1) это особенно опасно.

**Рекомендация:**

- Сделать безопасный режим значением по умолчанию (`DISABLE_SECURE = false`) или удалить небезопасный режим из production-сборки.
- Явно включать secure-режим при старте из JNI/приложения.
- Добавить тест, что по умолчанию используется TLS и порт 443.

---

## Высокие

### 3. Блокирующая остановка native-компонентов на главном потоке ведёт к ANR

**Файлы:**

- `app/src/main/java/com/heaventreat/obhod/vpn/service/ObhodVpnService.kt:752-759`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ObhodVpnService.kt:457-489`
- `native/tgwsproxy/src/lib.rs:144-166`
- `core/src/jni/tun2socks_bridge.cpp:124-142`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ByeDpiEngineService.kt:183-194`
- `core/src/jni/byedpi_jni.c:226-249`

**Описание:**

`ObhodVpnService.onDestroy()` синхронно вызывает `shutdown()`, который через `releaseNativeAndVpn()` останавливает native-компоненты:

- `StopProxy` в `tgwsproxy` выполняет `rt.block_on` с ожиданием до 2 секунд и `close_all()` под глобальной блокировкой.
- `NativeBridge.stopTunnel()` вызывает `join()` без таймаута. Если native-поток не завершился после `hev_socks5_tunnel_quit()`, вызов может зависнуть навсегда.
- `ByeDpiEngineService.onDestroy()` вызывает `stopProxy()` из JNI, который до 2000 раз ждёт по 5 мс, то есть до 10 секунд.

**Последствия:**

ANR при остановке VPN или выгрузке сервиса, зависание интерфейса, невозможность корректно завершить сервис.

**Рекомендация:**

- Не выполнять блокирующую остановку native-кода на главном потоке.
- Перенести cleanup в отдельный executor/рабочий поток с ограниченным временем ожидания.
- В native-коде сделать остановку неблокирующей либо добавить таймаут и безопасное принудительное завершение без бесконечного `join()`.

---

### 4. Гонки состояния жизненного цикла в `ObhodVpnService`

**Файлы:**

- `app/src/main/java/com/heaventreat/obhod/vpn/service/ObhodVpnService.kt:113-121`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ObhodVpnService.kt:185-203`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ObhodVpnService.kt:457-489`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ObhodVpnService.kt:491-580`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ObhodVpnService.kt:645-713`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ObhodVpnService.kt:752-771`

**Описание:**

Состояние сервиса изменяется из нескольких потоков без единой синхронизации:

- `ACTION_STOP` сразу выставляет `starting = false` до выполнения queued `shutdown()`. Новый `onStartCommand` может увидеть `starting == false`, снова сбросить `stopRequested = false` и поставить второй запуск в очередь.
- `shutdown()` и `releaseNativeAndVpn()` меняют поля без блокировки.
- Watchdog-поток параллельно вызывает `checkEngineHealth()` и `restartEngine()`, изменяя `byedpiStarted`, счётчики перезапусков и запуская/останавливая native-сервисы.
- Сетевой refresh на `vpnExecutor` одновременно делает `releaseNativeAndVpn()` и `startVpn()`.
- `onDestroy()` и `onRevoke()` могут пересекаться с выполняющимся запуском или перезапуском.

**Последствия:**

Двойной запуск, закрытие VPN-интерфейса во время старта, утечка запущенных native-сервисов, падения и неконсистентное состояние UI/уведомлений.

**Рекомендация:**

- Свести все переходы состояния к одной очереди/машине состояний либо к единой синхронизации.
- Сделать `shutdown()` идемпотентным.
- Ввести generation-токен для отмены устаревших операций.
- Watchdog должен отправлять проверки и перезапуски в тот же lifecycle-executor, а не менять состояние самостоятельно.

---

### 5. Состояние и остановка `ByeDpiEngineService`/JNI не согласованы

**Файлы:**

- `core/src/jni/byedpi_jni.c:197-218`
- `core/src/jni/byedpi_jni.c:226-249`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ByeDpiEngineService.kt:67-80`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ByeDpiEngineService.kt:129-162`
- `app/src/main/java/com/heaventreat/obhod/vpn/service/ByeDpiEngineService.kt:183-194`

**Описание:**

- В JNI `proxy_running = 1` выставляется до входа в `main()`. При выставленном `stop_requested` `startProxy` очищает его и возвращает ошибку, что может «съедать» запрос остановки и ломать следующий запуск.
- `stopProxy` не возвращает результат. После 10 секунд ожидания она просто выходит: если движок не успел открыть `server_fd` или завис, он остаётся работать, а `proxy_running` остаётся `1`.
- В `ByeDpiEngineService` при живом старом worker дольше 100 мс новый `startEngine` молча выходит, и запрос на запуск теряется.
- После таймаутов `stopEngine` всё равно ставит `worker = null`, хотя поток может быть жив. Старый native-процесс остаётся работать с прежними аргументами.
- `onDestroy()` вызывает блокирующий `stopProxy()` на главном потоке, не дожидаясь worker, и сразу вызывает `control.shutdownNow()`.

**Последствия:**

«Сиротский» DPI-движок, отказ последующих запусков, ANR, работа со старой стратегией после перезапуска.

**Рекомендация:**

- Сделать `stopProxy` возвращающей статус; использовать condition variable или атомарный флаг завершения вместо polling.
- Не обнулять `worker`, пока поток действительно не завершён.
- Не блокировать главный поток.
- При занятом worker возвращать явную ошибку или ставить запуск в очередь, а не терять его.

---

### 6. Повреждение потока FakeTLS при частичной записи

**Файл:**

- `native/tgwsproxy/src/faketls.rs:292-306`

**Описание:**

`TlsRecordWriter::poll_write` оборачивает весь `buf` в TLS-запись и возвращает в `AsyncWrite` значение `n` от записи обёрнутого буфера, а не число реально принятых байт исходного `buf`. Если `TcpStream::poll_write` записал только часть обёрнутой записи (backpressure/частичная отправка), `AsyncWrite` считает, что часть plaintext уже отправлена. Следующий вызов повторно оборачивает оставшийся `buf`, что приводит к дублированию/потере байт и рассинхронизации FakeTLS-потока.

**Последствия:**

Повреждение данных и обрыв соединений при частичных записях TCP, особенно под нагрузкой.

**Рекомендация:**

- Хранить внутри `TlsRecordWriter` буфер незавершённой записи и отдавать наружу только те байты `buf`, которые полностью упакованы и записаны.
- Писать одну запись целиком через внутреннее состояние с корректным отображением прогресса.
- Добавить unit-тест с mock `AsyncWrite`, возвращающим частичные записи.

---

## Средние

### 7. Неограниченное чтение ответов и кэша в `cfproxy`

**Файлы:**

- `native/tgwsproxy/src/cfproxy.rs:215-221`
- `native/tgwsproxy/src/cfproxy.rs:353-359`

**Описание:**

- `try_refresh_cfproxy_domains` использует `resp.text().await` без ограничения размера тела; `reqwest` по умолчанию следует редиректам.
- `load_cfproxy_domains_from_cache` читает локальный кэш через `std::fs::read_to_string` без проверки размера.

**Последствия:**

Повреждённый, подменённый или скомпрометированный upstream/кэш может вызвать неконтролируемый рост памяти и OOM.

**Рекомендация:**

- Ограничить размер тела ответа (например, 256 КиБ–1 МиБ) потоковым чтением с лимитом.
- Проверять `Content-Length`, ограничить число строк и длину домена.
- Для кэша проверять размер файла через `metadata()` до чтения и валидировать строки.
- Отключить или валидировать редиректы.

---

### 8. Слабые проверки и блокировки в FFI `tgwsproxy`

**Файлы:**

- `native/tgwsproxy/src/lib.rs:57-82`
- `native/tgwsproxy/src/lib.rs:144-166`
- `native/tgwsproxy/src/lib.rs:265-300`

**Описание:**

- `port as u16` выполняется без проверки диапазона.
- Некорректный `secret_str` молча игнорируется: остаётся предыдущий глобальный `PROXY_SECRET`, а `StartProxy` возвращает успех.
- `StopProxy` удерживает глобальный `Mutex<Option<ProxyState>>` на время `rt.block_on` с ожиданием до 2 секунд и `close_all()`.
- `GetStats` и `GetSecretWithPrefix` возвращают сырые C-строки, выделенные через `CString::into_raw`, но вызовов `FreeString` в проекте нет.

**Последствия:**

Некорректный порт/секрет может привести к запуску на неожиданном порту или с чужим секретом. Долгая остановка блокирует другие FFI-вызовы. При использовании `GetStats`/`GetSecretWithPrefix` возникают утечки памяти.

**Рекомендация:**

- Валидировать `1 <= port <= 65535` и формат секрета с явным кодом ошибки.
- Освобождать глобальную блокировку до ожидания остановки.
- Документировать и гарантировать освобождение строк либо перейти на API с буфером вызывающего.
- Добавить FFI-тесты на невалидные входы и повторный старт/стоп.

---

### 9. Инъекция через путь `ksud` при root-выполнении

**Файлы:**

- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:406-414`
- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:82`
- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:111`
- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:146`
- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:169`
- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:398`
- `app/src/main/java/com/heaventreat/obhod/root/RootShell.kt:26-35`

**Описание:**

`findKsud()` берёт первую строку от root-команды, которая начинается с `/` и не содержит пробел. Путь с одинарной кавычкой или shell-метасимволами проходит проверку. Затем этот путь подставляется в shell-команды как `'$ksud' ...`, а `RootShell.run` передаёт всю строку в `su -c`.

**Последствия:**

Если в root `PATH` или файловой системе окажется подменённый `ksud` либо путь с `'`, команда выйдет из кавычек и выполнится с root-правами.

**Рекомендация:**

- Принимать только известные абсолютные пути (`/data/adb/ksud`, `/data/adb/ksu/bin/ksud`, `/system/bin/ksud`) после проверки `File.isFile && File.canExecute()`.
- Отклонять shell-метасимволы.
- Добавить shell-экранирование `'` → `'\''` для всех подставляемых путей и параметров.

---

### 10. Автоматическая установка root-модуля из стороннего репозитория

**Файлы:**

- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:158-178`
- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:341-377`
- `app/src/main/java/com/heaventreat/obhod/root/NzapretManager.kt:279-284`

**Описание:**

ZIP скачивается из GitHub-релиза `nikitos4683/nzapret` и передаётся в `ksud module install`. Проверяются только:

- `module.prop` с `id=nzapret`;
- наличие `service.sh`;
- ELF-магия;
- архитектура `system/bin/nzapret`.

SHA-256 берётся из поля `digest` того же GitHub API-ответа и не является независимо закреплённым значением.

**Последствия:**

Компрометация стороннего репозитория/релиза или его владельца позволяет автоматически установить произвольный код как root-модуль. Проверка ELF не проверяет содержимое и подпись.

**Рекомендация:**

- Закрепить допустимые версии/хеши/подпись (minisign/GPG или доверенный SHA-256 в коде приложения).
- Проверять подпись самого модуля.
- Запрашивать явное подтверждение пользователя с показом источника и хеша.
- Не устанавливать модуль автоматически при каждом сетевом переключении.

---

### 11. Риски supply-chain в CI и репозитории

**Файлы:**

- `.github/workflows/android.yml:15-17`
- `.github/workflows/android.yml:20-24`
- `.github/workflows/android.yml:29-31`
- `.github/workflows/android.yml:34-40`
- `.github/workflows/notify.yml:20-21`
- `.github/workflows/notify.yml:108-120`
- `.github/workflows/notify.yml:168-172`
- `app/build.gradle.kts:120-124`
- `gradle/wrapper/gradle-wrapper.properties`

**Описание:**

- Github Actions закреплены изменяемыми тегами (`actions/checkout@v4`, `actions/setup-java@v4`, `dtolnay/rust-toolchain@stable`, `actions/cache@v4`), явного блока `permissions:` нет.
- `notify.yml` отправляет историю push и метаданные репозитория на сторонний `https://notifier.jaxbastard.space/webhook` с OIDC-токеном. При ошибке в лог печатаются декодированные claims OIDC.
- В `app/build.gradle.kts` включение unit-тестов сделано через reflection по имени `setUnitTestEnabled` — хрупко к обновлениям AGP.
- В `gradle-wrapper.properties` не задан `distributionSha256Sum` для Gradle 9.9.1.

**Рекомендация:**

- Закрепить GitHub Actions по полному SHA.
- Добавить минимальные `permissions`: `contents: read` для сборки; для notify оставить только `id-token: write` и `contents: none`.
- Зафиксировать версию Rust toolchain.
- Убрать или ограничить сторонний webhook и не логировать OIDC claims.
- Добавить `distributionSha256Sum`.
- Заменить reflection на штатный DSL AGP.

---

### 12. В репозиторий закоммичены артефакты сборки `native/probe/target`

**Файлы:**

- `native/probe/target/`
- `.gitignore:15`

**Описание:**

`git ls-files native/probe/target` показывает 301 файл (~389 МБ). `.gitignore` игнорирует только `native/tgwsproxy/target/`, но не `native/probe/target/`.

**Последствия:**

Раздувание репозитория, наличие устаревших или подменённых бинарных артефактов в исходниках, риск случайного использования закоммиченных сборок.

**Рекомендация:**

- Выполнить `git rm -r --cached native/probe/target`.
- Добавить в `.gitignore` `native/*/target/` или `**/target/`.
- Пересобирать `probe` в CI и проверять чистоту рабочего дерева.

---

## Низкие и защитные улучшения

### 13. Явное усиление native-сборки

**Файлы:**

- `core/CMakeLists.txt:98-100`
- `core/CMakeLists.txt:50`
- `core/CMakeLists.txt:58`

**Описание:**

Для `byedpi` заданы только `-O2` и предупреждения. Нет явных `-fstack-protector-strong`, `-D_FORTIFY_SOURCE=2`, `-Wl,-z,relro,-z,now`, `-Wl,-z,noexecstack`. `CFLAGS` для `hev-socks5-tunnel` также не содержат hardening-флагов.

**Рекомендация:**

Добавить перечисленные флаги в `CMAKE_C_FLAGS`/`CMAKE_CXX_FLAGS` и `target_link_options`, проверить итоговые `.so` через `checksec`.

---

### 14. Недостаточное тестовое покрытие опасных участков

**Файлы:**

- `app/src/test/`

**Описание:**

Текущие тесты покрывают в основном чистые функции:

- `ConnectivitySelfTestTest`
- `DiagnosticReportTest`
- `DnsOverHttpsResolverTest`
- `ByeByeDpiProgressTest`
- `StrategyProfilesTest`
- `ReleaseVersionTest`
- `GitHubUpdateRepositoryTest`

Нет тестов на:

- жизненный цикл и конкурентность `ObhodVpnService` и `ByeDpiEngineService`;
- JNI `startProxy`/`stopProxy` и таймауты;
- Rust TLS-конфигурацию, secure-режим по умолчанию, частичные записи FakeTLS, лимиты `cfproxy`;
- `UpdateInstallFlow` (проверка APK, статусы installer, mutable PendingIntent);
- `NzapretManager` (редиректы, SHA-256, валидация ZIP/ELF, экранирование `ksud`).

**Рекомендация:**

Добавить unit-тесты с mock-объектами для lifecycle/executor, Rust-тесты с mock `AsyncWrite`/TLS и интеграционные тесты для update/root-валидации.

---

### 15. Секрет MTProxy хранится в обычных SharedPreferences

**Файл:**

- `app/src/main/java/com/heaventreat/obhod/proxy/TelegramProxyConfig.java:18-39`

**Описание:**

Секрет генерируется и хранится открытым текстом в `telegram_mtproxy.xml`. Файл исключён из backup (`backup_rules.xml`, `data_extraction_rules.xml`), но доступен при root/извлечении данных.

**Рекомендация:**

По возможности оборачивать секрет через Android Keystore/EncryptedSharedPreferences, минимизировать его вывод в `tg://`-ссылку и не логировать.

---

## Проверено, замечаний нет

- Экспортируемые компоненты манифеста закрыты permissions/`exported=false`.
- `ObhodTileService` защищён `BIND_QUICK_SETTINGS_TILE`.
- Чувствительные SharedPreferences (`telegram_mtproxy.xml`, `obhod.xml`, `obhod_updates.xml`) исключены из backup.
- Явных закоммиченных секретов в репозитории не найдено.
- В `native/probe` не обнаружено явных проблем памяти/panic на внешнем вводе; параметры workers/requests/timeouts ограничиваются, JNI-вызов защищён `catch_unwind`.
