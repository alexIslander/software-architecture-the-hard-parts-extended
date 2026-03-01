# Time Travel Saga Branch Notes

This branch implements **Time Travel Saga** (synchronous + eventual + choreographed).

## Short comparison with Fairy Tale Saga

- Coordination location:
  - `fairy-tale-saga`: centralized orchestration in `orchestrator`.
  - `time-travel-saga`: choreographed flow owned by `order-placement` (no dedicated orchestrator workflow owner).
- Consistency:
  - both are eventual consistency implementations.
- Workflow state ownership:
  - `fairy-tale-saga`: orchestrator workflow state.
  - `time-travel-saga`: order-placement workflow state.
- Recovery model:
  - both avoid compensation in current branch implementations and use `resume` to converge after transient failures.
