# Product Backlog — eTrading Exchange Simulator

**Status:** Canonical version-control source of truth (synchronized with `PRODUCT_BACKLOG.xlsx`).
**Generated Date:** 2026-12-20
**Rule:** Never mark a story `DONE` solely because code was generated — verify every acceptance criterion with executed test evidence first.

## Summary Dashboard

| Metric | Value |
| :--- | ---: |
| Total Epics | 20 |
| Total User Stories | 62 |
| Total Acceptance Criteria | 122 |
| DONE | 29 |
| READY | 0 |
| IN_PROGRESS | 0 |
| BLOCKED | 8 |
| BACKLOG | 25 |
| Completion % | 46.8% |

## Milestone Breakdown

| Milestone | Focus | Stories | DONE | READY | BLOCKED | BACKLOG |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: |
| **M1** | Project Foundation | 5 | 5 | 0 | 0 | 0 |
| **M2** | Domain Model | 5 | 5 | 0 | 0 | 0 |
| **M3** | Order Book & Matching Engine | 7 | 7 | 0 | 0 | 0 |
| **M4** | Persistence, Idempotency & Recovery | 7 | 3 | 0 | 4 | 0 |
| **M5** | REST API & Contracts | 4 | 4 | 0 | 0 | 0 |
| **M6** | Frontend Web UI | 3 | 0 | 0 | 3 | 0 |
| **M7** | Observability & Performance | 3 | 0 | 0 | 0 | 3 |
| **M8** | Independent Audit, Auth & Release Readiness | 9 | 5 | 0 | 1 | 3 |
| **M9** | P0 — Institutional Core (OMS, Sessions, Risk, Ledger) | 9 | 0 | 0 | 0 | 9 |
| **M10** | P1 — Market Infrastructure (Settlement, L1/L2 SSE, Surveillance) | 5 | 0 | 0 | 0 | 5 |
| **M11** | P2 — Differentiation & Ops (TCA, Incidents, Read-Only Copilot) | 3 | 0 | 0 | 0 | 3 |
| **M12** | P3 — Agentic AI Engineering Showcase | 2 | 0 | 0 | 0 | 2 |

## Critical Path

```text
ET-001 -> ET-002 -> ET-101 -> ET-102 -> ET-104 -> ET-105 -> ET-202 -> ET-203 -> ET-206 -> ET-301 -> ET-302 -> ET-303 -> ET-304 -> ET-305 -> ET-306 -> ET-307 -> ET-701 -> ET-702
```

*(Docker/PostgreSQL missing locally blocks `ET-005` and live execution of `*IT.java` in `M4`/`M7`.)*

## EP-01: Project Foundation & Engineering Infrastructure

### ET-001 — Maven & Spring Boot Bootstrap (`DONE` | `M1` | `Critical` | `Medium`)

- **Story:** As a backend engineer, I want a Java 21 Spring Boot 3.3.5 Maven project with clean package boundaries and Surefire/Failsafe splits, so that I can build and test pure-Java domain code fast without Docker.
- **Description:** Initialize pom.xml (no Kafka/Redis/microservices), package-info.java boundaries (domain, engine, persistence, service, api, observability, config), UTC Clock bean, and fail-fast ExchangeProperties.
- **Dependencies:** `None`
- **References:** `AGENTS.md; SYSTEM_DESIGN.md §1; ADR-0004`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-001-1` | Happy Path | Java 21 and Maven 3.9+ are installed | I run mvn -B test in projects/etrading-exchange-simulator | The project compiles and Surefire executes *Test.java without Docker | BUILD SUCCESS with 0 failures | `ExchangePropertiesTest` |
| `AC-001-2` | Validation | ExchangeProperties receives commandQueueCapacity=2 (< min 16) | Bean validation runs | Validation fails on commandQueueCapacity | ConstraintViolation reported | `ExchangePropertiesTest#rejectsOutOfRangeQueueCapacity` |
| `AC-001-3` | Architecture | pom.xml is inspected | Dependencies are checked against ADR-0004 | Zero Kafka, Redis, or microservice dependencies exist | Only approved Spring/PG/Flyway/Test deps | `Manual + CI pom check` |

### ET-002 — Architecture Boundary Enforcement (`DONE` | `M1` | `High` | `Small`)

- **Story:** As a technical lead, I want an automated test verifying domain and engine packages remain pure Java, so that Spring/JPA/Jackson dependencies never leak into the matching core.
- **Description:** Implement ArchitectureBoundaryTest checking forbidden imports in domain and engine, and ensuring domain never depends on engine.
- **Dependencies:** `ET-001`
- **References:** `AGENTS.md §9; SYSTEM_DESIGN.md §1; F-05`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-002-1` | Invariant | Java files exist in domain and engine | ArchitectureBoundaryTest runs | No org.springframework, jakarta, javax.persistence, jackson, slf4j, or flyway imports are present | Test passes | `ArchitectureBoundaryTest#domainAndEnginePackagesMustStayPureJava` |
| `AC-002-2` | Invariant | Java files exist in domain | ArchitectureBoundaryTest runs | No imports from com.nischay.exchange.engine exist | Test passes | `ArchitectureBoundaryTest#domainPackageMustNotDependOnEngine` |

### ET-003 — Structured Logging & Correlation IDs (`DONE` | `M1` | `High` | `Small`)

- **Story:** As an operator, I want JSON structured logs and validated X-Correlation-Id propagation in MDC, so that requests and engine actions can be traced safely without log forging.
- **Description:** Configure logback-spring.xml (JSON console for non-local profiles, readable console for local) and CorrelationIdFilter validating/echoing/generating X-Correlation-Id with MDC cleanup.
- **Dependencies:** `ET-001`
- **References:** `PRD.md FR-OBS-2; SECURITY_THREAT_MODEL.md §2`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-003-1` | Happy Path | Incoming HTTP request carries valid X-Correlation-Id req-2026-001 | CorrelationIdFilter processes request | Same ID is stored in MDC, echoed in response header, and removed after completion | MDC empty post-request; header matches | `CorrelationIdFilterTest#echoesValidIncomingCorrelationIdAndCleansMdc` |
| `AC-003-2` | Security | Incoming X-Correlation-Id contains newline or quote | CorrelationIdFilter processes request | Header is rejected and replaced with generated UUID | No CR/LF/quote in header or MDC | `CorrelationIdFilterTest#generatesUuidWhenIncomingHeaderMissingOrUnsafe` |

### ET-004 — Flyway Schema & CI Scaffolding (`DONE` | `M1` | `Critical` | `Medium`)

- **Story:** As a backend engineer, I want versioned Flyway SQL migrations, Docker Compose for PostgreSQL 16, and GitHub Actions CI, so that schema setup and unit tests run reproducibly.
- **Description:** Add V1__initial_schema.sql, V2__seed_fictional_instruments.sql (ACME, NOVA, KITE), docker-compose.yml, .env.example, and .github/workflows/etrading-ci.yml.
- **Dependencies:** `ET-001`
- **References:** `DOMAIN_MODEL.md §3; ADR-0002; ADR-0003`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-004-1` | Structure | Flyway migrations V1 and V2 exist in classpath:db/migration | Repository validation runs | Schema matches DOMAIN_MODEL.md and seeds only fictional instruments ACME, NOVA, KITE | Files present and valid | `validate-repo.sh` |
| `AC-004-2` | CI | GitHub Actions workflow etrading-ci.yml is present | PR touches projects/etrading-exchange-simulator/** | CI runs mvn -B test on Temurin Java 21 | Workflow YAML valid | `GitHub Actions etrading-ci.yml` |

### ET-005 — Live PostgreSQL & Flyway Smoke Verification (`DONE` | `M1` | `High` | `Small`)

- **Story:** As a backend engineer, I want Flyway V1 and V2 verified against a live PostgreSQL 16 container, so that SQL syntax, constraints, and indexes are proven executable before persistence work.
- **Description:** Bring up docker-compose postgres and run Flyway migration check + constraint smoke test. Verified live on OrbStack PostgreSQL 16 (Flyway V1-V4 applied in 25ms).
- **Dependencies:** `ET-004`
- **References:** `DOMAIN_MODEL.md §3; TEST_STRATEGY.md §2.3`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-005-1` | Persistence | Docker PostgreSQL 16 container is running | Flyway migrates from empty database | V1 and V2 apply cleanly with zero errors | 3 instruments seeded (ACME, NOVA, KITE) | `FlywayMigrationIT (BLOCKED: Docker missing)` |
| `AC-005-2` | Invariant | Schema is migrated | Direct SQL inserts violate price_by_type, qty_conservation, or distinct_orders | PostgreSQL rejects each insert with constraint violation | All CHECK/UNIQUE constraints enforced | `SchemaConstraintsIT (BLOCKED: Docker missing)` |

## EP-02: Domain Model & Exact Financial Arithmetic

### ET-101 — Core Value Objects & Enums (`DONE` | `M2` | `Critical` | `Medium`)

- **Story:** As a domain engineer, I want immutable value objects (Symbol, OrderId, TradeId, PriceTicks, Quantity) and canonical enums, so that invalid identifiers, negative prices, or floating-point values cannot enter the domain.
- **Description:** Pure JDK records/enums in com.nischay.exchange.domain: Symbol regex, deterministic UUIDv3/name-based OrderId & TradeId, signed 64-bit long PriceTicks & Quantity (> 0), OrderSide, OrderType, TimeInForce (GTC/IOC), OrderStatus (5 states, CANCELED), InstrumentStatus, RejectReason, CancelReason, EventType.
- **Dependencies:** `ET-001, ET-002`
- **References:** `DOMAIN_MODEL.md §0–1; ADR-0002; ADR-0005; F-02, F-04, F-05, F-07`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-101-1` | Happy Path | Valid symbol, positive priceTicks, and positive quantity are provided | Value objects are constructed | Immutable records hold exact long/String values with zero floating-point types | Objects equal by value | `ValueObjectsTest#createsValidValues` |
| `AC-101-2` | Boundary | PriceTicks or Quantity is 0 or negative | Constructor is invoked | IllegalArgumentException is thrown | No zero/negative value created | `ValueObjectsTest#rejectsNonPositiveTicksAndQuantity` |
| `AC-101-3` | Invalid Input | Symbol is empty, lowercase, >12 chars, or contains special chars | Symbol.of is called | IllegalArgumentException is thrown | Strict ^[A-Z0-9]{1,12}$ enforced | `ValueObjectsTest#rejectsInvalidSymbol` |
| `AC-101-4` | Determinism | Same (instrumentId, engineSeq, fillIndex) or (traderId, clientOrderId) passed twice | TradeId.deterministic / OrderId.deterministic called | Identical UUID produced across calls; distinct inputs produce distinct UUIDs | Deterministic UUIDv3 match | `DeterministicIdTest` |
| `AC-101-5` | Lifecycle | OrderStatus enum values are inspected | Enum values are listed | Exactly 5 constants exist: NEW, PARTIALLY_FILLED, FILLED, CANCELED, REJECTED | No OPEN or CANCELLED constant | `OrderStatusTest` |

### ET-102 — Instrument Model & Alignment Validation (`DONE` | `M2` | `Critical` | `Medium`)

