package app.retrofit.chat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;

import app.retrofit.ticket.TicketRefusal;
import app.retrofit.ticket.TicketRefusedException;

/// The proposed actions of one [Conversation], which creates them with its clock and its notes (chat ADR 0012). A
/// write tool proposes; only the user's confirmation runs the write, as the session's user and without the model. A
/// decided proposed action keeps its outcome, so a repeated confirmation answers it again, and the decision adds a note
/// to the conversation's memory for the next turn. One left undecided for [#TIME_TO_DECIDE] has expired.
///
/// Like memory, proposed actions belong to one app instance and to their conversation: a restart, or the conversation
/// idling past `retrofit.chat.conversation-idle-timeout`, forgets them, and their proposal ids answer expired.
final class ProposedActions {

	static final Duration TIME_TO_DECIDE = Duration.ofMinutes(15);

	private final Clock clock;

	private final Consumer<Message> notes;

	private final Map<UUID, Proposal> proposals = new ConcurrentHashMap<>();

	ProposedActions(Clock clock, Consumer<Message> notes) {
		this.clock = clock;
		this.notes = notes;
	}

	/// The write a confirmation runs as the session's user, which answers the reference of the ticket it wrote. A write
	/// that creates something sends `proposalId` as its `Idempotency-Key` (chat ADR 0012).
	@FunctionalInterface
	interface Write {

		String run(UUID callerId, UUID proposalId);

	}

	/// Stores `action` of the turn `turnId`, which `write` performs, and returns the event that shows it to the user.
	/// It supersedes the proposed actions still waiting from earlier turns of the same operation on the same ticket, so
	/// a corrected one cannot be confirmed together with the first; a raise supersedes the raises still waiting, and a
	/// comment the comments still waiting on its ticket for the same readers, so a public reply leaves an internal note
	/// waiting.
	ChatEvent.Confirmation propose(UUID turnId, ProposedAction action, Write write) {
		var now = clock.instant();
		var superseded = proposals.entrySet().stream()
				.filter(entry -> !entry.getValue().turn().equals(turnId)
						&& sameIntent(entry.getValue().action(), action) && entry.getValue().supersede(now))
				.map(Map.Entry::getKey)
				.toList();
		var id = UUID.randomUUID();
		var expiresAt = now.plus(TIME_TO_DECIDE);
		proposals.put(id, new Proposal(turnId, action, write, expiresAt));
		return new ChatEvent.Confirmation(id, action, expiresAt, superseded);
	}

	/// The proposed action `proposalId`, if the conversation holds one.
	Optional<ProposedAction> action(UUID proposalId) {
		return Optional.ofNullable(proposals.get(proposalId)).map(Proposal::action);
	}

	ProposalOutcome confirm(UUID callerId, UUID proposalId) {
		return decide(proposalId, proposal -> run(proposal, callerId, proposalId));
	}

	ProposalOutcome reject(UUID proposalId) {
		return decide(proposalId, _ -> new ProposalOutcome.Rejected());
	}

	/// Decides the proposed action `proposalId` as refused with `code` without running its write, as a confirmation
	/// while support staff have stopped the chat's actions is (chat ADR 0022).
	ProposalOutcome refuse(UUID proposalId, String code) {
		return decide(proposalId, _ -> new ProposalOutcome.Refused(code));
	}

	/// Decides the proposed action `proposalId` by `decision`, unless it was decided before: then it answers the
	/// outcome it was decided with. A proposal id the conversation does not hold answers [ProposalOutcome.Expired].
	private ProposalOutcome decide(UUID proposalId, Function<Proposal, ProposalOutcome> decision) {
		var proposal = proposals.get(proposalId);
		if (proposal == null) {
			return new ProposalOutcome.Expired();
		}
		return proposal.decide(clock.instant(), () -> decision.apply(proposal),
				outcome -> notes.accept(note(proposal.action(), outcome)));
	}

