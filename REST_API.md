# REST API: персональна стрічка та панель адміністратора

Усі маршрути нижче потребують `Authorization: Bearer <access-token>`. Роль `USER` або `ADMIN` має доступ до `/api/feed/**`; маршрути `/api/admin/**` уже захищені правилом `hasRole("ADMIN")` у `SecurityConfig`.

## Персоналізована стрічка (`/api/feed`)

| Метод і шлях | Призначення |
|---|---|
| `GET /api/feed` | Пагінована стрічка активних підписок |
| `GET /api/feed/{articleId}` | Повний текст, медіа, оригінал і джерела-дублікати; фіксує подію читання |
| `POST /api/feed/{articleId}/save` | Додати статтю до «Вибраного» (ідемпотентно) |
| `DELETE /api/feed/{articleId}/save` | Видалити статтю з «Вибраного» |
| `GET /api/feed/saved` | Пагінований архів збережених статей |
| `GET /api/feed/stats` | Щоденна статистика переглядів і надходжень за останні 7 днів (UTC) |

Параметри `GET /api/feed`:

- `category` — категорія підписки користувача;
- `hoursAgo` — вік новин у годинах, типовий `168` (7 днів), допустимо `1..8760`;
- `search` — регістронезалежний пошук усіх введених слів у тексті новини або назві джерела;
- `showDuplicates` — типовий `false`; у цьому режимі повертається головний матеріал кластера з `hiddenDuplicateCount`;
- `page` — номер сторінки від нуля, типовий `0`;
- `size` — розмір сторінки `1..100`, типовий `20`.

Приклад:

```http
GET /api/feed?category=Політика&hoursAgo=168&search=парламент бюджет&showDuplicates=false&page=0&size=20
```

