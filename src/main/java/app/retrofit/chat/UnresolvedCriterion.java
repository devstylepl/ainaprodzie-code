package app.retrofit.chat;

/// A criterion a tool cannot resolve, such as a name nothing the user may see has; its message is what the model
/// reads.
final class UnresolvedCriterion extends RuntimeException {

	UnresolvedCriterion(String message) {
		super(message);
	}

}
