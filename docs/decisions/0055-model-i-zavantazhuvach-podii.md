# 0055. Модель подій і завантажувач `events/**`

- **Статус:** прийнято
- **Дата:** 2026-12-03

## Контекст

Початок реалізації системи подій як даних (ADR 0018, `docs/EVENTS.md`). До виконання подій під час ходу потрібні
типізована модель у `engine` без залежностей від YAML/Jackson і суворий завантажувач у `content`, який відловлює
невідомі поля, биті посилання, невалідні змінні, невідповідність області й помилки відмінків у текстах ще при старті.

## Рішення

- **Пакет моделі — `kolo.engine.content.event`:** відокремлений від 80+ класів генерації в `engine/content`, доступний
  через `ContentPack.events()` (`EventContent`). Для наявних фікстур генерації залишено перевантажений конструктор
  `ContentPack` із `EventContent.EMPTY`.
- **Закриті словники (`sealed interface`):**
  - `EventTrigger`: `Pool`, `Signal`, `Queued`, `Watch`.
  - `EventCondition`: логіка (`All`, `Any`, `Not`), наявні зараз перевірки (мітки, стати, ідеологія, підкласифікація,
    розвиненість, ядерний статус, світськість, релігія/аспекти/догмати, рік, хід, прапорці й лічильники області та
    світу, `event_fired`, `is_player`/`is_npc`), квантори (`AnyCountry`, `AllCountries`, `CountCountries`, `AnyNeighbor`,
    `AnyProvince`, `AnyReligion`) і перемикання області `InScope`.
  - `EffectDef`: лише ефекти для наявних систем і самого рушія подій (мітки, прапорці й лічильники області/світу,
    `add_modifier`, `global_modifier`, `fate_tokens`, `queue_event`, `trigger_event`, `every_country`, `every_province`).
    Решта ефектів і перевірок додаватиметься разом із відповідними системами.
- **Статична перевірка змінних і областей (`EventContent`):**
  - `VarType` (`COUNTRY`, `PROVINCE`, `RELIGION`, `PERSON`, `TEXT`) описує допустимі властивості (`.capital`,
    `.religion`, `.owner`, `.controller`, `.holy_center`, `.country`), відмінювання й повну форму (`_full`).
  - `EventSignal` задає типізовані змінні кожного сигналу; `EventContent` поширює змінні графом `queue_event` /
    `trigger_event` методом нерухомої точки — подія з `trigger: queued` бачить перетин змінних усіх своїх викликів.
  - `EventText` розбирає й перевіряє `{year}`, `{var}`, `{var.<case>}`, `{var_full}`, `{var_full.<case>}` за типом
    змінної; `VarRef` перевіряє `$var.prop1.prop2`.
  - Перевірки й ефекти, що вимагають `COUNTRY` (стати, ідеологія, модифікатор, жетони) або не-`WORLD` (локальні
    прапорці/лічильники), відхиляються при невідповідності поточної області (`CONFLICTING_FIELDS`).
  - Посилання на неіснуючі події, колеса, ідеології, аспекти, догмати, форми державності й мітки без джерела дають
    `UNKNOWN_REFERENCE` — узгоджено з рештою `ContentPack` (у `docs/EVENTS.md §11` оновлено таблицю кодів).
  - Мітки, що додаються через `add_tag` і `CountryTemplateDef.tags`, є валідними джерелами міток для умов подій, але не
    для передісторії (яка формується на ході 0 до подій).
- **Шаблони держав (`CountryTemplateDef`):** `templates/countries/*.yaml`; назва — або `{ root, form }` (форма
  перевіряється за `names.stateForms()`), або готова відмінювана назва (`{ short, full }` чи `{ forms }` із `gender`).
  Ідеологія шаблону може бути особливою (поза `ideologies.yaml` генерації, як `infernal`).
- **Виявлення файлів і суворий YAML (`ContentSource.list`, `YamlTree`, `EventLoader`, `CountryTemplateLoader`):**
  - `ContentSource` отримав `default List<String> list(String directory)` (зберігає `@FunctionalInterface` для тестів):
    `directory(Path)` обходить підкаталоги на диску, `bundled()` читає `file:` і `jar:` ресурси класпасу, обидва
    повертають відсортовані відносні шляхи `*.yaml`.
  - Усі знайдені файли `events/**/*.yaml` і `templates/countries/*.yaml` потрапляють до `TreeMap` файлів `ContentLoader`
    і входять у `ContentHash` у детермінованому порядку.
  - Рівень сектора `tier` у колесах подій приймається у `snake_case` (`crit_success`, `partial`…), як у `gdp.yaml` /
    `hdi.yaml`; тексти — через `>-` без початкових/кінцевих пробілів, як у `backstory.yaml`.

## Наслідки

- Модель і завантажувач готові для реалізації виконання подій у рушії (стан, черга, сигнали, фази `eventChoices` /
  `events`) і лінтера в `tools:sim`.
- Поки вбудований контент не містить файлів у `events/` і `templates/countries/`, хеш вбудованого контенту не
  змінюється.
- Тести: `EventTextTest`, `VarRefTest`, `EventContentTest`, `ContentPackEventsTest`, `EventLoaderTest`,
  `BundledContentIntegrationTest` (завантаження вкладених каталогів і хеш), `ContentSmokeTest`.
