package kolo.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import kolo.content.loader.ContentLoader;
import kolo.content.loader.ContentSource;
import kolo.engine.content.ContentPack;
import kolo.engine.content.IdeologyDef;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.ModifierDef;
import kolo.engine.content.SubIdeologyDef;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.content.TechBranchDef;
import kolo.engine.content.TraitDef;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierSource;
import kolo.engine.modifier.Modifiers;
import kolo.engine.modifier.SourceKind;
import kolo.engine.state.CountryStats;
import kolo.engine.state.Development;
import kolo.engine.state.NuclearStatus;
import kolo.engine.state.PersonKind;
import kolo.engine.state.Stat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Вбудований контент ↔ рушій: файли гри відповідають дизайну й дають валідні модифікатори. */
class BundledContentIntegrationTest {

    private static final ContentPack PACK = ContentLoader.loadBundled();

    @Test
    void ideologiesAndSubIdeologiesMatchDesign() {
        // GD §4.2: 6 ідеологій, у кожної 3–4 підкласифікації.
        assertThat(PACK.ideologies().keySet())
                .extracting(IdeologyId::value)
                .containsExactly(
                        "authoritarianism", "democracy", "monarchy", "socialism", "theocracy", "totalitarianism");
        assertThat(subIds("democracy"))
                .containsExactly(
                        "liberal_democracy", "social_democracy", "direct_democracy", "constitutional_monarchy");
        assertThat(subIds("totalitarianism"))
                .containsExactly("personality_cult", "revanchism", "militarism", "isolationism");
        assertThat(PACK.ideologies().values())
                .allSatisfy(ideology -> assertThat(ideology.subIdeologies()).hasSizeBetween(3, 4));
        // GD §4.2: реваншизм додає тег revanchism.
        assertThat(PACK.subIdeology(new SubIdeologyId("revanchism"))
                        .orElseThrow()
                        .tags())
                .contains("revanchism");
    }

    @Test
    void doctrinesAndResourcesMatchDesign() {
        // GD §4.4 і §4.5.
        assertThat(PACK.doctrines()).hasSize(12);
        assertThat(PACK.resources().keySet())
                .extracting(id -> id.value())
                .containsExactlyInAnyOrder(
                        "iron",
                        "coal",
                        "oil",
                        "gas",
                        "uranium",
                        "copper",
                        "gold",
                        "rare_earths",
                        "timber",
                        "fertile_land");
    }

    @Test
    void developmentAndNuclearStatusesMatchDesign() {
        // GD §4.3: чотири галузі, рівні від −3 до +2.
        assertThat(PACK.techBranches().values())
                .extracting(TechBranchDef::name)
                .containsExactly("Економіка", "Військо", "Суспільство", "Енергетика й наука");
        assertThat(PACK.developmentLevels().keySet()).containsExactly(-3, -2, -1, 0, 1, 2);
        assertThat(PACK.developmentLevel(Development.WORLD).name()).isEqualTo("Світовий рівень");
        assertThat(PACK.developmentLevel(Development.MAX).name()).isEqualTo("Лідер");
        // GD §4.6: арсенал дає тег nuclear_power.
        assertThat(PACK.nuclearStatus(NuclearStatus.ARSENAL).tags()).contains("nuclear_power");
        assertThat(PACK.nuclearStatus(NuclearStatus.NONE).tags()).doesNotContain("nuclear_power");
    }

    @Test
    void peopleMatchDesign() {
        // GD §12.3: у постаті 1–3 риси, тож кожному типу доступно щонайменше три сумісні між собою риси.
        assertThat(PACK.personKinds().keySet()).containsExactly(PersonKind.values());
        for (PersonKind kind : PersonKind.values()) {
            List<TraitDef> available = PACK.traitsFor(kind);
            assertThat(hasThreeCompatible(available)).as(kind.key()).isTrue();
        }
        // Баф чи дебаф — не обидва водночас.
        assertThat(PACK.traits().values())
                .noneMatch(trait ->
                        trait.tags().contains("positive") && trait.tags().contains("negative"));
    }

    @Test
    void everyIdeologyCombinationKeepsStatsInBounds() {
        CountryStats middle = new CountryStats(1_000_000, 50, 50, 50, 50, 50, 100);
        CountryStats extreme = new CountryStats(0, 0, 100, 0, 100, 0, 0);

        for (IdeologyDef ideology : PACK.ideologies().values()) {
            for (SubIdeologyDef sub : ideology.subIdeologies()) {
                List<Modifier> modifiers = new ArrayList<>();
                addAll(
                        modifiers,
                        ideology.modifiers(),
                        SourceKind.IDEOLOGY,
                        ideology.id().value());
                addAll(modifiers, sub.modifiers(), SourceKind.IDEOLOGY, sub.id().value());

                for (CountryStats base : List.of(middle, extreme)) {
                    CountryStats effective = Modifiers.effective(base, modifiers, 0);
                    for (Stat stat : Stat.values()) {
                        assertThat(stat.of(effective)).isBetween(stat.min(), stat.max());
                    }
                }
            }
        }
    }

