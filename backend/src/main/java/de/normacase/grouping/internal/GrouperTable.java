package de.normacase.grouping.internal;

import de.normacase.common.InvalidDocumentException;
import de.normacase.common.StrictJson;
import de.normacase.common.StrictJson.Obj;
import de.normacase.grouping.Grouper.Coding;
import de.normacase.grouping.Grouper.Grouping;
import de.normacase.grouping.Grouper.Status;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Tabelle eines Groupers. Nur {@code SYNTHETIC} ist erlaubt: eine Tabelle im Repository darf keine echten
 * Katalogwerte vortäuschen. Ein Eintrag gilt nur für genau seine Kodierung (Hauptdiagnose, Menge der Nebendiagnosen,
 * Menge der Prozeduren).
 */
record GrouperTable(String grouperId, String releaseId, String label, String validationLevel, String currency,
        BigDecimal baseRate, List<Entry> entries, Map<String, Entry> byKey) {

    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9.-]{0,63}");
    private static final Pattern ICD = Pattern.compile("[A-Z][0-9]{2}(\\.[0-9]{1,2})?");
    private static final Pattern OPS = Pattern.compile("[1-9]-[0-9]{2,3}(\\.[0-9a-z]{1,3})?");
    private static final Pattern DRG = Pattern.compile("[A-Z0-9][A-Z0-9-]{2,9}");
    private static final Pattern DECIMAL = Pattern.compile("[0-9]{1,6}\\.[0-9]{2,4}");

    record Entry(String mainDiagnosis, List<String> secondaryDiagnoses, List<String> procedures, String drg, String label,
            BigDecimal relativeWeight) {
    }

    Grouping group(Coding coding) {
        Entry e = byKey.get(key(coding.mainDiagnosis(), coding.secondaryDiagnoses(), coding.procedures()));
        if (e == null) {
            return Grouping.unknown();
        }
        return new Grouping(Status.GROUPED, e.drg(), e.label(), e.relativeWeight(),
                e.relativeWeight().multiply(baseRate).setScale(2, RoundingMode.HALF_UP));
    }

    static String key(String main, List<String> secondary, List<String> procedures) {
        return main + "|" + String.join(",", new TreeSet<>(secondary)) + "|" + String.join(",", new TreeSet<>(procedures));
    }

    static GrouperTable read(String json) {
        Obj root = StrictJson.parseObject(json).allow(Set.of("formatVersion", "grouperId", "releaseId", "label",
                "validationLevel", "currency", "baseRate", "note", "entries"));
        require(root.integer("formatVersion") == 1, "$.formatVersion", "Nur Format 1 wird unterstützt");
        String grouperId = root.string("grouperId");
        String releaseId = root.string("releaseId");
        require(ID.matcher(grouperId).matches(), "$.grouperId", "Ungültige ID");
        require(ID.matcher(releaseId).matches(), "$.releaseId", "Ungültige Release-ID");
        require("SYNTHETIC".equals(root.string("validationLevel")), "$.validationLevel",
                "Eine Grouper-Tabelle im Repository ist immer synthetisch");
        require("EUR".equals(root.string("currency")), "$.currency", "Nur EUR");
        BigDecimal baseRate = decimal(root.string("baseRate"), "$.baseRate");
        List<Entry> entries = root.list("entries", (n, p) -> {
            Obj o = Obj.of(n, p).allow(Set.of("mainDiagnosis", "secondaryDiagnoses", "procedures", "drg", "label",
                    "relativeWeight"));
            Entry e = new Entry(o.string("mainDiagnosis"), o.list("secondaryDiagnoses", GrouperTable::text),
                    o.list("procedures", GrouperTable::text), o.string("drg"), o.string("label"),
                    decimal(o.string("relativeWeight"), p + ".relativeWeight"));
            require(ICD.matcher(e.mainDiagnosis()).matches(), p, "Ungültige Hauptdiagnose");
            e.secondaryDiagnoses().forEach(c -> require(ICD.matcher(c).matches(), p, "Ungültige Nebendiagnose " + c));
            e.procedures().forEach(c -> require(OPS.matcher(c).matches(), p, "Ungültige Prozedur " + c));
            require(DRG.matcher(e.drg()).matches(), p, "Ungültige DRG");
            require(!e.label().isBlank() && e.label().length() <= 160, p, "Bezeichnung fehlt oder ist zu lang");
            return e;
        });
        Map<String, Entry> byKey = new HashMap<>();
        for (Entry e : entries) {
            require(byKey.putIfAbsent(key(e.mainDiagnosis(), e.secondaryDiagnoses(), e.procedures()), e) == null,
                    "$.entries", "Kodierung doppelt: " + e.drg());
        }
        return new GrouperTable(grouperId, releaseId, root.string("label"), "SYNTHETIC", "EUR", baseRate,
                List.copyOf(entries), Map.copyOf(byKey));
    }

    private static String text(tools.jackson.databind.JsonNode n, String path) {
        if (n == null || !n.isString()) {
            throw new InvalidDocumentException(path, "Text erwartet");
        }
        return n.stringValue();
    }

    private static BigDecimal decimal(String value, String path) {
        require(DECIMAL.matcher(value).matches(), path, "Dezimalzahl mit Punkt erwartet");
        BigDecimal d = new BigDecimal(value);
        require(d.signum() > 0, path, "Wert muss positiv sein");
        return d;
    }

    private static void require(boolean condition, String path, String message) {
        if (!condition) {
            throw new InvalidDocumentException(path, message);
        }
    }
}
