package app.retrofit.chat;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.DiscriminatorMapping;
import io.swagger.v3.oas.annotations.media.Schema;

/// What a confirmation of a proposed action answers (chat ADR 0012).
@Schema(name = "ProposalOutcome", discriminatorProperty = "type",
		oneOf = { ProposalOutcome.Done.class, ProposalOutcome.Conflict.class, ProposalOutcome.Refused.class,
				ProposalOutcome.Rejected.class, ProposalOutcome.Superseded.class, ProposalOutcome.Expired.class },
		discriminatorMapping = {
				@DiscriminatorMapping(value = ProposalOutcome.DONE, schema = ProposalOutcome.Done.class),
				@DiscriminatorMapping(value = ProposalOutcome.CONFLICT, schema = ProposalOutcome.Conflict.class),
				@DiscriminatorMapping(value = ProposalOutcome.REFUSED, schema = ProposalOutcome.Refused.class),
				@DiscriminatorMapping(value = ProposalOutcome.REJECTED, schema = ProposalOutcome.Rejected.class),
				@DiscriminatorMapping(value = ProposalOutcome.SUPERSEDED, schema = ProposalOutcome.Superseded.class),
				@DiscriminatorMapping(value = ProposalOutcome.EXPIRED, schema = ProposalOutcome.Expired.class) })
sealed interface ProposalOutcome {

	String DONE = "done";

	String CONFLICT = "conflict";

	String REFUSED = "refused";

	String REJECTED = "rejected";

	String SUPERSEDED = "superseded";

	String EXPIRED = "expired";

	/// The discriminator.
	String type();

	/// The command succeeded on the ticket `reference`.
	@Schema(name = "ProposalDone")
	record Done(@Schema(requiredMode = REQUIRED, example = "RET-1042") String reference) implements ProposalOutcome {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = DONE)
		public String type() {
			return DONE;
		}

	}

	/// The ticket changed since the proposal, so nothing was written (ADR 0003).
	@Schema(name = "ProposalConflict")
	record Conflict() implements ProposalOutcome {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = CONFLICT)
		public String type() {
			return CONFLICT;
		}

	}

	/// The policy or the validation refuses the write now, or support staff have stopped the chat's actions, so nothing
	/// was written; `code` is the problem type slug the REST API would answer, or [#ACTIONS_STOPPED].
	@Schema(name = "ProposalRefused")
	record Refused(@Schema(requiredMode = REQUIRED, example = "ticket/closed") String code) implements ProposalOutcome {

		/// The code of a confirmation while support staff have stopped the chat's actions (chat ADR 0022).
		static final String ACTIONS_STOPPED = "chat-actions-stopped";

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = REFUSED)
		public String type() {
			return REFUSED;
		}

	}

	/// The user rejected the proposed action, so nothing was written.
	@Schema(name = "ProposalRejected")
	record Rejected() implements ProposalOutcome {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = REJECTED)
		public String type() {
			return REJECTED;
		}

	}

	/// A later proposed action replaced this one, so nothing was written.
	@Schema(name = "ProposalSuperseded")
	record Superseded() implements ProposalOutcome {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = SUPERSEDED)
		public String type() {
			return SUPERSEDED;
		}

	}

	/// The proposed action waited too long undecided, or the conversation holds it no more: it was forgotten, the app
	/// restarted, or it is not the caller's. Nothing was written.
	@Schema(name = "ProposalExpired")
	record Expired() implements ProposalOutcome {

		@Override
		@JsonProperty
		@Schema(requiredMode = REQUIRED, allowableValues = EXPIRED)
		public String type() {
			return EXPIRED;
		}

	}

}
