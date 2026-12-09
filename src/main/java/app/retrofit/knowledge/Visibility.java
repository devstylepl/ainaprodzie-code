package app.retrofit.knowledge;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

/// Who may read a source (knowledge ADR 0002): everyone, support staff only, or one organization's customers and
/// support staff. Public because [KnowledgeChunk] carries it.
///
/// The one mapping between it and its flat form, a [KnowledgeVisibility] with an organization's id beside it, in which
/// the stored chunks, the articles' front matter and the API name it.
public sealed interface Visibility {

	/// The visibility of `kind`, which names `organizationId` exactly when the kind is `ORGANIZATION`.
	static Visibility of(KnowledgeVisibility kind, @Nullable UUID organizationId) {
		if (kind != KnowledgeVisibility.ORGANIZATION && organizationId != null) {
			throw new IllegalArgumentException("only the visibility ORGANIZATION names an organization");
		}
		return switch (kind) {
			case PUBLIC -> new Public();
			case INTERNAL -> new Internal();
			case ORGANIZATION -> {
				if (organizationId == null) {
					throw new IllegalArgumentException("the visibility ORGANIZATION names its organization");
				}
				yield new Organization(organizationId);
			}
		};
	}

	KnowledgeVisibility kind();

	/// The organization whose customers may read the source; `null` unless the kind is `ORGANIZATION`.
	default @Nullable UUID organizationId() {
		return null;
	}

	record Public() implements Visibility {

		@Override
		public KnowledgeVisibility kind() {
			return KnowledgeVisibility.PUBLIC;
		}

	}

	record Internal() implements Visibility {

		@Override
		public KnowledgeVisibility kind() {
			return KnowledgeVisibility.INTERNAL;
		}

	}

	record Organization(UUID organizationId) implements Visibility {

		@Override
		public KnowledgeVisibility kind() {
			return KnowledgeVisibility.ORGANIZATION;
		}

	}

}
