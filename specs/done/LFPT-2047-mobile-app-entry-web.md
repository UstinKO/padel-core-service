# LFPT-2047. Вход в веб-версию приложения

`MobileAppViewController` в `padel-web` направляет анонимный GET `/app` ответом 302 на `/app/`. GET `/app/` передаётся статическому `/app/index.html`. Точкой возврата из Google OAuth остаётся `/app/` с фрагментом URL. Сборку и раздачу Expo-ресурсов из `static/app/` обеспечивает bootstrap.

## Приёмка

- `MobileAppViewControllerTest` проверяет редирект, внутреннюю передачу статическому файлу и отказ анонимному клиенту в доступе к приватному API.
- `OAuth2AuthenticationSuccessHandlerTest` проверяет возврат из Google OAuth.
- Chromium открывает `/app` на запущенном Boot JAR, проходит редирект и загружает JavaScript Expo с того же локального сервера.
- Проверка Boot JAR подтверждает владельца контроллера и Java 17.

[Задача #2047](https://github.com/UstinKO/padel-core-service/issues/2047)
