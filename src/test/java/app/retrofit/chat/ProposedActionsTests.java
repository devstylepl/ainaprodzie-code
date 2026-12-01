package app.retrofit.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;

import app.retrofit.ShiftableClock;
import app.retrofit.ticket.TicketStatus;

/// The lifecycle of a conversation's proposed actions (chat ADR 0012), without the model, the stream or a ticket: a
/// write is a function the test watches, and the conversation's memory shows the notes its decisions leave. The
/// commands a confirmation runs are tested end to end in [ChatProposalsTests].
class ProposedActionsTests {

	private static final UUID CALLER = UUID.randomUUID();

	private static final Instant START = Instant.parse("2026-10-27T09:00:00Z");

	private final ShiftableClock clock = new ShiftableClock(Clock.fixed(START, ZoneOffset.UTC));

	private final Conversation conversation = new Conversation("a-conversation", MessageWindowChatMemory.builder().build(),
			clock);

	private final ProposedActions proposals = conversation.proposals();

	/// The writes that ran, as `caller:proposalId`.
	private final List<String> writes = new CopyOnWriteArrayList<>();

	@Test
	void aConfirmationRunsTheWriteAsTheCallerWithTheProposalIdAsItsKey() {
		var proposal = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));

		var outcome = proposals.confirm(CALLER, proposal.proposalId());

		assertThat(outcome).isEqualTo(new ProposalOutcome.Done("RET-1"));
		assertThat(writes).containsExactly(CALLER + ":" + proposal.proposalId());
	}

	/// A double click or a lost response repeats the confirmation, which answers the outcome already decided.
	@Test
	void aRepeatedConfirmationAnswersTheFirstOutcomeAndRunsTheWriteOnce() {
		var proposal = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		proposals.confirm(CALLER, proposal.proposalId());

		var outcome = proposals.confirm(CALLER, proposal.proposalId());

		assertThat(outcome).isEqualTo(new ProposalOutcome.Done("RET-1"));
		assertThat(writes).hasSize(1);
		assertThat(remembered()).hasSize(1);
	}

	/// A double click sends the second confirmation while the first one's write still runs: it waits for that write
	/// and answers its outcome.
	@Test
	void aConfirmationWhileTheFirstOnesWriteRunsWaitsForItAndRunsNoSecondWrite() throws Exception {
		var started = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var proposal = proposals.propose(UUID.randomUUID(), close("RET-1"), (caller, proposalId) -> {
			writes.add(caller + ":" + proposalId);
			started.countDown();
			await(release);
			return "RET-1";
		});
		var first = new FutureTask<>(() -> proposals.confirm(CALLER, proposal.proposalId()));
		var second = new FutureTask<>(() -> proposals.confirm(CALLER, proposal.proposalId()));
		Thread.ofPlatform().start(first);
		await(started);
		var secondThread = Thread.ofPlatform().start(second);
		while (!List.of(Thread.State.BLOCKED, Thread.State.TIMED_WAITING, Thread.State.TERMINATED)
				.contains(secondThread.getState())) {
			Thread.onSpinWait();
		}

		release.countDown();

		assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(new ProposalOutcome.Done("RET-1"));
		assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(new ProposalOutcome.Done("RET-1"));
		assertThat(writes).hasSize(1);
	}

	@Test
	void aRejectionWritesNothingAndARepeatedOneAnswersRejectedAgain() {
		var proposal = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));

		var first = proposals.reject(proposal.proposalId());
		var second = proposals.reject(proposal.proposalId());

		assertThat(first).isEqualTo(new ProposalOutcome.Rejected());
		assertThat(second).isEqualTo(new ProposalOutcome.Rejected());
		assertThat(proposals.confirm(CALLER, proposal.proposalId())).isEqualTo(new ProposalOutcome.Rejected());
		assertThat(writes).isEmpty();
	}

	/// A confirmation whose response was lost, or one made in another tab, leaves the card waiting; a rejection then
	/// answers the write that happened, never that nothing was written.
	@Test
	void aRejectionAfterAConfirmationAnswersDoneWithTheReference() {
		var proposal = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		proposals.confirm(CALLER, proposal.proposalId());

		var outcome = proposals.reject(proposal.proposalId());

		assertThat(outcome).isEqualTo(new ProposalOutcome.Done("RET-1"));
	}

	@Test
	void aProposalTheConversationDoesNotHoldHasExpired() {
		var unknown = UUID.randomUUID();

		assertThat(proposals.action(unknown)).isEmpty();
		assertThat(proposals.confirm(CALLER, unknown)).isEqualTo(new ProposalOutcome.Expired());
		assertThat(proposals.reject(unknown)).isEqualTo(new ProposalOutcome.Expired());
		assertThat(remembered()).isEmpty();
	}

	@Test
	void aProposalWaitsFifteenMinutesForADecision() {
		var waiting = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		var late = proposals.propose(UUID.randomUUID(), close("RET-2"), write("RET-2"));

		clock.shift(Duration.ofMinutes(15).minusNanos(1));
		var inTime = proposals.confirm(CALLER, waiting.proposalId());
		clock.shift(Duration.ofNanos(1));
		var tooLate = proposals.confirm(CALLER, late.proposalId());

		assertThat(late.expiresAt()).isEqualTo(START.plus(Duration.ofMinutes(15)));
		assertThat(inTime).isEqualTo(new ProposalOutcome.Done("RET-1"));
		assertThat(tooLate).isEqualTo(new ProposalOutcome.Expired());
		assertThat(writes).hasSize(1);
	}

	/// The fifteen minutes limit only the time to decide: a repeated confirmation answers the decided outcome later
	/// too.
	@Test
	void aDecidedProposalKeepsItsOutcomeAfterTheTimeToDecide() {
		var proposal = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		proposals.confirm(CALLER, proposal.proposalId());
		clock.shift(Duration.ofMinutes(16));

		var outcome = proposals.confirm(CALLER, proposal.proposalId());

		assertThat(outcome).isEqualTo(new ProposalOutcome.Done("RET-1"));
	}

	/// A corrected close cannot be confirmed together with the first one; a close of another ticket replaces nothing.
	@Test
	void aCloseProposedInALaterTurnSupersedesTheOneWaitingOnTheSameTicket() {
		var first = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		var other = proposals.propose(UUID.randomUUID(), close("RET-2"), write("RET-2"));

		var corrected = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));

		assertThat(other.supersedes()).isEmpty();
		assertThat(corrected.supersedes()).containsExactly(first.proposalId());
		assertThat(proposals.confirm(CALLER, first.proposalId())).isEqualTo(new ProposalOutcome.Superseded());
		assertThat(proposals.confirm(CALLER, other.proposalId())).isEqualTo(new ProposalOutcome.Done("RET-2"));
		assertThat(proposals.confirm(CALLER, corrected.proposalId())).isEqualTo(new ProposalOutcome.Done("RET-1"));
		assertThat(writes).hasSize(2);
	}

	/// "Raise another one" in a later turn replaces the raise still waiting, whatever its title.
	@Test
	void aRaiseProposedInALaterTurnSupersedesTheWaitingOne() {
		var first = proposals.propose(UUID.randomUUID(), raise("Export fails"), write("RET-1"));

		var second = proposals.propose(UUID.randomUUID(), raise("Export to PDF fails"), write("RET-2"));

		assertThat(second.supersedes()).containsExactly(first.proposalId());
		assertThat(proposals.confirm(CALLER, first.proposalId())).isEqualTo(new ProposalOutcome.Superseded());
		assertThat(writes).isEmpty();
	}

	@Test
	void aCommentProposedInALaterTurnSupersedesOnlyTheOneWaitingOnTheSameTicket() {
		var first = proposals.propose(UUID.randomUUID(), comment("RET-1", false), write("RET-1"));
		var onOther = proposals.propose(UUID.randomUUID(), comment("RET-2", false), write("RET-2"));

		var corrected = proposals.propose(UUID.randomUUID(), comment("RET-1", false), write("RET-1"));

		assertThat(onOther.supersedes()).isEmpty();
		assertThat(corrected.supersedes()).containsExactly(first.proposalId());
	}

	/// A public reply after an internal note on the same ticket is a second message for other readers, not a
	/// correction of the note.
	@Test
	void aPublicCommentDoesNotSupersedeAnInternalNoteWaitingOnTheSameTicket() {
		proposals.propose(UUID.randomUUID(), comment("RET-1", true), write("RET-1"));

		var reply = proposals.propose(UUID.randomUUID(), comment("RET-1", false), write("RET-1"));

		assertThat(reply.supersedes()).isEmpty();
	}

	/// "Raise one about the login and one about the invoice" gives two cards.
	@Test
	void theProposalsOfOneTurnDoNotSupersedeEachOther() {
		var turn = UUID.randomUUID();
		var login = proposals.propose(turn, raise("Login fails"), write("RET-1"));

		var invoice = proposals.propose(turn, raise("Wrong invoice"), write("RET-2"));

		assertThat(invoice.supersedes()).isEmpty();
		assertThat(proposals.confirm(CALLER, login.proposalId())).isEqualTo(new ProposalOutcome.Done("RET-1"));
		assertThat(proposals.confirm(CALLER, invoice.proposalId())).isEqualTo(new ProposalOutcome.Done("RET-2"));
	}

	/// Only a proposed action still waiting can be replaced: a decided one keeps its outcome, an expired one stays
	/// expired.
	@Test
	void aDecidedOrExpiredProposalIsNotSuperseded() {
		var decided = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		proposals.reject(decided.proposalId());
		var expired = proposals.propose(UUID.randomUUID(), raise("Export fails"), write("RET-2"));

		var close = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		clock.shift(Duration.ofMinutes(15));
		var raise = proposals.propose(UUID.randomUUID(), raise("Export to PDF fails"), write("RET-3"));

		assertThat(close.supersedes()).isEmpty();
		assertThat(raise.supersedes()).isEmpty();
		assertThat(proposals.confirm(CALLER, decided.proposalId())).isEqualTo(new ProposalOutcome.Rejected());
		assertThat(proposals.confirm(CALLER, expired.proposalId())).isEqualTo(new ProposalOutcome.Expired());
	}

	/// The next turn knows each decision from a note in memory, which the model reads as the user's turn.
	@Test
	void eachDecisionLeavesANoteForTheNextTurn() {
		var close = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		var comment = proposals.propose(UUID.randomUUID(), comment("RET-2", true), write("RET-2"));
		var raise = proposals.propose(UUID.randomUUID(), raise("Export fails"), write("RET-3"));

		proposals.confirm(CALLER, close.proposalId());
		proposals.reject(comment.proposalId());
		proposals.confirm(CALLER, raise.proposalId());

		assertThat(remembered()).allSatisfy(note -> assertThat(note).isInstanceOf(UserMessage.class))
				.extracting(Message::getText)
				.containsExactly("<note>The user confirmed: RET-1 was closed.</note>",
						"<note>The user rejected adding an internal note to RET-2, so nothing was done.</note>",
						"<note>The user confirmed: RET-3 was raised.</note>");
	}

	/// The card arrives while the answer still streams, and the user may confirm before it ends: memory keeps the turn
	/// before the note about it, as the user saw them.
	@Test
	void aDecisionWhileATurnStreamsIsNotedAfterThatTurn() {
		conversation.turnStarted();
		var proposal = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		proposals.confirm(CALLER, proposal.proposalId());
		conversation.remember(List.of(new UserMessage("Close RET-1"), new AssistantMessage("Confirm it on the card.")));

		conversation.turnEnded();

		assertThat(remembered()).extracting(Message::getText)
				.containsExactly("Close RET-1", "Confirm it on the card.", "<note>The user confirmed: RET-1 was closed.</note>");
	}

	/// A turn that fails remembers nothing of itself, and the note that waited for it goes in all the same.
	@Test
	void aTurnThatFailsLetsTheNoteThatWaitedForItIn() {
		conversation.turnStarted();
		var proposal = proposals.propose(UUID.randomUUID(), close("RET-1"), write("RET-1"));
		proposals.confirm(CALLER, proposal.proposalId());
		assertThat(remembered()).isEmpty();

		conversation.turnEnded();

		assertThat(remembered()).extracting(Message::getText)
				.containsExactly("<note>The user confirmed: RET-1 was closed.</note>");
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private List<Message> remembered() {
		return conversation.remembered();
	}

	/// A write that answers `reference` and records that it ran.
	private ProposedActions.Write write(String reference) {
		return (caller, proposalId) -> {
			writes.add(caller + ":" + proposalId);
			return reference;
		};
	}

	private static ProposedAction.Close close(String reference) {
		return new ProposedAction.Close(reference, "Export to PDF fails", TicketStatus.NEW, null);
	}

	private static ProposedAction.Raise raise(String title) {
		return new ProposedAction.Raise(title, "It stops at 90%.", null);
	}

	private static ProposedAction.Comment comment(String reference, boolean internal) {
		return new ProposedAction.Comment(reference, "Export to PDF fails", TicketStatus.NEW, "Acme Corp", "It fails.",
				internal);
	}

}
