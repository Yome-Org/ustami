# Ustami

Мобильный тренажёр письменной части telc Deutsch B1. Вариант Ustami содержит авторские задания на Lesen, Sprachbausteine, Hören и Schreiben. У владельца есть настольная веб-админка, у агентов — доступ к тем же агрегатам через CLI.

## Локальный запуск

Нужны JDK 21, Node.js 24 LTS и Docker Compose. Для iOS нужны Xcode и XcodeGen, для Android — SDK 36.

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

Админка доступна на [localhost:8092](http://127.0.0.1:8092). Используй локальный ключ владельца из примера. Для Android на эмуляторе API доступен по `http://10.0.2.2:8091`, для симулятора iOS — по `http://127.0.0.1:8091`. Для физического устройства укажи адрес доступного ему HTTPS API. Адрес привязки Kotlin по умолчанию локальный. Его можно задать через `USTAMI_BIND`. Для внешней среды используй HTTPS, свои секреты и `USTAMI_HTTPS=1` у Express.

```bash
(cd apps/ios && xcodegen generate && open Ustami.xcodeproj)
(cd apps/android && ./gradlew :app:assembleDebug)
USTAMI_AGENT_TOKEN=local-agent node tools/analytics.mjs json
```

CLI принимает `json` и `csv`, а также необязательные `USTAMI_FROM` и `USTAMI_TO` в формате YYYY-MM-DD. Начало включено, конец исключён, даты считаются в UTC. Разбор письма подключается через `USTAMI_AI_ENDPOINT` (полный адрес сервиса с API формата Chat Completions), `USTAMI_AI_MODEL` и `USTAMI_AI_KEY`. При недоступном разборе письмо и результаты остальных частей остаются сохранёнными.

Подключённые показатели доступны через `node tools/analytics.mjs catalog`. Пример запроса — `node tools/analytics.mjs query learning_cycle_completion_7d`. Полный каталог в `analytics/metrics.json` включает показатели из плана.

## Проверки

```bash
node --test tests/repository.test.mjs
USTAMI_OWNER_TOKEN=local-owner USTAMI_AGENT_TOKEN=local-agent node --test tests/smoke.mjs
(cd apps/admin && npm run build && npx playwright test)
```

Сквозная проверка добавляет синтетические попытки в запущенный локальный API. Границы и бюджет тестов описаны в [TESTING.md](TESTING.md). Общий план — в [MVP.md](MVP.md), показатели — в [ANALYTICS.md](ANALYTICS.md).

Эталон Playwright записан в Chromium на macOS. Перед первым сравнением установи Chromium командой `npx playwright install chromium` из `apps/admin`.

Android проверяет домашний экран через `./gradlew :app:verifyRoborazziDebug` из `apps/android`. Для iOS схема `Ustami` содержит UI-тест стартового экрана с приложением скриншота к отчёту XCTest.

Материалы в `content/telc-b1` пока предназначены для разработки. Сценарии Hören озвучены синтетически. До пилота нужны преподавательская вычитка, проверка экзаменационного тайминга аудио и проход на физических устройствах.
