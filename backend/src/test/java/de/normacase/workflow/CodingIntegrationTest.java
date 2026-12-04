package de.normacase.workflow;

import static de.normacase.workflow.WorkflowIntegrationTest.APPROVER;
import static de.normacase.workflow.WorkflowIntegrationTest.ASSESSOR;
import static de.normacase.workflow.WorkflowIntegrationTest.HOST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.normacase.TestcontainersConfiguration;
import de.normacase.common.StrictJson;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

/** Kodiervergleich: Kodierung im Auftrag, Änderungen getrennt nach Art, Gruppierung über den synthetischen Stub. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CodingIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    static final String CODING = """
            {"billedDrg": "SYN-I11", "mainDiagnosis": "M16.1", "secondaryDiagnoses": ["N39.0", "T84.5"],
             "procedures": ["5-820.00"]}""";

    String open(String caseId, String coding) throws Exception {
        String body = """
                {"externalReference": {"system": "host-a", "caseId": "%s"},
                 "subject": {"displayName": "Synthetische Person %s"},
                 "order": {"profile": "public-reference.drg-akte", "period": {"from": "2026-09-01", "to": "2026-09-12"},
                           "questions": [{"id": "01", "topic": "KODIERPRUEFUNG", "text": "Ist die Hauptdiagnose korrekt kodiert?"}],
                           "hospitalCoding": %s},
                 "documents": [%s]}"""
                .formatted(caseId, caseId, coding, DossierIntegrationTest.doc("entlassung", "AD010103", "2026-09-12", "Bericht " + caseId));
        String response = mvc.perform(post("/api/v1/intake").with(HOST).header("Idempotency-Key", "coding-" + caseId)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return StrictJson.MAPPER.readTree(response).get("processId").stringValue();
    }

    String changes(String json) {
        return "{\"changes\": " + json + "}";
    }

    @Test
    void removingASecondaryDiagnosisShowsTheImpactAndGoesBackWithTheStatement() throws Exception {
        String id = open("CODING-1", CODING);
        String path = "/api/v1/processes/" + id + "/coding";

        mvc.perform(get(path).with(ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grouper.validationLevel").value("SYNTHETIC"))
                .andExpect(jsonPath("$.hospital.billedDrg").value("SYN-I11"))
                .andExpect(jsonPath("$.hospital.grouping.drg").value("SYN-I11"))
                .andExpect(jsonPath("$.hospital.grouping.amount").value("9800.00"))
                .andExpect(jsonPath("$.assessor.secondaryDiagnoses.length()").value(2))
                .andExpect(jsonPath("$.impact.drgChanged").value(false))
                .andExpect(jsonPath("$.impact.amountDelta").value("0.00"));

        mvc.perform(put(path + "/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content(changes("[{\"kind\": \"REMOVE\", \"target\": \"SECONDARY_DIAGNOSIS\", \"fromCode\": \"T84.5\"}]")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes[0].kind").value("REMOVE"))
                .andExpect(jsonPath("$.assessor.secondaryDiagnoses[0]").value("N39.0"))
                .andExpect(jsonPath("$.assessor.secondaryDiagnoses.length()").value(1))
                .andExpect(jsonPath("$.assessor.grouping.drg").value("SYN-I12"))
                .andExpect(jsonPath("$.impact.drgChanged").value(true))
                .andExpect(jsonPath("$.impact.relativeWeightDelta").value("-0.470"))
                .andExpect(jsonPath("$.impact.amountDelta").value("-1880.00"));

        // Eine Kombination, die der Stub nicht kennt: keine Schätzung, kein Betrag.
        mvc.perform(put(path + "/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content(changes("[{\"kind\": \"ADD\", \"target\": \"SECONDARY_DIAGNOSIS\", \"toCode\": \"R50.88\"}]")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assessor.grouping.status").value("UNKNOWN"))
                .andExpect(jsonPath("$.assessor.grouping.amount").isEmpty())
                .andExpect(jsonPath("$.impact").isEmpty());

        // Nicht gruppierbar ist ein Hinweis in der Stellungnahme.
        mvc.perform(get("/api/v1/processes/" + id + "/statement").with(ASSESSOR))
                .andExpect(jsonPath("$.issues[?(@.code == 'CODING_NOT_GROUPABLE')].severity").value("HINT"));

        // Unstimmig: Kode, den das Krankenhaus nicht kodiert hat; unbekannte Art; ohne Rolle.
        mvc.perform(put(path + "/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content(changes("[{\"kind\": \"REMOVE\", \"target\": \"SECONDARY_DIAGNOSIS\", \"fromCode\": \"E86\"}]")))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(put(path + "/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content(changes("[{\"kind\": \"SWAP\", \"target\": \"SECONDARY_DIAGNOSIS\", \"fromCode\": \"N39.0\"}]")))
                .andExpect(status().isBadRequest());
        mvc.perform(put(path + "/changes").with(APPROVER).contentType(MediaType.APPLICATION_JSON).content(changes("[]")))
                .andExpect(status().isForbidden());
        // Abgelehntes lässt den letzten Stand stehen.
        mvc.perform(get(path).with(ASSESSOR)).andExpect(jsonPath("$.changes[0].toCode").value("R50.88"));

        mvc.perform(put(path + "/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content(changes("[{\"kind\": \"REMOVE\", \"target\": \"SECONDARY_DIAGNOSIS\", \"fromCode\": \"T84.5\"}]")))
                .andExpect(status().isOk());
        // „Bestätigt“ bei geänderter Kodierung: Hinweis an der Frage zur Kodierprüfung.
        mvc.perform(put("/api/v1/processes/" + id + "/statement/questions/01").with(ASSESSOR)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"finding": "BESTAETIGT", "statement": "Korrekt.",
                                 "evidence": [{"documentId": "entlassung", "page": 1}]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues[?(@.code == 'CODING_CHANGED_BUT_AGREED')].questionId").value("01"))
                .andExpect(jsonPath("$.issues[?(@.code == 'CODING_NOT_GROUPABLE')]").isEmpty());
        mvc.perform(put("/api/v1/processes/" + id + "/statement/questions/01").with(ASSESSOR)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"finding": "NICHT_BESTAETIGT", "statement": "T84.5 nicht belegt.",
                                 "evidence": [{"documentId": "entlassung", "page": 1}]}"""))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/processes/" + id + "/statement/completion").with(ASSESSOR)).andExpect(status().isNoContent());
        mvc.perform(get(path).with(APPROVER)).andExpect(jsonPath("$.editable").value(false));
        mvc.perform(put(path + "/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON).content(changes("[]")))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/processes/" + id + "/approval").with(APPROVER)).andExpect(status().isNoContent());

        JsonNode message = null;
        for (JsonNode m : StrictJson.MAPPER.readTree(mvc.perform(get("/api/v1/outbound").with(HOST))
                .andReturn().getResponse().getContentAsString())) {
            if (m.at("/externalReference/caseId").stringValue().equals("CODING-1")) {
                message = m;
            }
        }
        assertThat(message).isNotNull();
        assertThat(message.at("/result/statement/coding/changes/0/kind").stringValue()).isEqualTo("REMOVE");
        assertThat(message.at("/result/statement/coding/changes/0/fromCode").stringValue()).isEqualTo("T84.5");
        assertThat(message.at("/result/statement/coding/assessorCoding/secondaryDiagnoses/0").stringValue()).isEqualTo("N39.0");
        assertThat(message.at("/result/statement/coding/grouperValidationLevel").stringValue()).isEqualTo("SYNTHETIC");
        assertThat(message.at("/result/statement/coding/assessorDrg").stringValue()).isEqualTo("SYN-I12");

        mvc.perform(post("/api/v1/outbound/" + message.get("messageId").stringValue() + "/acknowledgement").with(HOST))
                .andExpect(status().isNoContent());
        assertThat(count("select count(*) from documents.hospital_coding where process_id = cast(:id as uuid)", id)).isZero();
        assertThat(count("select count(*) from documents.coding_change where process_id = cast(:id as uuid)", id)).isZero();
        mvc.perform(get(path).with(ASSESSOR)).andExpect(status().isNotFound());
    }

    @Test
    void scopeOfTheQuestionsIsShownBeforeAndChangesOutsideItAreNamedAfterwards() throws Exception {
        String body = """
                {"externalReference": {"system": "host-a", "caseId": "CODING-SCOPE"},
                 "subject": {"displayName": "Synthetische Person"},
                 "order": {"profile": "public-reference.drg-akte",
                           "questions": [{"id": "01", "topic": "SEKUNDAERE_FEHLBELEGUNG", "text": "Dauer notwendig?"},
                                         {"id": "02", "topic": "KODIERPRUEFUNG", "text": "Hauptdiagnose korrekt?",
                                          "codingScope": ["MAIN_DIAGNOSIS"]}],
                           "hospitalCoding": %s},
                 "documents": [%s]}""".formatted(CODING, DossierIntegrationTest.doc("e", "AD010103", "2026-09-12", "Bericht"));
        String response = mvc.perform(post("/api/v1/intake").with(HOST).header("Idempotency-Key", "coding-scope")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = StrictJson.MAPPER.readTree(response).get("processId").stringValue();
        String path = "/api/v1/processes/" + id + "/coding";

        mvc.perform(get(path).with(ASSESSOR))
                .andExpect(jsonPath("$.scope.MAIN_DIAGNOSIS[0]").value("02"))
                .andExpect(jsonPath("$.scope.SECONDARY_DIAGNOSIS").isEmpty())
                .andExpect(jsonPath("$.scope.PROCEDURE").isEmpty())
                .andExpect(jsonPath("$.outsideScope").isEmpty());
        mvc.perform(get("/api/v1/processes/" + id + "/dossier").with(ASSESSOR))
                .andExpect(jsonPath("$.order.questions[0].codingScope").isEmpty())
                .andExpect(jsonPath("$.order.questions[1].codingScope[0]").value("MAIN_DIAGNOSIS"));

        // Nebendiagnose gestrichen, obwohl nur nach der Hauptdiagnose gefragt ist: erlaubt, aber benannt.
        mvc.perform(put(path + "/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content(changes("[{\"kind\": \"REMOVE\", \"target\": \"SECONDARY_DIAGNOSIS\", \"fromCode\": \"T84.5\"}]")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outsideScope[0]").value("SECONDARY_DIAGNOSIS"));
        mvc.perform(get("/api/v1/processes/" + id + "/statement").with(ASSESSOR))
                .andExpect(jsonPath("$.questions[1].codingScope[0]").value("MAIN_DIAGNOSIS"))
                .andExpect(jsonPath("$.issues[?(@.code == 'CODING_CHANGED_OUTSIDE_SCOPE')].severity").value("HINT"))
                .andExpect(jsonPath("$.issues[?(@.code == 'CODING_CHANGED_OUTSIDE_SCOPE')].values[0]").value("SECONDARY_DIAGNOSIS"));

        // Tausch von Haupt- und Nebendiagnose zählt als Hauptdiagnose und liegt im Umfang.
        mvc.perform(put(path + "/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content(changes("""
                                [{"kind": "REPLACE", "target": "MAIN_DIAGNOSIS", "fromCode": "M16.1", "toCode": "N39.0"},
                                 {"kind": "REPLACE", "target": "SECONDARY_DIAGNOSIS", "fromCode": "N39.0", "toCode": "M16.1"}]""")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outsideScope").isEmpty());
    }

    @Test
    void codingScopeIsOnlyAcceptedOnCodingQuestionsAndWithKnownAreas() throws Exception {
        String template = """
                {"externalReference": {"system": "host-a", "caseId": "%s"},
                 "subject": {"displayName": "Synthetische Person"},
                 "order": {"profile": "public-reference.drg-akte",
                           "questions": [{"id": "01", "topic": "%s", "text": "Frage?", "codingScope": %s}]},
                 "documents": [%s]}""";
        String doc = DossierIntegrationTest.doc("a", "AD010103", "2026-09-12", "Text");
        mvc.perform(post("/api/v1/intake").with(HOST).header("Idempotency-Key", "scope-bad-1").contentType(MediaType.APPLICATION_JSON)
                        .content(template.formatted("SCOPE-BAD-1", "PRIMAERE_FEHLBELEGUNG", "[\"MAIN_DIAGNOSIS\"]", doc)))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/intake").with(HOST).header("Idempotency-Key", "scope-bad-2").contentType(MediaType.APPLICATION_JSON)
                        .content(template.formatted("SCOPE-BAD-2", "KODIERPRUEFUNG", "[\"ZUSATZENTGELT\"]", doc)))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/intake").with(HOST).header("Idempotency-Key", "scope-bad-3").contentType(MediaType.APPLICATION_JSON)
                        .content(template.formatted("SCOPE-BAD-3", "KODIERPRUEFUNG", "[\"PROCEDURE\", \"PROCEDURE\"]", doc)))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void invalidHospitalCodingIsRejectedAtIntakeAndOrdersWithoutCodingHaveNone() throws Exception {
        String template = """
                {"externalReference": {"system": "host-a", "caseId": "%s"},
                 "subject": {"displayName": "Synthetische Person"},
                 "order": {"profile": "public-reference.drg-akte",
                           "questions": [{"id": "01", "topic": "KODIERPRUEFUNG", "text": "Kodierung korrekt?"}]%s},
                 "documents": [%s]}""";
        String doc = DossierIntegrationTest.doc("a", "AD010103", "2026-09-12", "Text");
        mvc.perform(post("/api/v1/intake").with(HOST).header("Idempotency-Key", "coding-bad")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(template.formatted("CODING-BAD", ", \"hospitalCoding\": {\"mainDiagnosis\": \"Hüfte\"}", doc)))
                .andExpect(status().isUnprocessableContent());

        String response = mvc.perform(post("/api/v1/intake").with(HOST).header("Idempotency-Key", "coding-none")
                        .contentType(MediaType.APPLICATION_JSON).content(template.formatted("CODING-NONE", "", doc)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = StrictJson.MAPPER.readTree(response).get("processId").stringValue();
        mvc.perform(get("/api/v1/processes/" + id + "/coding").with(ASSESSOR)).andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/processes/" + id + "/coding/changes").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                .content(changes("[]"))).andExpect(status().isUnprocessableContent());
    }

    int count(String sql, String id) {
        return jdbc.sql(sql).param("id", id).query(Integer.class).single();
    }
}
