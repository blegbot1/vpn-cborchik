# vpn-cborchik

КИБЕРПОРТАЛ LITE — Android VPN-клиент с четырьмя вкладками (ВПН / СЕРВЕРЫ / WARP / НАСТРОЙКИ).

**Автор: vpn-ot-cvetika**

## Что умеет

- **ВПН** — подключение к реальным серверам через встроенный движок (`libgojni.so`, `Gfvpnclient.start`), TUN → hev-socks5-tunnel → SOCKS.
- **СЕРВЕРЫ** — выбор режима (авто / быстрее / надёжно / белый список РФ) и страны, случайный сервер, мгновенный реконнект к выбранному узлу.
- **WARP** — генерация бесплатного WARP-ключа Cloudflare через API + подключение через AmneziaWG (`libam-go.so`) с перебором портов (2408 / 500 / 1701 / 4500) и проверкой handshake. Свой AWG/WireGuard конфиг тоже можно вставить.
- **НАСТРОЙКИ** — свои конфиги, подписка по URL, лог состояния.

## Сборка

```bash
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk` (только `arm64-v8a`).

## Стек

- Java 17 / Android SDK 34, minSdk 26
- `libgojni.so` — движок серверов КИБЕРПОРТАЛ БС (gomobile)
- `libam-go.so` / `libam.so` — AmneziaWG (WireGuard + обфускация)
- `libhev-socks5-tunnel.so` — TUN ↔ SOCKS5

## Лицензия

MIT, см. [LICENSE](LICENSE). Автор — **vpn-ot-cvetika**.