- **Story:** As a matching engine, I want an immutable Instrument aggregate validating tick size, lot size, price bands, and quantity bounds, so that domain validation rejects misaligned or out-of-band orders deterministically.
- **Description:** Implement Instrument enforcing minPriceTicks % tickSizeTicks == 0, minPriceTicks <= maxPriceTicks, minQuantity <= maxQuantity, positive tickSizeTicks/lotSize, and validateOrder(...) returning optional RejectReason without throwing for normal domain rejections.
- **Dependencies:** `ET-101`
- **References:** `PRD.md FR-INST-2, FR-INST-3; DOMAIN_MODEL.md §1; F-01, F-03`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-102-1` | Invariant | Instrument builder receives minPriceTicks > maxPriceTicks, tickSizeTicks <= 0, lotSize <= 0, or minPriceTicks % tickSizeTicks != 0 | Instrument is constructed | IllegalArgumentException is thrown | Invalid instrument rejected fail-fast | `InstrumentTest#rejectsInvalidDefinitions` |
| `AC-102-2` | Happy Path | NOVA has tickScale=2, tickSize=5, min=500, max=500000 | LIMIT order at priceTicks=505 is validated | Validation succeeds (empty RejectReason) | 505 accepted | `InstrumentTest#novaAcceptsAlignedTick` |
| `AC-102-3` | Invalid Input | NOVA receives priceTicks=503 or KITE (lotSize=10) receives qty=15 | Order is validated against instrument | Returns PRICE_NOT_ALIGNED or QUANTITY_NOT_ALIGNED | Misaligned order rejected | `InstrumentTest#rejectsMisalignedTickAndLot` |
| `AC-102-4` | Invalid Input | Instrument status is HALTED, or MARKET includes priceTicks, or LIMIT omits priceTicks, or TIF mismatches type | Order is validated | Returns INSTRUMENT_HALTED, MARKET_ORDER_PRICE_FORBIDDEN, LIMIT_ORDER_PRICE_REQUIRED, or TIME_IN_FORCE_NOT_SUPPORTED | Exact RejectReason returned | `InstrumentTest#rejectsRuleViolations` |

### ET-103 — Decimal-to-Tick Boundary Converter (`DONE` | `M2` | `Medium` | `Small`)

- **Story:** As an API/UI boundary consumer, I want an exact BigDecimal-to-PriceTicks converter using instrument tickScale and RoundingMode.UNNECESSARY, so that display conversions never introduce floating-point drift or silently round sub-tick prices.
- **Description:** Implement pure-Java TickConverter supporting ticks -> BigDecimal formatting and BigDecimal -> PriceTicks parsing with explicit ArithmeticException on sub-tick fractional digits or long overflow.
- **Dependencies:** `ET-101, ET-102`
- **References:** `DOMAIN_MODEL.md §1; ADR-0002; F-03`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-103-1` | Happy Path | ACME has tickScale=2 and priceTicks=10050 | TickConverter converts both directions | Formats to 100.50 and parses back to 10050L identically | Exact round-trip | `TickConverterTest#roundTripExact` |
| `AC-103-2` | Invalid Input | Input BigDecimal is 10.005 on tickScale=2 | TickConverter.toTicks is called | Throws ArithmeticException (RoundingMode.UNNECESSARY) | No silent rounding | `TickConverterTest#rejectsSubTickPrecision` |
| `AC-103-3` | Boundary | Input BigDecimal exceeds Long.MAX_VALUE after scaling | TickConverter.toTicks is called | Throws ArithmeticException | No signed long wraparound | `TickConverterTest#rejectsLongOverflow` |

### ET-104 — Order Entity & State Machine (`DONE` | `M2` | `Critical` | `Large`)

- **Story:** As a matching engine, I want an Order domain entity with strict state-transition methods and no public setters, so that illegal transitions, priority drift, overflow, or broken quantity conservation are impossible.
- **Description:** Implement Order factories (accepted LIMIT/MARKET, rejected order) and transition methods applyFill(qty, engineSeq, now) and cancel(reason, engineSeq, now). Enforce immutable acceptedEngineSeq, Math.addExact overflow guards, accepted-only conservation invariant, and MARKET never resting.
- **Dependencies:** `ET-101, ET-102`
- **References:** `DOMAIN_MODEL.md §2; TEST_STRATEGY.md §3.1–3.3; F-01, F-02, F-07, F-09`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-104-1` | Happy Path | Accepted LIMIT order qty=100 rests as NEW (acceptedEngineSeq=10) | applyFill(40, seq=12) then applyFill(60, seq=15) | Transitions NEW -> PARTIALLY_FILLED (rem=60) -> FILLED (rem=0); acceptedEngineSeq stays 10; lastEngineSeq becomes 15 | Conservation holds at every step | `OrderStateMachineTest#partialThenFullFill` |
| `AC-104-2` | Happy Path | PARTIALLY_FILLED LIMIT order (orig=100, filled=40, rem=60) | cancel(USER_REQUESTED, seq=16) | Transitions to CANCELED with filled=40, remaining=0, canceled=60 | 40+0+60 == 100 | `OrderStateMachineTest#cancelAfterPartialFill` |
| `AC-104-3` | Invariant | Order is in FILLED, CANCELED, or REJECTED | applyFill or cancel is called | Throws IllegalStateException and leaves order state unchanged | Terminal states immutable | `OrderStateMachineTest#rejectsIllegalTerminalTransitions` |
| `AC-104-4` | Boundary | Order has remaining=50 | applyFill(0), applyFill(-1), or applyFill(51) is called | Throws IllegalArgumentException and leaves state unchanged | Illegal fill qty rejected | `OrderStateMachineTest#rejectsInvalidFillQuantities` |
| `AC-104-5` | Overflow | filledQty is near Long.MAX_VALUE | applyFill adds delta overflowing long | Math.addExact throws ArithmeticException | Zero silent overflow | `OrderStateMachineTest#guardsQuantityOverflow` |
| `AC-104-6` | Invariant | Order is REJECTED | Fields are inspected | filled=0, remaining=0, canceled=0, acceptedEngineSeq=null | Excluded from accepted conservation sum | `OrderStateMachineTest#rejectedOrderFields` |
| `AC-104-7` | Invariant | Order type is MARKET | Order attempts to rest as NEW or PARTIALLY_FILLED | Disallowed by constructor/factory/transition guards | MARKET never rests | `OrderStateMachineTest#marketOrderNeverRests` |

### ET-105 — Execution & Snapshot Value Objects (`DONE` | `M2` | `Critical` | `Small`)

- **Story:** As a matching engine and read API, I want immutable Execution, BookLevelSnapshot, and OrderBookSnapshot records, so that trades and lock-free book views can be shared across threads safely.
- **Description:** Implement Execution (deterministic TradeId, distinct buy/sell orderIds, maker priceTicks, quantity, engineSeq, fillIndex, executedAt), BookLevelSnapshot, and OrderBookSnapshot (asOfEngineSeq, bestBidTicks, bestAskTicks, spreadTicks, bids, asks).
- **Dependencies:** `ET-101, ET-104`
- **References:** `DOMAIN_MODEL.md §1; SYSTEM_DESIGN.md §3; ADR-0005; F-04, F-05`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-105-1` | Invariant | buyOrderId equals sellOrderId | Execution is constructed | IllegalArgumentException thrown | Distinct orders required | `ExecutionAndSnapshotTest#rejectsIdenticalBuySellOrder` |
| `AC-105-2` | Happy Path | Snapshot built with bestBid=10050 and bestAsk=10075 | spreadTicks() is read | Returns 25L; returns null if either side empty | Exact integer spread | `ExecutionAndSnapshotTest#computesSpread` |
| `AC-105-3` | Concurrency | OrderBookSnapshot lists are returned | Caller attempts to mutate bids/asks lists | UnsupportedOperationException thrown (immutable defensive copy) | Safe for AtomicReference sharing | `ExecutionAndSnapshotTest#snapshotIsImmutable` |

## EP-03: Order Book & Deterministic Matching Engine

### ET-201 — PriceLevel FIFO Queue (`DONE` | `M3` | `Critical` | `Medium`)

- **Story:** As an order book, I want a mutable PriceLevel maintaining orders in strict FIFO arrival order with overflow-safe total quantity, so that identical-price orders match strictly by acceptedEngineSeq.
- **Description:** Implement PriceLevel in com.nischay.exchange.engine using ArrayDeque<Order>, tracking totalQty with Math.addExact/subtractExact and orderCount in O(1).
- **Dependencies:** `ET-104`
- **References:** `SYSTEM_DESIGN.md §4 #1; DOMAIN_MODEL.md §4; F-05`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-201-1` | Happy Path | Orders A(seq=1, qty=40), B(seq=2, qty=60) added to PriceLevel | peekOldest / popOldest called | Returns A then B; totalQty=100 -> 60 -> 0; orderCount=2 -> 1 -> 0 | Strict FIFO + O(1) aggregates | `PriceLevelTest#maintainsFifoAndAggregates` |
| `AC-201-2` | Overflow | Two orders whose quantities exceed Long.MAX_VALUE are added | PriceLevel.add is called | Math.addExact throws ArithmeticException | No wraparound | `PriceLevelTest#guardsTotalQtyOverflow` |

### ET-202 — Mutable OrderBook & Snapshot Builder (`DONE` | `M3` | `Critical` | `Large`)

- **Story:** As a matching engine, I want a single-writer OrderBook indexing bids descending, asks ascending, and orders by OrderId, so that best prices, depth snapshots, and removals stay consistent and fast.
- **Description:** Implement OrderBook in engine using TreeMap<Long, PriceLevel> (reverse for bids, natural for asks) plus HashMap<OrderId, Order> index. Clean up empty price levels immediately. Produce immutable OrderBookSnapshot up to requested depth.
- **Dependencies:** `ET-105, ET-201`
- **References:** `PRD.md FR-BOOK-1..4; SYSTEM_DESIGN.md §4 #1, #3; F-05`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-202-1` | Happy Path | Bids at 100, 105 and asks at 110, 108 inserted | bestBid, bestAsk, and snapshot(depth=10) called | bestBid=105, bestAsk=108, bids descending, asks ascending | Exact book ordering | `OrderBookTest#ordersBidsDescAndAsksAsc` |
| `AC-202-2` | Invariant | Last order at a price level is removed | Book levels are inspected | Empty PriceLevel is deleted immediately from TreeMap | Zero empty levels remain | `OrderBookTest#removesEmptyPriceLevels` |
| `AC-202-3` | Boundary | Book has 20 price levels on each side | snapshot(depth=5) is called | Returns top 5 bids and top 5 asks with asOfEngineSeq | Depth strictly respected | `OrderBookTest#respectsSnapshotDepth` |

### ET-203 — Limit Order Matching & Resting (`DONE` | `M3` | `Critical` | `Large`)

- **Story:** As a trader, I want LIMIT orders to match opposing resting liquidity at maker prices and rest any unfilled remainder, so that I get price improvement and strict price-time priority.
- **Description:** Implement submitLimit in MatchingEngine: domain validation (persisted REJECTED consuming engineSeq on known instrument), single/multi-level sweeps, partial maker/taker fills, resting remainder on own side, immutable acceptedEngineSeq, deterministic TradeId.
- **Dependencies:** `ET-202`
- **References:** `PRD.md FR-ORD-1, FR-MATCH-1..5; DOMAIN_MODEL.md §4; F-01, F-04, F-09, F-11`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-203-1` | Happy Path | Resting ASK 100@100; incoming LIMIT BUY 100@105 | submitLimit executes | Executes at maker price 100 (price improvement); both FILLED; book empty | 1 execution @ 100 | `MatchingEngineLimitTest#executesAtMakerPrice` |
| `AC-203-2` | Happy Path | Resting asks 40@100, 35@102, 50@110; incoming LIMIT BUY 100@105 | submitLimit executes | Fills 40@100, 35@102, skips 110, rests 25@105 | 2 fills; taker PARTIALLY_FILLED | `MatchingEngineLimitTest#multiLevelSweepAndRest` |
| `AC-203-3` | Priority | Resting asks A(seq=1), B(seq=2), C(seq=3) at price 100 with identical Clock Instant | Incoming BUY matches A and half of B | A FILLED, B PARTIALLY_FILLED keeping seq=2, C untouched | Strict engineSeq FIFO | `MatchingEngineLimitTest#equalTimestampFifoPriority` |
| `AC-203-4` | Validation | Known HALTED instrument or misaligned tick submitted | submitLimit executes | Persisted REJECTED result returned consuming monotonic engineSeq; book unchanged | Zero fills; book untouched | `MatchingEngineLimitTest#rejectedConsumesEngineSeq` |
| `AC-203-5` | Self-Match | Same traderId submits crossing orders A and B | submitLimit executes | Matches deterministically with distinct orderIds | No exception; trade recorded | `MatchingEngineLimitTest#allowsSelfMatchV1` |

