package de.normacase.knowledge;

import java.util.List;
import java.util.Optional;

/** access to the loaded knowledge releases */
public interface KnowledgeCatalog {

    Optional<KnowledgeRelease> release(String releaseId);

    List<KnowledgeRelease> releases();

    /**
     * synthetic example of a release as case input, JSON, as listed under {@code examples} in
     * {@code presentation.de-DE.json}
     * examples are demo and test material, not case files
     */
    default Optional<String> example(String releaseId, String exampleId) {
        return Optional.empty();
    }

    /** examples of a release with label and documented outcome from {@code examples/expected-outcomes.json} */
    default List<Example> examples(String releaseId) {
        return List.of();
    }

    record Example(String id, String label, String expectedOutcome) {
    }
}
