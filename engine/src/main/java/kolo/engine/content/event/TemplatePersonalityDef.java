package kolo.engine.content.event;

import kolo.engine.error.Checks;

/**
 * Характер NPC-держави з шаблону ({@code docs/EVENTS.md §8}).
 *
 * @param aggression агресивність {@code 0..100}
 * @param trade схильність до торгівлі {@code 0..100}
 * @param caution обережність {@code 0..100}
 */
public record TemplatePersonalityDef(int aggression, int trade, int caution) {

    public TemplatePersonalityDef {
        Checks.inRange("template.personality.aggression", aggression, 0, 100);
        Checks.inRange("template.personality.trade", trade, 0, 100);
        Checks.inRange("template.personality.caution", caution, 0, 100);
    }
}
