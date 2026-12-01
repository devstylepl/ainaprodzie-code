package app.retrofit.chat;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.Message;

/// What the process holds of one conversation next to its memory: its placeholders (chat ADR 0009) and its proposed
/// actions (chat ADR 0012), which live as long as the memory does. [ChatService] keeps one per memory key until the
/// conversation is deleted or nobody uses it for `retrofit.chat.conversation-idle-timeout` (chat ADR 0005); a turn
/// still streaming then, or a confirmation still running, writes nothing more.
///
/// Every memory write of the conversation goes through here under one lock, since the memory reads, changes and saves
/// the whole list. A note about a decision waits for the turns still streaming and follows their question and answer,
/// so memory keeps them in the order the user saw them; a turn that fails lets the waiting notes in all the same.
final class Conversation {

	private final String key;

	private final ChatMemory memory;

	private final Pseudonyms pseudonyms = new Pseudonyms();

	private final ProposedActions proposals;

	private final List<Message> waitingNotes = new ArrayList<>();

	private int streamingTurns;

	private boolean forgotten;

	private Instant lastUsed;

	/// A conversation first used now, whose proposed actions expire by `clock`.
	Conversation(String key, ChatMemory memory, Clock clock) {
		this.key = key;
		this.memory = memory;
		this.proposals = new ProposedActions(clock, this::note);
		this.lastUsed = clock.instant();
	}

	/// A question was asked or a proposed action decided at `at`.
	synchronized void used(Instant at) {
		lastUsed = at;
	}

	synchronized Instant lastUsed() {
		return lastUsed;
	}

	Pseudonyms pseudonyms() {
		return pseudonyms;
	}

	ProposedActions proposals() {
		return proposals;
	}

	synchronized List<Message> remembered() {
		return memory.get(key);
	}

	synchronized void turnStarted() {
		streamingTurns++;
	}

	/// A complete turn's question and answer.
	synchronized void remember(List<Message> turn) {
		if (!forgotten) {
			memory.add(key, turn);
		}
	}

	/// Lets in the notes that waited for the turns still streaming once the last of them has ended, however it ended.
	synchronized void turnEnded() {
		streamingTurns--;
		if (streamingTurns == 0 && !waitingNotes.isEmpty()) {
			if (!forgotten) {
				memory.add(key, List.copyOf(waitingNotes));
			}
			waitingNotes.clear();
		}
	}

	synchronized void note(Message note) {
		if (forgotten) {
			return;
		}
		if (streamingTurns > 0) {
			waitingNotes.add(note);
		}
		else {
			memory.add(key, List.of(note));
		}
	}

	synchronized void forget() {
		forgotten = true;
		waitingNotes.clear();
		memory.clear(key);
	}

}
