package de.normacase.documents.internal;

import de.normacase.documents.DocumentStore;
import de.normacase.documents.CodingChange;
import de.normacase.documents.CodingChanges;
import de.normacase.documents.DocumentStore.Answer;
import de.normacase.documents.DocumentStore.Evidence;
import de.normacase.documents.DocumentStore.Reference;
import de.normacase.documents.DocumentStore.Hit;
import de.normacase.documents.DocumentStore.Search;
import de.normacase.documents.InvalidDocumentContentException;
import de.normacase.documents.TextFingerprint;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class JdbcDocumentStore implements DocumentStore {

    static final int MAX_DOCUMENT_BYTES = 10 * 1024 * 1024;
    /** Je Einlieferung; große Akten kommen über Nachlieferungen in Teilen. */
    static final int MAX_DOCUMENTS = 100;
    /** Je Vorgang insgesamt. */
    static final int MAX_PROCESS_DOCUMENTS = 5000;
    static final int MAX_PAGES = 50;
    /** Text je Seite: genug für eine dicht beschriebene Seite, zusammen höchstens 2 Mio. Zeichen je Dokument. */
    static final int MAX_PAGE_TEXT = 100_000;
    static final int MAX_DOCUMENT_TEXT = 2_000_000;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    /** Obergrenze je Scan-Seite gegen Dekompressionsbomben (entspricht A4 mit 600 dpi). */
    static final long MAX_PIXELS = 40_000_000L;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
    private static final byte[] TIFF_LE = {'I', 'I', 42, 0};
    private static final byte[] TIFF_BE = {'M', 'M', 0, 42};
    private static final Map<String, byte[]> MAGIC = Map.of(
            "application/pdf", "%PDF-".getBytes(StandardCharsets.US_ASCII),
            "image/png", PNG,
            "image/jpeg", new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
    private static final Set<String> TYPES = Set.of("application/pdf", "image/png", "image/jpeg", "image/tiff", "text/plain");
    private static final Set<String> CATEGORIES = Set.of("ORDER", "MEDICAL", "CARE", "PROOF", "OTHER");
    private static final Pattern FIELD = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final Pattern DOCUMENT_CLASS = Pattern.compile("[A-Z]{2}[0-9]{6}");
    private static final Pattern PROFILE = Pattern.compile("[a-z0-9][a-z0-9.-]{0,63}");
    private static final Pattern TOPIC = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");
    private static final Pattern PREVIOUS_REFERENCE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,63}");

    private final JdbcClient jdbc;
    private final Clock clock;

    JdbcDocumentStore(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public void store(UUID processId, List<IncomingDocument> documents) {
        if (documents.size() > MAX_DOCUMENTS) {
            throw new InvalidDocumentContentException("*", "Zu viele Dokumente");
        }
        Set<String> ids = new HashSet<>(existingIds(processId));
        if (ids.size() + documents.size() > MAX_PROCESS_DOCUMENTS) {
            throw new InvalidDocumentContentException("*", "Zu viele Dokumente im Vorgang (höchstens " + MAX_PROCESS_DOCUMENTS + ")");
        }
        Instant receivedAt = clock.instant();
        List<List<byte[]>> previews = new ArrayList<>();
        for (IncomingDocument d : documents) {
            validate(d, ids);
            List<byte[]> pages = d.mediaType().equals("image/tiff") ? TiffPages.render(d.id(), d.content(), MAX_PAGES, MAX_PIXELS) : d.pages();
            int pageCount = pageCount(d, pages);
            for (Reference r : d.references()) {
                if (r == null || r.field() == null || !FIELD.matcher(r.field()).matches() || r.page() < 1 || r.page() > Math.max(1, pageCount)) {
                    throw new InvalidDocumentContentException(d.id(), "Ungültiger Verweis auf Angabe und Seite");
                }
            }
            texts(d, pageCount);
            previews.add(pages);
        }
        for (int k = 0; k < documents.size(); k++) {
            IncomingDocument d = documents.get(k);
            List<byte[]> pages = previews.get(k);
            jdbc.sql("""
                    insert into documents.document (process_id, document_id, title, media_type, sha256, size_bytes, page_count,
                        content, category, issued_on, document_class, received_at, text_shingles)
                    values (:p, :d, :t, :m, :h, :s, :c, :content, :cat, :issued, :class, :received, :shingles)""")
                    .param("p", processId).param("d", d.id()).param("t", d.title()).param("m", d.mediaType())
                    .param("h", sha256(d.content())).param("s", d.content().length).param("c", pageCount(d, pages))
                    .param("content", d.content()).param("cat", d.category())
                    .param("issued", d.issuedOn() == null ? null : java.sql.Date.valueOf(d.issuedOn()))
                    .param("class", d.documentClass()).param("received", Timestamp.from(receivedAt))
                    .param("shingles", shingles(texts(d, pageCount(d, pages))))
                    .update();
            for (int i = 0; i < pages.size(); i++) {
                jdbc.sql("insert into documents.page (process_id, document_id, page, content) values (:p, :d, :n, :c)")
                        .param("p", processId).param("d", d.id()).param("n", i + 1).param("c", pages.get(i)).update();
            }
            List<String> texts = texts(d, pageCount(d, pages));
            for (int i = 0; i < texts.size(); i++) {
                if (texts.get(i).isBlank()) {
                    continue;
                }
                jdbc.sql("insert into documents.page_text (process_id, document_id, page, body) values (:p, :d, :n, :b)")
                        .param("p", processId).param("d", d.id()).param("n", i + 1).param("b", texts.get(i)).update();
            }
            for (Reference r : new java.util.LinkedHashSet<>(d.references())) {
                jdbc.sql("insert into documents.reference (process_id, document_id, field_id, page) values (:p, :d, :f, :n)")
                        .param("p", processId).param("d", d.id()).param("f", r.field()).param("n", r.page()).update();
            }
        }
    }

    private static byte[] shingles(List<String> pages) {
        int[] values = TextFingerprint.shingles(String.join("\n", pages));
        return values == null ? null : TextFingerprint.toBytes(values);
    }

    /**
     * Text je Seite: bei Textdokumenten der Inhalt selbst, sonst der vom Fachsystem mitgelieferte Text (etwa aus
     * der Texterkennung des Scanners). Höchstens eine Textseite je Seite; ohne Seitenvorschau eine.
     */
    static List<String> texts(IncomingDocument d, int pageCount) {
        if (d.mediaType().equals("text/plain")) {
            if (!d.textPages().isEmpty()) {
                throw new InvalidDocumentContentException(d.id(), "Textdokumente bringen ihren Text selbst mit");
            }
            String body = new String(d.content(), StandardCharsets.UTF_8);
            // Suchindex je Seite ist begrenzt (tsvector höchstens 1 MB): lange Textdokumente nur am Anfang durchsuchbar.
            return List.of((body.length() > MAX_PAGE_TEXT ? body.substring(0, MAX_PAGE_TEXT) : body).replace('\0', ' '));
        }
        if (d.textPages().size() > Math.max(1, pageCount)) {
            throw new InvalidDocumentContentException(d.id(), "Mehr Textseiten als Seiten");
        }
        long total = 0;
        for (String t : d.textPages()) {
            if (t == null || t.length() > MAX_PAGE_TEXT || t.indexOf('\0') >= 0) {
                throw new InvalidDocumentContentException(d.id(), "Text einer Seite fehlt, ist zu lang oder enthält Steuerzeichen");
            }
            total += t.length();
        }
        if (total > MAX_DOCUMENT_TEXT) {
            throw new InvalidDocumentContentException(d.id(), "Text des Dokuments ist zu lang");
        }
        return d.textPages();
    }

    @Override
    public Search search(UUID processId, String query, int limit) {
        int searchable = jdbc.sql("select count(distinct document_id) from documents.page_text where process_id = :p")
                .param("p", processId).query(Integer.class).single();
        String tsquery = "websearch_to_tsquery('german', :q)";
        int matched = jdbc.sql("select count(distinct document_id) from documents.page_text where process_id = :p and tsv @@ " + tsquery)
                .param("p", processId).param("q", query).query(Integer.class).single();
        // Zuerst die besten Seiten wählen, erst dann Ausschnitte bilden: ts_headline ist teuer.
        List<Hit> hits = jdbc.sql("""
                with q as (select %s as q), best as (
                    select t.document_id, t.page, t.body, ts_rank(t.tsv, q.q) as rank
                    from documents.page_text t, q
                    where t.process_id = :p and t.tsv @@ q.q
                    order by rank desc, t.document_id, t.page limit :limit)
                select b.document_id, b.page,
                       ts_headline('german', b.body, q.q, 'StartSel=%s, StopSel=%s, MaxWords=24, MinWords=8, MaxFragments=2, FragmentDelimiter=" … "')
                from best b, q order by b.rank desc, b.document_id, b.page""".formatted(tsquery, MARK_START, MARK_END))
                .param("p", processId).param("q", query).param("limit", limit)
                .query((rs, n) -> new Hit(rs.getString(1), rs.getInt(2), rs.getString(3))).list();
        return new Search(searchable, matched, hits);
    }

    /** PDF und TIFF: Zahl der Vorschauseiten (bei PDF ohne Vorschau 0); Bilder und Text: eine Seite. */
    private static int pageCount(IncomingDocument d, List<byte[]> pages) {
        return switch (d.mediaType()) {
            case "application/pdf", "image/tiff" -> pages.size();
            default -> 1;
        };
    }

    private static void validate(IncomingDocument d, Set<String> ids) {
        if (d.id() == null || !ID.matcher(d.id()).matches() || !ids.add(d.id())) {
            throw new InvalidDocumentContentException(String.valueOf(d.id()), "Ungültige oder doppelte Dokumentkennung");
        }
        if (d.title() == null || d.title().isBlank() || d.title().length() > 200) {
            throw new InvalidDocumentContentException(d.id(), "Titel fehlt oder ist zu lang");
        }
        if (!TYPES.contains(d.mediaType())) {
            throw new InvalidDocumentContentException(d.id(), "Dokumenttyp nicht erlaubt");
        }
        if (d.content().length == 0 || d.content().length > MAX_DOCUMENT_BYTES) {
            throw new InvalidDocumentContentException(d.id(), "Dokument leer oder zu groß");
        }
        if (d.documentClass() != null && !DOCUMENT_CLASS.matcher(d.documentClass()).matches()) {
            throw new InvalidDocumentContentException(d.id(), "Dokumentklasse als KDL-Code erwartet (z. B. AD010103)");
        }
        if (!CATEGORIES.contains(d.category())) {
            throw new InvalidDocumentContentException(d.id(), "Unbekannte Dokumentart");
        }
        byte[] magic = MAGIC.get(d.mediaType());
        boolean tiff = d.mediaType().equals("image/tiff");
        if (tiff && !startsWith(d.content(), TIFF_LE) && !startsWith(d.content(), TIFF_BE)) {
            throw new InvalidDocumentContentException(d.id(), "Inhalt passt nicht zum Dokumenttyp");
        }
        if (magic != null && !startsWith(d.content(), magic)) {
            throw new InvalidDocumentContentException(d.id(), "Inhalt passt nicht zum Dokumenttyp");
        }
        if (d.mediaType().equals("text/plain") && !validUtf8(d.content())) {
            throw new InvalidDocumentContentException(d.id(), "Text ist kein gültiges UTF-8");
        }
        if (d.pages().size() > MAX_PAGES || (!d.pages().isEmpty() && !d.mediaType().equals("application/pdf"))) {
            throw new InvalidDocumentContentException(d.id(), "Seitenvorschauen nur für PDF und höchstens " + MAX_PAGES);
        }
        for (byte[] page : d.pages()) {
            if (!startsWith(page, PNG) || page.length > MAX_DOCUMENT_BYTES) {
                throw new InvalidDocumentContentException(d.id(), "Seitenvorschauen müssen PNG sein");
            }
        }
    }

    @Override
    public List<DocumentInfo> list(UUID processId) {
        Map<String, List<Reference>> refs = new java.util.HashMap<>();
        jdbc.sql("select document_id, field_id, page from documents.reference where process_id = :p order by document_id, page, field_id")
                .param("p", processId)
                .query((rs, n) -> refs.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(new Reference(rs.getString(2), rs.getInt(3))))
                .list();
        return jdbc.sql("""
                select document_id, title, media_type, sha256, size_bytes, page_count, category, issued_on, document_class,
                       received_at
                from documents.document where process_id = :p order by issued_on nulls last, document_id""")
                .param("p", processId)
                .query((rs, n) -> info(rs, refs.getOrDefault(rs.getString(1), List.of())))
                .list();
    }

    @Override
    public Map<String, int[]> textShingles(UUID processId) {
        Map<String, int[]> result = new java.util.HashMap<>();
        jdbc.sql("""
                select document_id, text_shingles from documents.document
                where process_id = :p and text_shingles is not null""")
                .param("p", processId)
                .query((rs, n) -> result.put(rs.getString(1), TextFingerprint.fromBytes(rs.getBytes(2))))
                .list();
        return result;
    }

    @Override
    public Optional<DocumentContent> content(UUID processId, String documentId) {
        return jdbc.sql("""
                select document_id, title, media_type, sha256, size_bytes, page_count, category, issued_on, document_class,
                       received_at, content
                from documents.document where process_id = :p and document_id = :d""")
                .param("p", processId).param("d", documentId)
                .query((rs, n) -> new DocumentContent(info(rs, List.of()), rs.getBytes(11)))
                .optional();
    }

    @Override
    public Optional<byte[]> page(UUID processId, String documentId, int page) {
        return jdbc.sql("select content from documents.page where process_id = :p and document_id = :d and page = :n")
                .param("p", processId).param("d", documentId).param("n", page)
                .query((rs, n) -> rs.getBytes(1)).optional();
    }

    @Override
    public void deleteAll(UUID processId) {
        jdbc.sql("delete from documents.document where process_id = :p").param("p", processId).update();
        jdbc.sql("delete from documents.dossier_order where process_id = :p").param("p", processId).update();
    }

    @Override
    public int count(UUID processId) {
        return jdbc.sql("select count(*) from documents.document where process_id = :p").param("p", processId)
                .query(Integer.class).single();
    }

    @Override
    public void storeOrder(UUID processId, DossierOrder order) {
        validateOrder(order);
        PreviousOrder previous = order.previousOrder();
        jdbc.sql("""
                insert into documents.dossier_order (process_id, profile_id, period_from, period_to, order_type,
                    previous_reference, previous_completed_on)
                values (:p, :profile, :from, :to, :type, :prev, :prevOn)""")
                .param("p", processId).param("profile", order.profileId())
                .param("from", order.periodFrom() == null ? null : java.sql.Date.valueOf(order.periodFrom()))
                .param("to", order.periodTo() == null ? null : java.sql.Date.valueOf(order.periodTo()))
                .param("type", order.orderType())
                .param("prev", previous == null ? null : previous.reference())
                .param("prevOn", previous == null || previous.completedOn() == null ? null
                        : java.sql.Date.valueOf(previous.completedOn())).update();
        for (int i = 0; i < order.questions().size(); i++) {
            Question q = order.questions().get(i);
            jdbc.sql("""
                    insert into documents.order_question (process_id, question_id, position, topic, text, coding_scope)
                    values (:p, :id, :pos, :topic, :text, :scope)""")
                    .param("p", processId).param("id", q.id()).param("pos", i + 1).param("topic", q.topic())
                    .param("text", q.text())
                    .param("scope", q.codingScope().stream().map(Enum::name).toArray(String[]::new)).update();
        }
        for (RequestedDocument r : order.requestedDocuments()) {
            jdbc.sql("""
                    insert into documents.requested_document (process_id, document_class, requested_on, due_on)
                    values (:p, :c, :req, :due)""")
                    .param("p", processId).param("c", r.documentClass())
                    .param("req", r.requestedOn() == null ? null : java.sql.Date.valueOf(r.requestedOn()))
                    .param("due", r.dueOn() == null ? null : java.sql.Date.valueOf(r.dueOn())).update();
        }
        if (previous != null) {
            for (String documentId : previous.documentIds()) {
                jdbc.sql("insert into documents.previous_order_document (process_id, document_id) values (:p, :d)")
                        .param("p", processId).param("d", documentId).update();
            }
        }
        HospitalCoding coding = order.hospitalCoding();
        if (coding != null) {
            jdbc.sql("""
                    insert into documents.hospital_coding (process_id, billed_drg, main_diagnosis)
                    values (:p, :drg, :main)""")
                    .param("p", processId).param("drg", coding.billedDrg()).param("main", coding.mainDiagnosis()).update();
            insertCodes(processId, "SECONDARY_DIAGNOSIS", coding.secondaryDiagnoses());
            insertCodes(processId, "PROCEDURE", coding.procedures());
        }
    }

    private void insertCodes(UUID processId, String target, List<String> codes) {
        for (int i = 0; i < codes.size(); i++) {
            jdbc.sql("""
                    insert into documents.hospital_code (process_id, target, position, code)
                    values (:p, :t, :pos, :code)""")
                    .param("p", processId).param("t", target).param("pos", i + 1).param("code", codes.get(i)).update();
        }
    }

    @Override
    public void saveCodingChanges(UUID processId, List<CodingChange> changes, String updatedBy, Instant updatedAt) {
        HospitalCoding hospital = order(processId).map(DossierOrder::hospitalCoding)
                .orElseThrow(() -> new InvalidDocumentContentException("coding", "Keine Kodierung im Auftrag"));
        CodingChanges.apply(hospital, changes);
        jdbc.sql("delete from documents.coding_change where process_id = :p").param("p", processId).update();
        for (int i = 0; i < changes.size(); i++) {
            CodingChange c = changes.get(i);
            jdbc.sql("""
                    insert into documents.coding_change (process_id, position, kind, target, from_code, to_code,
                        updated_by, updated_at)
                    values (:p, :pos, :kind, :target, :from, :to, :by, :at)""")
                    .param("p", processId).param("pos", i + 1).param("kind", c.kind().name())
                    .param("target", c.target().name()).param("from", c.fromCode()).param("to", c.toCode())
                    .param("by", updatedBy).param("at", Timestamp.from(updatedAt)).update();
        }
    }

    @Override
    public List<CodingChange> codingChanges(UUID processId) {
        return jdbc.sql("""
                select kind, target, from_code, to_code from documents.coding_change where process_id = :p
                order by position""")
                .param("p", processId)
                .query((rs, n) -> new CodingChange(CodingChange.Kind.valueOf(rs.getString(1)),
                        CodingChange.Target.valueOf(rs.getString(2)), rs.getString(3), rs.getString(4)))
                .list();
    }

    static void validateOrder(DossierOrder order) {
        if (order.profileId() == null || !PROFILE.matcher(order.profileId()).matches()) {
            throw new InvalidDocumentContentException("order", "Ungültiges Aktenprofil");
        }
        if (order.periodFrom() != null && order.periodTo() != null && order.periodFrom().isAfter(order.periodTo())) {
            throw new InvalidDocumentContentException("order", "Zeitraum endet vor seinem Beginn");
        }
        if (order.questions().size() > 50 || order.requestedDocuments().size() > 200) {
            throw new InvalidDocumentContentException("order", "Zu viele Fragen oder angeforderte Unterlagen");
        }
        Set<String> ids = new HashSet<>();
        for (Question q : order.questions()) {
            if (q.id() == null || !ID.matcher(q.id()).matches() || !ids.add(q.id())) {
                throw new InvalidDocumentContentException("order", "Ungültige oder doppelte Fragekennung");
            }
            if (q.topic() == null || !TOPIC.matcher(q.topic()).matches()) {
                throw new InvalidDocumentContentException(q.id(), "Ungültiger Prüfgegenstand");
            }
            if (q.text() == null || q.text().isBlank() || q.text().length() > 1000) {
                throw new InvalidDocumentContentException(q.id(), "Fragetext fehlt oder ist zu lang");
            }
            if (q.codingScope().size() != new HashSet<>(q.codingScope()).size()) {
                throw new InvalidDocumentContentException(q.id(), "Bereich der Kodierung doppelt genannt");
            }
        }
        if (order.orderType() != null && !TOPIC.matcher(order.orderType()).matches()) {
            throw new InvalidDocumentContentException("order", "Ungültige Auftragsart");
        }
        PreviousOrder previous = order.previousOrder();
        if (previous != null) {
            if (previous.reference() == null || !PREVIOUS_REFERENCE.matcher(previous.reference()).matches()) {
                throw new InvalidDocumentContentException("order", "Ungültige Kennung des Vorauftrags");
            }
            if (previous.documentIds().size() > 5000 || previous.documentIds().size() != new HashSet<>(previous.documentIds()).size()) {
                throw new InvalidDocumentContentException("order", "Dokumente des Vorauftrags doppelt oder zu viele");
            }
        }
        Set<String> classes = new HashSet<>();
        for (RequestedDocument r : order.requestedDocuments()) {
            if (r.documentClass() == null || !DOCUMENT_CLASS.matcher(r.documentClass()).matches() || !classes.add(r.documentClass())) {
                throw new InvalidDocumentContentException("order", "Ungültige oder doppelte angeforderte Dokumentklasse");
            }
            if (r.requestedOn() != null && r.dueOn() != null && r.dueOn().isBefore(r.requestedOn())) {
                throw new InvalidDocumentContentException(r.documentClass(), "Frist liegt vor der Anforderung");
            }
        }
        if (order.hospitalCoding() != null) {
            CodingChanges.validate(order.hospitalCoding());
        }
    }

    @Override
    public Optional<DossierOrder> order(UUID processId) {
        var head = jdbc.sql("""
                select profile_id, period_from, period_to, order_type, previous_reference, previous_completed_on
                from documents.dossier_order where process_id = :p""")
                .param("p", processId)
                .query((rs, n) -> new Object[] {rs.getString(1), date(rs.getDate(2)), date(rs.getDate(3)), rs.getString(4),
                        rs.getString(5), date(rs.getDate(6))}).optional();
        if (head.isEmpty()) {
            return Optional.empty();
        }
        List<Question> questions = jdbc.sql("""
                select question_id, topic, text, coding_scope from documents.order_question where process_id = :p
                order by position""")
                .param("p", processId).query((rs, n) -> new Question(rs.getString(1), rs.getString(2), rs.getString(3),
                        java.util.Arrays.stream((String[]) rs.getArray(4).getArray())
                                .map(de.normacase.documents.CodingChange.Target::valueOf).toList())).list();
        List<RequestedDocument> requested = jdbc.sql("""
                select document_class, requested_on, due_on from documents.requested_document where process_id = :p
                order by document_class""")
                .param("p", processId)
                .query((rs, n) -> new RequestedDocument(rs.getString(1), date(rs.getDate(2)), date(rs.getDate(3)))).list();
        Object[] h = head.get();
        // Erst den Kopf lesen, dann die Kodes: keine Abfrage, während ein Ergebnis noch offen ist.
        HospitalCoding coding = jdbc.sql("select billed_drg, main_diagnosis from documents.hospital_coding where process_id = :p")
                .param("p", processId)
                .query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)})
                .optional()
                .map(c -> new HospitalCoding(c[0], c[1], codes(processId, "SECONDARY_DIAGNOSIS"), codes(processId, "PROCEDURE")))
                .orElse(null);
        PreviousOrder previous = h[4] == null ? null : new PreviousOrder((String) h[4], (java.time.LocalDate) h[5],
                jdbc.sql("select document_id from documents.previous_order_document where process_id = :p order by document_id")
                        .param("p", processId).query(String.class).list());
        return Optional.of(new DossierOrder((String) h[0], (java.time.LocalDate) h[1], (java.time.LocalDate) h[2], questions,
                requested, coding, (String) h[3], previous));
    }

    private List<String> codes(UUID processId, String target) {
        return jdbc.sql("select code from documents.hospital_code where process_id = :p and target = :t order by position")
                .param("p", processId).param("t", target).query(String.class).list();
    }

    @Override
    public void saveAnswer(UUID processId, Answer answer) {
        String q = answer.questionId();
        boolean asked = q != null && jdbc.sql("""
                select count(*) from documents.order_question where process_id = :p and question_id = :q""")
                .param("p", processId).param("q", q).query(Integer.class).single() == 1;
        if (!asked) {
            throw new InvalidDocumentContentException(q == null ? "?" : q, "Frage gehört nicht zum Auftrag");
        }
        if (answer.finding() != null && !TOPIC.matcher(answer.finding()).matches()) {
            throw new InvalidDocumentContentException(q, "Ungültiges Ergebnis");
        }
        if (answer.statement().length() > MAX_STATEMENT) {
            throw new InvalidDocumentContentException(q, "Stellungnahme zu lang (höchstens " + MAX_STATEMENT + " Zeichen)");
        }
        if (answer.evidence().size() > MAX_EVIDENCE) {
            throw new InvalidDocumentContentException(q, "Zu viele Belege (höchstens " + MAX_EVIDENCE + ")");
        }
        Map<String, Integer> pages = new java.util.HashMap<>();
        List<String> referenced = answer.evidence().stream().filter(java.util.Objects::nonNull).map(Evidence::documentId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (!referenced.isEmpty()) {
            jdbc.sql("select document_id, page_count from documents.document where process_id = :p and document_id in (:ids)")
                    .param("p", processId).param("ids", referenced)
                    .query((rs, n) -> pages.put(rs.getString(1), Math.max(1, rs.getInt(2)))).list();
        }
        List<Evidence> evidence = new ArrayList<>();
        for (Evidence e : answer.evidence()) {
            Integer count = e == null ? null : pages.get(e.documentId());
            if (count == null || e.page() < 1 || e.page() > count) {
                throw new InvalidDocumentContentException(e == null || e.documentId() == null ? "?" : e.documentId(),
                        "Beleg verweist auf kein Blatt der Akte");
            }
            if (!evidence.contains(e)) {
                evidence.add(e);
            }
        }
        jdbc.sql("delete from documents.question_answer where process_id = :p and question_id = :q")
                .param("p", processId).param("q", q).update();
        jdbc.sql("""
                insert into documents.question_answer (process_id, question_id, finding, statement, updated_by, updated_at)
                values (:p, :q, :finding, :statement, :by, :at)""")
                .param("p", processId).param("q", q).param("finding", answer.finding())
                .param("statement", answer.statement()).param("by", answer.updatedBy())
                .param("at", Timestamp.from(answer.updatedAt() == null ? clock.instant() : answer.updatedAt())).update();
        for (int i = 0; i < evidence.size(); i++) {
            jdbc.sql("""
                    insert into documents.answer_evidence (process_id, question_id, position, document_id, page)
                    values (:p, :q, :pos, :d, :page)""")
                    .param("p", processId).param("q", q).param("pos", i + 1).param("d", evidence.get(i).documentId())
                    .param("page", evidence.get(i).page()).update();
        }
    }

    @Override
    public List<Answer> answers(UUID processId) {
        Map<String, List<Evidence>> evidence = new java.util.HashMap<>();
        jdbc.sql("""
                select question_id, document_id, page from documents.answer_evidence where process_id = :p
                order by question_id, position""")
                .param("p", processId)
                .query((rs, n) -> evidence.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                        .add(new Evidence(rs.getString(2), rs.getInt(3))))
                .list();
        return jdbc.sql("""
                select a.question_id, a.finding, a.statement, a.updated_by, a.updated_at
                from documents.question_answer a
                join documents.order_question q on q.process_id = a.process_id and q.question_id = a.question_id
                where a.process_id = :p order by q.position""")
                .param("p", processId)
                .query((rs, n) -> new Answer(rs.getString(1), rs.getString(2), rs.getString(3),
                        evidence.getOrDefault(rs.getString(1), List.of()), rs.getString(4),
                        rs.getTimestamp(5).toInstant()))
                .list();
    }

    private Set<String> existingIds(UUID processId) {
        return new HashSet<>(jdbc.sql("select document_id from documents.document where process_id = :p")
                .param("p", processId).query(String.class).list());
    }

    private static java.time.LocalDate date(java.sql.Date value) {
        return value == null ? null : value.toLocalDate();
    }

    private static DocumentInfo info(java.sql.ResultSet rs, List<Reference> refs) throws java.sql.SQLException {
        java.sql.Date issued = rs.getDate(8);
        Timestamp received = rs.getTimestamp(10);
        return new DocumentInfo(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5), rs.getInt(6),
                rs.getString(7), issued == null ? null : issued.toLocalDate(), refs, rs.getString(9),
                received == null ? null : received.toInstant());
    }

    private static boolean startsWith(byte[] content, byte[] prefix) {
        return content.length >= prefix.length && Arrays.equals(content, 0, prefix.length, prefix, 0, prefix.length);
    }

    private static boolean validUtf8(byte[] content) {
        try {
            StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(content));
            return true;
        } catch (java.nio.charset.CharacterCodingException e) {
            return false;
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
