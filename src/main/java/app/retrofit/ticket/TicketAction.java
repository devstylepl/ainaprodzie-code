package app.retrofit.ticket;

/// One intent a caller may have toward a ticket, the unit [TicketPolicy] decides on (chat ADR 0011). An edit of the
/// ticket's fields (status, category, priority, team, assignee) needs several of them at once, see
/// [TicketPolicy#EDIT_ACTIONS]; an edit of its title and description needs only [#EDIT_CONTENT].
///
/// Public because the chat reads tickets through [TicketQueries] from outside this package.
public enum TicketAction {

	EDIT_CONTENT, CHANGE_STATUS, CLASSIFY, ASSIGN, COMMENT, ADD_INTERNAL_NOTE, CLOSE, LINK

}