	private static boolean sameIntent(ProposedAction earlier, ProposedAction later) {
		return switch (later) {
			case ProposedAction.Raise _ -> earlier instanceof ProposedAction.Raise;
			case ProposedAction.Close close ->
				earlier instanceof ProposedAction.Close earlierClose
						&& earlierClose.reference().equals(close.reference());
			case ProposedAction.Comment comment ->
				earlier instanceof ProposedAction.Comment earlierComment
						&& earlierComment.reference().equals(comment.reference())
						&& earlierComment.internal() == comment.internal();
		};
	}

	private static ProposalOutcome run(Proposal proposal, UUID callerId, UUID proposalId) {
		try {
			return new ProposalOutcome.Done(proposal.write().run(callerId, proposalId));
		}
		catch (TicketRefusedException ex) {
			return switch (ex.refusal()) {
				case TicketRefusal.Modified _ -> new ProposalOutcome.Conflict();
				case TicketRefusal.NotFound _, TicketRefusal.NotForCaller _, TicketRefusal.NotInState _,
						TicketRefusal.Invalid _ -> new ProposalOutcome.Refused(ex.typeSlug());
			};
		}
	}

	/// The note the model reads in the next turn, as the application's message in the user's turn, like the context
	/// block: the user decided, not the model.
	private static UserMessage note(ProposedAction action, ProposalOutcome outcome) {
		var intent = switch (action) {
			case ProposedAction.Raise _ -> "raising a ticket";
			case ProposedAction.Close close -> "closing " + close.reference();
			case ProposedAction.Comment comment ->
				(comment.internal() ? "adding an internal note to " : "commenting on ") + comment.reference();
		};
		var done = switch (action) {
			case ProposedAction.Raise _ -> "raised";
			case ProposedAction.Close _ -> "closed";
			case ProposedAction.Comment comment -> comment.internal() ? "given an internal note" : "commented on";
		};
		var text = switch (outcome) {
			case ProposalOutcome.Superseded _ -> "The proposal to " + intent + " was replaced, so nothing was done.";
			case ProposalOutcome.Expired _ -> "The proposal to " + intent + " expired, so nothing was done.";
			case ProposalOutcome.Done(var reference) -> "The user confirmed: " + reference + " was " + done + ".";
			case ProposalOutcome.Rejected _ -> "The user rejected " + intent + ", so nothing was done.";
			case ProposalOutcome.Conflict _ ->
				"The user confirmed " + intent + ", but the ticket had changed since, so nothing was done.";
			case ProposalOutcome.Refused refused ->
				"The user confirmed " + intent + ", but it was refused (" + refused.code() + "), so nothing was done.";
		};
		return new UserMessage("<note>" + text + "</note>");
	}

	/// One proposed action, waiting until its first decision and keeping that decision's outcome afterwards.
	private static final class Proposal {

		private final UUID turn;

		private final ProposedAction action;

		private final Write write;

		private final Instant expiresAt;

		private @Nullable ProposalOutcome outcome;

		Proposal(UUID turn, ProposedAction action, Write write, Instant expiresAt) {
			this.turn = turn;
			this.action = action;
			this.write = write;
			this.expiresAt = expiresAt;
		}

		UUID turn() {
			return turn;
		}

		ProposedAction action() {
			return action;
		}

		Write write() {
			return write;
		}

		/// Decides by `decision` while undecided at `now`, or as expired once the time to decide has passed, telling
		/// `decided` the outcome, and answers the outcome. A second confirmation waits for the first one's write, so a
		/// double click runs it once.
		synchronized ProposalOutcome decide(Instant now, Supplier<ProposalOutcome> decision,
				Consumer<ProposalOutcome> decided) {
			if (outcome == null) {
				outcome = now.isBefore(expiresAt) ? decision.get() : new ProposalOutcome.Expired();
				decided.accept(outcome);
			}
			return outcome;
		}

		/// Decides as superseded at `now` while still waiting, and tells whether it did.
		synchronized boolean supersede(Instant now) {
			if (outcome != null || !now.isBefore(expiresAt)) {
				return false;
			}
			outcome = new ProposalOutcome.Superseded();
			return true;
		}

	}

}
