# Налаштування надсилання кодів активації на email

Реєстрація вже викликає `EmailService.sendOtp(...)`. Раніше у конфігурації було
`app.mail.mock=true`, тому код лише записувався в лог контейнера. Для реального
надсилання потрібно налаштувати SMTP.

## Gmail

1. Увімкніть двоетапну перевірку Google-акаунта.
2. Створіть App Password у налаштуваннях Google Account → Security → App passwords.
3. Скопіюйте 16-символьний пароль застосунку. Не використовуйте звичайний пароль Gmail.
4. У папці `news-sm-aggregator-backend` створіть `.env` на основі `.env.example`.
5. Заповніть `MAIL_USERNAME` адресою Gmail, `MAIL_PASSWORD` паролем застосунку та задайте довгий випадковий `JWT_SECRET`.
6. Переконайтеся, що `APP_MAIL_MOCK=false`.

Не додавайте `.env` до Git і не надсилайте його разом із проєктом.

## Перезапуск

З PowerShell у папці backend:

```powershell
docker compose down
docker compose up -d --build
docker compose logs -f app
```

Під час реєстрації OTP має надійти на вказану адресу. Якщо SMTP налаштований неправильно,
помилку надсилання буде видно в логах `app`; перевірте SMTP host/port, адресу та App Password.

Для тимчасового локального тестування без SMTP можна встановити `APP_MAIL_MOCK=true`,
але тоді код активації буде лише в логах, а не в поштовій скриньці.
