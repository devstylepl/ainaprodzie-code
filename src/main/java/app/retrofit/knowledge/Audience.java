package app.retrofit.knowledge;

import java.util.UUID;

import app.retrofit.organization.Caller;

/// The readers a search of the knowledge base is made for (knowledge ADR 0001): support staff read every chunk, the
/// customers of one organization the public chunks and their organization's. Public because the chat's tool searches
/// for the signed-in caller and lesson 4's triage as [Support].
public sealed interface Audience {

	/// The audience a signed-in caller belongs to.
	static Audience of(Caller caller) {
		return switch (caller) {
			case Caller.Support _ -> new Support();
			case Caller.Customer customer -> new Customer(customer.organizationId());
		};
	}

	record Support() implements Audience {
	}

	record Customer(UUID organizationId) implements Audience {
	}

}
