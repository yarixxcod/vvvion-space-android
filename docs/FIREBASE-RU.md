# Push-уведомления (FCM): что нужно для включения

Сейчас в сборках **нет** `google-services.json`, поэтому FCM не компилируется (`PushServiceStub`), а всё остальное работает: сборка зелёная, локальные уведомления через мост и каналы уведомлений остаются. Конфигурация Firebase здесь **не придумывалась**.

## Что понадобится от владельца
1. Проект Firebase с Android-приложением `space.vvvion.app` (SHA-1/SHA-256 релизного ключа можно добавить в настройках приложения).
2. Файл `google-services.json` этого приложения (Firebase Console → Project settings → Your apps).
3. На сервере сайта — серверный доступ к FCM HTTP v1 (service account, роль «Firebase Cloud Messaging API Admin» или `cloudmessaging.messages.create`) и отправка push с полями данных: `title`, `body`, `url` (`https://vvvion.space/...`), `id`.

## Как включить в CI
В GitHub → Settings → Secrets → Actions создать секрет `VV_FIREBASE_JSON` со **всем содержимым** `google-services.json`. Workflow (`.github/workflows/android-hybrid.yml`) сам запишет файл в `android/app/` перед сборкой и удалит после. Локально: положить файл в `android/app/google-services.json` (он в `.gitignore`, в Git не попадёт).

## Что уже сделано в приложении
- токен отдаётся странице событием `vvvion-app-push-token`; страница регистрирует его в `/api/push/register`;
- повторные доставки одного и того же уведомления в течение минуты скрываются (счётчик `pushDuplicate` в диагностике);
- нажатие на уведомление открывает `url` (только доверенный домен), иначе главную;
- если системное разрешение на уведомления отклонено, в «Настройках приложения» есть переход в системные настройки и каналов.


Календарь использует отдельный канал `calendar` («Календарь»): напоминания о событиях; нажатие открывает `/?place=services&svc=calendar&event=<id>`. Без конфигурации FCM работают локальные уведомления через JS-мост.