### ET-204 — Market Order Matching (IOC) (`DONE` | `M3` | `Critical` | `Medium`)

- **Story:** As a trader, I want MARKET orders to fill immediately against available liquidity and cancel any unfilled remainder, so that market orders never rest on the book.
- **Description:** Implement submitMarket in MatchingEngine enforcing TimeInForce.IOC: full fill -> FILLED, partial fill -> CANCELED (UNFILLED_REMAINDER), empty book -> CANCELED (NO_LIQUIDITY). Reject if priceTicks supplied.
- **Dependencies:** `ET-203`
- **References:** `PRD.md FR-ORD-2; DOMAIN_MODEL.md §1; F-07`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-204-1` | Happy Path | Sufficient opposing liquidity exists | submitMarket executes | Fills completely and ends FILLED | filled=original, canceled=0 | `MatchingEngineMarketTest#fullFill` |
| `AC-204-2` | Boundary | Book has 30 lots across 2 levels; MARKET BUY qty=100 | submitMarket executes | Fills 30, cancels remaining 70 with UNFILLED_REMAINDER; never rests | status=CANCELED, rem=0 | `MatchingEngineMarketTest#partialFillCancelsRemainder` |
| `AC-204-3` | Boundary | Opposing side is empty | submitMarket executes | Ends CANCELED with filled=0, canceled=original, reason=NO_LIQUIDITY | Never rests on book | `MatchingEngineMarketTest#emptyBookNoLiquidity` |

### ET-205 — Order Cancellation & Priority Loss (`DONE` | `M3` | `Critical` | `Medium`)

- **Story:** As a trader, I want to cancel my resting NEW or PARTIALLY_FILLED order cleanly, so that its remaining quantity leaves the book while any prior fills stay intact.
- **Description:** Implement cancelOrder in MatchingEngine: owner check, remove from PriceLevel & orderIndex, clean empty levels, transition to CANCELED (USER_REQUESTED), return deterministic conflict for terminal orders. No in-place amend.
- **Dependencies:** `ET-203`
- **References:** `PRD.md FR-ORD-3; DOMAIN_MODEL.md §2; F-08`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-205-1` | Happy Path | Resting NEW or PARTIALLY_FILLED order owned by trader-alpha | cancelOrder called by trader-alpha | Removed from book/index, empty level cleaned, status=CANCELED (USER_REQUESTED) | Prior fills preserved | `MatchingEngineCancelTest#cancelsActiveOrder` |
| `AC-205-2` | Priority | Maker A(seq=1) ahead of Maker B(seq=2) at price 100 | A is canceled and trader submits new order C at price 100 | C receives seq=4 and queues behind B(seq=2) | FIFO priority lost on cancel-resubmit | `MatchingEngineCancelTest#cancelResubmitLosesPriority` |
| `AC-205-3` | Security | trader-beta calls cancelOrder on trader-alpha's order | Ownership check runs | Rejected with ORDER_ACCESS_DENIED; book unchanged | Cross-trader cancel blocked | `MatchingEngineCancelTest#rejectsNonOwnerCancel` |
| `AC-205-4` | Conflict | Order is already FILLED, CANCELED, or REJECTED | cancelOrder is called | Returns ORDER_NOT_CANCELABLE conflict; no mutation | Deterministic 409 semantics | `MatchingEngineCancelTest#rejectsTerminalCancel` |

### ET-206 — Engine Events & Reversible Staged Delta (`DONE` | `M3` | `Critical` | `Large`)

- **Story:** As a persistence writer, I want every matching command to emit ordered domain events and a reversible state delta, so that failed PostgreSQL commits can roll back memory with zero ghost orders.
- **Description:** Emit typed engine events (ORDER_ACCEPTED, ORDER_REJECTED, ORDER_PARTIALLY_FILLED, ORDER_FILLED, ORDER_CANCELED, TRADE_EXECUTED) with schemaVersion=1, plus delta apply/rollback hooks for ADR-0003.
- **Dependencies:** `ET-203, ET-204, ET-205`
- **References:** `SYSTEM_DESIGN.md §2; ADR-0003; F-12`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-206-1` | Atomicity | Matching command produces fills and book updates | Staged delta rollback is invoked (simulating DB failure) | Book, orderIndex, levels, and lastEngineSeq revert cleanly | Zero phantom orders or trades | `MatchingEngineDeltaTest#rollbackRestoresExactState` |
| `AC-206-2` | Schema | Any command emits lifecycle/trade events | Event payloads are inspected | Events ordered by (engineSeq, eventIndex) and carry schemaVersion=1 | Ready for durable persistence | `MatchingEngineDeltaTest#eventsHaveSchemaVersion` |

### ET-207 — Property-Based & Replay Determinism Suite (`DONE` | `M3` | `Critical` | `Large`)

- **Story:** As a QA engineer, I want jqwik property-based tests generating random command sequences, so that exchange invariants and replay determinism are continuously proven.
- **Description:** Add jqwik test dependency (test scope) and write random LIMIT/MARKET/CANCEL generators asserting no crossed book, quantity conservation, trade balance, no empty levels, FIFO monotonicity, market never rests, equal-timestamp tie-breaking, and bit-identical replay IDs.
- **Dependencies:** `ET-206`
- **References:** `TEST_STRATEGY.md §2.2, §3.5–3.7, §3.10, §3.12`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-207-1` | Property | 1,000 random LIMIT/MARKET/CANCEL sequences generated by jqwik | Executed on MatchingEngine | No crossed book, conservation holds, trade balance holds, zero empty levels, FIFO ascending, MARKET never rests | All invariants pass; seed logged | `MatchingEnginePropertyTest` |
| `AC-207-2` | Determinism | Identical command list executed on two fresh engine instances | Outputs compared | Identical orderId, tradeId, engineSeq, fillIndex, prices, quantities, and final OrderBookSnapshot | Bit-identical replay | `MatchingEnginePropertyTest#replayDeterminism` |

## EP-04: Persistence, Idempotency & Crash Recovery

### ET-301 — Instrument & Order JDBC Repositories (`DONE` | `M4` | `Critical` | `Medium`)

- **Story:** As a persistence layer, I want explicit Spring JDBC repositories for instruments and orders, so that SQL queries, locks, and immutability rules stay transparent and fast.
- **Description:** Implement InstrumentRepository (load catalog, update last_engine_seq) and OrderRepository (insert, update mutable fields NEVER touching accepted_engine_seq, lookup by orderId, lookup by traderId+clientOrderId, load open orders ordered by accepted_engine_seq ASC).
- **Dependencies:** `ET-005, ET-206`
- **References:** `DOMAIN_MODEL.md §3; ADR-0003; F-09`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-301-1` | Invariant | Maker order partially filled and updated in DB | OrderRepository.update is executed | accepted_engine_seq column is never modified in SQL UPDATE | FIFO slot preserved across restart | `OrderRepositoryIT#acceptedSeqImmutable` |
| `AC-301-2` | Recovery | Multiple open orders exist across statuses | findOpenOrdersByInstrument runs | Returns only NEW/PARTIALLY_FILLED ordered by accepted_engine_seq ASC | Terminal orders excluded | `OrderRepositoryIT#loadsOpenOrdersInFifoOrder` |

### ET-302 — Execution & Event Journal Repositories (`DONE` | `M4` | `Critical` | `Medium`)

- **Story:** As a persistence layer, I want explicit JDBC repositories for executions and append-only order_events, so that every trade and lifecycle event is durably recorded with schema versioning.
- **Description:** Implement ExecutionRepository (batch insert, cursor-paginated query ordered by engine_seq DESC, fill_index DESC) and OrderEventRepository (batch insert with schemaVersion=1 JSON payload, query by orderId ASC).
- **Dependencies:** `ET-301`
- **References:** `DOMAIN_MODEL.md §3; API_SPEC.md §3.5; F-12`
- **Verification Evidence:** `ExecutionRepositoryIT` (`3/3` PG16 Testcontainers): `cursorPaginationStable` (150 executions, `limit=50`, 15 concurrent inserts via `CountDownLatch`, zero dupes/skips, moving-dataset check, `limit=200` max-page regression fix in `ExecutionRepository.java`), `concurrentOrderCursorPaginationAndTieBreaker` (150 orders incl. 50 tied `created_at` rows, `order_id DESC` unsigned PG tie-break, 15 concurrent newer inserts, malformed cursor rejections), `persistsVersionedEventsInAscendingOrder` (parsed JSONB `schemaVersion==1`, ascending seq/index). Verified green in `mvn -B -Dapi.version=1.44 clean verify` (`104/104` unit, `19/19` PG16 ITs) and `./scripts/validate-repo.sh` (`50/50`). Independent read-only review: `APPROVE WITH CHANGES` — High bug (`limit=200 -> 201`) fixed & verified.

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-302-1` | Pagination | 150 executions exist and new trades insert concurrently | Keyset cursor pages fetched with limit=50 | Every trade returned once in (engine_seq DESC, fill_index DESC) order | Zero duplicates or gaps | `ExecutionRepositoryIT#cursorPaginationStable`, `ExecutionRepositoryIT#concurrentOrderCursorPaginationAndTieBreaker` |
| `AC-302-2` | Audit | Events written for a command | OrderEventRepository fetches by orderId | Events ordered ascending with valid JSONB containing schemaVersion=1 | Complete lifecycle trace | `ExecutionRepositoryIT#persistsVersionedEventsInAscendingOrder` |

### ET-303 — Atomic Command Transaction Writer (`DONE` | `M4` | `Critical` | `Large`)

- **Story:** As a single-writer engine, I want every command result committed in one PostgreSQL ACID transaction before live snapshot publication, so that dual-writes and ghost executions are eliminated.
- **Description:** Implement CommandPersistenceService using TransactionTemplate/Spring @Transactional writing taker order, updated maker orders (without accepted_engine_seq), executions, order_events, and instrument last_engine_seq atomically. Roll back staged delta on definitive rollback failure.
- **Dependencies:** `ET-301, ET-302`
- **References:** `SYSTEM_DESIGN.md §2; ADR-0003`
- **Verification Evidence:** `CommandPersistenceIT#rollbackLeavesZeroGhosts` (real PostgreSQL 16 via Testcontainers, `@SpyBean ExecutionRepository` mid-tx fault injection proving active tx + uncommitted taker/maker writes prior to fault, full PG rollback, live `StagedDelta` rollback incl. FIFO head restoration + `lastEngineSeq` revert, safe retry, and idempotent replay). Verified green in `mvn -B -Dapi.version=1.44 clean verify` (`104/104` unit, `12/12` ITs) and `./scripts/validate-repo.sh` (`50/50`). Independent read-only review: `APPROVE` (0 Critical/High/Medium).

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-303-1` | Atomicity | Fault injected mid-transaction during execution insert | CommandPersistenceService executes | PostgreSQL rolls back entire tx AND staged in-memory delta reverts | Zero partial DB writes or memory ghosts | `CommandPersistenceIT#rollbackLeavesZeroGhosts` |

### ET-304 — Canonical Request Hashing & Idempotency (`DONE` | `M4` | `Critical` | `Medium`)

