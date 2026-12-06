package de.normacase.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** saved queries per account, shareable read only with an own role, without name fields */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class QueryIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    static final RequestPostProcessor ANNA = WorkflowIntegrationTest.as("q.anna", "gutachter");
    static final RequestPostProcessor BEN = WorkflowIntegrationTest.as("q.ben", "gutachter");
    static final RequestPostProcessor CARLA = WorkflowIntegrationTest.as("q.carla", "freigabe");

    static String body(String name, String sharedWith, String extra) {
        return """
                {"name": "%s", "sharedWith": %s,
                 "definition": {"queue": "all", "columns": ["number", "status", "expires"],
                                "filters": {"status": "Unterlagensichtung"%s},
                                "clauses": [{"join": "and", "grouped": false, "field": "expires", "op": "next", "value": "7", "value2": ""},
                                            {"join": "or", "grouped": true, "field": "queue", "op": "is", "value": "Unterlagensichtung"}],
                                "sort": {"key": "expires", "asc": true}}}"""
                .formatted(name, sharedWith == null ? "null" : "\"" + sharedWith + "\"", extra);
    }

    String create(RequestPostProcessor who, String body) throws Exception {
        String response = mvc.perform(post("/api/v1/queries").with(who).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return StrictJson.MAPPER.readTree(response).get("id").stringValue();
    }

    @Test
    void ownQueriesArePrivateUntilSharedWithARoleAndOnlyTheOwnerMayChangeThem() throws Exception {
        String id = create(ANNA, body("Fristen diese Woche", null, ""));
        mvc.perform(get("/api/v1/queries").with(ANNA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.own[0].name").value("Fristen diese Woche"))
                .andExpect(jsonPath("$.own[0].editable").value(true))
                .andExpect(jsonPath("$.own[0].definition.clauses[1].grouped").value(true))
                .andExpect(jsonPath("$.own[0].definition.sort.key").value("expires"));
        mvc.perform(get("/api/v1/queries").with(BEN)).andExpect(jsonPath("$.shared[?(@.id == '" + id + "')]").isEmpty());

        // shared with the assessor role, ben sees it read only, carla from release does not
        mvc.perform(put("/api/v1/queries/" + id).with(ANNA).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Fristen diese Woche", "gutachter", "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharedWith").value("gutachter"));
        mvc.perform(get("/api/v1/queries").with(BEN))
                .andExpect(jsonPath("$.shared[?(@.id == '" + id + "')].owner").value("q.anna"))
                .andExpect(jsonPath("$.shared[?(@.id == '" + id + "')].editable").value(false));
        mvc.perform(get("/api/v1/queries").with(CARLA)).andExpect(jsonPath("$.shared[?(@.id == '" + id + "')]").isEmpty());

        // only anna can change and delete, for ben the query does not exist for that
        mvc.perform(put("/api/v1/queries/" + id).with(BEN).contentType(MediaType.APPLICATION_JSON)
                .content(body("Übernommen", null, ""))).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/queries/" + id).with(BEN)).andExpect(status().isNotFound());

        // names are unique per account but ben may use the same name
        mvc.perform(post("/api/v1/queries").with(ANNA).contentType(MediaType.APPLICATION_JSON)
                .content(body("Fristen diese Woche", null, ""))).andExpect(status().isConflict());
        create(BEN, body("Fristen diese Woche", null, ""));

        mvc.perform(delete("/api/v1/queries/" + id).with(ANNA)).andExpect(status().isNoContent());
        assertThat(jdbc.sql("select count(*) from workflow.saved_query where query_id = cast(:id as uuid)").param("id", id)
                .query(Integer.class).single()).isZero();
    }

    @Test
    void namesAreNeverStoredAndInvalidDefinitionsAreRejected() throws Exception {
        // a filter or condition on the person name is rejected and not silently cut
        mvc.perform(post("/api/v1/queries").with(ANNA).contentType(MediaType.APPLICATION_JSON)
                .content(body("Mit Namen", null, ", \"subject\": \"Kessler\""))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/queries").with(ANNA).contentType(MediaType.APPLICATION_JSON)
                .content(body("Mit Namen 2", null, "").replace("\"field\": \"queue\"", "\"field\": \"subject\"")))
                .andExpect(status().isBadRequest());
        // operator does not fit the field, unknown column, foreign role for sharing, no role
        mvc.perform(post("/api/v1/queries").with(ANNA).contentType(MediaType.APPLICATION_JSON)
                .content(body("Op", null, "").replace("\"op\": \"next\"", "\"op\": \"contains\""))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/queries").with(ANNA).contentType(MediaType.APPLICATION_JSON)
                .content(body("Spalte", null, "").replace("\"expires\"]", "\"erfunden\"]"))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/queries").with(ANNA).contentType(MediaType.APPLICATION_JSON)
                .content(body("Fremde Rolle", "freigabe", ""))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/queries").with(WorkflowIntegrationTest.HOST)).andExpect(status().isNotFound());
        assertThat(jdbc.sql("select count(*) from workflow.saved_query where definition::text like '%Kessler%'")
                .query(Integer.class).single()).isZero();
    }
}
