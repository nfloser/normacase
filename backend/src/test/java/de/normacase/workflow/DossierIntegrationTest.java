package de.normacase.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.normacase.TestcontainersConfiguration;
import de.normacase.common.StrictJson;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** Aktensichtung: Auftrag mit Fragen, Dokumentklassen, Nachlieferung und geordnete Akte. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DossierIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    static String text(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    static String doc(String id, String documentClass, String issuedOn, String content) {
        return """
                {"id": "%s", "title": "Dokument %s", "mediaType": "text/plain", "contentBase64": "%s",
                 "category": "MEDICAL", "issuedOn": "%s", "documentClass": "%s"}"""
                .formatted(id, id, text(content), issuedOn, documentClass);
    }

    static String body(String caseId, String profile, String documents) {
        return """
                {"externalReference": {"system": "host-a", "caseId": "%s"},
                 "subject": {"displayName": "Synthetische Person %s"},
                 "order": {"profile": "%s", "period": {"from": "2026-04-04", "to": "2026-04-06"},
                           "questions": [{"id": "01", "topic": "PRIMAERE_FEHLBELEGUNG",
                                          "text": "Bestand die medizinische Notwendigkeit der stationären Aufnahme?"}],
                           "requestedDocuments": [{"documentClass": "AD010103", "requestedOn": "2026-10-15", "dueOn": "2099-12-31"},
                                                  {"documentClass": "AU190102", "requestedOn": "2026-10-15", "dueOn": "2099-12-31"}]},
                 "documents": %s}"""
                .formatted(caseId, caseId, profile, documents);
    }

    String open(String caseId) throws Exception {
        String documents = "[" + doc("entlassung", "AD010103", "2026-04-06", "Entlassungsbericht") + ","
                + doc("vorbefund", "AD010103", "2025-02-01", "Alter Bericht") + ","
                + doc("kopie", "AD010103", "2026-04-06", "Entlassungsbericht") + "]";
        String response = mvc.perform(post("/api/v1/intake").with(WorkflowIntegrationTest.HOST)
                        .header("Idempotency-Key", "dossier-" + caseId).contentType(MediaType.APPLICATION_JSON)
                        .content(body(caseId, "public-reference.drg-akte", documents)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return StrictJson.MAPPER.readTree(response).get("processId").stringValue();
    }

    @Test
    void ordersTheDossierAndTracksRequestedDocumentsAcrossDeliveries() throws Exception {
        String id = open("DOSSIER-1");

        mvc.perform(get("/api/v1/processes/" + id + "/dossier").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.reviewState").value("NEEDS_DOMAIN_REVIEW"))
                .andExpect(jsonPath("$.profile.documentClasses.AD010103").value("Entlassungsbericht intern"))
                .andExpect(jsonPath("$.order.questions[0].topic").value("PRIMAERE_FEHLBELEGUNG"))
                .andExpect(jsonPath("$.order.questions[0].missingClasses[0]").exists())
                .andExpect(jsonPath("$.entries[0].documentId").value("entlassung"))
                .andExpect(jsonPath("$.entries[0].level").value("QUESTION"))
                .andExpect(jsonPath("$.entries[0].reasons[0].kind").value("QUESTION"))
                .andExpect(jsonPath("$.entries[1].documentId").value("vorbefund"))
                .andExpect(jsonPath("$.entries[1].level").value("OUTSIDE_PERIOD"))
                .andExpect(jsonPath("$.entries[2].level").value("DUPLICATE"))
                .andExpect(jsonPath("$.entries[2].duplicateOf").value("entlassung"))
                .andExpect(jsonPath("$.counts.QUESTION").value(1))
                .andExpect(jsonPath("$.order.requestedDocuments[?(@.documentClass == 'AD010103')].state").value("RECEIVED"))
                .andExpect(jsonPath("$.order.requestedDocuments[?(@.documentClass == 'AU190102')].state").value("MISSING"));

        String more = "{\"documents\": [" + doc("notaufnahme", "AU190102", "2026-04-04", "Notaufnahme") + "]}";
        mvc.perform(post("/api/v1/intake/" + id + "/documents").with(WorkflowIntegrationTest.HOST)
                        .header("Idempotency-Key", "dossier-more-1").contentType(MediaType.APPLICATION_JSON).content(more))
                .andExpect(status().isCreated());
        // Wiederholung mit gleichem Schlüssel und Inhalt: dieselbe Antwort, kein zweites Dokument
        mvc.perform(post("/api/v1/intake/" + id + "/documents").with(WorkflowIntegrationTest.HOST)
                        .header("Idempotency-Key", "dossier-more-1").contentType(MediaType.APPLICATION_JSON).content(more))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));

        mvc.perform(get("/api/v1/processes/" + id + "/dossier").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.QUESTION").value(2))
                .andExpect(jsonPath("$.order.requestedDocuments[?(@.documentClass == 'AU190102')].state").value("RECEIVED"))
                .andExpect(jsonPath("$.order.questions[0].missingClasses.length()").value(4));
        mvc.perform(get("/api/v1/processes/" + id).with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(jsonPath("$.documents.length()").value(4))
                .andExpect(jsonPath("$.documents[?(@.id == 'notaufnahme')].documentClass").value("AU190102"))
                .andExpect(jsonPath("$.history[?(@.action == 'DOCUMENTS_ADDED')]").exists());
    }

    @Test
    void listNamesTheProfileAndProfilesAreListed() throws Exception {
        String id = open("DOSSIER-LIST");
        mvc.perform(get("/api/v1/processes").param("queue", "documents").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.processId == '" + id + "')].dossierProfile").value("public-reference.drg-akte"));
        mvc.perform(get("/api/v1/knowledge/dossier-profiles").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == 'public-reference.drg-akte')].releaseId").value("drg-akte-2026.1"))
                .andExpect(jsonPath("$[?(@.id == 'public-reference.drg-akte')].reviewState").value("NEEDS_DOMAIN_REVIEW"));
    }

    @Test
    void searchesTheTextOfThePagesWithGermanStems() throws Exception {
        String id = open("DOSSIER-SEARCH");
        mvc.perform(get("/api/v1/processes/" + id + "/dossier/search").param("q", "Berichte").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.searchableDocuments").value(3))
                .andExpect(jsonPath("$.matchedDocuments").value(1))
                .andExpect(jsonPath("$.hits[0].documentId").value("vorbefund"))
                .andExpect(jsonPath("$.hits[0].page").value(1))
                .andExpect(jsonPath("$.hits[0].snippet").value(org.hamcrest.Matchers.containsString("\u27E6Bericht\u27E7")));
        mvc.perform(get("/api/v1/processes/" + id + "/dossier/search").param("q", "x").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(status().isBadRequest());
        String withText = "{\"documents\": [" + doc("text", "AD010103", "2026-04-05", "Bericht").replace("}", ", \"textPages\": [\"x\"]}") + "]}";
        mvc.perform(post("/api/v1/intake/" + id + "/documents").with(WorkflowIntegrationTest.HOST)
                        .header("Idempotency-Key", "dossier-search-text").contentType(MediaType.APPLICATION_JSON).content(withText))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void rejectsUnknownProfileTopicAndForeignAppend() throws Exception {
        String docs = "[" + doc("a", "AD010103", "2026-04-06", "A") + "]";
        mvc.perform(post("/api/v1/intake").with(WorkflowIntegrationTest.HOST).header("Idempotency-Key", "dossier-bad-1")
                        .contentType(MediaType.APPLICATION_JSON).content(body("DOSSIER-BAD-1", "unbekannt.profil", docs)))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/intake").with(WorkflowIntegrationTest.HOST).header("Idempotency-Key", "dossier-bad-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("DOSSIER-BAD-2", "public-reference.drg-akte", docs).replace("PRIMAERE_FEHLBELEGUNG", "ERFUNDEN")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/intake").with(WorkflowIntegrationTest.HOST).header("Idempotency-Key", "dossier-bad-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("DOSSIER-BAD-3", "public-reference.drg-akte", docs.replace("AD010103", "Entlassung"))))
                .andExpect(status().isUnprocessableEntity());

        String id = open("DOSSIER-2");
        String more = "{\"documents\": [" + doc("x", "AU190102", "2026-04-04", "X") + "]}";
        mvc.perform(post("/api/v1/intake/" + id + "/documents").with(WorkflowIntegrationTest.as("host-b", "integration"))
                        .header("Idempotency-Key", "dossier-foreign-1").contentType(MediaType.APPLICATION_JSON).content(more))
                .andExpect(status().isNotFound());
        String duplicateId = "{\"documents\": [" + doc("entlassung", "AU190102", "2026-04-04", "X") + "]}";
        mvc.perform(post("/api/v1/intake/" + id + "/documents").with(WorkflowIntegrationTest.HOST)
                        .header("Idempotency-Key", "dossier-dup-1").contentType(MediaType.APPLICATION_JSON).content(duplicateId))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void withdrawalDeletesTheOrderWithTheDocuments() throws Exception {
        String id = open("DOSSIER-3");
        mvc.perform(delete("/api/v1/intake/" + id).with(WorkflowIntegrationTest.HOST)).andExpect(status().isNoContent());
        for (String table : new String[] {"dossier_order", "order_question", "requested_document", "document"}) {
            int rows = jdbc.sql("select count(*) from documents." + table + " where process_id = cast(:p as uuid)")
                    .param("p", id).query(Integer.class).single();
            assertThat(rows).as(table).isZero();
        }
    }

    @Test
    void nearlyEqualVersionsAreNamedButNotReordered() throws Exception {
        String text = de.normacase.documents.TextFingerprintTest.BERICHT;
        String documents = "[" + doc("vorlaeufig", "AD010103", "2026-04-05", de.normacase.documents.TextFingerprintTest.VORLAEUFIG)
                + "," + doc("endgueltig", "AD010103", "2026-04-06", text) + ","
                + doc("kurz", "AD010103", "2026-04-06", "Nur kurz") + "]";
        String response = mvc.perform(post("/api/v1/intake").with(WorkflowIntegrationTest.HOST)
                        .header("Idempotency-Key", "dossier-similar").contentType(MediaType.APPLICATION_JSON)
                        .content(body("DOSSIER-SIMILAR", "public-reference.drg-akte", documents)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = StrictJson.MAPPER.readTree(response).get("processId").stringValue();
        mvc.perform(get("/api/v1/processes/" + id + "/dossier").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.similarCount").value(1))
                .andExpect(jsonPath("$.entries[?(@.documentId == 'endgueltig')].similarTo").value("vorlaeufig"))
                .andExpect(jsonPath("$.entries[?(@.documentId == 'endgueltig')].level").value("QUESTION"))
                .andExpect(jsonPath("$.entries[?(@.documentId == 'kurz')].similarTo").value(org.hamcrest.Matchers.contains((Object) null)));
        assertThat(jdbc.sql("select count(*) from documents.document where process_id = cast(:id as uuid) and text_shingles is not null")
                .param("id", id).query(Integer.class).single()).isEqualTo(2);
    }

    static String followUp(String caseId, String orderExtra, String documents) {
        return """
                {"externalReference": {"system": "host-a", "caseId": "%s"},
                 "subject": {"displayName": "Synthetische Person %s"},
                 "order": {"profile": "public-reference.drg-akte", "period": {"from": "2026-04-04", "to": "2026-04-06"},
                           "questions": [{"id": "01", "topic": "PRIMAERE_FEHLBELEGUNG", "text": "Aufnahme notwendig?"}]%s},
                 "documents": %s}"""
                .formatted(caseId, caseId, orderExtra, documents);
    }

    @Test
    void followUpOrderNamesThePreviousOrderAndItsDocuments() throws Exception {
        String documents = "[" + doc("alt", "AD010103", "2026-04-06", "Entlassungsbericht") + ","
                + doc("neu", "AU190102", "2026-04-04", "Notaufnahmebericht") + "]";
        String response = mvc.perform(post("/api/v1/intake").with(WorkflowIntegrationTest.HOST)
                        .header("Idempotency-Key", "dossier-follow-1").contentType(MediaType.APPLICATION_JSON)
                        .content(followUp("DOSSIER-FOLLOW-1", """
                                , "orderType": "FOLGEAUFTRAG",
                                  "previousOrder": {"reference": "DRG-2026-300100-1", "completedOn": "2026-10-30", "documentIds": ["alt"]}""",
                                documents)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = StrictJson.MAPPER.readTree(response).get("processId").stringValue();
        mvc.perform(get("/api/v1/processes/" + id + "/dossier").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.orderType.id").value("FOLGEAUFTRAG"))
                .andExpect(jsonPath("$.order.orderType.label").value("Folgeauftrag"))
                .andExpect(jsonPath("$.order.orderType.followUp").value(true))
                .andExpect(jsonPath("$.order.previousOrder.reference").value("DRG-2026-300100-1"))
                .andExpect(jsonPath("$.order.previousOrder.completedOn").value("2026-10-30"))
                .andExpect(jsonPath("$.order.previousOrder.documentCount").value(1))
                .andExpect(jsonPath("$.entries[?(@.documentId == 'alt')].reasons[?(@.kind == 'PREVIOUS_ORDER')].value")
                        .value("DRG-2026-300100-1"))
                .andExpect(jsonPath("$.entries[?(@.documentId == 'neu')].reasons[?(@.kind == 'PREVIOUS_ORDER')]").isEmpty());
        // In der Fallliste steht die Auftragsart mit der Bezeichnung aus dem Aktenprofil.
        mvc.perform(get("/api/v1/processes").param("queue", "documents").with(WorkflowIntegrationTest.ASSESSOR))
                .andExpect(jsonPath("$[?(@.processId == '" + id + "')].orderType.id").value("FOLGEAUFTRAG"))
                .andExpect(jsonPath("$[?(@.processId == '" + id + "')].orderType.label").value("Folgeauftrag"));

        // Mit dem Auftrag geht auch die Zuordnung zum Vorauftrag.
        mvc.perform(delete("/api/v1/intake/" + id).with(WorkflowIntegrationTest.HOST)).andExpect(status().isNoContent());
        assertThat(jdbc.sql("select count(*) from documents.previous_order_document where process_id = cast(:id as uuid)")
                .param("id", id).query(Integer.class).single()).isZero();
    }

    @Test
    void rejectsInconsistentOrderTypeAndPreviousOrder() throws Exception {
        String documents = "[" + doc("a", "AD010103", "2026-04-06", "A") + "]";
        String previous = "\"previousOrder\": {\"reference\": \"V-1\", \"documentIds\": [\"a\"]}";
        String[][] cases = {
                {"unbekannt", ", \"orderType\": \"ERFUNDEN\""},
                {"ohne-vorauftrag", ", \"orderType\": \"FOLGEAUFTRAG\""},
                {"erstauftrag-mit-vorauftrag", ", \"orderType\": \"ERSTAUFTRAG\", " + previous},
                {"vorauftrag-ohne-art", ", " + previous},
                {"fremdes-dokument", ", \"orderType\": \"FOLGEAUFTRAG\", " + previous.replace("[\"a\"]", "[\"b\"]")},
        };
        for (String[] c : cases) {
            mvc.perform(post("/api/v1/intake").with(WorkflowIntegrationTest.HOST).header("Idempotency-Key", "dossier-type-" + c[0])
                            .contentType(MediaType.APPLICATION_JSON).content(followUp("DOSSIER-TYPE-" + c[0], c[1], documents)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/intake").with(WorkflowIntegrationTest.HOST).header("Idempotency-Key", "dossier-type-kennung")
                        .contentType(MediaType.APPLICATION_JSON).content(followUp("DOSSIER-TYPE-KENNUNG",
                                ", \"orderType\": \"FOLGEAUFTRAG\", " + previous.replace("V-1", "-ungültig"), documents)))
                .andExpect(status().isUnprocessableContent());
    }
}
