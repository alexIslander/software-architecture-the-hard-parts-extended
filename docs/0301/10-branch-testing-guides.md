# Branch Testing Guides

Date: 2026-03-01
Scope: test execution before Java 25 / Spring Boot 4 migration.

## epic-saga
- Prerequisites: JDK 21+, Docker running.
- Infra startup command: `docker compose up -d`.
- App startup commands:
  - `mvn -pl orchestrator spring-boot:run`
  - `mvn -pl order-placement spring-boot:run`
  - `mvn -pl payment spring-boot:run`
  - `mvn -pl fulfillment spring-boot:run`
  - `mvn -pl email spring-boot:run`
- Happy-path test command: `mvn -pl orchestrator test -Dtest=EpicSagaIntegrationTests`.
- Failure-path test command: `mvn -pl orchestrator test -Dtest=EpicSagaIntegrationTests`.
- Resume/recovery command: `mvn -pl orchestrator test -Dtest=EpicSagaIntegrationTests`.
- Teardown command: `docker compose down`.
- Expected outputs: orchestrator workflow reaches `EMAIL_OK` on happy path and `FAILED`/`COMPENSATED` on failure scenarios.

## anthology-saga
- Prerequisites: JDK 21+, Docker running.
- Infra startup command: `docker compose up -d`.
- App startup commands:
  - `mvn -pl order-placement spring-boot:run`
  - `mvn -pl payment spring-boot:run`
  - `mvn -pl fulfillment spring-boot:run`
  - `mvn -pl email spring-boot:run`
- Happy-path test command: `mvn -pl order-placement test -Dtest=OrderChoreographyTests`.
- Failure-path test command: `mvn -pl fulfillment test -Dtest=FulfillmentDomainServiceTests`.
- Resume/recovery command: `mvn -pl order-placement test -Dtest=OrderChoreographyTests`.
- Teardown command: `docker compose down`.
- Expected outputs: duplicate events are ignored, out-of-order events reconcile, and compensation is applied for email-stage failures.

## phone-tag-saga
- Prerequisites: JDK 21+, Docker running.
- Infra startup command: Planned.
- App startup commands: Planned.
- Happy-path test command: Planned.
- Failure-path test command: Planned.
- Resume/recovery command: Planned.
- Teardown command: Planned.
- Expected outputs: Planned.

## parallel-saga
- Prerequisites: JDK 21+, Docker running.
- Infra startup command: Planned.
- App startup commands: Planned.
- Happy-path test command: Planned.
- Failure-path test command: Planned.
- Resume/recovery command: Planned.
- Teardown command: Planned.
- Expected outputs: Planned.

## fairy-tale-saga
- Prerequisites: JDK 21+, Docker running.
- Infra startup command: Planned.
- App startup commands: Planned.
- Happy-path test command: Planned.
- Failure-path test command: Planned.
- Resume/recovery command: Planned.
- Teardown command: Planned.
- Expected outputs: Planned.

## time-travel-saga
- Prerequisites: JDK 21+, Docker running.
- Infra startup command: Planned.
- App startup commands: Planned.
- Happy-path test command: Planned.
- Failure-path test command: Planned.
- Resume/recovery command: Planned.
- Teardown command: Planned.
- Expected outputs: Planned.

## fantasy-fiction-saga
- Prerequisites: JDK 21+, Docker running.
- Infra startup command: `docker compose up -d`.
- App startup commands:
  - `mvn -pl orchestrator spring-boot:run`
  - `mvn -pl order-placement spring-boot:run`
  - `mvn -pl payment spring-boot:run`
  - `mvn -pl fulfillment spring-boot:run`
  - `mvn -pl email spring-boot:run`
- Happy-path test command: `mvn -pl orchestrator test -Dtest=FantasyFictionSagaIntegrationTests#asynchronous\\ progression\\ reaches\\ EMAIL_OK\\ across\\ advance\\ calls`.
- Failure-path test command: `mvn -pl orchestrator test -Dtest=FantasyFictionSagaIntegrationTests#fulfillment\\ failure\\ compensates\\ payment\\ for\\ atomic\\ outcome`.
- Resume/recovery command: `mvn -pl orchestrator test -Dtest=FantasyFictionSagaIntegrationTests#resume\\ continues\\ failed\\ stage\\ after\\ transient\\ outage`.
- Teardown command: `docker compose down`.
- Expected outputs: purchase starts workflow at `STARTED`, each `advance` call moves one stage, and failures enforce atomic outcomes via compensation before final state is exposed.

## horror-story-saga
- Prerequisites: JDK 21+, Docker running.
- Infra startup command: Planned.
- App startup commands: Planned.
- Happy-path test command: Planned.
- Failure-path test command: Planned.
- Resume/recovery command: Planned.
- Teardown command: Planned.
- Expected outputs: Planned.