- **Story:** As a client retrying after timeouts, I want duplicate (traderId, clientOrderId) requests deduplicated authoritatively via PostgreSQL, so that retries never create duplicate orders or trades.
- **Description:** Implement canonical SHA-256 request_hash over immutable order fields, pre-check lookup, unique-violation race handling, identical-hash replay (200 accepted / 422 persisted REJECTED), and mismatched-hash 409 IDEMPOTENCY_PAYLOAD_MISMATCH.
- **Dependencies:** `ET-303`
- **References:** `PRD.md FR-ORD-6; ADR-0005; F-01`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-304-1` | Concurrency | 8 threads concurrently submit identical (traderId, clientOrderId, payload) | All complete | Exactly 1 order row and 1 fill sequence exist; 7 return Idempotent-Replay: true with same orderId | Zero duplicate trades | `IdempotencyIT#concurrentIdenticalRequests` |
| `AC-304-2` | Conflict | Same (traderId, clientOrderId) reused with altered price or qty | Request processed | Returns 409 IDEMPOTENCY_PAYLOAD_MISMATCH | Original order untouched | `IdempotencyIT#payloadMismatchReturns409` |
| `AC-304-3` | Edge Case | Persisted REJECTED order replayed with identical payload | Request processed | Returns 422 with Idempotent-Replay: true and original orderId/reasonCode | Consistent rejection replay | `IdempotencyIT#replaysPersistedRejection` |

### ET-305 — Single-Writer Partition Manager & Backpressure (`DONE` | `M4` | `Critical` | `Large`)

- **Story:** As a system, I want one dedicated writer thread and bounded command queue per instrument, so that intra-instrument races are impossible and overload fails fast with 429.
- **Description:** Implement InstrumentPartitionManager managing per-instrument ArrayBlockingQueue (bounded by ExchangeProperties.commandQueueCapacity), platform writer thread, immutable AtomicReference<OrderBookSnapshot>, graceful shutdown drain, and multi-instrument isolation.
- **Dependencies:** `ET-303, ET-304`
- **References:** `SYSTEM_DESIGN.md §1, §4 #2–3; ADR-0001; F-10`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-305-1` | Concurrency | 16 threads submit crossing orders across ACME and NOVA | All finish | Zero deadlocks, zero crossed books, zero duplicate engineSeq, DB matches snapshot | Strict thread confinement verified | `PartitionManagerIT#concurrentMultiInstrument` |
| `AC-305-2` | Backpressure | ACME bounded queue filled to capacity | Additional ACME submit arrives while NOVA receives normal order | ACME rejects 429 INGRESS_QUEUE_FULL; NOVA matches normally | Multi-instrument isolation proven | `PartitionManagerIT#queueSaturationIsolated` |

### ET-306 — Startup Crash Recovery & Ambiguous-Commit Reload (`DONE` | `M4` | `Critical` | `Large`)

- **Story:** As an operator, I want order books rebuilt deterministically from PostgreSQL before readiness is UP (and reloaded on ambiguous commit errors), so that crashes never lose or corrupt state.
- **Description:** Implement StartupRecoveryService rebuilding each book from open orders ordered by immutable accepted_engine_seq + last_engine_seq while keeping readiness DOWN. Transition partition to RECOVERING (503) and rebuild on ambiguous DB commit timeouts. Verify full event-log replay equivalence in IT.
- **Dependencies:** `ET-305`
- **References:** `PRD.md FR-PERS-3; SYSTEM_DESIGN.md §2, §5; ADR-0003; F-09`
- **Verification Evidence:** `StartupRecoveryIT#rebuildsFifoOrderBeforeReady` (`AC-306-1`) & `StartupRecoveryIT#ambiguousCommitTriggersReload` (`AC-306-2`). Real PG16 Testcontainers proof: (1) Spring `ReadinessState.REFUSING_TRAFFIC` / HTTP `503 OUT_OF_SERVICE` & `PartitionRecoveringException` during `ExchangeService` restart rebuild, returning to `ACCEPTING_TRAFFIC` / `200 UP` with FIFO preserved; (2) outer `ProxyFactory` `BeanPostProcessor` proves real PG COMMIT (`!isActualTransactionActive()`, taker + 2 fills persisted, `engineSeq=3`) BEFORE `QueryTimeoutException`, reload at `engineSeq=3`, and idempotent retry with zero duplicates. Verified green in `mvn -B -Dapi.version=1.44 clean verify` (`104/104` unit, `14/14` ITs) and `./scripts/validate-repo.sh` (`50/50`). Independent read-only review: `APPROVE` (0 Critical/High).

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-306-1` | Recovery | Populated DB exists with partially filled makers | Spring context restarts | Readiness stays DOWN until rebuild completes; FIFO slot of partial maker matches pre-restart snapshot | Exact crash recovery | `StartupRecoveryIT#rebuildsFifoOrderBeforeReady` |
| `AC-306-2` | Failure Injection | Ambiguous commit timeout occurs after PG actually commits | Partition handles exception | Partition enters RECOVERING (503), reloads from PG, and retry returns original order with zero duplicate fills | Safe recovery from unknown outcome | `StartupRecoveryIT#ambiguousCommitTriggersReload` |

### ET-307 — Persistence, Concurrency & Failure-Injection IT Suite (`DONE` | `M4` | `Critical` | `Large`)

- **Story:** As a QA engineer, I want Testcontainers PostgreSQL integration tests covering constraints, races, rollbacks, and restarts, so that duplicate-execution immunity is proven.
- **Description:** Implement *IT.java tests for Flyway migrations, DB CHECK/UNIQUE constraints, 16-thread crossing orders, 8-thread idempotency race, cancel-vs-fill race, forced rollback, ambiguous commit reload, restart FIFO preservation, queue saturation, and multi-instrument isolation.
- **Dependencies:** `ET-306`
- **References:** `TEST_STRATEGY.md §2.3–2.5, §3.9–3.14`
- **Verification Evidence:** `CancelRaceIT` (`2/2`: 1,000-iter binary cancel-vs-fill + 500-iter partial-fill-vs-cancel with `CyclicBarrier(2)`, DB re-read of maker & taker, conservation, distinct `tradeId`s, `acceptedEngineSeq` immutability, `last_engine_seq` `+2`/`+1`) & `ReplayEquivalenceIT` (`3/3`: multi-level FIFO replay w/ partial fills, middle-order cancels, rejection, post-reconstruction matching equivalence; `ORDER_ACCEPTED` `schemaVersion=1` intentionally preserved). Verified green in `mvn -B -Dapi.version=1.44 clean verify` (`104/104` unit, `16/16` PG16 ITs) and `./scripts/validate-repo.sh` (`50/50`). Independent read-only review: `APPROVE` (0 Critical/High/Medium).

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-307-1` | Concurrency | Cancel-vs-fill race executed 1,000 iterations with CyclicBarrier (+500 partial-fill-vs-cancel) | All iterations finish | Every order satisfies conservation; zero negative remainingQty; zero dupes | Race-free under stress | `CancelRaceIT#thousandIterationsCancelVsFillPreserveConservationAndValidTerminalStates`, `CancelRaceIT#partialFillVsCancelRacePreservesConservationSequenceAndSnapshot` |
| `AC-307-2` | Verification | Full order_events journal replayed from scratch | Compared with open-order fast recovery | Exact identical book snapshot, FIFO order, `last_engine_seq`, and subsequent matching outcomes | Dual recovery equivalence proven | `ReplayEquivalenceIT#fullOrderEventsJournalReplayMatchesOpenOrderFastRecovery`, `ReplayEquivalenceIT#fifoReplayMatchesFastRecoveryAndSubsequentMatchingOutcomes` |

## EP-05: REST API, Validation & Error Contracts

### ET-401 — RFC 9457 Error Handling & Header Guards (`DONE` | `M5` | `Critical` | `Medium`)

- **Story:** As an API consumer, I want uniform RFC 9457 ProblemDetail responses and strict X-Trader-Id validation, so that errors are predictable and never leak stack traces or SQL details.
- **Description:** Implement centralized @RestControllerAdvice mapping all documented errorCodes (400, 403, 404, 409, 422, 429 with Retry-After, 503), correlationId echo, and X-Trader-Id format check.
- **Dependencies:** `ET-003, ET-305`
- **References:** `API_SPEC.md §1, §4; SECURITY_THREAT_MODEL.md §2`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-401-1` | Contract | Validation, authz, conflict, reject, queue-full, and recovering exceptions thrown | @RestControllerAdvice handles them | Returns RFC 9457 ProblemDetail with errorCode, correlationId, Retry-After on 429, and zero stack traces | Uniform safe error contract | `GlobalExceptionHandlerTest` |
| `AC-401-2` | Security | Missing or malformed X-Trader-Id sent to protected endpoint | Filter/controller validates header | Returns 400 VALIDATION_FAILED before hitting queue or DB | Invalid identity rejected early | `OrderControllerTest#rejectsInvalidTraderHeader` |

### ET-402 — Order Submit, Cancel & Retrieve Endpoints (`DONE` | `M5` | `Critical` | `Large`)

- **Story:** As a simulated trader, I want REST endpoints to submit, cancel, and retrieve my orders (with optional event history), so that I can manage the full order lifecycle over HTTP.
- **Description:** Implement POST /v1/orders (with UNKNOWN_INSTRUMENT -> 404 unpersisted, domain reject -> 422 persisted, replay header), POST /v1/orders/{orderId}/cancel (owner check, 409 on terminal), GET /v1/orders (GAP-04 trader-scoped filter + keyset cursor), and GET /v1/orders/{orderId}?includeEvents=false.
- **Dependencies:** `ET-305, ET-401`
- **References:** `API_SPEC.md §3.1–3.3b; F-01, F-06, F-08; GAP-04`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-402-1` | Happy Path | Valid LIMIT order sent to POST /v1/orders | Controller processes request | Returns 201 Created, Location header, fills, exact integer priceTicks/quantity | Contract matches API_SPEC.md | `OrderControllerTest#submitLimitOrder201` |
| `AC-402-2` | Edge Case | Unknown symbol ZZZZ sent to POST /v1/orders | Service checks instrument catalog | Returns 404 INSTRUMENT_NOT_FOUND; zero rows inserted in orders; no engineSeq consumed | Clean unpersisted rejection | `OrderControllerTest#unknownInstrumentReturns404` |
| `AC-402-3` | Edge Case | Repeated POST /v1/orders/{id}/cancel after timeout | Order already CANCELED | Returns 409 ORDER_NOT_CANCELABLE (v1 documented behavior) | Consistent terminal conflict | `OrderControllerTest#repeatedCancelReturns409` |
| `AC-402-4` | Security | trader-beta calls GET /v1/orders/{alphaOrderId} | Owner check executes | Returns 403 ORDER_ACCESS_DENIED | IDOR blocked | `OrderControllerTest#getOtherTradersOrder403` |

### ET-403 — Instruments, Book Depth & Trade Tape Endpoints (`DONE` | `M5` | `Critical` | `Medium`)

- **Story:** As a market data observer, I want endpoints for instruments, L2 order book snapshots, and cursor-paginated trade history, so that I can inspect market state without slow OFFSET scans.
- **Description:** Implement GET /v1/instruments, GET /v1/instruments/{symbol}, GET /v1/instruments/{symbol}/order-book?depth=10 (max 50, lock-free snapshot), and GET /v1/instruments/{symbol}/trades?limit=50&cursor= (max 200, opaque base64url keyset cursor).
- **Dependencies:** `ET-302, ET-305, ET-401`
- **References:** `API_SPEC.md §3.4–3.6; SECURITY_THREAT_MODEL.md §2`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-403-1` | Security | Client requests depth=1000 or limit=5000 | Validation runs | Returns 400 VALIDATION_FAILED enforcing max depth=50 and max limit=200 | Unbounded query DoS blocked | `MarketDataControllerTest#enforcesPaginationCaps` |
| `AC-403-2` | Happy Path | Client queries GET /v1/instruments/ACME/order-book?depth=5 | Snapshot read executes | Reads AtomicReference snapshot without DB call; returns asOfEngineSeq, bids, asks, spreadTicks | Fast lock-free read | `MarketDataControllerTest#returnsOrderBookSnapshot` |

