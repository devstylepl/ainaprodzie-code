---
id: escalation-rules
title: Escalation rules
collection: Support handbook
visibility: INTERNAL
updated: 2026-09-08
---
When and how support staff hand a ticket to engineering, finance or a team lead, and what they may promise the customer meanwhile.

## Escalating to engineering

Escalate a bug to engineering once it is reproduced, or at once when it is critical. Open an engineering ticket in the queue of the area and note its key in an internal note on the support ticket:

- PRJ for projects, boards, tasks, time tracking, imports and exports
- IDN for sign-in, single sign-on, two-factor authentication and invitations
- BIL for plans, payments, invoices and refunds
- INF for outages, email delivery and storage

A critical ticket is also posted in the #eng-oncall channel, and the on-call engineer confirms within 30 minutes. Outside office hours, call the on-call phone listed in the channel's topic.

## What to promise the customer

Never promise a date or a release before engineering has confirmed it. Say what is known, a workaround if there is one, and when you will update the ticket next. Roadmap items with an internal date are "planned" for customers, without the date.

## Requests that need a confirmation

- Removing a member, transferring their tasks and resetting two-factor authentication need a workspace owner's confirmation in the ticket.
- Refunds need finance's approval, recorded in an internal note with the refund's id.
- Changes to the billing profile or the VAT ID are made only at the request of an owner.

## Response deadline at risk

Every organization has a response deadline for the first public response, measured 24/7 from the ticket's creation. When a deadline is less than an hour away and nobody can answer properly, send a short public comment that the ticket is being looked at, and tell the team lead. A breached deadline is recorded in an internal note with its reason.

## Security incidents

A suspected security incident, such as a customer reporting that someone else's data is visible to them, goes to the security team within one hour through security@taskline.example, whatever its priority looks like. Do not discuss details with the customer before the security team answers.
