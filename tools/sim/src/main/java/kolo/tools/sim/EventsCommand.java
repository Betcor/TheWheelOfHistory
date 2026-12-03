package kolo.tools.sim;

import java.io.PrintStream;
import kolo.content.loader.ContentLoader;
import kolo.content.loader.ContentSource;
import kolo.engine.content.ContentPack;

/**
 * Команда {@code events}: лінтер ({@code --check}) і симуляція частоти подій ({@code --simulate}).
 */
final class EventsCommand {

    private EventsCommand() {}

    static int run(EventsOptions options, PrintStream out, PrintStream err) {
        ContentPack pack = load(options);
        return switch (options.mode()) {
            case CHECK -> {
                EventLinter.Report report = EventLinter.check(pack);
                PrintStream target = report.hasErrors() ? err : out;
                report.render().forEach(target::println);
                yield report.hasErrors() ? SimMain.GAME_ERROR : SimMain.OK;
            }
            case SIMULATE -> {
                EventSimulator.Result result = EventSimulator.simulate(pack, options);
                result.render().forEach(out::println);
                yield SimMain.OK;
            }
        };
    }

    static ContentPack load(EventsOptions options) {
        return options.content()
                .map(dir -> ContentLoader.load(ContentSource.directory(dir)))
                .orElseGet(ContentLoader::loadBundled);
    }
}
