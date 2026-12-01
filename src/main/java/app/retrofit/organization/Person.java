package app.retrofit.organization;

import java.util.UUID;

/// A customer or a support staff member, by their display name. Two people may share a name; the id tells them apart.
///
/// Public because the chat reads the people a caller may see through [OrganizationAccess#peopleVisibleTo(Caller)]
/// from outside this package.
public record Person(UUID id, String name) {
}