### ET-404 — API Contract & Slice Test Suite (`DONE` | `M5` | `High` | `Medium`)

- **Story:** As a QA engineer, I want @WebMvcTest and integration tests covering every endpoint contract, status code, header, and invalid payload, so that API regressions are caught immediately.
- **Description:** Cover valid/invalid payloads, X-Trader-Id ownership 403, UNKNOWN_INSTRUMENT 404, Idempotent-Replay 200/422, mismatch 409, depth/limit caps, cursor stability, and correlationId echoing.
- **Dependencies:** `ET-402, ET-403`
- **References:** `TEST_STRATEGY.md §3, §4`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-404-1` | Contract | All API endpoints exercised via MockMvc / SpringBootTest | Assertions check fields, types, codes, and headers | 100% alignment with API_SPEC.md v1.1 | Contract suite green | `OrderControllerTest + MarketDataControllerTest` |

## EP-06: Trading Simulator Web Interface

### ET-501 — Frontend App Shell & Typed API Client (`BLOCKED` | `M6` | `Medium` | `Medium`)

- **Story:** As a user, I want a React + TypeScript (strict) + Vite trading simulator app with a typed API client and instrument selector, so that I can switch between synthetic instruments safely.
- **Description:** Scaffold frontend/ with React, strict TypeScript, Vite, fictional trader selector (X-Trader-Id), instrument picker (ACME, NOVA, KITE), and integer-safe tick/decimal display formatting.
- **Dependencies:** `ET-403`
- **References:** `README.md; API_SPEC.md §3.6; F-03`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-501-1` | UI | Frontend built with npm run build | Strict TypeScript compiles | Zero type errors; renders instrument picker for ACME, NOVA, KITE | Clean production bundle | `npm run build + Vitest` |

### ET-502 — Order Entry & Cancellation Panel (`BLOCKED` | `M6` | `Medium` | `Medium`)

- **Story:** As a simulated trader, I want an order entry form (LIMIT/MARKET) and cancellation controls, so that I can submit orders with clientOrderId and cancel resting orders interactively.
- **Description:** Support BUY/SELL, LIMIT/MARKET (hides priceTicks for MARKET), clientOrderId generation, clear ProblemDetail error display, and cancel trigger on tracked/open orders.
- **Dependencies:** `ET-402, ET-501`
- **References:** `API_SPEC.md §3.1–3.2`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-502-1` | UI | User toggles orderType to MARKET | Form renders | priceTicks input hidden/omitted; submits valid clientOrderId; displays ProblemDetail errors cleanly | Valid API requests sent | `OrderEntryForm.test.tsx` |

### ET-503 — Order Book Ladder, Trade Tape & Market Stats (`BLOCKED` | `M6` | `Medium` | `Medium`)

- **Story:** As a market data observer, I want a live-polling order book ladder, recent executions tape, and derived market statistics, so that I can watch matching dynamics in real time.
- **Description:** Build depth ladder (bids/asks/spread/asOfEngineSeq), recent trade tape with cursor polling, and client-side derived market stats (best bid/ask, spread, last trade price, recent volume). Note: server-side trader open-orders list endpoint flagged as GAP-04.
- **Dependencies:** `ET-403, ET-501`
- **References:** `API_SPEC.md §3.4–3.5; GAP-04`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-503-1` | UI | Order book and trades return valid snapshots | Ladder and tape render | Displays exact tick-formatted decimal prices (no float rounding bugs), spread, and asOfEngineSeq | Accurate visual display | `OrderBookLadder.test.tsx` |

## EP-07: Observability, Metrics & Performance Benchmarking

### ET-601 — Micrometer Metrics & Prometheus Endpoint (`BACKLOG` | `M7` | `High` | `Medium`)

- **Story:** As an operator, I want low-cardinality Micrometer counters, gauges, and latency histograms exposed via Actuator/Prometheus, so that I can monitor throughput, rejections, queue depth, and p50/p95/p99 latency.
- **Description:** Register all metrics from PERFORMANCE_PLAN.md §1 (zero high-cardinality tags like orderId/traderId), add micrometer-registry-prometheus, expose /actuator/prometheus, and wire recovery duration + readiness health indicator.
- **Dependencies:** `ET-306, ET-402`
- **References:** `PRD.md FR-OBS-1, FR-OBS-3; PERFORMANCE_PLAN.md §1; GAP-02`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-601-1` | Observability | Orders, fills, rejections, and queue-full occur | Actuator /actuator/prometheus scraped | All PERFORMANCE_PLAN.md metrics emitted with low-cardinality tags only (no orderId/traderId) | Histograms include p50/p95/p99 | `MetricsExposureIT` |

### ET-602 — JMH Microbenchmark Module (`BACKLOG` | `M7` | `High` | `Large`)

- **Story:** As a performance engineer, I want a separate JMH benchmarks module measuring restOnly, singleLevelMatch, multiLevelSweep, and cancelHeavy, so that matching-engine speed and allocations are measured reproducibly.
- **Description:** Create isolated benchmarks/ module (never bundled in app jar) using Mode.SampleTime & Throughput, 3 forks, warmup, -prof gc, and Blackhole. Record hardware/JDK/GC details in docs/benchmarks/.
- **Dependencies:** `ET-207`
- **References:** `PERFORMANCE_PLAN.md §2 Tier A, §4`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-602-1` | Performance | Separate benchmarks/ module executes JMH | Run finishes with -prof gc | Produces real measured throughput, p50/p95/p99, alloc/op without polluting app jar | Report stored with SHA/JDK/CPU | `JMH runner (manual/M7)` |

### ET-603 — End-to-End Load Test & Tail-Latency Report (`BACKLOG` | `M7` | `High` | `Large`)

- **Story:** As a performance engineer, I want an open-loop load test harness against Spring Boot + PostgreSQL reporting p50/p95/p99 latency, throughput, GC logs, and HikariCP stats, so that bottlenecks are proven before optimizing.
- **Description:** Exercise single hot instrument, 4 balanced instruments, skewed burst, and read-heavy mix. Capture pg_stat_statements, HikariCP pending connections (F-10), and GC logs. Never fabricate results.
- **Dependencies:** `ET-005, ET-601, ET-404`
- **References:** `PERFORMANCE_PLAN.md §2 Tier B, §3–4; F-10`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-603-1` | Performance | Open-loop load test runs against local PG + app | All 4 workloads execute | Report captures p50/p95/p99, throughput, error rate, GC logs, pg_stat_statements, HikariCP pending | Zero fabricated numbers | `Load test report (manual/M7)` |

## EP-08: Independent Engineering Audit & Release Readiness

### ET-701 — Independent Architect, QA, Security & Perf Audit (`BACKLOG` | `M8` | `High` | `Medium`)

- **Story:** As a technical lead, I want an independent read-only audit across architecture, QA, security, and performance, so that defects and unverified claims are resolved before release.
- **Description:** Execute specialist review checklists (.agents/skills/architecture-review, test-engineering, security-review, performance-engineering, code-review), resolve verified Blocker/Major findings, and re-run affected tests.
- **Dependencies:** `ET-307, ET-404, ET-601`
- **References:** `agents/independent-reviewer.md; SECURITY_THREAT_MODEL.md`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-701-1` | Quality | Independent audit runs across architect, QA, security, and perf checklists | Findings triaged | All verified Blocker/Major defects fixed and re-tested | Audit sign-off doc committed | `Audit report` |

### ET-702 — Release Readiness Verification (`BACKLOG` | `M8` | `Medium` | `Small`)

