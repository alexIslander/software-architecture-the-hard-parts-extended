# Horror Story Saga Branch Notes

This branch implements **Horror Story Saga** (asynchronous + atomic + choreographed).

## Implementation summary

- Choreography remains event-driven (no centralized orchestrator).
- Atomicity is enforced through failure fan-out and compensation acknowledgements:
  - payment publishes `saga.compensation.completed` after refund.
  - fulfillment publishes `saga.compensation.completed` after cancellation.
  - order projection marks state `COMPENSATED` only after required compensation events arrive.

## Why this is a "horror story"

- Consistency depends on multiple services reacting to shared failure semantics.
- A missing compensation consumer or delayed event can leave the system in partial rollback state.
- Coordination is implicit and distributed across handlers, increasing coupling and failure sensitivity.
