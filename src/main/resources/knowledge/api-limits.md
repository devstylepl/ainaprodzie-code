---
id: api-limits
title: API rate limits and webhooks
collection: Product documentation
visibility: PUBLIC
updated: 2026-09-14
supersedes: api-limits-2025
---
The Taskline REST API limits how many requests each API token may send, so that one integration cannot slow down the service for everyone. Webhooks tell an integration about changes without polling.

## Limits

Each API token may send 600 requests per minute. The limit is counted per token, not per workspace, so two integrations with their own tokens do not take requests from each other. Requests that list tasks count as one request per page of 100 tasks.

Every response carries the headers X-RateLimit-Limit, X-RateLimit-Remaining and X-RateLimit-Reset, so a script can slow down before it reaches the limit.

## When the limit is reached

A request over the limit is answered with HTTP 429 Too Many Requests and a Retry-After header that says how many seconds to wait. A script that waits as long as Retry-After says, and no longer, loses no time. A nightly sync that hits the limit after a few hundred requests usually sends its requests in parallel; sending them one after another, or using one page of 100 tasks instead of single-task requests, keeps it under the limit.

## Webhooks

An admin creates webhooks under Settings > Integrations > Webhooks. A webhook sends an HTTP POST to your URL when a task is created, updated, changes status, is commented on or is deleted, and can be limited to one project. Each request is signed with an HMAC-SHA256 signature in the X-Taskline-Signature header. A delivery that fails is retried for 24 hours with growing pauses.

## API tokens

Each person creates personal API tokens under Profile > API tokens; a token acts with the permissions of the person who created it. Admins create workspace tokens for integrations under Settings > Integrations > API tokens.
