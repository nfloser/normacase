# NormaCase engineering rules

NormaCase is a deterministic, auditable and modular decision-support platform for rule-based medical and social-medical assessment workflows.

## Non-negotiable architecture rules

- NormaCase is a platform first. The platform core must not encode individual medical services or case-specific rules.
- `PLATFORM != DOMAIN KNOWLEDGE`. Domain knowledge belongs in versioned Knowledge Packs.
- The decision core is deterministic. No LLM, generative model, probabilistic classifier or external AI API may determine domain outcomes.
- The same structured input, platform version, knowledge release and assessment date must produce the same result.
- Missing information is explicit. `UNKNOWN` must never be coerced to yes/no. Prefer `INCOMPLETE` or `HUMAN_REVIEW` over guessing.
- Rule evaluation must not depend on implicit system time, network access or arbitrary code execution.
- Every evaluation result must be traceable to structured inputs, rules and sources.
- Historical assessments are immutable. Platform and Knowledge versions are separate and must be recorded.
- Publicly researched domain knowledge is `PUBLIC_REFERENCE`, never implicitly domain-approved.
- Never invent medical or social-medical rules. If evidence is insufficient, mark it unresolved / `needs-domain-review`.

## Security and privacy

- Treat health and social data as highly sensitive.
- No real patient data in Git, issues, pull requests, tests, screenshots, CI logs, telemetry or external services.
- Prefer on-prem/offline-capable architecture. Core runtime functionality must not require external cloud, telemetry, fonts, CDNs or AI APIs.
- Avoid sensitive values in logs; prefer technical identifiers such as case, rule, error and correlation IDs.
- Apply least privilege, secure defaults, defense in depth and separation of duties where relevant.

## Data retention

- NormaCase processes cases on behalf of a leading host system and does not become a second record of health data.
- Default mode is zero retention: case content is held only for the duration of processing. Persist only what is required to prove a decision (hashes, versions, rule IDs, outcomes, timestamps, technical identifiers), never free text or document content, unless an explicit, documented and configurable retention mode requires it.
- Identification data and medical/social data are kept in separate structures and are never joined in logs, metrics or audit records.
- Every persisted field needs a documented purpose and deletion rule (`docs/03-datenschutz-und-datenhaltung.md`).

## Architecture

- Start as a modular monolith.
- Keep domain/rule code independent from UI, database and framework details.
- Prefer clear module boundaries, dependency inversion, high cohesion and low coupling.
- New domains should normally be addable through Knowledge Packs without changing platform core code.
- Do not introduce microservices, secondary databases or other infrastructure without demonstrated need.
- Mandatory stack: Angular + TypeScript + RxJS (frontend), Java + Spring Boot (backend), PostgreSQL with Flyway migrations, Docker. Module boundaries in the backend are enforced with Spring Modulith and ArchUnit.
- The API contract is OpenAPI and versioned. Errors use RFC 9457 problem details.
- `legacy/` is a frozen reference (.NET/React). Do not change it. Use it as a parity oracle for the rule engine and as a source of knowledge packs, fixtures and specifications.

## Product operating model

- Production operation is integration-first. New cases should normally arrive through explicit upstream adapters; manual file import is a fallback for synthetic demos, testing, administration and exceptional workflows, not the primary assessor workflow.
- Keep external systems behind adapter / anti-corruption boundaries. MDconnect, MEDIKOS, SPV-MD exchange formats or any future institution-specific system must not leak vendor-specific contracts into the generic Domain or RuleEngine.
- The target processing flow is: `intake -> normalization -> completeness/evidence checks -> deterministic assessment -> routing -> human approval/review -> outbound integration`.
- Keep assessment outcomes separate from case/workflow processing states. For example, `SUPPORTED` is an assessment result; a state such as `READY_FOR_APPROVAL` is workflow state.
- Clear and complete cases may be routed into a review/approval queue, but the platform must not assume that legal or organizational approval can be automated. Approval policy is explicit, configurable and auditable.
- `INCOMPLETE`, `UNKNOWN`, conflicting evidence and `HUMAN_REVIEW` must route to focused human work rather than be guessed or coerced.
- Product UI development should optimize for work queues, triage, batch review/approval where policy allows, and detailed case drill-down with append-only review history rather than requiring users to start every case manually.
- Future AI/document-extraction capabilities are optional upstream adapters. They may propose structured data or draft text, but they must not become the deterministic decision authority and must preserve source/provenance and review boundaries.
- NormaCase must support both a first-party workbench and headless integration. An upstream product may remain the primary UI while calling NormaCase through versioned application/API/event contracts.
- Integration contracts are versioned, explicit and replaceable. Preserve external message identity, correlation/idempotency metadata and provenance at the boundary; do not make transport-specific concepts part of Domain.
- Support synchronous API, asynchronous event/message and bounded file/import transports through adapters where a real use case requires them. Do not force one transport model into the core.
- Never implement or reverse-engineer a vendor-specific production adapter from assumptions. Build the generic contract and synthetic contract fixtures first; add a concrete adapter only from an authoritative specification and approved access.

