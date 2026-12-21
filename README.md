# Ustami

Бесплатный открытый тренажёр письменной части telc Deutsch B1 для iOS и Android.

- **Пробник** с заданиями на Lesen, Sprachbausteine, Hören и Schreiben, таймером и пояснением к каждому ответу. Каждый раз он собирается из заданий, которых ты ещё не видел.
- **Письма без ограничения по числу.** AI показывает ошибки с цитатами, приложение предлагает упражнение, а следующее письмо проверяет тот же навык.
- **Проверка звука перед Hören.** Записи загружаются заранее, таймер ждёт, пока ты услышишь образец.
- **Письмо от руки.** Лист можно сфотографировать и исправить распознанный текст.

Ustami — независимый проект. Он не связан с telc gGmbH и не одобрен ею. Задания написаны для проекта и не являются официальными.

Проект готовится к закрытому пилоту. Задания пока не вычитаны преподавателем, поэтому помощь преподавателей особенно нужна: [как помочь](CONTRIBUTING.md), [формат заданий](content/README.md), [архитектурные решения](docs/adr/README.md).

## Локальный запуск

Нужны JDK 21, Node.js 24 LTS и Docker Compose. Для iOS нужны Xcode и XcodeGen, для Android — SDK 36.

Записи Hören хранятся в релизах GitHub, а не в Git. Скачай их один раз из корня репозитория, без них API не запустится:

```bash
node tools/media.mjs fetch
```

В первом терминале:

```bash
docker compose up -d db
export USTAMI_OWNER_TOKEN=local-owner
export USTAMI_AGENT_TOKEN=local-agent
cd apps/api
./gradlew bootRun
```

Во втором терминале:

```bash
export USTAMI_OWNER_TOKEN=local-owner
cd apps/admin
npm ci
npm run dev
```

