package kolo.content.loader;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.StateFormId;
import kolo.engine.content.event.CountryTemplateDef;
import kolo.engine.content.event.CountryTemplateId;
import kolo.engine.content.event.TemplateArmyDef;
import kolo.engine.content.event.TemplateNameDef;
import kolo.engine.content.event.TemplatePersonalityDef;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.ControlType;
import kolo.engine.state.GrammaticalCase;
import kolo.engine.state.GrammaticalGender;
import kolo.engine.state.LocalizedName;
import kolo.engine.state.NounPhrase;
import kolo.engine.state.Stat;

/** Читає YAML-шаблони держав ({@code templates/countries/*.yaml}) у {@link CountryTemplateDef}. */
final class CountryTemplateLoader {

    private static final Set<String> TEMPLATE_KEYS =
            Set.of("id", "name", "ideology", "control", "personality", "stats", "tech_branches", "army", "tags");
    private static final Set<String> PHRASE_KEYS =
            Set.of("gender", "nominative", "genitive", "dative", "accusative", "instrumental", "locative", "vocative");

    private CountryTemplateLoader() {}

    static CountryTemplateDef parse(String file, byte[] bytes) {
        JsonNode root = YamlTree.parseRoot(file, bytes);
        YamlTree.checkKeys(file, "", root, TEMPLATE_KEYS);

        String rawId = YamlTree.requireStringField(file, "", root, "id");
        CountryTemplateId id = ContentLoader.at(file, "id", () -> new CountryTemplateId(rawId));

        TemplateNameDef name = parseName(file, "name", YamlTree.requireField(file, "", root, "name"));

        String rawIdeology = YamlTree.requireStringField(file, "", root, "ideology");
        IdeologyId ideology = ContentLoader.at(file, "ideology", () -> new IdeologyId(rawIdeology));

        String rawControl = YamlTree.requireStringField(file, "", root, "control");
        ControlType control = ContentLoader.at(file, "control", () -> parseControl(rawControl));

        TemplatePersonalityDef personality =
                parsePersonality(file, "personality", YamlTree.requireField(file, "", root, "personality"));

        TreeMap<Stat, Long> stats = new TreeMap<>();
        JsonNode statsNode = root.get("stats");
        if (statsNode != null && !statsNode.isNull()) {
            YamlTree.requireObject(file, "stats", statsNode);
            for (Map.Entry<String, JsonNode> entry : statsNode.properties()) {
                String loc = "stats." + entry.getKey();
                Stat stat = YamlTree.parseStat(file, loc, entry.getKey());
                long value = YamlTree.requireLong(file, loc, entry.getValue());
                stats.put(stat, value);
            }
        }

        List<String> techBranches = YamlTree.optionalStringList(file, "", root, "tech_branches");

        Optional<TemplateArmyDef> army = Optional.empty();
        JsonNode armyNode = root.get("army");
        if (armyNode != null && !armyNode.isNull()) {
            YamlTree.checkKeys(file, "army", armyNode, Set.of("strength", "training"));
            int strength = YamlTree.requireIntField(file, "army", armyNode, "strength");
            int training = YamlTree.requireIntField(file, "army", armyNode, "training");
            army = Optional.of(ContentLoader.at(file, "army", () -> new TemplateArmyDef(strength, training)));
        }

        List<String> tags = YamlTree.optionalStringList(file, "", root, "tags");

        Optional<TemplateArmyDef> finalArmy = army;
        return ContentLoader.at(
                file,
                "",
                () -> new CountryTemplateDef(
                        id, name, ideology, control, personality, stats, techBranches, finalArmy, tags));
    }

    private static TemplateNameDef parseName(String file, String loc, JsonNode node) {
        YamlTree.requireObject(file, loc, node);
        if (node.has("root") || node.has("form")) {
            YamlTree.checkKeys(file, loc, node, Set.of("root", "form"));
            String root = YamlTree.requireStringField(file, loc, node, "root");
            String rawForm = YamlTree.requireStringField(file, loc, node, "form");
            return ContentLoader.at(file, loc, () -> new TemplateNameDef.Pattern(root, new StateFormId(rawForm)));
        }
        if (node.has("short") || node.has("full")) {
            YamlTree.checkKeys(file, loc, node, Set.of("short", "full"));
            NounPhrase shortName =
                    parseNounPhrase(file, loc + ".short", YamlTree.requireField(file, loc, node, "short"));
            NounPhrase fullName = parseNounPhrase(file, loc + ".full", YamlTree.requireField(file, loc, node, "full"));
            return new TemplateNameDef.Fixed(new LocalizedName(fullName, shortName));
        }
        if (node.has("forms")) {
            YamlTree.checkKeys(file, loc, node, Set.of("forms"));
            NounPhrase phrase = parseNounPhrase(file, loc + ".forms", YamlTree.requireField(file, loc, node, "forms"));
            return new TemplateNameDef.Fixed(new LocalizedName(phrase, phrase));
        }
        throw YamlTree.malformed(file, loc, "expected { root, form }, { short, full }, or { forms }");
    }

    private static NounPhrase parseNounPhrase(String file, String loc, JsonNode node) {
        YamlTree.checkKeys(file, loc, node, PHRASE_KEYS);
        String rawGender = YamlTree.requireStringField(file, loc, node, "gender");
        GrammaticalGender gender = ContentLoader.at(
                file,
                loc + ".gender",
                () -> ContentKeys.parse("gender", GrammaticalGender.values(), GrammaticalGender::key, rawGender));
        List<String> forms = new ArrayList<>(GrammaticalCase.values().length);
        for (GrammaticalCase grammaticalCase : GrammaticalCase.values()) {
            forms.add(YamlTree.requireStringField(file, loc, node, grammaticalCase.key()));
        }
        return ContentLoader.at(file, loc, () -> new NounPhrase(gender, forms));
    }

    private static TemplatePersonalityDef parsePersonality(String file, String loc, JsonNode node) {
        YamlTree.checkKeys(file, loc, node, Set.of("aggression", "trade", "caution"));
        int aggression = YamlTree.requireIntField(file, loc, node, "aggression");
        int trade = YamlTree.requireIntField(file, loc, node, "trade");
        int caution = YamlTree.requireIntField(file, loc, node, "caution");
        return ContentLoader.at(file, loc, () -> new TemplatePersonalityDef(aggression, trade, caution));
    }

    private static ControlType parseControl(String raw) {
        for (ControlType type : ControlType.values()) {
            if (type.name().toLowerCase(Locale.ROOT).equals(raw)) {
                return type;
            }
        }
        throw new ValidationException(ErrorCode.UNKNOWN_REFERENCE, ErrorDetails.of("field", "control", "value", raw));
    }
}
