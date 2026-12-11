# 0058. Будівництво, урбанізація, колонізація й схема стану v4

- **Статус:** прийнято
- **Дата:** 2026-12-11

## Контекст

Наступний крок етапу економіки й будівництва після ADR 0057 (GD §5.3, §6.2, §8.3). Державам потрібні способи
вкладати скарбницю в довгострокове зростання: будівлі в провінціях, розвиток міст (урбанізація) і колонізація
нічийних земель. Усе це має бути детермінованим, переживати снапшоти й не ламати наявний баланс економіки.
Транспорт наказів і UI, як і в ADR 0057, лишаються поза межами цього кроку.

## Рішення

- **Контент (`BuildingsDef`, `content/src/main/resources/content/buildings.yaml`):**
  - Усі числа мають статус *запропоновано* й чекають підтвердження автором:
    - урбанізація `1..5`: пороги населення `thresholds_k: [100, 300, 800, 2000]`, мінімум столиці `capital_min: 3`,
      `slots_per_level: 2` слоти під будівлі за рівень;
    - розвиток міста на рівні 1→2..4→5: `cost_gdp_bp` `[100, 200, 400, 800]`, `years` `[2, 3, 4, 5]`;
    - ефекти за рівень понад перший: `gdp_growth_bp 5`, `science 1`, `stability 0`, `hdi_hundredths 2`;
    - 10 будівель (`bank`, `factory`, `mine`, `trade_port`, `research_institute`, `hospital`, `university`,
      `power_plant`, `temple`, `propaganda_center`) із вартістю `60..300` bp ВВП і строком `1..4` роки; `mine`
      вимагає родовища, `trade_port` — виходу до моря; лише ефекти на наявні стати (без заглушок);
    - множники вартості за ідеологією (`ideology_cost_bp`, типово 10 000): `factory` для соціалізму `8000`, `temple`
      для теократії `7000`; ідентифікатори ідеологій перевіряє конструктор `ContentPack`;
    - колесо будівництва `failure 8% / overrun 12% / delay 20% / success 60%`, перевитрата `3000` bp вартості;
      перевага: стабільність (`+4` за 10 понад `50`), урбанізація (`+5` за рівень), бюджет інфраструктури
      (`+5` за 1000 bp понад `1500`) і модифікатори колеса;
    - колонізація: `150` bp ВВП, мінімальна стабільність `40`, колесо `scandal 10% / resistance 25% / failure 15% /
      success 50%`; опір `−5` стабільності, скандал `−5` впливу й `−5` легітимності.
- **Схема стану `WorldState.SCHEMA_VERSION = 4`:**
  - `Province` зберігає `urbanization` (`1..5`) і `buildings` (`TreeSet<BuildingId>`); `WorldState.projects` —
    `TreeMap<Long, ConstructionProject>` з номерами зі спільного лічильника ідентифікаторів.
  - `ConstructionProject(seq, country, province, kind, building, cost, startedTurn, completesTurn, delayed)`,
    `ProjectKind { BUILD, DEVELOP_CITY }`; будівля є тоді й лише тоді, коли `kind == BUILD`.
  - `WorldStates.initialUrbanization`: нічийна провінція — 1, інакше `1 +` кількість досягнутих порогів населення,
    столиця — щонайменше `capital_min`.
  - `WorldInvariants` перевіряє межі урбанізації, будівлі лише у власних провінціях, структуру проєктів і їхні ходи.
- **Накази й фаза (`engine/order`, `engine/system/construction`, `engine/turn`):**
  - Нові накази `Order.Build(province, building)`, `Order.DevelopCity(province)`, `Order.Colonize(province)`.
  - `TurnPipeline`: `EventChoicesPhase` → `EconomyPhase` → `ConstructionPhase` → `EventsPhase` → `RecomputePhase`.
  - `ConstructionPhase` по черзі: скасовує проєкти у втрачених провінціях (без повернення коштів), стартує
    будівництво й розвиток міст (валідація з причинами `ORDER_FAILED`), обробляє колонізацію, завершує проєкти,
    строк яких настав.
  - Вартість — `max(1, ВВП × cost_gdp_bp × множник_ідеології)`, списується одразу; провінція з чужим контролером
    (окупація) не будує. Розвиток міста не займає слота.
  - Колонізація: ціль — нічийний суходіл, сусідній по суходолу або через спільну морську зону з провінцією, якою
    держава володіла **на початку** фази (без ланцюгової колонізації за рік). Кілька заявок на одну ціль — усі
    провалюються з `contested_target` і нічого не платять; недійсна заявка не блокує дійсну.
  - Завершення: `success` — будівля / +1 урбанізації; `overrun` — доплата перевитрати, якщо по кишені (інакше
    затримка, а для вже затриманого — провал); `delay` — +1 рік, повторна затримка стає успіхом; `failure` — проєкт
    втрачено.
  - RNG: ізольовані потоки `rng.fork("construction:" + countryId)` і `rng.fork("colonization:" + countryId)`;
    `WheelKind("construction")`, `WheelKind("colonization")`. Події `CONSTRUCTION_STARTED`, `CONSTRUCTION_COMPLETED`,
    `CONSTRUCTION_CANCELLED`, `COLONIZATION`.
- **Економіка:** `DevelopmentEffects` (сума ефектів будівель і урбанізації власних провінцій) додається до росту
  ВВП, цільової стабільності, зміни ІЛР і науки в `EconomyCalculator` перед обрізанням. З `DevelopmentEffects.ZERO`
  формули ADR 0057 не змінюються.
- **Снапшоти v1–v3 → v4 (`server/persistence`):** `SnapshotWriter` / `SnapshotReader` пишуть і читають урбанізацію,
  будівлі й проєкти; старі снапшоти отримують урбанізацію з населення за типовими порогами (`DEFAULT_THRESHOLDS_K`,
  `DEFAULT_CAPITAL_MIN`, звірені тестом із `buildings.yaml`), без будівель і проєктів.
- **Інструменти:** `tools:sim construction --seed S --years N` (типово 30) з автобудівником і перевіркою інваріантів.

## Наслідки

- Держави отримують довгострокові інвестиції; баланс ADR 0057 без будівель і урбанізації не змінено, але початкова
  урбанізація вже дає невеликі ефекти розвитку.
- Перевага колеса будівництва від корупції, технологій і відомих людей (GD §8.3) відкладена до появи цих станів.
- Наступні кроки: транспорт наказів будівництва й колонізації в протоколі, UI-панель будівництва, решта будівель
  разом із їхніми підсистемами.
- Тести: `BuildingsDefTest`, `BuildingsBundledIntegrationTest`, `ConstructionWheelTest`, `ColonizationWheelTest`,
  `ConstructionPhaseTest`, `ConstructionDeterminismTest` (jqwik + ізоляція RNG + порядок наказів),
  `EconomyCalculatorTest`, `WorldInvariantsTest`, `WorldStatesTest`, `StateSnapshotTest` (v1/v2/v3 → v4),
  `ConstructionReplayIntegrationTest`, тест `tools:sim construction`.
