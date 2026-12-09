package app.retrofit.knowledge;

/// How near a chunk the search found lies to the query, in two bands rather than a score: within the close distance
/// it is a close match, beyond it, up to the search's maximum distance, a loose one (knowledge ADR 0011). Public
/// because [KnowledgeChunk] and [KnowledgeResult] carry it.
public enum KnowledgeMatch {

	CLOSE, LOOSE

}
