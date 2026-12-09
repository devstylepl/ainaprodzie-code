package app.retrofit.knowledge;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import app.retrofit.knowledge.KnowledgeChunks.EmbeddedSection;
import app.retrofit.knowledge.KnowledgeChunks.SourceKey;
import app.retrofit.knowledge.KnowledgeChunks.StoredSource;
import app.retrofit.knowledge.KnowledgeChunks.VisibilityChange;
import app.retrofit.knowledge.Source.Section;
import app.retrofit.organization.Organization;
import app.retrofit.organization.OrganizationAccess;
import app.retrofit.ticket.ResolvedTicket;
import app.retrofit.ticket.TicketQueries;

/// Reconciles the stored chunks with the sources (knowledge ADR 0003): a new source or one whose text changed is
/// embedded through [MaskedEmbedding] and stored again, an unchanged one is skipped, and the chunks of a removed
/// article or of a ticket that is no longer resolved or closed are deleted. A source's content hash takes in its
/// visibility and the embedding's version, so a new model or a new masking embeds every source again.
///
/// Removals and a new visibility or organization need neither Presidio nor the model, so they come first, in one
/// transaction, and always happen. A source whose visibility changed while its text did not gets the new visibility on
/// its stored chunks. One whose visibility changed together with its text loses its chunks until the new text is
/// embedded, so the old text is never read by an audience it was not stored for.
///
/// An article is flagged as superseded only while an article that supersedes it has chunks (knowledge ADR 0006), so a
/// topic keeps its old article until the new one can be found. The flags are set before the embedding, which clears
/// the flag of an article whose superseding article lost its chunks, and again after it, which flags the articles
/// superseded by one it stored; an article stored again in between gets its flag as it is stored.
///
/// A source whose text the embedding model refuses is skipped and logged, and the run goes on. When Presidio or the
/// model cannot be reached, the run stops there and logs it. Either way the sources it did not store keep their old
/// content hash, so the next run tries them again.
class KnowledgeImport {

	private static final Logger log = LoggerFactory.getLogger(KnowledgeImport.class);

	private final ArticleFiles articles;

	private final OrganizationAccess organizations;

	private final TicketQueries tickets;

	private final KnowledgeChunks chunks;

	private final MaskedEmbedding embedding;

	private final Clock clock;

	KnowledgeImport(ArticleFiles articles, OrganizationAccess organizations, TicketQueries tickets,
			KnowledgeChunks chunks, MaskedEmbedding embedding, Clock clock) {
		this.articles = articles;
		this.organizations = organizations;
		this.tickets = tickets;
		this.chunks = chunks;
		this.embedding = embedding;
		this.clock = clock;
	}

	void run() {
		var articleList = articles.read(organizationIds());
		var sources = sources(articleList);
		var stored = chunks.storedSources();
		var reconciliation = reconcile(sources, stored, embedding.version());
		chunks.deleteAndChangeVisibility(reconciliation.deleted(), reconciliation.visibilityChanges(), clock.instant());
		var supersession = new Supersession(articleList, stored.keySet(), reconciliation.deleted());
		chunks.markSuperseded(supersession.superseded(), clock.instant());
		var embedded = embedChanged(reconciliation.changed(), supersession);
		chunks.markSuperseded(supersession.superseded(), clock.instant());
		if (embedded > 0 || !reconciliation.visibilityChanges().isEmpty() || !reconciliation.deleted().isEmpty()) {
			log.info("Knowledge import: {} sources, {} embedded, {} with a new visibility, {} removed", sources.size(),
					embedded, reconciliation.visibilityChanges().size(), reconciliation.deleted().size());
		}
	}

	/// The articles, then the resolved and closed tickets.
	private List<Source> sources(List<ArticleFiles.Article> articleList) {
		return Stream.concat(articleList.stream().map(ArticleFiles.Article::source),
				tickets.resolvedTickets().stream().map(KnowledgeImport::source))
				.toList();
	}

	/// Compares the sources with the stored ones. A source whose visibility changed while its text did not is told
	/// apart by hashing it with its stored visibility, which gives the stored hash.
	private static Reconciliation reconcile(List<Source> sources, Map<SourceKey, StoredSource> stored,
			String embeddingVersion) {
		var current = new HashSet<SourceKey>();
		var deleted = new HashSet<SourceKey>();
		var visibilityChanges = new ArrayList<VisibilityChange>();
		var changed = new ArrayList<ChangedSource>();
		for (var source : sources) {
			var key = key(source);
			current.add(key);
			var storedSource = stored.get(key);
			var contentHash = source.contentHash(embeddingVersion);
			if (storedSource != null && contentHash.equals(storedSource.contentHash())) {
				continue;
			}
			if (storedSource == null || source.visibility().equals(storedSource.visibility())) {
				changed.add(new ChangedSource(source, contentHash));
			}
			else if (source.withVisibility(storedSource.visibility())
					.contentHash(embeddingVersion)
					.equals(storedSource.contentHash())) {
				visibilityChanges.add(new VisibilityChange(key, source.visibility(), contentHash));
			}
			else {
				deleted.add(key);
				changed.add(new ChangedSource(source, contentHash));
			}
		}
		stored.keySet().stream().filter(key -> !current.contains(key)).forEach(deleted::add);
		return new Reconciliation(deleted, visibilityChanges, changed);
	}

