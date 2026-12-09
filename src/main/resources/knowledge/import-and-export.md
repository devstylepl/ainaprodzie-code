---
id: import-and-export
title: Importing and exporting data
collection: Product documentation
visibility: PUBLIC
updated: 2026-08-18
---
Data moves into Taskline from Jira, Trello, Asana or a CSV file, and out of it as CSV, PDF or through the API. Imports and exports are available to admins under Settings > Import and export.

## Importing from Jira Cloud

Import > Jira Cloud connects to your Jira site and imports whole projects. It keeps comments, attachments and the task history, and matches assignees and reporters to Taskline members by email; a person without a Taskline account becomes "Former member". Jira custom fields map to Taskline custom fields of the same type, so create those fields first on the Business plan. Large projects are imported in the background, and the admin who started the import gets an email when it is done.

## Importing a CSV file

Import > CSV takes a file with one task per row. The first row names the columns; Title is required, and Description, Assignee (by email), Due date (YYYY-MM-DD), Status and Tags are optional. A preview shows the first 20 rows before anything is created, and an import can be undone within 24 hours from the import history.

## Exporting tasks to CSV

Export > CSV exports the tasks of a project, or of a saved filter, with their comments. The file is encoded as UTF-8, so titles and comments keep characters such as Polish letters and emoji. Exports of more than 10,000 tasks are sent by email as a download link.

## Opening a CSV export in Excel

Taskline exports CSV in one format only, plain UTF-8 without a byte order mark. There is no separate export for Excel. When the file is opened in Excel with a double click, Excel guesses the encoding and Polish letters show up as "Ä…" or "Å‚". Open the file through Data > From Text/CSV instead and choose "65001: Unicode (UTF-8)" as the file origin.

## Exporting to PDF

Boards, lists and the Gantt chart can be exported to PDF from the "..." menu of the view, in A4 or Letter, portrait or landscape. A PDF holds what the view shows at the moment, filters included.
