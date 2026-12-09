---
id: notifications
title: Notifications and reminders
collection: Product documentation
visibility: PUBLIC
updated: 2026-08-27
---
Taskline tells people about the work that concerns them by email, in the app and in Slack. Each person chooses what reaches them; nobody can change another person's notification settings.

## What triggers a notification

A person is notified when they are assigned a task, mentioned in a comment, or when a task they follow gets a comment, a new due date or a new status. The assignee and the creator of a task follow it automatically; anyone can follow a task with the bell icon.

## Choosing channels

Under Profile > Notifications each person chooses, per event, whether it reaches them by email, in the app, in Slack, or not at all. Email notifications of the same task within 10 minutes are combined into one email. A daily digest at 8:00 can replace individual emails altogether.

If someone stops receiving notifications, check their settings under Profile > Notifications first, then whether they still follow the task, and for email whether their mail server filters messages from notifications@taskline.example.

## Due-date reminders

Taskline reminds the assignee of a task on its due day at 8:00 in the workspace time zone, and again one hour before the due time if the task has one. The workspace time zone is set by an admin under Settings > General > Time zone. A workspace left on UTC sends reminders at 8:00 UTC, which may be the previous evening or the middle of the night for the team.

## Slack

An admin connects Slack under Settings > Integrations > Slack. Each project can then post task updates to a Slack channel, and each person can link their Slack account to receive their notifications as direct messages.

## Calendar sync

Due dates can appear in Google Calendar or Outlook. Each person connects their calendar under Profile > Integrations. If due dates stop appearing, disconnect and reconnect the calendar: the provider may have revoked Taskline's access.
