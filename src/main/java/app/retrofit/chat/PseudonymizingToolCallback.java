package app.retrofit.chat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import app.retrofit.ticket.AuditedField;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/// A tool that runs with the values of the placeholders the model passes it, and whose result the model reads with its
/// personal data replaced by placeholders: the conversation's, which the [ChatTurn] in the tool context holds (chat
/// ADR 0009).
///
/// A person a result names in one of [#PEOPLE] with their id beside it, as `authorId` is beside `author`, gets a
/// placeholder of their own. The ids stop here: no result reaches the model with one, whether the turn protects
/// personal data or not. When the model passes the placeholder of a person back, the tool gets the name as its
/// argument and the person through [#person], for that call only.
///
/// The people a result names without an id, a field of [#PEOPLE] alone and the assignees of an assignee change, are
/// persons too, and every name is replaced in the result's other texts, as written. So is the full display name of
/// every person the turn's directory holds, in any text of the result; a full name one person of the directory has is
/// that person, as if the result gave their id. Nothing else is looked for: an e-mail address or a phone number is
/// the gateway's (chat ADR 0017). Which of this a turn does is the [ChatTurn]'s to say: one that does not protect
/// personal data leaves the people as the result names them (chat ADR 0018).
final class PseudonymizingToolCallback implements ToolCallback {

	/// The fields of [TicketLine], [TicketLookup] and [TicketAssignment] that name a person.
	static final Set<String> PEOPLE = Set.of("author", "assignee", "actor");

	/// The fields that hold the id of the person the field of [#PEOPLE] beside them names.
	private static final Set<String> IDS = PEOPLE.stream().map(PseudonymizingToolCallback::idOf)
			.collect(Collectors.toUnmodifiableSet());

	/// The fields of a [TicketLookup.Change] of the assignee that name the assignees before and after it.
	private static final Set<String> ASSIGNEES = Set.of("oldValue", "newValue");

	private static final String ARGUMENT_PEOPLE = "retrofit.chat.argument-people";

	private final ToolCallback tool;

	private final JsonMapper json;

	PseudonymizingToolCallback(ToolCallback tool, JsonMapper json) {
		this.tool = tool;
		this.json = json;
	}

	@Override
	public ToolDefinition getToolDefinition() {
		return tool.getToolDefinition();
	}

	@Override
	public ToolMetadata getToolMetadata() {
		return tool.getToolMetadata();
	}

	@Override
	public String call(String toolInput) {
		return call(toolInput, new ToolContext(Map.of()));
	}

	@Override
	public String call(String toolInput, ToolContext toolContext) {
		var turn = ChatTurn.of(toolContext);
		var result = json.readTree(call(toolInput, toolContext, turn));
		var texts = turn.forModel(texts(result), named(result));
		return json.writeValueAsString(read(result, turn, texts.iterator()));
	}

	/// The person the argument `value` of the running call stands for, when the model passed it as the placeholder of
	/// a person, and `null` when it passed a name or the placeholder of a name alone.
	static @Nullable UUID person(ToolContext toolContext, String value) {
		return toolContext.getContext().get(ARGUMENT_PEOPLE) instanceof Map<?, ?> people
				&& people.get(value) instanceof UUID id ? id : null;
	}

	/// Arguments that are not a JSON object go to the tool as they are, which refuses them as it would without
	/// placeholders.
	private String call(String toolInput, ToolContext toolContext, ChatTurn turn) {
		var arguments = ToolCallArguments.parse(json, toolInput).orElse(null);
		if (arguments == null) {
			return tool.call(toolInput, toolContext);
		}
		var context = new HashMap<>(toolContext.getContext());
		context.put(ARGUMENT_PEOPLE, people(arguments, turn));
		return tool.call(json.writeValueAsString(restore(arguments, turn)), new ToolContext(context));
	}

