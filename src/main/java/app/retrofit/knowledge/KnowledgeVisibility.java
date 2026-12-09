package app.retrofit.knowledge;

/// Who may read a source, flattened for the wire: the `organizationId` beside it names the organization of
/// `ORGANIZATION`. Public because [KnowledgeResult] carries it.
public enum KnowledgeVisibility {

	PUBLIC, INTERNAL, ORGANIZATION

}
