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

/** Stellungnahme je Frage: Speichern, laufende Vollständigkeit, Abschließen, Freigabe, Rückgabe und Löschung. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StatementIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    String open(String caseId) throws Exception {
        String documents = "[" + DossierIntegrationTest.doc("entlassung", "AD010103", "2026-04-06", "Entlassungsbericht " + caseId)
                + "," + DossierIntegrationTest.doc("vorbefund", "AD010103", "2025-02-01", "Alter Bericht " + caseId) + "]";
        String response = mvc.perform(post("/api/v1/intake").with(HOST)
                        .header("Idempotency-Key", "statement-" + caseId).contentType(MediaType.APPLICATION_JSON)
                        .content(DossierIntegrationTest.body(caseId, "public-reference.drg-akte", documents)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return StrictJson.MAPPER.readTree(response).get("processId").stringValue();
    }

    String path(String id) {
        return "/api/v1/processes/" + id + "/statement";
    }

    static final String VALID = """
            {"finding": "BESTAETIGT", "statement": "Aufnahme laut Entlassungsbericht notwendig.",
             "evidence": [{"documentId": "entlassung", "page": 1}]}""";

    @Test
    void answersAreCheckedWhileWritingAndCompletionLeadsToFourEyesApproval() throws Exception {
        String id = open("STATEMENT-1");

        mvc.perform(get(path(id)).with(ASSESSOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.editable").value(true))
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.findings[0].id").value("BESTAETIGT"))
                .andExpect(jsonPath("$.questions[0].id").value("01"))
                .andExpect(jsonPath("$.questions[0].answer").isEmpty())
                .andExpect(jsonPath("$.issues[0].code").value("FINDING_MISSING"))
                .andExpect(jsonPath("$.issues[0].field").value("FINDING"))
                .andExpect(jsonPath("$.issues[1].code").value("STATEMENT_MISSING"))
                .andExpect(jsonPath("$.documentClasses.AD010103").value("Entlassungsbericht intern"))
                .andExpect(jsonPath("$.topics.PRIMAERE_FEHLBELEGUNG").value("Primäre Fehlbelegung"));
        mvc.perform(get("/api/v1/processes/" + id).with(ASSESSOR))
                .andExpect(jsonPath("$.hasOrder").value(true))
                .andExpect(jsonPath("$.actions[?(@ == 'completeStatement')]").exists());

        mvc.perform(post(path(id) + "/completion").with(ASSESSOR))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://normacase.local/problems/statement-incomplete"))
                .andExpect(jsonPath("$.issues[0].code").value("FINDING_MISSING"));

        mvc.perform(put(path(id) + "/questions/01").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"finding\": \"ERFUNDEN\", \"statement\": \"x\"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(put(path(id) + "/questions/01").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"finding\": \"BESTAETIGT\", \"statement\": \"x\", \"evidence\": [{\"documentId\": \"entlassung\", \"page\": 9}]}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(put(path(id) + "/questions/99").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(put(path(id) + "/questions/01").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statement\": \"x\", \"skript\": 1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(path(id) + "/questions/01").with(APPROVER).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isForbidden());

        // Erst ohne Beleg: das Ergebnis verlangt einen.
        mvc.perform(put(path(id) + "/questions/01").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"finding\": \"BESTAETIGT\", \"statement\": \"Notwendig.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.issues[?(@.code == 'EVIDENCE_MISSING')].field").value("EVIDENCE"));

        mvc.perform(put(path(id) + "/questions/01").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(true))
                .andExpect(jsonPath("$.blocking").value(0))
                .andExpect(jsonPath("$.questions[0].answer.finding").value("BESTAETIGT"))
                .andExpect(jsonPath("$.questions[0].answer.evidence[0].documentId").value("entlassung"))
                .andExpect(jsonPath("$.questions[0].answer.updatedBy").value("gutachterin.a"))
                // Für die primäre Fehlbelegung fehlen noch Klassen, und eine angeforderte Unterlage ist nicht da.
                .andExpect(jsonPath("$.issues[?(@.code == 'DOCUMENTS_MISSING_FOR_QUESTION')].severity").value("HINT"))
                .andExpect(jsonPath("$.issues[?(@.code == 'REQUESTED_DOCUMENTS_MISSING')].values[0]").value("AU190102"));

        mvc.perform(post(path(id) + "/completion").with(ASSESSOR)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/processes/" + id).with(ASSESSOR))
                .andExpect(jsonPath("$.state").value("AWAITING_APPROVAL"))
                .andExpect(jsonPath("$.confirmedBy").value("gutachterin.a"))
                .andExpect(jsonPath("$.actions[?(@ == 'completeStatement')]").doesNotExist());
        mvc.perform(get(path(id)).with(APPROVER)).andExpect(status().isOk()).andExpect(jsonPath("$.editable").value(false));
        mvc.perform(put(path(id) + "/questions/01").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isConflict());

        // Zurückweisen führt zurück in die Sichtung; dort ist die Stellungnahme wieder änderbar.
        mvc.perform(post("/api/v1/processes/" + id + "/rejection").with(APPROVER)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"EVIDENCE_INSUFFICIENT\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/processes/" + id).with(ASSESSOR)).andExpect(jsonPath("$.state").value("DOCUMENT_REVIEW"));
        mvc.perform(get(path(id)).with(ASSESSOR)).andExpect(jsonPath("$.editable").value(true))
                .andExpect(jsonPath("$.questions[0].answer.finding").value("BESTAETIGT"));

        mvc.perform(post(path(id) + "/completion").with(ASSESSOR)).andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/processes/" + id + "/approval").with(WorkflowIntegrationTest.as("gutachterin.a", "gutachter", "freigabe")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://normacase.local/problems/four-eyes"));
        mvc.perform(post("/api/v1/processes/" + id + "/approval").with(APPROVER)).andExpect(status().isNoContent());

        JsonNode message = null;
        for (JsonNode m : StrictJson.MAPPER.readTree(mvc.perform(get("/api/v1/outbound").with(HOST))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())) {
            if (m.at("/externalReference/caseId").stringValue().equals("STATEMENT-1")) {
                message = m;
            }
        }
        assertThat(message).isNotNull();
        assertThat(message.at("/result/outcome").stringValue()).isEqualTo("NOT_ASSESSED");
        assertThat(message.at("/result/assessment").isNull()).isTrue();
        assertThat(message.at("/result/statement/profile").stringValue()).isEqualTo("public-reference.drg-akte");
        assertThat(message.at("/result/statement/answers/0/questionId").stringValue()).isEqualTo("01");
        assertThat(message.at("/result/statement/answers/0/finding").stringValue()).isEqualTo("BESTAETIGT");
        assertThat(message.at("/result/statement/answers/0/evidence/0/page").intValue()).isEqualTo(1);

        mvc.perform(post("/api/v1/outbound/" + message.get("messageId").stringValue() + "/acknowledgement").with(HOST))
                .andExpect(status().isNoContent());
        assertThat(count("select count(*) from documents.question_answer where process_id = cast(:id as uuid)", id)).isZero();
        assertThat(count("select count(*) from documents.answer_evidence where process_id = cast(:id as uuid)", id)).isZero();
        mvc.perform(get(path(id)).with(ASSESSOR)).andExpect(status().isNotFound());
    }

    @Test
    void notAssessableNeedsMissingDocumentsAndWithdrawalDeletesTheStatement() throws Exception {
        String id = open("STATEMENT-2");
        // Für die Frage fehlen Klassen (Notaufnahmebericht u. a.), also ist „nicht beurteilbar“ stimmig.
        mvc.perform(put(path(id) + "/questions/01").with(ASSESSOR).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"finding\": \"NICHT_BEURTEILBAR\", \"statement\": \"Notaufnahmebericht fehlt.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(true))
                .andExpect(jsonPath("$.issues[?(@.code == 'FINDING_NEEDS_MISSING_DOCUMENTS')]").isEmpty());
        assertThat(count("select count(*) from documents.question_answer where process_id = cast(:id as uuid)", id)).isOne();

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/intake/" + id).with(HOST))
                .andExpect(status().isNoContent());
        assertThat(count("select count(*) from documents.question_answer where process_id = cast(:id as uuid)", id)).isZero();
    }

    @Test
    void processWithoutOrderHasNoStatement() throws Exception {
        String response = mvc.perform(post("/api/v1/intake").with(HOST).header("Idempotency-Key", "statement-none")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"externalReference": {"system": "host-a", "caseId": "STATEMENT-NONE"},
                                 "subject": {"displayName": "Synthetische Person"},
                                 "documents": [%s]}""".formatted(DossierIntegrationTest.doc("a", "AD010103", "2026-04-06", "Text"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = StrictJson.MAPPER.readTree(response).get("processId").stringValue();
        mvc.perform(get(path(id)).with(ASSESSOR)).andExpect(status().isNotFound());
        mvc.perform(post(path(id) + "/completion").with(ASSESSOR)).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/processes/" + id).with(ASSESSOR))
                .andExpect(jsonPath("$.hasOrder").value(false))
                .andExpect(jsonPath("$.actions[?(@ == 'completeStatement')]").doesNotExist());
    }

    int count(String sql, String id) {
        return jdbc.sql(sql).param("id", id).query(Integer.class).single();
    }
}
