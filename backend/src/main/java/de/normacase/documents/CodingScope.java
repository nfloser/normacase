package de.normacase.documents;

import de.normacase.documents.CodingChange.Kind;
import de.normacase.documents.CodingChange.Target;
import de.normacase.documents.DocumentStore.DossierOrder;
import de.normacase.documents.DocumentStore.Question;
import de.normacase.knowledge.DossierProfile;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * scope of the coding review, which questions of the order ask about which part of the coding
 * a part is in scope when a coding question names it or does not restrict the parts
 *
 * <p>the scope blocks nothing, it shows what is in scope before editing and names changes outside it as a hint
 * afterwards
 * whether extending the review is allowed is up to the assessor or the leading host system
 */
public final class CodingScope {

    private CodingScope() {
    }

    /** questions per part in order, an empty list means not in scope */
    public static Map<Target, List<String>> coverage(DossierOrder order, DossierProfile profile) {
        Map<Target, List<String>> out = new EnumMap<>(Target.class);
        for (Target t : Target.values()) {
            out.put(t, new ArrayList<>());
        }
        for (Question q : order.questions()) {
            boolean coding = profile != null && profile.topic(q.topic()).map(DossierProfile.Topic::coding).orElse(false);
            if (!coding) {
                continue;
            }
            for (Target t : q.codingScope().isEmpty() ? List.of(Target.values()) : q.codingScope()) {
                out.get(t).add(q.id());
            }
        }
        out.replaceAll((t, ids) -> List.copyOf(ids));
        return out;
    }

    /**
     * parts touched by the changes
     * swapping main and secondary diagnosis counts as a main diagnosis change, the secondary one only changes as a
     * consequence
     */
    public static Set<Target> touched(List<CodingChange> changes) {
        Set<Target> out = new LinkedHashSet<>();
        for (CodingChange c : changes) {
            if (c.target() == Target.SECONDARY_DIAGNOSIS && c.kind() == Kind.REPLACE && changes.stream().anyMatch(m ->
                    m.target() == Target.MAIN_DIAGNOSIS && m.kind() == Kind.REPLACE
                            && c.fromCode().equals(m.toCode()) && c.toCode().equals(m.fromCode()))) {
                out.add(Target.MAIN_DIAGNOSIS);
            } else {
                out.add(c.target());
            }
        }
        return out;
    }

    /** changed parts without a question, in the order main diagnosis, secondary diagnoses, procedures */
    public static List<Target> outside(DossierOrder order, DossierProfile profile, List<CodingChange> changes) {
        Map<Target, List<String>> coverage = coverage(order, profile);
        Set<Target> touched = touched(changes);
        List<Target> out = new ArrayList<>();
        for (Target t : Target.values()) {
            if (touched.contains(t) && coverage.get(t).isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }
}
