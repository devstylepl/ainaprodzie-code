---
id: api-limits-2025
title: API rate limits
collection: Product documentation
visibility: PUBLIC
updated: 2025-11-03
---
The Taskline REST API limits how many requests a workspace may send, so that one integration cannot slow down the service for everyone.

## Limits

A workspace may send 300 requests per minute, counted across all its API tokens together. Requests that list tasks count as one request per page of 100 tasks.

## When the limit is reached

A request over the limit is answered with HTTP 429 Too Many Requests. Wait one full minute before sending the next request; requests sent earlier are refused again and extend the wait.

## Webhooks

Webhooks are not available yet. To notice changes, poll the tasks endpoint with the updated_since parameter no more than once a minute.
