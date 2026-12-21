# Как записать разговор для Hören

Нужны два человека, два телефона и тихая комната с мебелью и шторами. Одна карточка занимает две-три минуты готовой записи. Решение и причины описаны в [ADR 0022](../docs/adr/0022-human-recordings.md).

## Кто нужен

Носители немецкого или люди, которые свободно на нём говорят. Голоса должны заметно различаться. Лёгкий акцент и региональное произношение подходят, диалект для B1 — нет. Преподаватель на записи помогает удержать уровень.

## Порядок

1. До записи каждый участник читает и подписывает [согласие](#согласие).
2. Участники получают карточку. Каждый видит свою роль и факты, реплик в карточке нет. Пять минут на вопросы и одна проба без записи.
3. Телефоны лежат в 20–30 см от каждого, запись в самом высоком качестве, уведомления выключены. В начале хлопните в ладоши: по хлопку сводят две дорожки.
4. Говорите как обычно: с паузами, «na ja», уточнениями и поправками. Если факт прозвучал неясно, повторите мысль своими словами и продолжайте. Читать с листа нельзя, это слышно.
5. Запишите два дубля подряд. Второй обычно живее.
6. Пришлите оба файла без обработки.

Длина разговора 2:30–3:00, темп обычный, без замедления. Простая лексика и ясные факты дают уровень B1, медленная речь его не даёт.

## После записи

1. Сведите дорожки, уберите только начало и конец. Реплики не переставляйте.
2. Сделайте расшифровку в `audio/<имя>.txt`, с именами говорящих.
3. Напишите десять утверждений Richtig/Falsch по порядку звучания. Каждое опирается на одно место записи. Кто-то, кто не слышал записи, решает их без ключей.
4. Добавьте диктора и паузы, затем опись и задание:

```bash
node tools/media.mjs add content/telc-b1/audio/hoeren-2-beispiel.m4a
node tools/validate-content.mjs
```

В `audio/media.json` заполните `speakers`, `license`, `source` и `"consent": "signed"`. Имя говорящего — псевдоним, если участник не попросил иначе. Файл `.m4a` в Git не попадает: приложите к PR ссылку, где его можно скачать, и сопровождающий загрузит запись в релиз командой `node tools/media.mjs publish`.

## Карточки

Ведущий знает только вопросы, гость — факты. Числа и дни можно менять, если оба запомнили новые.

**Nachbarschaftsküche.** Moderation: Wie lange gibt es das? Wer kocht? Wann, was kostet es, wie meldet man sich an? Pläne? — Gast leitet die Küche seit knapp zwei Jahren. Zehn Freiwillige, immer drei kochen. Donnerstags um 19 Uhr, acht Euro, Kinder frei. Anmeldung bis Mittwochmittag. Kein Fleisch, vieles kommt von einem Hof. Sucht jemanden für die Internetseite.

**Umzug aufs Land.** Moderation: Warum weg aus der Stadt? Was war schwer? Arbeit, Schule, Freunde? — Gast zog vor drei Jahren mit zwei Kindern in ein Dorf. Miete war zu hoch. Anfangs einsam, dann half der Chor. Arbeitet drei Tage zu Hause, zwei Tage im Büro, eine Stunde Zugfahrt. Der Bus fährt abends nicht. Will bleiben.

**Neuer Beruf mit vierzig.** Moderation: Was haben Sie früher gemacht? Wie kam die Idee? Wie lief die Ausbildung? — Gast war zwölf Jahre Verkäuferin oder Verkäufer, jetzt Erzieherin oder Erzieher. Die Idee kam durch das eigene Kind. Ausbildung drei Jahre, wenig Geld. Mathe war schwer, die Praxis leicht. Die jüngsten Mitschüler waren siebzehn. Würde es wieder tun.

**Repaircafé.** Moderation: Was wird gebracht? Klappt es immer? Wer hilft? — Gast repariert dort seit einem Jahr Fahrräder. Früher Mechaniker, jetzt in Rente. Am häufigsten kommen Lampen und Toaster. Ein Drittel ist nicht zu retten. Kostenlos, Ersatzteile zahlt man selbst. Kaffee gibt es immer. Im August geschlossen.

**Deutsch lernen im Alltag.** Moderation: Seit wann hier? Was half am meisten? Welcher Fehler war lustig? — Gast lebt seit fünf Jahren in Deutschland. Der Kurs half, aber mehr noch der Fußballverein. Hat am Telefon anfangs immer aufgelegt. Verwechselte einmal „Küche“ und „Kirche“ und stand am falschen Ort. Liest heute jeden Morgen Zeitung.

## Согласие

Образец перед первым использованием должен проверить юрист. Подписанный экземпляр хранится у владельца проекта, в репозиторий его не добавляют.

> **Einwilligung zur Aufnahme und Veröffentlichung**
>
> Projekt Ustami, eine kostenlose Lern-App mit offenem Quellcode. Verantwortlich: [Name und Kontakt].
>
> 1. Ich nehme freiwillig an einer Tonaufnahme am [Datum] teil. Ich bin volljährig.
> 2. Ich erlaube, dass die Aufnahme bearbeitet und in Übungen verwendet wird. Dazu gehören Schnitt, Ansagen und eine schriftliche Fassung.
> 3. Ich erlaube die Veröffentlichung unter der Lizenz Creative Commons BY-SA 4.0. Jeder darf die Aufnahme nutzen und verändern, auch kommerziell, wenn die Quelle genannt wird. Ich weiß, dass bereits verbreitete Kopien nicht zurückgeholt werden können.
> 4. Ich möchte so genannt werden: ☐ Pseudonym: ______ ☐ Name: ______ ☐ gar nicht
> 5. Meine Stimme wird nicht benutzt, um mit diesem Projekt eine künstliche Stimme zu erzeugen. Bei Dritten kann das Projekt das nicht verhindern.
> 6. Ich kann die Einwilligung jederzeit für die Zukunft widerrufen. Das Projekt entfernt die Aufnahme dann aus neuen Versionen.
> 7. Vergütung: ☐ keine ☐ ______ Euro
>
> Ort, Datum, Unterschrift
