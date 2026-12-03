# 0056. Рушій подій, схема стану v2 і міграція снапшотів

- **Статус:** прийнято
- **Дата:** 2026-12-03

## Контекст

Після моделі подій і YAML-завантажувача (ADR 0055) потрібен власне рушій подій (ADR 0018, GD §26–27): зберігання
прапорців, лічильників, черги, історії спрацювань і очікуваних виборів у `WorldState`, міграція снапшотів зі схеми v1,
наказ вибору `Order.EventChoice`, присвоєння id записам коліс ходу, обчислення умов, виконання доступних ефектів і
строгий порядок фаз у `TurnPipeline`.

## Рішення

- **Схема стану `WorldState.SCHEMA_VERSION = 2`:**
  - Додано ідентифікатори `EventInstanceId` (`evt_<n>`) і `RollId` (`rol_<n>`), область `EventTarget` (`World` /
    `Country` / `Province` / `Religion`), типізовані змінні `EventVar`, записи `QueuedEvent(fireTurn, seq, eventId,
    target, vars)`, `PendingEventChoice(id, eventId, target, chooser, createdTurn, vars)`, `FiredEventKey` і
    `FiredEventRecord(count, lastTurn)`.
  - `WorldState` отримав `tags`, `flags` (ключ → хід встановлення), `counters`, `eventQueue`, `firedEvents`,
    `pendingChoices`, `nextGlobalEventTurn` (`OptionalInt`) і `lastExtraordinaryTurn` (`OptionalInt`).
  - `Country`, `Province` і `Religion` (immutable `record` із `withTags` / `withFlags` / `withCounters`) отримали
    `flags` і `counters`.
  - `RollRecord` отримав необов'язковий `RollId id` (`null` для коліс генерації до створення `WorldState`, щоб не
    ламати протокол картки держави; для коліс ходу `TurnContext.recordRoll` видає `rol_<nextIdSeq>`).
  - `WorldInvariants` перевіряє межі ходів прапорців/спрацювань/виборів, існування держави-виборця й унікальність
    номерів id/seq у спільному лічильнику `nextIdSeq`.
- **Міграція снапшотів v1 → v2 (`server/persistence`):**
  - `SnapshotWriter` / `SnapshotReader` підтримують канонічний JSON схеми v2 (включно з `id` запису колеса й усіма
    новими полями подій).
  - `MapSnapshot.read` зберігає вихідні байти v1-карти (після перевірки канонічності за версією її схеми), тож
    `map.hash()` не зсувається для старих `.koloworld`-файлів.
  - `StateSnapshot.read` суворо розбирає v1-снапшот і мігрує його в `WorldState` v2 із порожнім станом подій, а для
    поточної версії v2 зберігає сувору перевірку побайтової канонічності.
- **Баланс подій у `balance.yaml` (`EventBalanceDef`):**
  - `global_interval` — точні ваги з GD §17.1 (3..10 років, сума 10 000 bp); `internal_per_year: { min: 1, max: 2 }`
    (GD §12.1); `religion_per_year: { min: 1, max: 1 }` (*запропоновано*); `max_chain_depth: 3` (*запропоновано*,
    ADR 0018); `extraordinary: { min_turn: 10, cooldown_years: 25 }` (*запропоновано*, GD §27.1).
  - Колесо інтервалу глобальних подій крутиться лише коли контент містить хоча б одну активну глобальну подію.
- **Конвеєр ходу й накази (`engine/order`, `engine/turn`, `engine/system/event`):**
  - `Order` — sealed-ієрархія з першим наказом `Order.EventChoice(eventInstanceId, choiceId)`.
  - `TurnResult(newState, events, rolls)` повертає структуровані `GameEvent` (`EVENT_FIRED`, `EVENT_CHOICE_RESOLVED`,
    `ORDER_FAILED`, `EFFECT_SKIPPED`) і `RollRecord` із `RollId`.
  - `TurnPipeline.resolve` запускає фази у строгому порядку: `EventChoicesPhase` → `EventsPhase` → `RecomputePhase`.
  - `EventChoicesPhase` перевіряє накази `EventChoice` (недійсні → `ORDER_FAILED`, без винятків); гравці без дійсного
    наказу отримують `default`, NPC обирають колесом за `ai_weight` серед доступних варіантів; ціна `fate_tokens`
    списується (ціна в казні з'явиться разом з економікою).
  - `EventsPhase` виконує 5 кроків у строгому порядку ADR 0018: (1) глобальний пул + інтервал; (2) сигнали систем за
    `(signal, target, seq)`; (3) черга `fireTurn <= turn`; (4) `watch` (кидок записується в `rolls` лише коли подія
    спрацювала); (5) внутрішні й релігійні пули держав (за `CountryId`) і релігій (за `ReligionId`).
  - `trigger_event` понад `max_chain_depth` переноситься в чергу на `turn + 1` (виключає цикли).
  - Модифікатори `add_modifier` / `global_modifier` у `eventChoices` діють уже поточного ходу (`expiresAtTurn = turn +
    duration - 1`), а у фазі `events` (наприкінці ходу) — з наступного (`expiresAtTurn = turn + duration`), щоб
    модифікатор на 1 рік не зникав одразу в `RecomputePhase` того самого ходу.
  - Надзвичайні ліміти (`min_turn`, `cooldown_years`, відсутність активної держави з міткою `extraordinary`) діють на
    кореневі тригери (`watch`, `on:`), але не блокують продовження сюжету через `queue_event` / `trigger_event`.
  - Нездійсненні ефекти (відсутня сутність, нерозв'язана змінна `$var.prop`, застаріла ціль) пропускаються з подією
    `EFFECT_SKIPPED`, не ламаючи рік.

## Наслідки

- Рушій подій повністю детермінований, ізольований за потоками RNG (`event:<eventId>:<scopeKey>`) і перевірений
  тестом реплею `snapshot(N) + orders(N) → hash(snapshot(N + 1))` через SQLite.
- Залишився завершальний крок етапу 4а: лінтер і симуляція подій у `tools:sim` та перші внутрішні події у вбудованому
  контенті.
- Тести: `EventBalanceDefTest`, `EventStateTest`, `EventEvaluatorTest`, `EventEngineTest`,
  `EventEngineDeterminismTest` (jqwik + ізоляція RNG), `EventEngineSmokeTest`, `ContentLoaderTest`,
  `EventEngineBundledIntegrationTest`, `StateSnapshotTest` (v2 + міграція v1 → v2), `EventReplayIntegrationTest`.
