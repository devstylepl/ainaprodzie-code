package app.retrofit.knowledge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/// The articles: Markdown files with front matter (knowledge ADR 0003). An article that cannot be read as one, such
/// as one naming an unknown organization or visibility, is skipped and logged, and so is every article that shares
/// its id with another.
final class ArticleFiles {

	/// Where the app's own articles live.
	static final String CORPUS = "classpath:knowledge/*.md";

	private static final Logger log = LoggerFactory.getLogger(ArticleFiles.class);

	private static final Set<String> KEYS = Set.of("id", "title", "collection", "visibility", "organization", "updated",
			"supersedes");

	private static final Pattern ID = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

	private static final Pattern FRONT_MATTER = Pattern.compile("\\A---\\n(.*?)\\n---\\n(.*)\\z", Pattern.DOTALL);

	private final String location;

	/// `location` is a resource pattern, such as [#CORPUS].
	ArticleFiles(String location) {
		this.location = location;
	}

	/// Every readable article, in the order of their file names. `organizations` maps an organization's name, as the
	/// front matter spells it, to its id.
	List<Article> read(Map<String, UUID> organizations) {
		var articles = new ArrayList<Article>();
		for (var resource : resources()) {
			try {
				articles.add(parse(content(resource), organizations));
			}
			catch (InvalidArticle ex) {
				log.warn("Skipped the article {}: {}", resource.getFilename(), ex.getMessage());
			}
		}
		var ids = articles.stream().collect(Collectors.groupingBy(article -> article.source().id(),
				Collectors.counting()));
		ids.forEach((id, count) -> {
			if (count > 1) {
				log.warn("Skipped the {} articles with the id {}: an id names one article", count, id);
			}
		});
		return articles.stream().filter(article -> ids.get(article.source().id()) == 1).toList();
	}

	private List<Resource> resources() {
		try {
			return List.of(new PathMatchingResourcePatternResolver().getResources(location)).stream()
					.sorted(Comparator.comparing(resource -> Objects.requireNonNullElse(resource.getFilename(), "")))
					.toList();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("The articles at " + location + " cannot be listed", ex);
		}
	}

	private static String content(Resource resource) {
		try {
			return resource.getContentAsString(StandardCharsets.UTF_8).replace("\r\n", "\n");
		}
		catch (IOException ex) {
			throw new UncheckedIOException("The article " + resource.getFilename() + " cannot be read", ex);
		}
	}

	private static Article parse(String content, Map<String, UUID> organizations) {
		var parts = FRONT_MATTER.matcher(content);
		if (!parts.matches()) {
			throw new InvalidArticle("no front matter between two --- lines at the top");
		}
		var front = frontMatter(parts.group(1));
		var unknown = front.keySet().stream().filter(key -> !KEYS.contains(key)).sorted().toList();
		if (!unknown.isEmpty()) {
			throw new InvalidArticle("unknown front matter " + unknown + ", expected " + KEYS);
		}
		var id = required(front, "id");
		if (!ID.matcher(id).matches()) {
			throw new InvalidArticle("the id " + id + " is not lowercase words joined by hyphens");
		}
		var visibility = visibility(required(front, "visibility"), optional(front, "organization"), organizations);
		var sections = ArticleSections.split(parts.group(2));
		if (sections.isEmpty()) {
			throw new InvalidArticle("the article has no text");
		}
		var source = new Source(SourceKind.ARTICLE, id, visibility, required(front, "title"),
				required(front, "collection"), updated(front.get("updated")), sections);
		return new Article(source, optional(front, "supersedes"));
	}

	private static Map<String, Object> frontMatter(String yaml) {
		try {
			if (new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml) instanceof Map<?, ?> map) {
				return map.entrySet().stream()
						.filter(entry -> entry.getValue() != null)
						.collect(Collectors.toMap(entry -> String.valueOf(entry.getKey()), Map.Entry::getValue));
			}
			throw new InvalidArticle("the front matter is not a list of keys and values");
		}
		catch (YAMLException ex) {
			throw new InvalidArticle("the front matter is not YAML: " + ex.getMessage());
		}
	}

	private static Visibility visibility(String name, @Nullable String organization,
			Map<String, UUID> organizations) {
		var kind = Arrays.stream(KnowledgeVisibility.values())
				.filter(candidate -> candidate.name().equals(name))
				.findFirst()
				.orElseThrow(() -> new InvalidArticle("the visibility " + name + " is none of "
						+ Arrays.toString(KnowledgeVisibility.values())));
		var organizationId = organization == null ? null : organizations.get(organization);
		if (organization != null && organizationId == null) {
			throw new InvalidArticle("the organization " + organization + " does not exist");
		}
		try {
			return Visibility.of(kind, organizationId);
		}
		catch (IllegalArgumentException ex) {
			throw new InvalidArticle(ex.getMessage());
		}
	}

	/// YAML reads an unquoted `2026-09-01` as a timestamp at midnight UTC, a quoted one as text.
	private static LocalDate updated(@Nullable Object value) {
		try {
			return switch (value) {
				case Date date -> date.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
				case String text -> LocalDate.parse(text);
				case null -> throw new InvalidArticle("the front matter has no updated");
				default -> throw new InvalidArticle("updated is not a date such as 2026-09-01");
			};
		}
		catch (DateTimeParseException ex) {
			throw new InvalidArticle("updated is not a date such as 2026-09-01");
		}
	}

	private static String required(Map<String, Object> front, String key) {
		var value = optional(front, key);
		if (value == null) {
			throw new InvalidArticle("the front matter has no " + key);
		}
		return value;
	}

	private static @Nullable String optional(Map<String, Object> front, String key) {
		var value = front.get(key);
		if (value == null) {
			return null;
		}
		var text = String.valueOf(value).strip();
		return text.isEmpty() ? null : text;
	}

	/// A readable article: its source, and the id of the article it replaces, if any (knowledge ADR 0006).
	record Article(Source source, @Nullable String supersedes) {
	}

	private static final class InvalidArticle extends RuntimeException {

		InvalidArticle(String message) {
			super(message);
		}

	}

}