	/// Embeds and stores these sources in order, and returns how many it stored. A source whose text the model
	/// refuses is skipped; an outage stops the run at the source it reached.
	private int embedChanged(List<ChangedSource> changed, Supersession supersession) {
		var embedded = 0;
		for (var change : changed) {
			var source = change.source();
			MaskedEmbedding.Result result;
			try {
				result = embedding.embed(source.sections().stream().map(source::embeddingInput).toList());
			}
			catch (KnowledgeUnavailable ex) {
				log.warn("The knowledge import stopped at {} {} and tries again on its next run: {}", source.kind(),
						source.id(), ex.getMessage());
				return embedded;
			}
			switch (result) {
				case MaskedEmbedding.Refused refused -> log.warn("The knowledge import skipped {} {}, whose text the "
						+ "embedding model refused, and tries it again on its next run: {}", source.kind(), source.id(),
						refused.failure());
				case MaskedEmbedding.Embedded(var maskedTexts, var vectors) -> {
					chunks.replace(source, change.contentHash(), supersession.isSuperseded(source),
							sections(source, maskedTexts, vectors), embedding.model(), clock.instant());
					supersession.markStored(source);
					embedded++;
				}
			}
		}
		return embedded;
	}

	private static SourceKey key(Source source) {
		return new SourceKey(source.kind(), source.id());
	}

	/// Every organization's id by its name, which an article's front matter names.
	private Map<String, UUID> organizationIds() {
		return organizations.all().stream().collect(Collectors.toMap(Organization::name, Organization::id));
	}

	private static List<EmbeddedSection> sections(Source source, List<String> maskedTexts, List<float[]> vectors) {
		return IntStream.range(0, maskedTexts.size())
				.mapToObj(index -> new EmbeddedSection(source.sections().get(index), maskedTexts.get(index),
						vectors.get(index)))
				.toList();
	}

	/// A ticket is one chunk of its organization: title, description and resolution (knowledge ADR 0003).
	private static Source source(ResolvedTicket ticket) {
		return new Source(SourceKind.TICKET, ticket.reference(), new Visibility.Organization(ticket.organizationId()),
				ticket.title(), null, ticket.updatedAt().atOffset(ZoneOffset.UTC).toLocalDate(),
				List.of(new Section(List.of(), ticket.description(), ticket.resolution())));
	}

	/// What a run does to the stored chunks: `deleted` loses its chunks before the embedding, the sources of
	/// `visibilityChanges` keep theirs with a new visibility, and `changed` is embedded, in order.
	private record Reconciliation(Set<SourceKey> deleted, List<VisibilityChange> visibilityChanges,
			List<ChangedSource> changed) {
	}

	/// A source to embed, with the content hash its chunks get.
	private record ChangedSource(Source source, String contentHash) {
	}

	/// Which articles are superseded: those that an article with chunks supersedes. It learns which articles have
	/// chunks as the run stores them.
	private static final class Supersession {

		/// For each article that another names in `supersedes`, the ids of the articles that name it.
		private final Map<String, Set<String>> supersededBy = new HashMap<>();

		private final Set<String> withChunks;

		/// `stored` are the sources that had chunks when the run started, `deleted` those it deleted since.
		Supersession(List<ArticleFiles.Article> articleList, Set<SourceKey> stored, Set<SourceKey> deleted) {
			for (var article : articleList) {
				var supersedes = article.supersedes();
				if (supersedes != null) {
					supersededBy.computeIfAbsent(supersedes, _ -> new HashSet<>()).add(article.source().id());
				}
			}
			this.withChunks = stored.stream()
					.filter(key -> key.kind() == SourceKind.ARTICLE && !deleted.contains(key))
					.map(SourceKey::id)
					.collect(Collectors.toCollection(HashSet::new));
		}

		boolean isSuperseded(Source source) {
			return source.kind() == SourceKind.ARTICLE && isSuperseded(source.id());
		}

		void markStored(Source source) {
			if (source.kind() == SourceKind.ARTICLE) {
				withChunks.add(source.id());
			}
		}

		/// The ids of every superseded article.
		Set<String> superseded() {
			return supersededBy.keySet().stream().filter(this::isSuperseded).collect(Collectors.toSet());
		}

		private boolean isSuperseded(String articleId) {
			return supersededBy.getOrDefault(articleId, Set.of()).stream().anyMatch(withChunks::contains);
		}

	}

}
