/// Personal data, found and masked by Presidio before a text leaves the app: the chat's traces and the model's input,
/// and the knowledge base's texts before they are embedded. The chat and the knowledge base depend on it, and it
/// depends on neither, so each of them can be removed without the other (knowledge ADR 0009).
@NullMarked
package app.retrofit.personaldata;

import org.jspecify.annotations.NullMarked;