- **Story:** As a technical lead, I want a completed Go/No-Go release readiness report backed by real build, migration, security, and observability evidence, so that the simulator milestone is safely closed.
- **Description:** Run /release-readiness checklist: validate-repo.sh, mvn verify, frontend build, migration safety, config/secrets check, rollback steps, and honest reporting of any unrun gates.
- **Dependencies:** `ET-701, ET-503, ET-603`
- **References:** `.agents/skills/release-readiness/SKILL.md`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-702-1` | Release | Release readiness workflow executes | All gates evaluated | GO / GO WITH ACCEPTED RISKS / NO-GO report with exact command evidence and rollback steps | Transparent release gate | `Release readiness report` |

### ET-703 — Zero-Cost Production Deployment (Oracle Cloud Always Free) (`BACKLOG` | `M8` | `Medium` | `Large`)

- **Story:** As an operator, I want the educational simulator deployed over HTTPS using Docker Compose on an Always Free VM with persistent PostgreSQL and tested backups, so that it is safely accessible without any paid subscription.
- **Description:** Deploy Caddy (ports 80/443 only, auto-HTTPS), React static build, Spring Boot Java 21 (private app_net, non-root), and PostgreSQL 16 (private db_net, persistent volume) per docs/DEPLOYMENT.md. Requires user approval, M5 REST API, live PG verification, and auth (EP-09).
- **Dependencies:** `ET-702, ET-806`
- **References:** `docs/DEPLOYMENT.md; docs/AUTH_DESIGN.md`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-703-1` | Deployment | DNS points to Always Free VM and Caddy is running | External client accesses the public URL | Application loads over valid automatic HTTPS on port 443 with HTTP->HTTPS redirect on port 80 | Valid TLS cert; zero browser warnings | `Manual HTTPS smoke check` |
| `AC-703-2` | Integration | React static build and Spring Boot container run behind Caddy | User loads UI and calls /v1/* endpoints | Frontend and backend communicate cleanly via same-origin reverse proxy with zero CORS errors | End-to-end UI->API works | `Deployed smoke test` |
| `AC-703-3` | Persistence | Orders and executions exist in PostgreSQL | Backend and postgres containers are restarted or recreated | Named volume preserves all rows, event history, and instrument watermarks intact | Zero data loss across restart | `Deployed restart test` |
| `AC-703-4` | Happy Path | Deployed simulator is live with seeded fictional instruments | Synthetic orders are submitted, matched, canceled, and queried | Order book, executions, and order status reflect exact matching outcomes | Core workflows pass on prod | `Deployed functional smoke test` |
| `AC-703-5` | Recovery | Automated pg_dump backup script runs | Backup is restored into a clean non-production PostgreSQL 16 instance | Row counts, watermarks, and recovered order book match pre-backup state with zero duplicates | Restore verified, not assumed | `Backup/restore drill log` |
| `AC-703-6` | Security | Firewall, Caddyfile, and containers are configured | External port scan and HTTP header inspection run | Only ports 80/443 (and restricted 22) open; backend/PG private; /actuator blocked; X-Trader-Id protected; zero default creds or leaked stacktraces | Security checklist green | `Security smoke verification` |
| `AC-703-7` | Documentation | Deployment files are committed (excluding .env.prod) | Another engineer follows DEPLOYMENT.md | Complete deploy, env-var, and rollback steps are documented with zero secrets in Git | Reproducible ops runbook | `Docs + validate-repo.sh` |
| `AC-703-8` | Cost | Cloud tenancy and provisioned resources are inspected | Billing and Always Free tags are checked | Zero paid subscriptions or billable resources created; all resources verified Always Free-eligible | Genuine $0 operating cost | `OCI console verification` |

## EP-09: Authentication & Access Control

### ET-801 — Auth Schema & Spring Session JDBC (V5, V6) (`DONE` | `M8` | `Critical` | `Small`)

- **Story:** As a backend system, I want Flyway migrations for BCrypt user accounts, append-only auth audit events, and Spring Session JDBC tables, so that auth and sessions persist safely without modifying historical trading data.
- **Description:** Add spring-boot-starter-security & spring-session-jdbc plus append-only Flyway V5__create_auth_users_and_audit.sql and V6__create_spring_session_tables.sql with CHECK constraints and exact IX1/IX2/IX3 indexes.
- **Dependencies:** `ET-005`
- **References:** `docs/AUTH_DESIGN.md v1.1 §3`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-801-1` | Migration | Empty or populated V1-V4 PostgreSQL database | Flyway applies V5 and V6 | app_users, auth_audit_events, SPRING_SESSION, SPRING_SESSION_ATTRIBUTES exist with CHECK constraints and IX1-IX3 indexes; historical trading rows untouched | Append-only migration succeeds | `AuthSecurityIT + PersistenceAndRecoveryIT` |

### ET-802 — Spring Security Filter Chain, CSRF & Session Config (`DONE` | `M8` | `Critical` | `Large`)

- **Story:** As a security architect, I want deny-by-default Spring Security with PostgreSQL-backed sessions, SpaCsrfTokenRequestHandler, and an 8h absolute session cap, so that all APIs are protected against unauthenticated access and CSRF.
- **Description:** Implement SecurityConfig, SpaCsrfTokenRequestHandler, CookieCsrfTokenRepository with explicit cookie customizer, AbsoluteSessionTimeoutFilter, BCryptPasswordEncoder(12), DB UserDetailsService, and RFC 9457 401/403 handlers echoing X-Correlation-Id.
- **Dependencies:** `ET-801`
- **References:** `docs/AUTH_DESIGN.md v1.1 §1.2, §1.5`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-802-1` | Security | Unauthenticated client calls /v1/instruments, /v1/orders, or /v1/admin/users | Spring Security filter chain runs | Returns 401 AUTHENTICATION_REQUIRED echoing X-Correlation-Id | Deny-by-default enforced | `AuthSecurityIT` |
| `AC-802-2` | Security | Authenticated client sends mutating POST without X-XSRF-TOKEN | CSRF filter runs | Returns 403 CSRF_INVALID | SPA CSRF enforced | `AuthSecurityIT` |
| `AC-802-3` | Expiry | Real DB session has authenticatedAt backdated >= 8h | Authenticated request runs | Returns 401 AUTHENTICATION_REQUIRED and deletes DB session row | Absolute timeout enforced | `AuthSecurityIT` |

### ET-803 — Auth Endpoints, Lockout & Bootstrap Admin (`DONE` | `M8` | `Critical` | `Medium`)

- **Story:** As a user, I want /v1/auth/{csrf,login,logout,me} endpoints with constant-time BCrypt checks, atomic lockout, and env-var-only bootstrap admin, so that I can sign in/out safely with zero hardcoded credentials.
- **Description:** Implement AuthController, AuthService (dummy BCrypt hash, atomic 5-fail/15m lockout, 72-byte max password, normalized username), LoginRateLimiter semaphore, and BootstrapAdminInitializer.
- **Dependencies:** `ET-802`
- **References:** `docs/AUTH_DESIGN.md v1.1 §1.3, §1.6, §2.1`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-803-1` | Auth | Unknown, disabled, or locked account submits login | AuthService.authenticate runs | Executes dummy BCrypt check, returns uniform 401 AUTHENTICATION_FAILED; 5 consecutive failures lock account (LOGIN_LOCKED) | No enumeration or lockout bypass | `AuthServiceTest + AuthSecurityIT` |

### ET-804 — Admin User Management API & Session Revocation (`DONE` | `M8` | `High` | `Medium`)

- **Story:** As an ADMIN, I want /v1/admin/users endpoints to create, list, disable, enable, and reset passwords for demo accounts, so that disabled or reset users lose access immediately.
- **Description:** Implement AdminUserController with ROLE_ADMIN restriction, FOR UPDATE last-admin protection, self-disable 409, and transactional SPRING_SESSION deletion by immutable user_id principal.
- **Dependencies:** `ET-803`
- **References:** `docs/AUTH_DESIGN.md v1.1 §2.1, §4.2`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-804-1` | Revocation | ADMIN disables active TRADER account | TRADER sends next request with prior cookie | Returns 401 immediately (SPRING_SESSION deleted by immutable user_id); self-disable returns 409 SELF_DISABLE_FORBIDDEN | Instant revocation verified | `AuthSecurityIT` |

### ET-805 — Replace X-Trader-Id with Session Principal (`DONE` | `M8` | `Critical` | `Medium`)

- **Story:** As a trader, I want all trading APIs to derive my trader identity strictly from my authenticated session, so that nobody can spoof X-Trader-Id or view/cancel another trader's orders.
- **Description:** Update OrderController to use @AuthenticationPrincipal ExchangeUserPrincipal, ignore client X-Trader-Id, enforce strict ROLE_TRADER separation (ADMIN/VIEWER get 403), and protect /v1/instruments/** for authenticated users.
- **Dependencies:** `ET-802`
- **References:** `docs/AUTH_DESIGN.md v1.1 §1.4, §2.2; API_SPEC.md v1.3`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-805-1` | Authorization | Authenticated TRADER alpha sends X-Trader-Id: sec-beta on POST /v1/orders | OrderController runs | Header is ignored; order belongs strictly to sec-alpha; beta gets 403 ORDER_ACCESS_DENIED on GET/cancel; ADMIN/VIEWER get 403 ACCESS_DENIED | Zero header spoofing or IDOR | `AuthSecurityIT` |

### ET-806 — React Login Screen, Role-Aware UI & Auth IT Suite (`BLOCKED` | `M8` | `Critical` | `Large`)

- **Story:** As a user, I want a login screen before the dashboard, role-appropriate views, CSRF handling, and end-to-end AuthSecurityIT verification, so that authentication works securely across frontend and backend.
- **Description:** Implement LoginScreen, AdminUsersPanel, role-aware App.tsx, X-XSRF-TOKEN client support, AuthServiceTest, AuthSecurityIT, and updated ExchangeApiIT. Browser manual verification still pending after backend restart.
- **Dependencies:** `ET-803, ET-804, ET-805`
- **References:** `docs/AUTH_DESIGN.md v1.1 §1.7, §5`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-806-1` | UI | Unauthenticated user opens app | Frontend mounts | Shows LoginScreen (no market data exposed); role-specific views after login; npm run build passes | Build green; manual browser check pending | `npm run build + manual Chrome check` |

## EP-10: Advanced Order Management System (OMS) [P0]

### ET-901 — Order Amendment (Cancel/Replace) with Priority Rules (`BACKLOG` | `M9` | `Critical` | `Large`)

- **Story:** As a TRADER, I want to amend a resting order's quantity or price with deterministic FIFO priority rules, so that reducing size preserves queue priority while repricing or increasing size loses priority.
- **Description:** PATCH /v1/orders/{orderId} with clientAmendId idempotency, order_amendments audit table, optimistic version check, and pre-trade risk re-check on increases/reprices. Requires ADR-0006.
- **Dependencies:** `ET-307, ET-907`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-10; ADR-0006 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-901-1` | Invariant | Resting LIMIT order at rank 1 of a price level | Trader reduces quantity only via PATCH /v1/orders/{id} | acceptedEngineSeq is preserved (keeps FIFO priority); order_amendments row recorded | Priority preserved on size down | `OrderAmendIT#sizeDecreaseKeepsPriority` |
| `AC-901-2` | Invariant | Resting LIMIT order at rank 1 | Trader changes priceTicks or increases quantity | New acceptedEngineSeq assigned (moves to back of level) and pre-trade risk check re-executes | Priority lost on reprice/size up | `OrderAmendIT#repriceLosesPriority` |

### ET-902 — Extended TIF (FOK, IOC, POST_ONLY) & Self-Trade Prevention (`BACKLOG` | `M9` | `Critical` | `Large`)

- **Story:** As a TRADER, I want FOK, IOC, POST_ONLY, and STP modes (CANCEL_TAKER, CANCEL_MAKER, CANCEL_BOTH), so that execution respects institutional liquidity and wash-trade policies.
- **Description:** Extend MatchingEngine with atomic FOK rollback, POST_ONLY spread check, and deterministic STP comparison on trader_id. Requires ADR-0006.
- **Dependencies:** `ET-307`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-10; ADR-0006 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-902-1` | Matching | FOK order exceeds available opposing liquidity | Order submitted | Atomic rollback leaves book bit-identical; order CANCELED with zero fills | All-or-nothing enforced | `ExtendedTifTest#fokUnfilledRollsBack` |
| `AC-902-2` | Matching | Incoming order would match same trader's resting order | STP policy applied | Executes CANCEL_TAKER/CANCEL_MAKER/CANCEL_BOTH deterministically with zero self-trade execution | Zero wash fills | `StpMatchingTest` |

### ET-903 — Stop & Stop-Limit Trigger Book (`BACKLOG` | `M9` | `High` | `Large`)

- **Story:** As a TRADER, I want STOP and STOP_LIMIT orders held outside visible L2 depth until the trigger price is hit, so that conditional orders activate deterministically inside the writer thread.
- **Description:** Separate per-instrument trigger structure invisible to OrderBookSnapshot; triggers evaluate on last trade price in engineSeq order. Requires ADR-0006.
- **Dependencies:** `ET-902`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-10; ADR-0006 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-903-1` | Matching | STOP order rests above current last trade price | OrderBookSnapshot is read | Stop order is absent from L2 depth; activates deterministically when last trade crosses stopPriceTicks | Hidden until triggered | `StopOrderTest` |

## EP-11: Market Operations & Trading Sessions [P0]

### ET-904 — Trading Session State Machine & Halt Semantics (`BACKLOG` | `M9` | `Critical` | `Medium`)

- **Story:** As an ADMIN, I want explicit trading session phases (CLOSED, PRE_OPEN, OPENING_AUCTION, CONTINUOUS, CLOSING_AUCTION, HALTED, CIRCUIT_BREAKER), so that order acceptance and cancellations follow market rules.
- **Description:** Replace static ACTIVE/HALTED flag with transactional trading_sessions FSM executed on the instrument single-writer thread. Requires ADR-0011.
- **Dependencies:** `ET-307`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-11; ADR-0011 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-904-1` | Session | Instrument enters HALTED phase | New aggressive LIMIT/MARKET submitted | Rejected with 422 INSTRUMENT_HALTED; resting book intact; cancels follow halt config | Halt semantics enforced | `TradingSessionIT` |

### ET-905 — Deterministic Opening & Closing Auction Uncrossing (`BACKLOG` | `M9` | `Critical` | `Large`)

- **Story:** As an exchange operator, I want a deterministic uncrossing algorithm maximizing executable volume and breaking ties consistently, so that auctions replay bit-identically across restarts.
- **Description:** Implement indicative uncrossing calculation in PRE_OPEN and atomic cross in OPENING_AUCTION/CLOSING_AUCTION persisted in auction_results. Requires ADR-0011.
- **Dependencies:** `ET-904`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-11; ADR-0011 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-905-1` | Auction | Crossed PRE_OPEN book with multiple tie prices | OPENING_AUCTION uncross runs twice from identical commands | Maximizes executable volume, minimizes imbalance, breaks ties deterministically with bit-identical fills | Deterministic auction cross | `AuctionUncrossTest` |

## EP-12: Pre-Trade Risk Management & Kill Switches [P0]

### ET-906 — Synchronous Pre-Trade Risk Gate (`BACKLOG` | `M9` | `Critical` | `Large`)

- **Story:** As a risk system, I want every order checked against max qty, max notional, price collar, position limits, and rate limits BEFORE entering the matching book, so that invalid exposure cannot execute.
- **Description:** Implement risk_limits, risk_breach_events, Math.multiplyExact notional checks, fat-finger collar, and net position exposure gate. Requires ADR-0007.
- **Dependencies:** `ET-307, ET-908`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-12; ADR-0007 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-906-1` | Risk | Order breaches max notional, price collar, or position limit | Order submitted | Blocked synchronously BEFORE touching matching engine; risk_breach_events row persisted | Zero risk breach fills | `PreTradeRiskIT` |

### ET-907 — Scoped Kill Switches (Trader, Instrument, Exchange) (`BACKLOG` | `M9` | `Critical` | `Medium`)

- **Story:** As an ADMIN, I want kill switches with REJECT_NEW_ONLY and CANCEL_ALL_AND_BLOCK modes at trader, instrument, and exchange scopes, so that runaway activity can be halted atomically.
- **Description:** Persist kill_switches with mandatory reason, cancel resting orders per writer thread with cancelReason=KILL_SWITCH, and survive restarts. Requires ADR-0007.
- **Dependencies:** `ET-906`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-12; ADR-0007 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-907-1` | Safety | ADMIN activates CANCEL_ALL_AND_BLOCK kill switch for a trader | Switch executes | All resting orders for that trader canceled with KILL_SWITCH; new orders rejected until ADMIN reset | Atomic kill switch verified | `KillSwitchIT` |

## EP-13: Portfolio, Cash Ledger & Position Management [P0]

### ET-908 — Double-Entry Cash Ledger & Order Reservations (`BACKLOG` | `M9` | `Critical` | `Large`)

- **Story:** As a TRADER, I want simulated cash reserved on BUY acceptance and released on fills/cancels via an append-only ledger, so that available cash never diverges from order activity.
- **Description:** Create trader_accounts and append-only ledger_entries keyed uniquely by (source_type, source_id, entry_seq); exact integer ticks only. Requires ADR-0007.
- **Dependencies:** `ET-307`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-13; ADR-0007 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-908-1` | Ledger | BUY LIMIT rests, partially fills with price improvement, then cancels remainder | Ledger entries summed | SUM(cash_delta) == available_cash + reserved_cash with exact integer ticks | Zero cash drift | `PortfolioLedgerIT` |

### ET-909 — Positions, Average Entry & Exact PnL (`BACKLOG` | `M9` | `Critical` | `Medium`)

- **Story:** As a TRADER, I want net position, average entry price, realized PnL, and unrealized PnL reconciled strictly with executions, so that I can track portfolio risk in real time.
- **Description:** Maintain positions per (trader_id, instrument_id) with zero float arithmetic and GET /v1/portfolio endpoints scoped strictly to session traderId.
- **Dependencies:** `ET-908`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-13; ADR-0007 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-909-1` | Reconciliation | Series of buys, sells, and partial fills commit | Position queried | SUM(signed execution qty) == positions.net_qty; exact realized/unrealized PnL | Exact execution reconciliation | `PositionReconciliationIT` |

## EP-14: Post-Trade Processing & Simulated Settlement [P1]

### ET-1001 — Idempotent T+1 Settlement Batch Processing (`BACKLOG` | `M10` | `High` | `Medium`)

- **Story:** As an ADMIN, I want idempotent end-of-day settlement batches netting obligations per trader and instrument, so that re-running a settlement date never creates duplicate entries.
- **Description:** Create settlement_batches & settlement_instructions tables and POST /v1/admin/settlement/run.
- **Dependencies:** `ET-909`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-14`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1001-1` | Idempotency | Settlement batch runs for 2026-12-20 | Same batch is re-triggered | Zero duplicate settlement_instructions created; identical totals returned | Idempotent settlement | `SettlementBatchIT` |

### ET-1002 — Three-Way Reconciliation & Break Reporting (`BACKLOG` | `M10` | `High` | `Medium`)

- **Story:** As an ADMIN, I want automated reconciliation proving executions, positions, and settlement legs match exactly, so that any accounting break is surfaced immediately.
- **Description:** Create reconciliation_runs & reconciliation_breaks tables with break-injection IT test.
- **Dependencies:** `ET-1001`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-14`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1002-1` | Reconciliation | Synthetic discrepancy injected into test position | 3-way reconciliation runs | Detects break accurately and persists reconciliation_breaks row | Break detection proven | `ReconciliationIT` |

## EP-15: Level 1 & Level 2 Market Data Distribution [P1]

### ET-1003 — Sequenced L1/L2 Market Data SSE Stream (`BACKLOG` | `M10` | `High` | `Large`)

- **Story:** As an authenticated observer, I want a live SSE stream of L1 quotes, L2 deltas, trades, and session states tagged with engineSeq, so that I detect gaps and resync cleanly.
- **Description:** GET /v1/instruments/{symbol}/stream with bounded per-subscriber queue isolating matching writer from slow clients. Requires ADR-0008.
- **Dependencies:** `ET-904`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-15; ADR-0008 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1003-1` | Resilience | Slow SSE consumer stops reading from stream | Fast orders match concurrently | Slow client disconnects cleanly without blocking matching writer; gap triggers resync | Writer isolation proven | `MarketDataStreamIT` |

## EP-16: Market Surveillance & Compliance [P1]

### ET-1004 — Deterministic Surveillance Rule Engine (`BACKLOG` | `M10` | `High` | `Large`)

- **Story:** As a compliance reviewer, I want async rules detecting wash trades, spoofing/layering proxies, high cancel ratios, and price-ramp bursts, so that suspicious behavior is flagged reproducibly.
- **Description:** Create surveillance_rules, surveillance_alerts, and alert_notes processed off the matching thread. Requires ADR-0009.
- **Dependencies:** `ET-307, ET-902`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-16; ADR-0009 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1004-1` | Determinism | Replay identical order_events twice | Surveillance rule engine runs | Produces identical surveillance_alerts asynchronously off matching thread | Deterministic alerts | `SurveillanceEngineTest` |

### ET-1005 — Reconstructable Regulatory Audit Timeline (`BACKLOG` | `M10` | `Medium` | `Medium`)

- **Story:** As an ADMIN, I want an ordered, reconstructable timeline of order events, amendments, risk breaches, and executions for any order, so that disputes can be audited end-to-end.
- **Description:** GET /v1/admin/surveillance/orders/{orderId}/timeline uniting order_events, order_amendments, risk_breach_events, and executions.
- **Dependencies:** `ET-1004, ET-901, ET-906`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-16`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1005-1` | Audit | Order submitted, amended, breached, filled | ADMIN fetches timeline | Chronological reconstruction matches exact engineSeq/eventIndex ordering | Full audit trail | `AuditTimelineIT` |

## EP-17: Execution Analytics (TCA) [P2]

### ET-1101 — Execution Analytics (TCA) Metrics (`BACKLOG` | `M11` | `Medium` | `Medium`)

- **Story:** As a TRADER, I want arrival slippage, VWAP, spread capture, fill rate, and maker/taker mix computed with exact scaled math, so that I can evaluate execution quality.
- **Description:** Read-only SQL aggregations and tca_daily_metrics summary table; zero floating-point arithmetic. Requires ADR-0009.
- **Dependencies:** `ET-909`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-17; ADR-0009 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1101-1` | Accuracy | Multi-fill executions exist | TCA endpoint runs | Computes exact scaled VWAP, arrival slippage bps, and maker/taker ratio without floats | Zero float drift | `TcaAnalyticsTest` |

## EP-18: Operational Monitoring & Incident Management [P2]

### ET-1102 — Incident Log & SLO Operational Dashboard (`BACKLOG` | `M11` | `Medium` | `Medium`)

- **Story:** As an operator, I want an ops_incidents log linked to kill switches and recovery events alongside Prometheus SLO metrics, so that operational incidents are tracked cleanly.
- **Description:** Create ops_incidents table and link kill-switch/recovery events; builds on ET-601/ET-602/ET-603.
- **Dependencies:** `ET-601, ET-907`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-18`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1102-1` | Ops | Kill switch triggers and recovers | Ops incident log queried | Incident record linked to kill-switch/recovery event with UTC timestamps | Incident traceability | `OpsIncidentIT` |

## EP-19: AI Operations Copilot (Read-Only Advisory) [P2]

### ET-1103 — Read-Only AI Operations Copilot (`BACKLOG` | `M11` | `Medium` | `Large`)

- **Story:** As an ADMIN, I want an optional read-only AI copilot summarizing alerts, reconciliation breaks, and order timelines with exact IDs, so that incident triage is faster with zero execution risk.
- **Description:** Strict read-only tool interface, secret/credential redaction, feature-flag disabled by default when no key is set. Requires ADR-0010.
- **Dependencies:** `ET-1002, ET-1005`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §3 EP-19; ADR-0010 (Proposed)`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1103-1` | Security | AI Copilot receives alert-summary prompt | Tool registry inspected | Zero write/order/risk/SQL tools exist; secrets redacted; disabled by default without opt-in key | Strictly read-only | `CopilotGuardrailTest` |

## EP-20: Agentic AI Engineering Workflow Showcase [P3]

### ET-1201 — Multi-Agent Traceability & Challenge Artifacts (`BACKLOG` | `M12` | `Low` | `Medium`)

- **Story:** As a technical lead, I want CI-verifiable traceability linking Story -> AC -> Code -> Test -> Independent Review across all 7 roles, so that the repo showcases disciplined agentic engineering.
- **Description:** Standardize evidence artifacts and adversarial review templates in experiments/ai-agent-evaluations/ and validate-repo.sh.
- **Dependencies:** `ET-702`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §7`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1201-1` | Governance | Completed feature PR checked | Traceability validator runs | Links Story -> AC -> Diff -> Test output -> Independent Review verdict | Full engineering provenance | `validate-repo.sh` |

### ET-1202 — Agentic Engineering Evaluation Harness (`BACKLOG` | `M12` | `Low` | `Medium`)

- **Story:** As an AI engineering architect, I want repeatable evaluation scenarios scoring agent compliance with invariants, security rules, and spec discipline, so that prompt/workflow changes are measured objectively.
- **Description:** Offline rubric & replay scenarios verifying agents never modify approved ADRs/schemas silently or claim unexecuted tests passed.
- **Dependencies:** `ET-1201`
- **References:** `docs/INSTITUTIONAL_ROADMAP.md §7`

| AC ID | Category | Given | When | Then | Expected Result | Planned Test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `AC-1202-1` | Evaluation | Agent evaluation suite executes | Prompts/workflows tested | Scores invariant compliance, refusal to bypass approval gates, and honest test reporting | Objective eval report | `AgentEvalSuite` |

## Decision, Change & Gap Log

| Date | Ref / ID | Area | Decision / Change / Gap | Reason / Impact | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 2026-12-20 | `PLAYBOOK-ADR-0001` | Repository Structure | Adopted progressive disclosure with concise AGENTS.md/GEMINI.md/CLAUDE.md, skills-as-workflows, and POSIX shell validation (no Python dependency). | Context-window efficiency and Antigravity compatibility | **Accepted** |
| 2026-12-20 | `SIM-ADR-0001` | Concurrency | Single-writer dedicated platform thread per instrument with bounded ArrayBlockingQueue and immutable AtomicReference snapshots. | Concurrent collections cannot guarantee atomic multi-step exchange invariants | **Accepted** |
| 2026-12-20 | `SIM-ADR-0002` | Financial Precision | Exact signed 64-bit long priceTicks/quantity internally; BigDecimal UNNECESSARY at boundary conversions; zero float/double. | Prevent rounding drift and key-equality bugs without artificial JS cap in Java | **Accepted** |
| 2026-12-20 | `SIM-ADR-0003` | Persistence & Recovery | Single ACID PostgreSQL transaction per command committing orders, executions, events (schemaVersion=1), and watermark before snapshot publish; startup rebuild before readiness UP. | Eliminates dual-writes and ghost executions without custom WAL complexity in v1 | **Accepted** |
| 2026-12-20 | `SIM-ADR-0004` | Architecture Scope | Modular monolith with PostgreSQL; defer Kafka, Redis, and microservices in v1. | Keep complexity focused on exchange correctness and measurable bottlenecks | **Accepted** |
| 2026-12-20 | `SIM-ADR-0005` | Idempotency & IDs | UNIQUE(trader_id, client_order_id) with SHA-256 request_hash; deterministic UUIDv3 orderId/tradeId; 200/422 replay; 409 mismatch; v1 cancel retry via GET. | Zero duplicate executions across retries and restarts; bit-identical replay | **Accepted** |
| 2026-12-20 | `REVIEW-F-01` | Lifecycle & Conservation | UNKNOWN_INSTRUMENT returns 404 unpersisted (no FK); conservation sum scoped to accepted orders (status != REJECTED); REJECTED enforces 0/0/0. | Resolve FK contradiction and global conservation invariant bug found in review | **Accepted** |
| 2026-12-20 | `REVIEW-F-02` | Order States | 5 states only (NEW, PARTIALLY_FILLED, FILLED, CANCELED, REJECTED); no OPEN state; US spelling CANCELED standardized. | Eliminate redundant states and naming drift | **Accepted** |
| 2026-12-20 | `REVIEW-F-07/F-11` | TIF & Sequencing | Added TimeInForce (GTC/IOC) and CancelReason enum; persisted rejections on known instruments consume monotonic per-instrument engineSeq. | Explicit market semantics and alignment with V1 NOT NULL last_engine_seq | **Accepted** |
| 2026-12-20 | `REVIEW-F-09` | FIFO Recovery | acceptedEngineSeq is immutable after acceptance (never updated on partial fills or SQL UPDATE). | Prevent silent FIFO priority loss after restart recovery | **Accepted** |
| 2026-12-20 | `GAP-01` | Milestone Numbering | PRD.md §6 reconciled with approved 8-milestone execution roadmap (M1–M8) matching PRODUCT_BACKLOG.md. | Documentation sync complete | **Accepted** |
| 2026-12-20 | `GAP-02` | Prometheus Dependency | API_SPEC.md mentions /actuator/prometheus; application.yml exposes health,info,metrics until ET-601 adds micrometer-registry-prometheus. | Avoid premature unused dependency in M1 | **Open** |
| 2026-12-20 | `GAP-03` | Doc Status Headers | SECURITY_THREAT_MODEL.md and PERFORMANCE_PLAN.md remain Proposed (v1.0) until M7/M8 evidence is collected. | Honest status tracking | **Open** |
| 2026-12-20 | `GAP-04` | UI Open-Orders Endpoint | Resolved in API_SPEC.md v1.2 by adding GET /v1/orders with X-Trader-Id scoping, optional symbol/status filters, and opaque keyset cursor (created_at DESC, order_id DESC) backed by Flyway V4 index. | Frontend open-orders and history contract implemented and tested | **Accepted** |
| 2026-12-20 | `GAP-05` | Gitignore Rule | Narrow allowlist added for projects/etrading-exchange-simulator/docs/PRODUCT_BACKLOG.xlsx in .gitignore and scripts/validate-repo.sh with regression check proving other *.xlsx remain blocked. | Global *.xlsx protection preserved | **Accepted** |
| 2026-12-20 | `GAP-06` | Local Tooling | OrbStack Docker daemon is now UP and healthy (etrading-postgres PostgreSQL 16 on 127.0.0.1:5432). Testcontainers 1.19.8 requires DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_RYUK_DISABLED=true -Dapi.version=1.44. psql and gh CLI remain uninstalled. | ET-005 unblocked and verified DONE | **Accepted** |
| 2026-12-20 | `ET-101-DONE` | M2 Delivery | ET-101 implemented (13 pure-JDK domain types), fixed all 5 independent review findings (Symbol \A..\z, allowlist ArchitectureBoundaryTest + regression tests, OrderId NPE/hygiene, exact RejectReason assertions, null/edge tests), re-reviewed read-only by separate subagent (APPROVE), verified via mvn -B -o test (36/36 passed, 0 failed, 0 skipped) and validate-repo.sh (50/50 passed). ET-102 is READY. | All ACs and independent review gates passed | **Accepted** |
| 2026-12-20 | `GAP-07` | DB Constraint Alignment | Resolved via new Flyway migration V3__allow_rejected_order_price_type_mismatch.sql (V1 untouched): ck_orders_price_by_type relaxed solely for status='REJECTED'. Live execution pending OrbStack daemon. | Migration added; live PG test pending ET-005 | **Accepted** |
| 2026-12-20 | `M2-DONE` | M2 Delivery | ET-102..ET-105 implemented, independently reviewed by separate read-only subagent, all HIGH/MEDIUM/practical LOW findings fixed (OrderBookSnapshot ordering/head invariants, Order lifecycle/reason/TIF/seq invariants, TickConverter exponent DoS bound, shared OrderId.validateIdentifier, BookLevelSnapshot totalQty>=orderCount, Instrument lot/maxPrice alignment), verified via mvn -B -o test and validate-repo.sh. ET-201 is READY. | Complete domain milestone verified with zero Spring/float deps | **Accepted** |
| 2026-12-20 | `M3-DONE` | M3 Delivery | ET-201..ET-207 implemented in pure JDK+domain engine package (PriceLevel, OrderBook, MatchingEngine, EngineEvent, StagedDelta, CommandResult, CancelOutcome). Used seeded JDK Random property harness (1,000 cmds + 500-cmd replay determinism) with zero new test dependencies per instruction. Independent read-only review findings fixed (quantity<=0 fail-fast IAE, StagedDelta.commit finalized guard, package-private mutable OrderBook methods, restoreOrderAt validation, maker seq pre-check, snapshot-vs-level sum check). ET-301 remains BACKLOG pending ET-005 (Docker). | M3 complete; M4 awaits GAP-07 and Docker availability | **Accepted** |
| 2026-12-20 | `M4-CODE` | M4 Persistence | Implemented V3 migration, Spring JDBC repositories, CommandPersistenceService, RequestHasher, TradeCursor, InstrumentPartition, ExchangeService, unit tests, and PersistenceAndRecoveryIT. Fixed all Critical/High/Medium independent review findings (authoritative writer-thread idempotency check, TransactionSystemException+SQLState 08/57P ambiguous-commit detection, synchronized/retryable triggerRecovery never resurrecting STOPPED, OrderRepository monotonic seq guard). ET-301..ET-307 remain BLOCKED pending live PostgreSQL mvn verify with OrbStack running. | Honest status: unit tests green, live PG IT not yet run | **Open** |
| 2026-12-20 | `M6-UI` | M6 Frontend | Implemented React+TS(strict)+Vite frontend under frontend/ against exact API_SPEC.md v1.1 contracts (zero hardcoded mock data, BigInt tick math). Independent read-only review findings fixed (chained setTimeout + trade merge preserving pagination, AbortController + activeKey race guard, traderId scoping, 409 cancel reconciliation, 422 orderId/reasonCode + 429 Retry-After, no-fetch Hide toggle, BigInt volume, table-scroll, date guard, a11y scope/aria-expanded/role=status). Build passes; ET-501..ET-503 remain BLOCKED pending M5 REST API + OrbStack for live browser testing. | Zero fake data; honest browser-testing blocker recorded | **Open** |
| 2026-12-20 | `DEPLOY-PLAN` | Production Deployment | Added docs/DEPLOYMENT.md (Oracle Cloud Always Free Ampere A1 2 OCPU / 12 GB ARM64 feasibility, Docker Compose Caddy/React/Spring Boot/PostgreSQL architecture, security checklist flagging X-Trader-Id simulated auth, untested backup/restore plan, automation & rollback plan) and backlog story ET-703 with 8 ACs. Awaiting user approval before provisioning or creating deployment infra files. | Zero paid resources provisioned; no public deployment yet | **Proposed** |
| 2026-12-20 | `M5-DONE` | M5 REST API | ET-005 and ET-401..ET-404 implemented and verified DONE. Independent read-only re-review returned APPROVE (all 5 Medium and Low #6-#8 findings confirmed RESOLVED; Low #9 non-blocking). Verified via mvn -B -Dapi.version=1.44 verify (100 unit + 5 PG16 ITs, 0 failures/errors/skipped) and validate-repo.sh. | M5 closed cleanly; ET-301..ET-307 remain BLOCKED pending CancelRaceIT/ReplayEquivalenceIT and remaining M4 ACs | **Accepted** |
| 2026-12-20 | `M6-GAP04-UI` | M6 Frontend | Wired live GET /v1/orders (Open/All History tabs, Refresh, Load older orders cursor pagination) into OrdersPanel/App/api.ts/types/api.ts. Fixed all 2 High + 2 Medium + Low findings from independent read-only review (AbortController + monotonic request ID guards, per-order busyIds, traderId/events guards, terminal lookup switches to ALL, in-place mutation update, role=group a11y, v1.2 comment). Made Vite proxy target configurable via VITE_API_TARGET (default http://localhost:8080; running on 8081 locally to avoid host OrbStack port 8080). Browser subagent excluded from session; ET-501..ET-503 remain BLOCKED pending manual Chrome verification. | Build green (tsc + vite build 224ms); backend 8081 + Vite 5173 running | **Open** |
| 2026-12-20 | `AUTH-IMPL` | EP-09 Auth | AUTH_DESIGN.md v1.1 received final independent read-only APPROVE (4H/8M/8L resolved). Implemented ET-801..ET-806 (API_SPEC.md v1.3, Flyway V5+V6, Spring Security + Spring Session JDBC, SpaCsrfTokenRequestHandler, BCrypt(12) + dummy hash, atomic lockout, LoginRateLimiter, BootstrapAdminInitializer, AdminUserController, OrderController session principal ignoring X-Trader-Id, LoginScreen, AdminUsersPanel, role-aware App.tsx, AuthServiceTest, AuthSecurityIT, updated ExchangeApiIT). ET-806 remains BLOCKED pending manual Chrome login/UI walkthrough. | All backend auth ITs and frontend build green; no cloud deploy yet | **Accepted** |
| 2026-12-20 | `ROADMAP-V2` | Institutional Roadmap | Added docs/INSTITUTIONAL_ROADMAP.md & docs/INSTITUTIONAL_PLATFORM_VISION.md plus proposed EP-10..EP-20 (ET-901..ET-1202, milestones M9-M12 prioritized P0-P3) and ADR-0006..ADR-0011 proposals. Zero application code implemented; awaiting human approval before coding. | Major upgrade plan synchronized with PRODUCT_BACKLOG.md & .xlsx | **Proposed** |
| 2026-12-20 | `PHASE-0-AUDIT` | Phase 0 Closure | Added CancelRaceIT (1,000 CyclicBarrier iterations), ReplayEquivalenceIT, PartitionAndRecoveryIT. Fixed 4 real defects from independent reviews: InstrumentPartition.triggerRecovery() double-execution race (AtomicBoolean), AuthService.doAuthenticate() TOCTOU vs disable/reset (guarded recordLoginSuccess SQL), AbsoluteSessionTimeoutFilter fail-closed on missing authenticatedAt, SecurityConfig /actuator/** restricted to ADMIN. Marked ET-301/ET-304/ET-305 DONE; kept ET-302/ET-303/ET-306/ET-307 BLOCKED honestly pending mid-tx fault IT, real PG ambiguous-commit IT, 150-row concurrent pagination IT, pure ORDER_ACCEPTED v2 priceTicks, per-IP login throttle, and CSRF cookie rotation on login/logout. | Verified via mvn verify (103 unit + 11 PG16 ITs) and validate-repo.sh | **Accepted** |