Админка доступна на [localhost:8092](http://127.0.0.1:8092). Используй локальный ключ владельца из примера. Для Android на эмуляторе API доступен по `http://10.0.2.2:8091`, для симулятора iOS — по `http://127.0.0.1:8091`. В отладочной сборке адрес можно изменить на главном экране, для физического устройства нужен HTTPS. В релизной сборке адрес задаётся один раз: `USTAMI_API_URL=https://…` для `xcodebuild` и `-PustamiApi=https://…` для Gradle. Адрес привязки Kotlin по умолчанию локальный. Его можно задать через `USTAMI_BIND`. Для внешней среды используй HTTPS, свои секреты и `USTAMI_HTTPS=1` у Express.

```bash
(cd apps/ios && xcodegen generate && open Ustami.xcodeproj)
(cd apps/android && ./gradlew :app:assembleDebug)
USTAMI_AGENT_TOKEN=local-agent node tools/analytics.mjs json
```

Для локального запуска Android на Apple Silicon используй свежий Android Emulator и AVD с образом `system-images;android-35;default;arm64-v8a`. На Intel и других x86-64 хостах подбери образ архитектуры хоста. Запусти Kotlin API на loopback и установи debug APK на эмулятор. Его адрес API по умолчанию — `http://10.0.2.2:8091`. Для подключённого по USB телефона в debug можно использовать `adb reverse tcp:8091 tcp:8091` и задать адрес `http://127.0.0.1:8091`. [Сеть Android Emulator](https://developer.android.com/studio/run/emulator-networking-address), [аппаратное ускорение Android Emulator](https://developer.android.com/studio/run/emulator-acceleration)

```bash
sdkmanager 'emulator' 'platform-tools' 'system-images;android-35;default;arm64-v8a'
avdmanager create avd -n Ustami_API_35 -k 'system-images;android-35;default;arm64-v8a' -d pixel_7
emulator -avd Ustami_API_35
# После загрузки эмулятора и запуска API
adb install -r apps/android/app/build/outputs/apk/debug/app-debug.apk
```

CLI принимает `json` и `csv`, а также необязательные `USTAMI_FROM` и `USTAMI_TO` в формате YYYY-MM-DD. Начало включено, конец исключён, даты считаются в UTC.

Разбор письма использует [OpenAI Responses API](https://developers.openai.com/api/reference/resources/responses/methods/create). Чтобы включить его, передай `OPENAI_API_KEY` через окружение Kotlin-бэкенда и перезапусти API. По умолчанию используется `gpt-6-luna`. При недоступном разборе письмо и результаты остальных частей остаются сохранёнными.

| Переменная API | Зачем |
| --- | --- |
| `OPENAI_API_KEY` | Включает разбор писем и распознавание фото |
| `USTAMI_AI_MODEL`, `USTAMI_AI_ENDPOINT` | Другая модель или тестовый сервер. Для другой модели задай `USTAMI_AI_TARIFF_ID`, `USTAMI_AI_TARIFF_INPUT` и `USTAMI_AI_TARIFF_OUTPUT` в микродолларах за миллион токенов |
| `USTAMI_AI_DAILYBUDGETMICROS`, `USTAMI_AI_LEARNERDAILYCALLS` | Общий бюджет на сутки, по умолчанию 500000 микродолларов, и число AI-вызовов на ученика, по умолчанию 20 |
| `USTAMI_TELEGRAM_TOKEN`, `USTAMI_TELEGRAM_CHAT`, `USTAMI_ENVIRONMENT` | Уведомления владельцу об исчерпанном бюджете |
| `USTAMI_FORWARDED=native`, `USTAMI_PROXIES` | Адрес ученика из заголовков своего прокси. Для админки за прокси задай `ADMIN_TRUST_PROXY` |
| `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | Подключение к PostgreSQL |
| `USTAMI_PUBLISHED_CONTENT_ONLY` | `true` для публичного окружения: выдаёт только материалы с принятым протоколом проверки. Если API доступен снаружи (`USTAMI_BIND` или `USTAMI_FORWARDED`), значение нужно указать явно, иначе сервер не запустится. `false` подходит для закрытого стенда с черновиками |

В [AI.md](AI.md) описаны сценарии, условия вызова OpenAI, цикл писем и планы на Sprechen и персональные рекомендации.

В Schreiben можно печатать на телефоне или распознать рукописный лист с камеры либо из галереи. Кнопка «Распознать текст» после согласия отправляет фото в OpenAI через Kotlin API. После этого ученик может вставить, сверить и исправить текст перед сдачей. Для распознавания требуется тот же `OPENAI_API_KEY`.

Подключённые показатели доступны через `node tools/analytics.mjs catalog`. Пример запроса — `node tools/analytics.mjs query learning_cycle_completion_7d`. Полный каталог в `analytics/metrics.json` включает показатели из плана.

## Образы

CI публикует образы API и админки в GitHub Container Registry после проверок основной ветки. Собрать их локально:

```bash
docker build -f apps/api/Dockerfile -t ustami-api .
```

```bash
docker build -t ustami-admin apps/admin
```

Образу API нужны `DATABASE_*`, ключи владельца и агента и явный `USTAMI_PUBLISHED_CONTENT_ONLY`. Образу админки нужны `USTAMI_OWNER_TOKEN` и `USTAMI_API`. [Хранение записей и образов](docs/adr/0021-media-and-images-on-github.md)

## Проверки

```bash
node tools/validate-content.mjs
node --test tests/repository.test.mjs
(cd apps/api && ./gradlew test)
(cd apps/admin && npm run build && npx playwright test)
(cd apps/android && ./gradlew :app:lintDebug :app:verifyRoborazziDebug)
(cd apps/ios && xcodebuild -project Ustami.xcodeproj -scheme Ustami -destination 'platform=iOS Simulator,name=iPhone 17' test)
```

Тестам API нужен запущенный Docker, базу они поднимают сами. Перед первым запуском Playwright установи Chromium командой `npx playwright install chromium` из `apps/admin`, эталон записан на macOS.

Сквозная проверка добавляет синтетические попытки в запущенный локальный API:

```bash
USTAMI_OWNER_TOKEN=local-owner USTAMI_AGENT_TOKEN=local-agent node --test tests/smoke.mjs
```

Чтобы проверить и разбор, запусти `OPENAI_API_KEY=fixture node tests/fixtures/feedback-provider.mjs`, а API с `OPENAI_API_KEY=fixture` и `USTAMI_AI_ENDPOINT=http://127.0.0.1:8098/v1/responses`. К проверке добавь `USTAMI_EXPECT_FIXTURE=1`. Платных вызовов при этом нет. В конце проверка намеренно исчерпывает попытки входа в админку с этого адреса, перезапуск админки снимает ограничение.

Границы и бюджет тестов описаны в [TESTING.md](TESTING.md). Общий план — в [MVP.md](MVP.md), показатели — в [ANALYTICS.md](ANALYTICS.md).

Материалы в `content/telc-b1` пока предназначены для разработки. В Lesen и Sprachbausteine по одиннадцать заданий каждого типа, в Hören 1 двадцать, в Hören 3 два, в Hören 2 одно, поэтому второй пробник повторит интервью. Все тексты Hören читают живые люди, инструкции — синтетический диктор. [План наполнения](content/PLAN.md) До пилота нужны преподавательская вычитка и проход на физических устройствах. [Источники и тайминг Hören](content/telc-b1/audio/SOURCES.md)

## Лицензии

Сервер, админка и инструменты — [AGPL-3.0](LICENSE). Приложения — [MPL-2.0](apps/ios/LICENSE). Задания и аудио — [CC BY-SA 4.0](content/LICENSE). Об уязвимостях сообщай по правилам из [SECURITY.md](SECURITY.md).
