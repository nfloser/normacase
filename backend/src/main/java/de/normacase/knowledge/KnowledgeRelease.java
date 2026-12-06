package de.normacase.knowledge;

/**
 * loaded immutable release with content hash of the source file and optional german labels,
 * {@code presentation.de-DE.json}
 * labels never affect the outcome
 */
public record KnowledgeRelease(KnowledgePack pack, String contentSha256, String presentationJson) {

    public String releaseId() {
        return pack.manifest().releaseId();
    }
}
