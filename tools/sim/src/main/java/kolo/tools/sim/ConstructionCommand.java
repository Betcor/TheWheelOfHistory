package kolo.tools.sim;

import java.io.PrintStream;
import kolo.content.loader.ContentLoader;
import kolo.content.loader.ContentSource;
import kolo.engine.content.ContentPack;

/** Команда {@code construction}: симуляція будівництва, розвитку міст і колонізації. */
final class ConstructionCommand {

    private ConstructionCommand() {}

    static int run(ConstructionOptions options, PrintStream out, PrintStream err) {
        ContentPack pack = options.content()
                .map(dir -> ContentLoader.load(ContentSource.directory(dir)))
                .orElseGet(ContentLoader::loadBundled);
        ConstructionSimulator.Result result = ConstructionSimulator.simulate(pack, options);
        result.render().forEach(out::println);
        if (result.violations().isEmpty()) {
            return SimMain.OK;
        }
        result.violations().forEach(err::println);
        return SimMain.GAME_ERROR;
    }
}
