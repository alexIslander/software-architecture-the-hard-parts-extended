# Fantasy Fiction Saga Branch Notes

This branch implements **Fantasy Fiction Saga** (asynchronous + atomic + orchestrated).

## Implementation summary

- The orchestrator owns workflow state.
- `purchase` only starts the workflow (`STARTED`).
- `advance` processes one stage per call (`ORDER_OK -> PAYMENT_OK -> FULFILLMENT_OK -> EMAIL_OK`), modeling asynchronous progression.
- Atomicity is enforced by compensation:
  - fulfillment failure refunds payment.
  - email failure cancels fulfillment and refunds payment.

## Why this differs from Epic Saga

- `epic-saga` executes the full orchestration in one request path.
- `fantasy-fiction-saga` advances asynchronously in multiple orchestrator steps while preserving atomic outcome semantics.
