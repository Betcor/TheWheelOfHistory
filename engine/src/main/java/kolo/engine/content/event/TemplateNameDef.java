package kolo.engine.content.event;

import java.util.Objects;
import kolo.engine.content.StateFormId;
import kolo.engine.error.Checks;
import kolo.engine.state.LocalizedName;

/** Назва держави в шаблоні ({@code docs/EVENTS.md §8}): або корінь + форма, або готова відмінювана назва. */
public sealed interface TemplateNameDef permits TemplateNameDef.Pattern, TemplateNameDef.Fixed {

    /** Корінь і форма державності ({@code name: { root: азмор, form: legion }}). */
    record Pattern(String root, StateFormId form) implements TemplateNameDef {
        public Pattern {
            Checks.notBlank("template.name.root", root);
            Objects.requireNonNull(form, "form");
        }
    }

    /** Готова назва держави з усіма відмінками. */
    record Fixed(LocalizedName name) implements TemplateNameDef {
        public Fixed {
            Objects.requireNonNull(name, "name");
        }
    }
}
