package kolo.protocol.message;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.SortedMap;
import java.util.TreeMap;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.GameException;
import kolo.engine.error.ValidationException;
import kolo.engine.state.TurnTimer;
import kolo.engine.view.CellView;
import kolo.engine.view.CountryCard;
import kolo.engine.view.CountryView;
import kolo.engine.view.ReligionView;

/** Повідомлення сервера клієнтові. */
public sealed interface ServerMessage
        permits ServerMessage.Welcome,
                ServerMessage.Error,
                ServerMessage.Lobbies,
                ServerMessage.Joined,
                ServerMessage.Lobby,
                ServerMessage.Players,
                ServerMessage.MapStart,
                ServerMessage.MapCells,
                ServerMessage.Phase,
                ServerMessage.Worlds,
                ServerMessage.OwnCountry {

    /**
     * Відповідь на {@link ClientMessage.Hello}: версії збіглися, з'єднання відкрите.
     *
     * @param protocolVersion версія протоколу сервера
     * @param contentHash хеш контенту сервера
     */
    record Welcome(int protocolVersion, String contentHash) implements ServerMessage {

        public Welcome {
            Checks.inRange("protocol_version", protocolVersion, 1, Integer.MAX_VALUE);
            Checks.notBlank("content_hash", contentHash);
        }
    }

    /**
     * Помилка: клієнт показує гравцеві текст за ключем {@link ErrorCode#key()} з подробицями.
     *
     * <p>Подробиці — як у {@link GameException#details()}, але цілі числа завжди {@link Long}: на дроті JSON не
     * розрізняє {@code int} і {@code long}, а повідомлення, прочитане назад, мусить дорівнювати надісланому. Нецілі
     * числа стають рядками.
     *
     * @param code код помилки
     * @param details подробиці; значення — {@link String}, {@link Long} або {@link Boolean}
     */
    record Error(ErrorCode code, SortedMap<String, Object> details) implements ServerMessage {

        /** @throws ValidationException якщо бракує обов'язкових подробиць коду ({@link ErrorCode#requiredDetails()}) */
        public Error {
            Objects.requireNonNull(code, "code");
            TreeMap<String, Object> normalized = new TreeMap<>();
            details.forEach((key, value) -> normalized.put(Objects.requireNonNull(key, "ключ подробиць"), wire(value)));
            for (String required : code.requiredDetails()) {
                if (!normalized.containsKey(required)) {
                    throw new ValidationException(
                            ErrorCode.MISSING_DEFINITION, ErrorDetails.of("field", "details", "value", required));
                }
            }
            details = Collections.unmodifiableSortedMap(normalized);
        }

        /** Помилка для клієнта з винятку гри. */
        public static Error of(GameException exception) {
            return new Error(exception.code(), exception.details());
        }

        private static Object wire(Object value) {
            return switch (value) {
                case String text -> text;
                case Boolean flag -> flag;
                case Long number -> number;
                case Integer number -> number.longValue();
                case Short number -> number.longValue();
                case Byte number -> number.longValue();
                case null -> "null";
                default -> String.valueOf(value);
            };
        }
    }

    /**
     * Відкриті лобі сервера — відповідь на {@link ClientMessage.ListLobbies}.
     *
     * @param lobbies лобі за номером сесії
     */
    record Lobbies(List<LobbyInfo> lobbies) implements ServerMessage {

        public Lobbies {
            lobbies = List.copyOf(lobbies);
        }
    }

    /**
     * Клієнт увійшов у сесію гравцем — відповідь на {@link ClientMessage.CreateLobby}, {@link ClientMessage.JoinLobby},
     * {@link ClientMessage.Rejoin} і {@link ClientMessage.LoadWorld}; ще — гостеві, якому хост віддав місце ({@link
     * ClientMessage.AssignSeat}). Токен — лише цьому клієнтові: з ним гравець повертається до своєї держави, зокрема в
     * завантаженому світі на іншому сервері; сервер зберігає лише його хеш.
     *
     * @param session номер сесії
     * @param world ключ світу ({@link WorldKeys}): клієнт зберігає токен за ним
     * @param player номер гравця в сесії
     * @param token токен гравця
     */
    record Joined(long session, String world, int player, String token) implements ServerMessage {

        public Joined {
            Checks.inRange("session", session, 1, Long.MAX_VALUE);
            WorldKeys.check("world", world);
            Checks.inRange("player", player, 1, Integer.MAX_VALUE);
            Checks.notBlank("token", token);
            Checks.inRange("token", token.length(), 1, ClientMessage.MAX_TOKEN_LENGTH);
        }
    }

    /**
     * Стан лобі — усім у лобі після кожної зміни (приєднався, пішов, змінився хост, гість отримав місце).
     *
     * @param session номер сесії
     * @param world ключ світу ({@link WorldKeys})
     * @param setup новий світ чи завантажений
     * @param players у лобі нового світу — гравці в порядку приєднання; завантаженого — гравці світу за номером (і ті,
     *     кого ще немає), потім гості; хост — рівно один
     * @param timers таймери ходу, з яких хост обирає ({@link ClientMessage.SetTimer}), у порядку показу; серед них —
     *     поточний {@link LobbySetup#timer()}
     */
    record Lobby(long session, String world, LobbySetup setup, List<PlayerInfo> players, List<TurnTimer> timers)
            implements ServerMessage {

        public Lobby {
            Checks.inRange("session", session, 1, Long.MAX_VALUE);
            WorldKeys.check("world", world);
            Objects.requireNonNull(setup, "setup");
            players = List.copyOf(players);
            Checks.inRange("players", players.size(), 1, Integer.MAX_VALUE);
            Checks.inRange(
                    "hosts", (int) players.stream().filter(PlayerInfo::host).count(), 1, 1);
            timers = List.copyOf(timers);
            if (!timers.contains(setup.timer())) {
                throw new ValidationException(
                        ErrorCode.UNKNOWN_REFERENCE,
                        ErrorDetails.of(
                                "field", "timers", "value", setup.timer().mode().key()));
            }
        }
    }

    /**
     * Гравці гри, що йде, — усім гравцям на зв'язку після кожної зміни (від'єднався, повернувся, натиснув «Готово»)
     * і на початку кожного року.
     *
     * @param players гравці за номером
     */
    record Players(List<PlayerInfo> players) implements ServerMessage {

        public Players {
            players = List.copyOf(players);
            Checks.inRange("players", players.size(), 1, Integer.MAX_VALUE);
        }
    }

    /**
     * Початок карти світу: усе, крім комірок. Далі — частини {@link MapCells} по порядку, доки не прийдуть усі
     * {@code cellCount} комірок ({@link MapAssembler}).
     *
     * @param seed seed світу
     * @param width ширина карти в одиницях сітки
     * @param height висота карти в одиницях сітки
     * @param cellCount скільки комірок прийде частинами
     * @param countries держави за номером
     * @param religions релігії світу в порядку їх генерації
     */
    record MapStart(
            long seed, int width, int height, int cellCount, List<CountryView> countries, List<ReligionView> religions)
            implements ServerMessage {

        public MapStart {
            Checks.inRange("width", width, 1, Integer.MAX_VALUE);
            Checks.inRange("height", height, 1, Integer.MAX_VALUE);
            Checks.inRange("cell_count", cellCount, 1, Integer.MAX_VALUE);
            countries = List.copyOf(countries);
            religions = List.copyOf(religions);
        }
    }

    /**
     * Частина комірок карти.
     *
     * @param first номер першої комірки частини; частини йдуть підряд без пропусків
     * @param cells комірки від {@code first}; щонайменше одна
     */
    record MapCells(int first, List<CellView> cells) implements ServerMessage {

        public MapCells {
            Checks.inRange("first", first, 0, Integer.MAX_VALUE);
            cells = List.copyOf(cells);
            Checks.inRange("cells", cells.size(), 1, Integer.MAX_VALUE);
        }
    }

    /**
     * Картка держави гравця — лише йому (туман війни): після карти й перед фазою, коли гра почалася або гравець
     * повернувся в неї.
     *
     * @param card картка держави гравця з записами коліс генерації
     */
    record OwnCountry(CountryCard card) implements ServerMessage {

        public OwnCountry {
            Objects.requireNonNull(card, "card");
        }
    }

    /**
     * Сесія перейшла до фази року. Новий світ починається фазою {@link YearPhase#GENERATION} року 0. Порядок фаз: {@link
     * YearPhase#START_OF_YEAR} і {@link YearPhase#ORDERS} року {@code
     * N}, потім {@link YearPhase#RESOLVING} і {@link YearPhase#REPORT} того самого року {@code N}, далі — рік {@code N +
     * 1}.
     *
     * <p>З таймером ходу (GD §6.1) фаза наказів має межу: скільки часу лишилося на момент надсилання. Час — відлік, а
     * не мить: годинники клієнта й сервера можуть розходитися. Коли час вийшов, рік розв'язується без «Готово» тих, хто
     * не встиг.
     *
     * @param turn рік фази (хід, не календарний рік)
     * @param phase фаза
     * @param timeLeftMillis скільки мілісекунд лишилося до кінця фази наказів; лише в {@link YearPhase#ORDERS} з
     *     таймером
     */
    record Phase(int turn, YearPhase phase, OptionalLong timeLeftMillis) implements ServerMessage {

        public Phase {
            Checks.inRange("turn", turn, 0, Integer.MAX_VALUE);
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(timeLeftMillis, "timeLeftMillis");
            if (timeLeftMillis.isPresent()) {
                if (phase != YearPhase.ORDERS) {
                    throw new ValidationException(
                            ErrorCode.CONFLICTING_FIELDS,
                            ErrorDetails.of("field", "time_left_millis", "phase", phase.name()));
                }
                Checks.inRange("time_left_millis", timeLeftMillis.getAsLong(), 0, Long.MAX_VALUE);
            }
        }

        /** Фаза без межі часу. */
        public Phase(int turn, YearPhase phase) {
            this(turn, phase, OptionalLong.empty());
        }
    }

    /**
     * Збережені світи теки сервера — відповідь на {@link ClientMessage.ListWorlds}. Світів, уже відкритих у сесіях, тут
     * немає.
     *
     * @param worlds світи за ім'ям
     */
    record Worlds(List<WorldInfo> worlds) implements ServerMessage {

        public Worlds {
            worlds = List.copyOf(worlds);
        }
    }
}