Сортування виконується за `RankingService.calculateScore()` відносно одного моменту часу для всіх результатів. Тому порядок враховує фактичний вік публікації та `duplicateCount`, а не лише значення кешованого `relevanceScore`. Збережені [налаштування стрічки](#налаштування-стрічки-apiusersmepreferences) застосовуються до кожного запиту динамічно — перезапуск чи перерахунок не потрібні.

Подія читання створюється під час успішного `GET /api/feed/{articleId}`. `GET /api/feed/stats` рахує ці події для поточного користувача; показник надходжень обмежено джерелами його активних підписок і полем `parsedAt`.

## Налаштування стрічки (`/api/users/me/preferences`)

Доступні ролям `USER` та `ADMIN` (правило `anyRequest().authenticated()`).

| Метод і шлях | Призначення |
|---|---|
| `GET /api/users/me/preferences` | Поточні значення (збережені або типові), пріоритети підписок і `defaults` для кнопки «Скинути» |
| `PUT /api/users/me/preferences` | Зберегти налаштування (повна заміна полів); діє з наступного `GET /api/feed` |
| `DELETE /api/users/me/preferences` | Скинути до типових значень, пріоритети всіх підписок повертаються до `1.0` |

Усі три маршрути повертають один і той самий об'єкт:

```json
{
  "gravity": 1.5, "clusterWeight": 0.35, "sourceDiversity": 0.0, "keywordBoost": 1.5,
  "useCustomSimilarity": false, "similarityThreshold": 0.65,
  "strictLanguages": false, "preferredLanguages": ["uk"],
  "boostKeywords": ["бюджет"], "mutedKeywords": ["футбол"],
  "sourceBoosts": [ { "sourceId": 7, "boost": 1.0 } ],
  "defaults": { "gravity": 1.5, "clusterWeight": 0.35, "sourceDiversity": 0.0, "keywordBoost": 1.5,
                "useCustomSimilarity": false, "similarityThreshold": 0.65, "strictLanguages": false,
                "preferredLanguages": [], "boostKeywords": [], "mutedKeywords": [] }
}
```

| Поле | Межі | Вплив на стрічку |
|---|---|---|
| `gravity` | `0.5 … 3.0` | `G` у формулі `RankingService`: більше значення — новини швидше «старіють» |
| `clusterWeight` | `0 … 1.5` | `α`: підсилення новин, які опублікували кілька джерел; `0` вимикає |
| `sourceDiversity` | `0 … 1` | Штраф `1 + 2·d·k` за кожен уже обраний матеріал того ж джерела на сторінці; `0` вимикає |
| `keywordBoost` | `1 … 3` | Множник рейтингу новин, що містять хоча б одне слово з `boostKeywords` |
| `useCustomSimilarity`, `similarityThreshold` | `0.30 … 0.95` | Власний поріг Жаккара замість системного `app.jaccard.threshold` (див. нижче) |
| `preferredLanguages` | `uk`, `en`, `ru` (до 3) | Новини іншими мовами отримують множник `0.6` |
| `strictLanguages` | — | Із непорожнім `preferredLanguages` приховує новини іншими мовами |
| `boostKeywords`, `mutedKeywords` | до 20 слів по 40 символів | Збіг без урахування регістру в тексті або назві джерела; `mutedKeywords` приховує новину |
| `sourceBoosts[].boost` | `0.5 … 2.0` | Множник рейтингу новин підписки; зберігається в `user_subscriptions.boost` |

Типові `gravity` і `clusterWeight` беруться з `app.time-decay.*`, а `similarityThreshold` — з `app.jaccard.threshold`; поки користувач нічого не зберіг, застосовуються вони.

### `PUT /api/users/me/preferences`

Усі скалярні поля обов'язкові. Списки слів і мов нормалізуються: пробіли обрізаються, регістр знижується, порожні та повторні значення відкидаються. `sourceBoosts` необов'язковий — передані підписки отримують новий пріоритет, решта лишається без змін; невідомі `sourceId` ігноруються. Значення поза межами дають `400` із переліком полів.

```json
{ "gravity": 2.0, "clusterWeight": 0.5, "sourceDiversity": 0.4, "keywordBoost": 2.0,
  "useCustomSimilarity": true, "similarityThreshold": 0.8,
  "strictLanguages": false, "preferredLanguages": ["uk", "en"],
  "boostKeywords": ["бюджет", "енергетика"], "mutedKeywords": ["гороскоп"],
  "sourceBoosts": [ { "sourceId": 7, "boost": 1.5 } ] }
```

### Як налаштування застосовує `NewsFeedService`

1. Кандидати вибираються з підписок і періоду, як і раніше.
2. За `useCustomSimilarity` з порогом, відмінним від системного, кластери уточнюються під час запиту (`FeedPersonalizer`): вищий поріг відокремлює від головної статті несхожих учасників, нижчий зливає кластери з близькими головними статтями. Для цього в вибірку додаються й неголовні статті; об'єднання обмежене 2000 найновіших груп.
3. Приховуються новини зі `mutedKeywords` та (у суворому режимі) іншими мовами. Мова визначається евристично за алфавітом (`іїєґ` — `uk`, `ыэъё` — `ru`, латиниця — `en`); якщо визначити не вдалося, новина не відсікається.
4. `Score' = Score(G, α) · boost джерела · keywordBoost · мовний множник`.
5. Результати сортуються за `Score'`; за `sourceDiversity > 0` початок списку (до кінця запитаної сторінки) перевпорядковується жадібно, щоб джерела чергувалися.

`relevanceScore` у `GET /api/feed/{id}` та `GET /api/feed/saved` рахується з особистими `G` і `α`, але без множників джерел, слів і мов. Фоновий перерахунок кешованого `relevanceScore` у MongoDB лишається глобальним і на стрічку не впливає.

### Зміни схеми

Hibernate `ddl-auto: update` додасть колонки `user_feed_preferences.{gravity, cluster_weight, source_diversity, keyword_boost, use_custom_similarity, strict_languages}` і `user_subscriptions.boost` (усі зі значенням за замовчуванням), а також таблиці `user_feed_pref_languages`, `user_feed_pref_boost_keywords`, `user_feed_pref_muted_keywords`.

## Панель адміністратора (`/api/admin`)

| Метод і шлях | Призначення |
|---|---|
| `GET /api/admin/parsers/status` | Усі джерела, стан, накопичені помилки парсингу, останній запуск та остання помилка |
| `POST /api/admin/parsers/trigger` | Поставити збір новин у чергу для всіх джерел, що мають підписників; повертає `202 Accepted` |
| `GET /api/admin/users` | Перелік користувачів без паролів та OTP |
| `PATCH /api/admin/users/{id}/status` | Активувати, заблокувати або видалити користувача |
| `DELETE /api/admin/users/{id}` | RESTful альтернатива фізичного видалення користувача |

Тіло PATCH-запиту:

```json
{"status":"BLOCKED"}
```

Допустимі значення: `ACTIVE`, `BLOCKED`, `DELETED` (також приймається `DELETE`). При зміні статусу версія JWT збільшується, тому раніше видані токени користувача перестають проходити автентифікацію. Фізичне видалення прибирає підписки, налаштування стрічки, збережені статті та події читання.

## Дані для статистики

Додано MongoDB-колекцію `article_read_events`. Також `NewsSource.parseErrorCount` зберігає накопичену кількість невдалих спроб парсингу; лічильник збільшується при помилці й не скидається після наступного успішного запуску. Для наявної PostgreSQL-таблиці Hibernate `ddl-auto: update` додасть колонку з default `0`.

## Джерела користувача (`/api/sources`)

| Метод і шлях | Призначення |
|---|---|
| `GET /api/sources` | Підписки поточного користувача |
| `POST /api/sources` | Підписатися на джерело за URL |
| `PATCH /api/sources/{id}/toggle` | Приховати / повернути джерело у стрічці |
| `PUT /api/sources/{id}` | Змінити назву, іконку та категорію |
| `DELETE /api/sources/{id}` | Відписатися (або, для адміністратора, видалити джерело) — `204 No Content` |

`id` — ідентифікатор джерела. Усі відповіді мають вигляд `SourceView`:

```json
{ "id": 7, "url": "https://t.me/s/example", "title": "Моя назва", "originalTitle": "Example channel",
  "customName": "Моя назва", "iconUrl": "data:image/webp;base64,…", "hasCustomIcon": true,
  "platform": "telegram", "category": "Технології", "status": "ACTIVE", "isMuted": false }
```

`title` — назва для показу (особиста або глобальна), `originalTitle` — глобальна, `iconUrl` — ефективна іконка (особиста, інакше глобальна, інакше `null` — клієнт показує favicon або літеру).

### `PUT /api/sources/{id}`

```json
{ "name": "Моя назва", "iconUrl": "https://example.com/logo.png", "category": "Технології" }
```

Це повна заміна персоналізованих полів: порожні `name` та `iconUrl` скидають перевизначення до значень джерела, порожня `category` прибирає категорію. `iconUrl` — `http(s)`-посилання (до 2048 символів) або растровий data-URL `data:image/(png|jpeg|webp|gif);base64,…` (до 100 КБ після декодування; SVG і інші схеми відхиляються з `400`). Завантаження файлу виконує клієнт: зображення зменшується до 128×128 і надсилається як data-URL, тому окреме файлове сховище не потрібне.

За замовчуванням (`scope=user`) змінюється лише підписка користувача — глобальне джерело та інші користувачі не зачіпаються. Адміністратор може передати `?scope=global`, щоб змінити назву й іконку самого джерела для всіх (назва також оновлюється в уже зібраних новинах); категорія лишається особистою. Для не-адміністратора `scope=global` повертає `403`.

### `DELETE /api/sources/{id}`

- `scope=user` (типово): видаляє лише підписку поточного користувача; джерело й підписки інших лишаються.
- `scope=global` (лише `ADMIN`): видаляє джерело, усі підписки на нього та зібрані новини, окрім збережених у «Вибране». Кластери, що втратили головну статтю, отримують нову.

Нема підписки / джерела — `404`; невідомий `scope` — `400`.

### Стрічка

`sourceTitle` у `/api/feed`, `/api/feed/{id}` (включно з джерелами-дублікатами) та `/api/feed/saved` повертає особисту назву джерела, якщо користувач її задав.

### Зміни схеми

Hibernate `ddl-auto: update` додасть колонки: `news_sources.icon_url`, `user_subscriptions.custom_name`, `user_subscriptions.icon_url`.
