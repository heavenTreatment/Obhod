> [!WARNING]
> **Данный репозиторий содержит версии 2.0+. \
> Если вам нужна более ранняя версия, все старые версии \
> находятся в [старом репозитории](https://github.com/skytr1x/Obhod)**

# Obhod - обход блокировок для телефона

Требования:
- Android 11+
- Для стабильной работы в фоне разрешите приложению неограниченное использование батареи;
  автозапуск и названия настроек зависят от производителя телефона. \

---

### Obhod - приложение для обхода блокировок

VPN-режим собирает встроенный исходный код SOCKS5-движка [ByeDPI](https://github.com/hufrea/byedpi) в ревизии, используемой [ByeByeDPI](https://github.com/romanvht/ByeByeDPI), и проверяет его оригинальные CLI-стратегии на HTTPS-сайтах. Нативный движок находится в `core/src/byedpi`, JNI-адаптеры - в `core/src/jni`. Поток VPN передаётся в SOCKS через [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel), который остаётся git submodule. Для Telegram используется Rust-реализация из [tg-ws-proxy-android](https://github.com/amurcanov/tg-ws-proxy-android) (архивировано).

Сторонние проекты сохраняют собственные лицензии и авторские права. Подробности и ссылки приведены выше и в разделе "Исходники" в приложении.

---

## Сборка проекта

Собрать приложение локально можно одной командой:
```bash
git clone --recurse-submodules https://github.com/heavenTreatment/Obhod
cd Obhod

# Нативная часть Телеграм-прокси собирается под все ABI приложения
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

# Linux
./gradlew :app:assembleRelease # Для сборки релиз версии. Нужна подпись.
./gradlew :app:assembleDebug # Для сборки дебаг версии. Не нужна подпись.

# Windows - PowerShell
gradlew.bat :app:assembleDebug
gradlew.bat :app:assembleRelease
```

## Установка

**После сборки**
```bash
adb install -r app/build/outputs/apk/release/app-universal-release.apk # если релиз

adb install -r app/build/outputs/apk/debug/app-universal-debug.apk # если дебаг
```

Либо же просто установить готовый .apk файл из [релизов](https://github.com/heavenTreatment/Obhod/releases/latest)

---

# Ресурсы проекта

У проекта есть только [Телеграм Канал](https://t.me/obhodDev). 

Для поддержки / баг репортов / вопросов можно писать [лично мне](https://t.me/heavenTreat). 

Вы также можете меня поддержать на [Donation Alerts](https://dalink.to/skytr1x).
