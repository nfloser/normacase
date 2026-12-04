package de.normacase.workflow;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.normacase.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Ansicht der Prüfwerkstatt je Konto statt im Browser. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ViewPreferenceIntegrationTest {

    @Autowired
    MockMvc mvc;

    static final RequestPostProcessor DORA = WorkflowIntegrationTest.as("v.dora", "gutachter");
    static final RequestPostProcessor EMIL = WorkflowIntegrationTest.as("v.emil", "freigabe");

    static String settings(String extra) {
        return """
                {"settings": {"columns": ["number", "expires", "status"], "rowColors": false, "previewPosition": "right",
                              "previewSize": 60, "density": "compact", "sort": {"key": "expires", "asc": false}%s}}""".formatted(extra);
    }

    @Test
    void viewBelongsToTheAccountAndCanBeReset() throws Exception {
        mvc.perform(get("/api/v1/preferences/view").with(DORA)).andExpect(status().isOk()).andExpect(jsonPath("$.settings").isEmpty());
        mvc.perform(put("/api/v1/preferences/view").with(DORA).contentType(MediaType.APPLICATION_JSON).content(settings("")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.rowColors").value(false));
        mvc.perform(get("/api/v1/preferences/view").with(DORA))
                .andExpect(jsonPath("$.settings.columns[1]").value("expires"))
                .andExpect(jsonPath("$.settings.previewSize").value(60))
                .andExpect(jsonPath("$.settings.sort.asc").value(false));
        // Ein anderes Konto sieht davon nichts.
        mvc.perform(get("/api/v1/preferences/view").with(EMIL)).andExpect(jsonPath("$.settings").isEmpty());
        mvc.perform(delete("/api/v1/preferences/view").with(DORA)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/preferences/view").with(DORA)).andExpect(jsonPath("$.settings").isEmpty());
    }

    @Test
    void onlyKnownDisplaySettingsAreAccepted() throws Exception {
        for (String bad : new String[] {
                settings(", \"queries\": []"),
                settings("").replace("\"previewSize\": 60", "\"previewSize\": 90"),
                settings("").replace("\"expires\", \"status\"", "\"expires\", \"expires\""),
                settings("").replace("\"density\": \"compact\"", "\"density\": \"winzig\""),
                settings("").replace("\"key\": \"expires\"", "\"key\": \"diagnose\"")}) {
            mvc.perform(put("/api/v1/preferences/view").with(DORA).contentType(MediaType.APPLICATION_JSON).content(bad))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/preferences/view").with(WorkflowIntegrationTest.HOST)).andExpect(status().isNotFound());
    }
}
