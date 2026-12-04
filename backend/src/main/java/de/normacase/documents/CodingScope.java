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
 * Prüfumfang der Kodierung: welche Fragen des Auftrags nach welchem Bereich der Kodierung fragen. Ein Bereich ist
 * beauftragt, wenn eine Frage mit einem Prüfgegenstand zur Kodierung ihn nennt oder keinen Bereich einschränkt.
 *
 * <p>Der Prüfumfang sperrt nichts. Er zeigt vor der Bearbeitung, welche Bereiche beauftragt sind, und benennt danach
 * Änderungen außerhalb davon als Hinweis. Ob eine Prüferweiterung zulässig ist, entscheidet der Gutachter bzw. das
 * führende Fachsystem.
 */
public final class CodingScope {

    private CodingScope() {
    }

    /** Je Bereich die Fragen, die ihn beauftragen, in Auftragsreihenfolge; leere Liste heißt nicht beauftragt. */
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
     * Bereiche, die die Änderungen berühren. Ein Tausch von Haupt- und Nebendiagnose (beide Ersetzungen gegenläufig)
     * gilt als Änderung der Hauptdiagnose: Die Nebendiagnose ändert sich nur als Folge davon.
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

    /** Geänderte Bereiche ohne Frage dazu, in der Reihenfolge Hauptdiagnose, Nebendiagnosen, Prozeduren. */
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