## Knowledge governance

Knowledge is versioned, source-bound, testable, reviewable and historically reproducible.

A productive rule must have:
- a stable rule/version identity,
- explicit validity interval,
- source reference,
- tests,
- review state.

Knowledge changes follow:
`Source -> Impact analysis -> Knowledge change -> Review -> Tests -> Approval -> Knowledge release -> Activation`.

Do not overwrite historical sources, rules or releases.

## Development workflow

Use:
`Issue -> Branch -> Tests/TDD -> Implementation -> Documentation -> Pull Request -> CI -> Review -> Fixes -> Merge`.

- Do not develop directly on `main`.
- Commits and pull requests are authored by the repository owner. Do not add co-author or tool attribution lines.
- Read this file plus relevant area-specific `AGENTS.md`, architecture docs, ADRs, security docs, issues, PRs and CI before changes.
- Keep changes small and code-complete.
- Write failing/reproducing tests first for bugs and behavior changes where practical.
- Run the available build, test, lint, type, knowledge-validation and security checks.
- Green tests are necessary but not proof of domain correctness; verify acceptance criteria and end-to-end behavior.
- Update docs with code.
- Perform an independent technical review before merge and fix findings in the same PR.
- Commit, issue and PR text should be concrete and natural, not repetitive templates.

### Execution priority

Optimize for the shortest verified path to the target operating model, not for the largest amount of code.

1. Work the current product critical path before optional polish: intake -> normalized case/evidence -> deterministic assessment -> routing -> work queue -> human review/approval -> outbound integration.
2. Prefer thin vertical slices that connect real layers end-to-end over isolated speculative frameworks.
3. Reuse and extend existing contracts before introducing a new abstraction. A generic integration abstraction should normally be demonstrated by at least two materially different synthetic adapters or use cases.
4. Make dependencies between issues explicit. Parallelize only genuinely independent work; do not create competing branches that solve the same boundary differently.
5. Keep vendor/institution-specific adapters off the critical path until authoritative interface contracts are available. Use synthetic fixtures and contract tests to make the connection point ready meanwhile.
6. Avoid broad refactors unless they remove a demonstrated blocker on the critical path. Do not redesign stable modules merely for aesthetic consistency.
7. Every product slice should end in executable behavior or a verifiable contract, tests, docs and an integration point for the next slice.
8. Prefer headless/application contracts before UI-specific coupling so the same capability can be used from the NormaCase workbench or an external host system.
9. Treat security, privacy, determinism, provenance and historical replay as acceptance criteria of each slice, not a later hardening phase.
10. When external process details are unknown, record the question and keep the boundary replaceable rather than guessing.

## Platform compatibility

- The runtime is containerized (Linux x64/arm64). Local development and the demo must work on Windows, Linux and macOS with Docker or a JDK and Node.js only.
- No runtime dependency on external cloud services, CDNs, web fonts or telemetry endpoints; the product must run fully offline/on-prem.
- Do not add OS-specific dependencies to shared code; launchers and packaging stay behind explicit boundaries.

## Product language

- German (de-DE) is the default for the complete user-facing product: navigation, forms, field labels, validation and error messages, workflow/status descriptions, human-readable Decision Traces, reports, exports and user help.
- Keep user-visible text in translation resources. Future locales must not require changes to deterministic rules.
- Present dates and numbers using de-DE conventions at the presentation boundary. Keep core values and persisted/API representations culture-invariant.
- Code symbols, stable rule/source/field IDs, API properties and enum values remain technical contracts; display their German labels separately.
- Domain-specific labels belong in Knowledge Pack presentation metadata, not hard-coded platform branches.
- Preserve original source titles and quoted content; do not translate source identity or silently alter meaning.
- German language does not limit the platform to one institution, domain or service.
- Verify German user-facing text and absence of untranslated technical status codes as part of UI/export acceptance checks.

## Code comments

- Code comments are English, independent of the German product language. User help such as the `demo.ps1` help block stays German.
- Comments explain why or what a reader cannot see in the code. No comment that repeats the code.
- Short, lowercase except acronyms and identifiers (`API`, `PDF`, `RFC 9457`, `{@link Foo}`), no punctuation except commas, no dashes. A new thought starts on a new line.
- Generated files (`src/vendor/`), Flyway migrations and Knowledge Packs are not rewritten for style; their checksums and hashes must stay stable.

## Definition of done

A change is complete only when its relevant implementation, tests, integration, documentation, security/data impact, CI and review are complete.

When something cannot be verified, say so explicitly. Never claim production or domain readiness without the corresponding validation.