    @Test
    void directorySourceGivesSameContentAndHash(@TempDir Path dir) throws IOException {
        ContentSource bundled = ContentSource.bundled();
        List<String> files = new ArrayList<>(ContentLoader.FILES);
        files.addAll(bundled.list(ContentLoader.EVENTS_DIR));
        files.addAll(bundled.list(ContentLoader.COUNTRY_TEMPLATES_DIR));
        for (String file : files) {
            Path target = dir.resolve(file);
            Files.createDirectories(target.getParent());
            Files.write(target, bundled.read(file).orElseThrow());
        }

        ContentPack fromDisk = ContentLoader.load(ContentSource.directory(dir));

        assertThat(fromDisk.hash()).isEqualTo(PACK.hash());
        assertThat(fromDisk.ideologies()).isEqualTo(PACK.ideologies());
        assertThat(fromDisk.doctrines()).isEqualTo(PACK.doctrines());
        assertThat(fromDisk.resources()).isEqualTo(PACK.resources());
        assertThat(fromDisk.techBranches()).isEqualTo(PACK.techBranches());
        assertThat(fromDisk.developmentLevels()).isEqualTo(PACK.developmentLevels());
        assertThat(fromDisk.nuclearStatuses()).isEqualTo(PACK.nuclearStatuses());
        assertThat(fromDisk.personKinds()).isEqualTo(PACK.personKinds());
        assertThat(fromDisk.traits()).isEqualTo(PACK.traits());
        assertThat(fromDisk.names().paradigms()).isEqualTo(PACK.names().paradigms());
        assertThat(fromDisk.names().styles()).isEqualTo(PACK.names().styles());
        assertThat(fromDisk.names().stateForms()).isEqualTo(PACK.names().stateForms());
        assertThat(fromDisk.balance()).isEqualTo(PACK.balance());
        assertThat(fromDisk.events().events()).isEqualTo(PACK.events().events());
        assertThat(fromDisk.events().wheels()).isEqualTo(PACK.events().wheels());
        assertThat(fromDisk.events().countryTemplates()).isEqualTo(PACK.events().countryTemplates());
    }

    @Test
    void directorySourceLoadsNestedEventsAndTemplatesWithDeterministicHash(@TempDir Path dir) throws IOException {
        for (String file : ContentLoader.FILES) {
            try (InputStream in = BundledContentIntegrationTest.class.getResourceAsStream("/content/" + file)) {
                assertThat(in).as(file).isNotNull();
                Files.write(dir.resolve(file), in.readAllBytes());
            }
        }
        Path internalDir = dir.resolve("events/internal");
        Files.createDirectories(internalDir);
        Files.writeString(internalDir.resolve("reform.yaml"), """
                events:
                  - id: reform_debate
                    scope: country
                    trigger: { pool: internal }
                    conditions:
                      all:
                        - ideology: democracy
                        - year: { at_least: 1975 }
                    weight: 40
                    title: Дебати про реформу
                    text: У парламенті {country.genitive} спалахнули суперечки щодо реформ.
                    choices:
                      - id: pass
                        text: Ухвалити реформу
                        ai_weight: 60
                        effects:
                          - add_modifier: { target: "stat:stability", value: 5, duration: 3 }
                      - id: postpone
                        text: Відкласти
                        ai_weight: 40
                        default: true
                        effects:
                          - set_flag: reform_postponed
                """);
        Path tplDir = dir.resolve("templates/countries");
        Files.createDirectories(tplDir);
        Files.writeString(tplDir.resolve("legion.yaml"), """
                id: infernal_legion
                name: { root: азмор, form: republic }
                ideology: infernal
                control: npc
                personality: { aggression: 100, trade: 0, caution: 0 }
                stats: { stability: 100, legitimacy: 50 }
                tech_branches: [infernal]
                army: { strength: 200000, training: 5 }
                tags: [extraordinary, infernal]
                """);

        ContentPack loaded = ContentLoader.load(ContentSource.directory(dir));

        assertThat(loaded.hash()).isNotEqualTo(PACK.hash());
        assertThat(ContentLoader.load(ContentSource.directory(dir)).hash()).isEqualTo(loaded.hash());
        assertThat(loaded.events().events()).hasSize(1);
        assertThat(loaded.events().countryTemplates()).hasSize(1);
    }

    private static boolean hasThreeCompatible(List<TraitDef> traits) {
        for (int i = 0; i < traits.size(); i++) {
            for (int j = i + 1; j < traits.size(); j++) {
                for (int k = j + 1; k < traits.size(); k++) {
                    if (PACK.compatible(traits.get(i).id(), traits.get(j).id())
                            && PACK.compatible(traits.get(i).id(), traits.get(k).id())
                            && PACK.compatible(traits.get(j).id(), traits.get(k).id())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static List<String> subIds(String ideology) {
        return PACK.ideology(new IdeologyId(ideology)).orElseThrow().subIdeologies().stream()
                .map(sub -> sub.id().value())
                .toList();
    }

    private static void addAll(List<Modifier> target, List<ModifierDef> defs, SourceKind kind, String refId) {
        for (int i = 0; i < defs.size(); i++) {
            target.add(defs.get(i)
                    .toModifier(refId + ":" + i, new ModifierSource(kind, refId), null, "ideology." + refId));
        }
    }
}
