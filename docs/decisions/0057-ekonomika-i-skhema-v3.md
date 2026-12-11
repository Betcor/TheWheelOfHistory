# 0057. Економіка ходу, колесо економічного циклу й схема стану v3

- **Статус:** прийнято
- **Дата:** 2026-12-04

## Контекст

Після завершення рушія подій (ADR 0055–0056) першим кроком етапу економіки й будівництва (GD §5.2, §6.2, §7.1–7.2)
потрібна базова економічна підсистема: розподіл бюджету в базисних пунктах, податки й ефективність збору, щорічний
розрахунок ВВП/скарбниці/стабільності/ІЛР/науки, 5-річне колесо економічного циклу з економічними реформами,
інтеграція з рушієм подій (`change_stat`, ціна вибору зі скарбниці, реальні стати в умовах) та міграція снапшотів.

## Рішення

- **Контент економіки (`EconomyDef`, `content/src/main/resources/content/economy.yaml`):**
  - Усі числа балансу винесено в `economy.yaml` (`ContentLoader.ECONOMY`, `ContentPack.economy()`), усі початкові
    коефіцієнти мають статус *запропоновано* й чекають підтвердження:
    - стартова скарбниця `500` bp (5% стартового ВВП), стабільність `60`, легітимність `60`, вплив `20`;
    - типовий бюджет (bp, сума 10 000): `army: 2000`, `defense: 1000`, `science: 1500`, `social: 2000`,
      `infrastructure: 1500`, `intel: 500`, `reserve: 1500`;
    - податки: `default_bp: 2000`, межі `500..6000`, `neutral_bp: 2000`, ефективність `7000 + stability × 4000 / 100`
      (обрізано до `2500..12500`), вплив на ріст ВВП `−60` bp і цільову стабільність `−8` за кожні +1000 bp податків;
    - ріст ВВП: межі `−1500..1500` bp/рік; внески інфраструктури (`+80` bp за +1000 bp понад `1500`), стартової
      розвиненості економіки (`+30` bp/рівень) та ІЛР (`+20` bp за +10 понад `50`);
    - стабільність: ціль `40 + 30% ІЛР + 30% легітимність − 50% втома + соціалка + податки`, щороку база наближається
      на `2500` bp (25% розриву, щонайменше ±1 без перельоту);
    - ІЛР: повільна динаміка в сотих частках одиниці на рік (100 = +1 ІЛР) із перенесенням у цілий ІЛР без
      дробових типів (`Country.hdiProgress ∈ −99..99`);
    - наука: `5 + 4 × ІЛР/10 + 10 × бюджет_науки/1000 + 5 × розвиненість_науки` (мінімум 1);
    - 5-річне колесо економічного циклу (`interval_years: 5`, 6 секторів `crisis..boom`, ріст `−500..+600` bp/рік;
      вартість рівня реформи `200` bp ВВП, спад стабільності `−3` за рівень на `2` роки, перевага — за
      `wheel.investment_curve`).
- **Схема стану `WorldState.SCHEMA_VERSION = 3` (`engine/state`):**
  - Додано `BudgetCategory`, `BudgetAllocation` (сума 10 000 bp, точний цілочисельний розподіл `Fixed.distribute`),
    `EconomicTrend` (`CRISIS..BOOM`), `CountryEconomy` і `SourceKind.ECONOMY`.
  - `Country` зберігає `gdp` (млн $ 1970 року), `stability`, `hdiProgress`, `influence`, `legitimacy`, `warWeariness`,
    `science`, `treasury`, `budget`, `taxRateBp`, `economicTrend`, `economicTrendSinceTurn`, а `gdpPerCapita`
    синхронізується з `gdp` та населенням провінцій держави.
  - `WorldStates.of` ініціалізує економіку кожної держави з `content.economy()` та населення її провінцій.
  - `WorldInvariants` перевіряє межі всіх нових полів економіки й `economicTrendSinceTurn <= turn`.
- **Накази й фаза ходу (`engine/order`, `engine/system/economy`, `engine/turn`):**
  - `Order` розширено наказами `Order.SetBudget(budget, taxRateBp)` та `Order.EconomicReform(level)`.
  - `TurnPipeline` виконує фази в порядку `EventChoicesPhase` → `EconomyPhase` → `EventsPhase` → `RecomputePhase`.
  - `EconomyPhase` обробляє держави строго за `CountryId`: валідує накази (недійсні → `ORDER_FAILED`), кожні 5 років
    крутить `EconomicCycleWheel` на ізольованому потоці `rng.fork("economy:" + countryId)` (`WheelKind("economic_cycle")`),
    рахує річний дохід, резерв у скарбницю, ВВП, стабільність, ІЛР і науку (`EconomyCalculator`), публікує події
    `ECONOMIC_REFORM`, `ECONOMIC_CYCLE`, `ECONOMY_YEARLY`.
- **Інтеграція з рушієм подій:**
  - Додано ефект `EffectDef.ChangeStat` (`change_stat` у YAML і `EventLinter`), `docs/EVENTS.md` оновлено.
  - `EventEvaluator.effectiveStat` читає реальні `country.baseStats()`.
  - `EventExecutor.canAfford` / `payCost` списують `ChoiceCost.treasury`, а `EventChoicesPhase` відстежує сумарні
    витрати за хід, щоб два платні вибори не вивели скарбницю в мінус.
- **Міграція снапшотів v1/v2 → v3 (`server/persistence`):**
  - `SnapshotWriter` / `SnapshotReader` пишуть і читають схему v3 у канонічному JSON; старі снапшоти v1 і v2
    мігруються в v3 з обчисленням `gdp` із `gdp_per_capita × населення` й базовими структурними значеннями економіки.

## Наслідки

- Економічна пісочниця детермінована, працює 35+ років на вбудованому контенті без порушень інваріантів і проходить
  реплей `snapshot(N) + orders(N) → hash(snapshot(N + 1))` через SQLite.
- Наступні кроки етапу економіки й будівництва: будівництво та колонізація (`buildings.yaml`, урбанізація провінцій,
  `Order.Build`, `Order.Colonize`), розширення протоколу й UI-панелей бюджету/будівництва/звіту року.
- Тести: `EconomyDefTest`, `EconomyCalculatorTest`, `EconomicCycleWheelTest` (розподіл + перевага −100/0/100),
  `EconomyPhaseTest`, `EconomyDeterminismTest` (jqwik + ізоляція RNG), `EventEngineTest`, `ContentLoaderTest`,
  `EventLoaderTest`, `EconomyBundledIntegrationTest`, `StateSnapshotTest` (v1/v2 → v3), `EventReplayIntegrationTest`.