	/// The arguments with the values of the placeholders the model wrote in them.
	static JsonNode restore(JsonNode node, ChatTurn turn) {
		return switch (node) {
			case StringNode text -> StringNode.valueOf(turn.fromModel(text.asString()));
			case ObjectNode object -> {
				var copy = object.objectNode();
				object.properties().forEach(property -> copy.set(property.getKey(), restore(property.getValue(), turn)));
				yield copy;
			}
			case ArrayNode array -> {
				var copy = array.arrayNode();
				array.values().forEach(element -> copy.add(restore(element, turn)));
				yield copy;
			}
			default -> node;
		};
	}

	/// The person behind each argument that is one placeholder, by the name the argument is restored to. A name two
	/// such arguments share stands for neither, so the tool looks it up.
	private static Map<String, UUID> people(JsonNode arguments, ChatTurn turn) {
		var people = new HashMap<String, Set<UUID>>();
		for (var text : strings(arguments)) {
			var person = turn.personBehind(text);
			if (person != null) {
				people.computeIfAbsent(turn.fromModel(text), _ -> new HashSet<>()).add(person);
			}
		}
		return people.entrySet().stream().filter(entry -> entry.getValue().size() == 1)
				.collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().iterator().next()));
	}

	/// The people `node` names in its own fields, with the id beside the name where there is one.
	private static List<Named> named(JsonNode node) {
		var named = new ArrayList<Named>();
		if (node instanceof ObjectNode object) {
			var field = object.get("field");
			var assigneeChange = field != null && field.isString()
					&& field.asString().equals(AuditedField.ASSIGNEE.name());
			for (var property : object.properties()) {
				var key = property.getKey();
				var namesPerson = PEOPLE.contains(key) || assigneeChange && ASSIGNEES.contains(key);
				if (namesPerson && property.getValue().isString()) {
					named.add(new Named(personId(object, key), property.getValue().asString()));
				}
			}
		}
		node.values().forEach(child -> named.addAll(named(child)));
		return named;
	}

	/// The id beside the field `key` of `object`, when the field is one of [#PEOPLE] and names a person by id.
	private static @Nullable UUID personId(ObjectNode object, String key) {
		var id = PEOPLE.contains(key) ? object.get(idOf(key)) : null;
		return id != null && id.isString() && object.get(key).isString() ? UUID.fromString(id.asString()) : null;
	}

	private static String idOf(String person) {
		return person + "Id";
	}

	private static List<String> strings(JsonNode node) {
		var strings = new ArrayList<String>();
		if (node.isString()) {
			strings.add(node.asString());
		}
		node.values().forEach(child -> strings.addAll(strings(child)));
		return strings;
	}

	/// The texts of a result that the placeholders replace in: every string but the ids and the names that have one, which
	/// [#read] replaces by the person's placeholder.
	private static List<String> texts(JsonNode node) {
		var texts = new ArrayList<String>();
		collect(node, texts);
		return texts;
	}

	private static void collect(JsonNode node, List<String> texts) {
		switch (node) {
			case StringNode text -> texts.add(text.asString());
			case ObjectNode object -> object.properties().forEach(property -> {
				if (!IDS.contains(property.getKey()) && personId(object, property.getKey()) == null) {
					collect(property.getValue(), texts);
				}
			});
			default -> node.values().forEach(child -> collect(child, texts));
		}
	}

	/// The result as the model reads it: without the ids, a name that has one as the turn gives its person, and its
	/// other texts taken, in the order [#collect] found them, from `texts`.
	private static JsonNode read(JsonNode node, ChatTurn turn, Iterator<String> texts) {
		return switch (node) {
			case StringNode _ -> StringNode.valueOf(texts.next());
			case ObjectNode object -> {
				var copy = object.objectNode();
				object.properties().forEach(property -> {
					var key = property.getKey();
					var id = personId(object, key);
					if (id != null) {
						copy.set(key, StringNode.valueOf(turn.forModel(id, property.getValue().asString())));
					}
					else if (!IDS.contains(key)) {
						copy.set(key, read(property.getValue(), turn, texts));
					}
				});
				yield copy;
			}
			case ArrayNode array -> {
				var copy = array.arrayNode();
				array.values().forEach(element -> copy.add(read(element, turn, texts)));
				yield copy;
			}
			default -> node;
		};
	}

	/// A person a result names, by `id` when the result gives one.
	record Named(@Nullable UUID id, String name) {
	}

}
