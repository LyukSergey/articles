# Interview Preparation — Extended Answers

## 1. Describe your last project and how it was built. What packages, what was used for what?

**Structure:**

"My most recent project was a microservices-based e-commerce platform built with Spring Boot. The system consisted of several independently deployable services, each following a hexagonal architecture pattern.

**Package structure per service:**

- `controller/` — REST API layer. Spring MVC controllers handling HTTP requests, request validation using Jakarta Bean Validation (`@Valid`, `@NotNull`). Responsible only for mapping HTTP to service calls — no business logic here.
- `service/` — Business logic layer. All domain rules, orchestration, transaction management (`@Transactional`). Services communicate with repositories and external clients.
- `repository/` — Data access layer. Spring Data JPA repositories for database operations. Custom queries using `@Query` when needed.
- `entity/` — JPA entities mapped to database tables. Hibernate as the ORM provider.
- `dto/` — Data Transfer Objects for API request/response. Separate from entities to decouple the API contract from the database schema — so we can change the DB structure without breaking clients.
- `config/` — Spring configuration classes. Thread pool configs, security configs, Kafka/SQS consumer configs, bean definitions.
- `client/` — Integration with external services. REST clients using `RestTemplate` or `WebClient`, Kafka producers, SQS publishers.
- `exception/` — Custom exception classes and a global `@ControllerAdvice` exception handler that maps exceptions to proper HTTP responses.
- `mapper/` — MapStruct mappers for converting between entities and DTOs.

**Key technologies:**
- Spring Boot for the application framework
- Spring Data JPA + PostgreSQL for persistence
- Kafka for event-driven communication between services
- SQS for asynchronous task processing
- Redis for caching
- Docker + Kubernetes for containerization and orchestration
- Terraform for infrastructure provisioning
- JUnit 5 + Mockito for testing"

---

## 2. SQS vs Kafka — When would you use one over the other?

**Amazon SQS — Simple Queue Service:**

"I would use SQS when I need a simple, managed message queue for point-to-point communication. SQS is fire-and-forget — a producer sends a message, one consumer picks it up, processes it, and the message is deleted.

Best for:
- **Task queues** — processing orders, sending emails, generating reports. Each task should be processed exactly once by one consumer.
- **Decoupling services** — Service A doesn't need to know about Service B. It just puts a message on the queue.
- **Variable load** — SQS scales automatically. If 1,000 messages arrive at once, consumers process them at their own pace. No backpressure to manage.
- **When you don't need message history** — once consumed, the message is gone.

SQS is fully managed by AWS — no brokers to maintain, no clusters to configure, no replication to worry about. Operationally, it's almost zero effort.

**Apache Kafka:**

I would use Kafka when I need an event streaming platform — not just a queue, but a persistent, ordered log of events that multiple consumers can read independently.

Best for:
- **Event-driven architecture** — when multiple services need to react to the same event. An `OrderPlaced` event might be consumed by the payment service, inventory service, notification service, and analytics — each independently, at their own pace.
- **Event sourcing** — the event log IS the source of truth. You can rebuild state by replaying events.
- **High throughput** — Kafka handles millions of messages per second with low latency. Partitioning allows horizontal scaling.
- **Message replay** — consumers can go back and re-read messages. If a new service joins, it can process the entire history. SQS doesn't support this — once a message is consumed, it's gone.
- **Ordering guarantees** — messages within a partition are strictly ordered. Critical for financial transactions, inventory updates, or any sequence-dependent logic.

**Summary:**

| | SQS | Kafka |
|---|---|---|
| Model | Queue (point-to-point) | Log (pub-sub, multiple consumers) |
| Message retention | Deleted after consumption | Retained for configured period (days/weeks) |
| Replay | No | Yes |
| Ordering | FIFO queues only, limited | Per-partition ordering guaranteed |
| Scaling | Automatic | Manual (partitions, brokers) |
| Operations | Fully managed (AWS) | Self-managed or managed (Confluent, MSK) |
| Best for | Task processing, decoupling | Event streaming, event sourcing, analytics |

The simplest rule: if one message should be processed by one consumer — SQS. If one event should be visible to many consumers — Kafka."

---

## 3. What databases have you worked with? Difference between SQL and NoSQL? When would you use which?

**SQL (Relational):**

"I've worked with PostgreSQL and MySQL. SQL databases store data in structured tables with predefined schemas, relationships (foreign keys), and support ACID transactions.

Best for:
- **Structured data with relationships** — users, orders, products, payments. When data naturally fits into tables and rows with clear relationships.
- **Complex queries** — JOINs across multiple tables, aggregations, reporting. SQL is incredibly powerful for ad-hoc queries.
- **Data integrity is critical** — ACID transactions guarantee that a bank transfer either fully succeeds or fully rolls back. No partial state.
- **Schema is known upfront** — the data model is stable and well-defined.

**NoSQL:**

I've worked with Elasticsearch and Redis. NoSQL databases trade strict schema and relationships for flexibility and scalability.

- **Elasticsearch** — distributed search and analytics engine built on Apache Lucene. Stores JSON documents and provides near real-time full-text search, aggregations, and filtering. Best for: search functionality (product search, log search), log aggregation and analysis (ELK stack — Elasticsearch, Logstash, Kibana), real-time analytics dashboards, and any use case where you need fast, flexible querying across large volumes of unstructured or semi-structured data. Unlike a traditional database, Elasticsearch is optimized for **reads and search** — you typically use it alongside a primary database (e.g., PostgreSQL is the source of truth, Elasticsearch is the search layer).

- **Redis (Key-Value Store)** — in-memory, extremely fast. Best for: caching (session data, API responses), rate limiting, leaderboards, real-time counters. Not a primary database — it's a performance layer in front of your main DB.

- **DynamoDB (AWS managed NoSQL)** — key-value + document. Best for: high-throughput, low-latency access patterns. When you know your access patterns upfront and can model data around them.

**When to use which:**

| Scenario | Choose |
|---|---|
| Financial transactions, banking | SQL — ACID is non-negotiable |
| E-commerce orders, inventory | SQL — complex queries, relationships |
| User sessions, caching | Redis — speed, TTL |
| Product catalog with varying attributes | MongoDB — flexible schema |
| Real-time analytics, time series | NoSQL — write-heavy, append-only |
| Unknown or evolving requirements | Start with SQL — migrate later if needed |

My default: **start with PostgreSQL** unless there's a specific reason not to. It handles 90% of use cases, has excellent tooling, and adding Redis as a cache layer solves most performance needs."

---

## 4. What tests did you write? What methodologies did you use?

"I follow the testing pyramid approach — many unit tests, fewer integration tests, minimal end-to-end tests.

**Unit Tests (JUnit 5 + Mockito):**
- Test individual classes in isolation
- Mock dependencies using Mockito (`@Mock`, `@InjectMocks`, `when().thenReturn()`)
- Fast — run in milliseconds, no Spring context needed
- Cover business logic in service classes, edge cases, error handling
- I aim for meaningful coverage, not a coverage percentage. Testing getters/setters is waste — testing a complex calculation or a state machine transition is valuable.

**Integration Tests (Spring Boot Test):**
- `@SpringBootTest` — loads the full Spring context
- Test how components work together — controller → service → repository → database
- Use `@Testcontainers` with a real PostgreSQL container instead of H2 — because H2 behaves differently from PostgreSQL in subtle ways (functions, constraints, locking). I've seen tests pass on H2 and fail in production.
- Test Kafka/SQS consumers with embedded brokers or Testcontainers
- Slower — seconds to start, but catch integration bugs that unit tests miss

**Contract Tests:**
- When two services communicate via REST or messaging, contract tests ensure both sides agree on the format. Prevents the classic "my service sends `userId`, your service expects `user_id`" bug.

**What I test first:**
1. Happy path — does it work at all?
2. Error cases — what happens with invalid input, null values, missing data?
3. Edge cases — empty lists, boundary values, concurrent access
4. Regression — when a bug is found, write a test that reproduces it before fixing

**Methodology:**
- TDD when the logic is complex or the requirements are clear — write the test first, see it fail, implement, see it pass, refactor.
- Test after implementation when exploring or prototyping — I don't want tests slowing down experimentation.
- Given-When-Then structure in tests for readability."

---

## 5. How did you communicate with QA? What happened after finishing a feature?

"My typical workflow after finishing a feature:

1. **Self-review** — I review my own PR before asking anyone else. Check for obvious issues, missing tests, code style.

2. **PR description** — I write a clear description: what changed, why, how to test it, any edge cases QA should pay attention to. If there are UI changes, I include screenshots.

3. **Code review** — another developer reviews the code. We discuss design decisions, potential issues, and edge cases.

4. **Deploy to staging/QA environment** — after code review approval, the feature is deployed to a test environment.

5. **QA handoff** — I communicate with QA directly:
   - Share the ticket with acceptance criteria
   - Explain what was implemented and what edge cases I already covered with automated tests
   - Highlight areas that need manual testing — especially UI flows, cross-browser issues, or scenarios that are hard to automate
   - If the feature involves complex business logic, I walk QA through the flow so they understand the expected behavior

6. **Bug feedback loop** — if QA finds a bug:
   - They create a ticket with steps to reproduce, expected vs actual behavior, screenshots/logs
   - I fix the bug, add a regression test, and redeploy
   - QA re-verifies

7. **Sign-off** — QA approves, the feature moves to production deployment.

The key principle: **QA is not a gatekeeper, they're a partner.** The earlier I involve them (even during development for complex features), the fewer surprises at the end."

---

## 6. How did you use Terraform? What commands?

"I used Terraform to provision and manage AWS infrastructure as code — instead of clicking through the AWS console, all infrastructure is defined in `.tf` files and versioned in Git.

**What I managed with Terraform:**
- VPCs, subnets, security groups (networking)
- ECS/EKS clusters (container orchestration)
- RDS instances (PostgreSQL databases)
- SQS queues, SNS topics
- S3 buckets
- IAM roles and policies
- CloudWatch alarms and log groups

**Key commands:**

```bash
# Initialize — downloads provider plugins (AWS, etc.), sets up backend (S3 for state)
terraform init

# Plan — shows what Terraform WILL do without actually doing it
# This is the most important command — always review the plan before applying
terraform plan

# Apply — executes the plan. Creates/modifies/destroys resources
terraform apply

# Destroy — tears down all resources managed by this Terraform config
# Used for dev/staging environments, never for production
terraform destroy

# Format — auto-formats .tf files to canonical style
terraform fmt

# Validate — checks syntax and internal consistency
terraform validate

# State — inspect or modify the state file
terraform state list    # list all managed resources
terraform state show aws_instance.web  # show details of one resource
```

**Workflow:**
1. Write/modify `.tf` files
2. `terraform plan` — review changes
3. Code review the `.tf` changes like any other code
4. `terraform apply` — apply via CI/CD pipeline (not manually in production)

**Key concept: state file** — Terraform keeps track of what it manages in a state file. This file maps your `.tf` configuration to real AWS resources. We stored it in S3 with DynamoDB locking to prevent two people from applying changes simultaneously."

---

## 7. What is Dependency Injection? Did you use other frameworks besides Spring?

"**Dependency Injection** is a design pattern where an object receives its dependencies from the outside instead of creating them itself.

**Without DI:**
```java
public class OrderService {
    private final OrderRepository repo = new OrderRepository(); // creates its own dependency
    private final EmailClient email = new EmailClient();         // tightly coupled
}
```

Problems:
- `OrderService` is tightly coupled to specific implementations
- Can't replace `OrderRepository` with a mock in tests
- Can't swap `EmailClient` for a different implementation without changing `OrderService`

**With DI:**
```java
public class OrderService {
    private final OrderRepository repo;
    private final EmailClient email;

    // Dependencies are INJECTED from outside
    public OrderService(OrderRepository repo, EmailClient email) {
        this.repo = repo;
        this.email = email;
    }
}
```

Now:
- In production: Spring injects real implementations
- In tests: you inject mocks
- Need a different email provider? Inject a different implementation. `OrderService` doesn't change.

**Spring's DI:** Spring manages object lifecycle through its IoC (Inversion of Control) container. You annotate classes with `@Service`, `@Repository`, `@Component`, and Spring creates them, wires dependencies, and manages their lifecycle.

**Other DI frameworks:**
- **Google Guice** — lightweight DI framework. Used at Google internally. Simpler than Spring, no annotation scanning — you define bindings explicitly in modules. Good for non-web applications where Spring is overkill.
- **CDI (Contexts and Dependency Injection)** — Java EE / Jakarta EE standard. Built into application servers like WildFly, Payara. Similar to Spring DI but part of the Java standard.
- **Dagger** — compile-time DI, popular in Android development. Generates DI code at compile time instead of runtime reflection — faster startup, no reflection overhead."

---

## 8. What is O(n) linear complexity? How would you explain Binary Search to a non-technical person? What is memory complexity?

**O(n) — Linear Complexity:**

"O(n) means the time to complete a task grows proportionally with the input size.

Example: you have a list of 100 names and you need to find 'John'. In the worst case, you check every name — 100 checks. If the list grows to 1,000 names — 1,000 checks. Double the input = double the time. That's linear.

```java
// O(n) — check every element
for (int i = 0; i < list.size(); i++) {
    if (list.get(i).equals("John")) return i;
}
```

Other complexities for reference:
- O(1) — constant: HashMap.get(). Doesn't matter if there are 10 or 10 million entries — same speed.
- O(n) — linear: scanning an array.
- O(log n) — logarithmic: Binary Search. Much faster than O(n) on large data.
- O(n²) — quadratic: nested loops. 1,000 items = 1,000,000 operations. Usually a red flag.

**Binary Search — Explained for Non-Technical Person:**

Imagine you're looking for a word in a physical dictionary — say, 'Mango'.

You don't start from page 1 and read every page. Instead:
1. You open the dictionary in the middle — you see words starting with 'L'
2. 'Mango' starts with 'M', which comes after 'L' — so you ignore the entire first half
3. You open the middle of the remaining half — you see 'N'
4. 'M' comes before 'N' — you ignore the second half
5. You keep halving until you find 'Mango'

A 1,000-page dictionary? You find any word in about 10 steps. A 1,000,000-page dictionary? About 20 steps. That's the power of halving — each step eliminates half of what's left.

Key requirement: the dictionary must be **sorted**. Binary search doesn't work on a shuffled list.

**Memory Complexity (Space Complexity):**

Time complexity measures how long an algorithm takes. Memory complexity measures **how much extra memory** it uses.

```java
// O(1) space — uses a fixed amount of memory regardless of input size
int sum = 0;
for (int num : numbers) {
    sum += num; // just one variable, no matter how big the array
}

// O(n) space — creates a new data structure proportional to input size
List<Integer> copy = new ArrayList<>(numbers); // duplicates the entire list

// O(1) space — sorts in place, no extra array
Arrays.sort(numbers); // modifies the original array

// O(n) space — merge sort creates temporary arrays during merging
```

The trade-off: sometimes you can use more memory to save time, or less memory at the cost of speed. For example, caching (HashMap) uses O(n) memory but gives O(1) lookups instead of O(n) scans."

---

## 9. Best and worst project? What would you change?

"**Best project:**

A payment processing system that handled real-time financial transactions. What made it great:
- Clear requirements from the start — regulatory compliance meant no ambiguity
- Strong team — experienced developers who challenged each other's ideas in code reviews
- Well-defined architecture — event-driven with Kafka, each service had a single responsibility
- Comprehensive testing — integration tests with real databases, contract tests between services
- Monitoring — Grafana dashboards, alerting, distributed tracing with Jaeger. When something went wrong, we knew within seconds.

The result: the system handled peak loads without incidents and was easy to extend with new payment methods.

**Worst project:**

An internal tool that started as 'just a quick CRUD app' but grew into a critical system without proper planning.

Problems:
- No architecture upfront — everything was in one monolith, one package, no separation of concerns
- No tests — 'we'll add them later' turned into 'we can't add them now because nothing is testable'
- Business logic in controllers — 500-line controller methods mixing HTTP handling, validation, database queries, and email sending
- No CI/CD — manual deployments via SSH to a server
- Knowledge concentrated in one person who left

**What I would change:**
1. Push back on 'just make it work' — spend one week on architecture before writing code. Even a simple layered architecture (controller → service → repository) would have saved months of pain later.
2. Write tests from day one — not for coverage numbers, but for confidence when changing code
3. Set up CI/CD immediately — even a basic pipeline (build → test → deploy) prevents 'works on my machine' problems
4. Document decisions — not the code, but WHY we chose certain approaches. ADRs (Architecture Decision Records) — one page per decision."

---

## 10. On-call rotation 24/7 — Are you OK with that?

"Yes, I'm comfortable with on-call rotation. I've done it before and I think it's a natural part of owning a production system. When you build it, you should be able to support it — it creates a feedback loop that makes you write better code.

A few things that make on-call sustainable:
- **Good monitoring and alerting** — if alerts are meaningful and actionable (not noise), on-call is manageable. The worst on-call is when every alert is 'something might be wrong, go figure it out.'
- **Runbooks** — documented procedures for common incidents. At 3 AM, you don't want to debug from scratch.
- **Post-mortems** — after each incident, fix the root cause so the same alert doesn't wake you up twice.
- **Fair rotation** — as long as the schedule is balanced and there's a clear escalation path, I'm fully on board.

Regarding the 9-hour time difference — I can adapt my working hours to have reasonable overlap with the team. I've worked with distributed teams before and the key is clear communication: async communication for non-urgent topics (Slack, documented decisions), synchronous meetings for discussions that need real-time back-and-forth."

---

## 11. How would you investigate a production bug? What tools would you use?

"My investigation process:

**Step 1: Understand the impact**
- Who is affected? All users or specific ones?
- When did it start? Check deployment history — did we deploy something recently?
- Is it intermittent or consistent?

**Step 2: Check logs**
- **Centralized logging** (ELK Stack — Elasticsearch, Logstash, Kibana or CloudWatch Logs) — search for error messages, stack traces, correlation IDs
- Filter by time range, service name, error level
- Look for the FIRST error, not the cascade of failures that followed

**Step 3: Check metrics and dashboards**
- **Grafana / CloudWatch** — look for anomalies: CPU spike, memory leak, increased latency, error rate spike, database connection pool exhaustion
- Compare current metrics with the same time yesterday/last week — is this new behavior?

**Step 4: Distributed tracing**
- **Jaeger / Zipkin / AWS X-Ray** — trace a single request across multiple services
- Find where the request failed or slowed down
- Especially useful in microservices — the symptom is in Service A, but the root cause is in Service C

**Step 5: Reproduce**
- Can I reproduce it locally or in staging?
- Check the exact input/state that triggers the bug
- If it's a race condition or concurrency issue — harder to reproduce, look for thread dumps

**Step 6: Fix and prevent**
- Write a test that reproduces the bug BEFORE fixing it
- Fix the root cause, not the symptom
- Deploy the fix
- Monitor to confirm the fix works
- Write a post-mortem: what happened, why, how we fixed it, how we prevent it in the future

**Tools summary:**
| Purpose | Tools |
|---|---|
| Logs | ELK Stack, CloudWatch Logs, Splunk |
| Metrics/Dashboards | Grafana, CloudWatch, Datadog |
| Tracing | Jaeger, Zipkin, AWS X-Ray |
| APM | New Relic, Datadog APM |
| Database | pgAdmin, slow query logs, `EXPLAIN ANALYZE` |
| Thread/heap dumps | `jstack`, `jmap`, VisualVM |
| Network | `curl`, Postman (manual API testing) |"

---

## 12. Have you conducted interviews? How did it go?

"Yes, I've been on the interviewing side multiple times. My approach:

**Before the interview:**
- Review the candidate's CV carefully — note specific technologies they mention, projects they highlight, any gaps or interesting patterns
- Prepare questions tailored to their experience — don't ask a frontend developer about database internals
- Have a scoring rubric — not just 'good' or 'bad', but specific criteria: problem-solving approach, communication, technical depth, cultural fit

**During the interview:**

- **Start easy** — ask about their recent project in their own words. This relaxes the candidate and gives me context for deeper questions. I can tell a lot from how someone describes their own work — do they understand the architecture, or did they just write code in isolation?

- **Technical questions** — I prefer open-ended questions over trivia:
  - 'How would you design X?' over 'What is the definition of X?'
  - 'Tell me about a time you had a production issue and how you resolved it' — real experience reveals more than textbook answers
  - Follow-up questions based on their answers — go deeper into areas they claim expertise in

- **Coding (if applicable)** — a small practical problem. I care about:
  - How they think — do they ask clarifying questions or just start coding?
  - How they communicate — do they explain their reasoning?
  - How they handle getting stuck — do they panic or work through it methodically?

- **Red flags I watch for:**
  - Can't explain their own projects in depth — suggests they didn't really own the work
  - Blames everything on the team/management — no ownership
  - Claims to know everything perfectly — nobody does, and admitting gaps shows maturity

**After the interview:**
- Write structured feedback immediately, while it's fresh
- Discuss with other interviewers — compare notes, challenge each other's assessments
- Make a clear recommendation: strong yes, yes, no, strong no — with specific reasons

The most important thing I learned from conducting interviews: **the goal is not to trick the candidate. The goal is to find out if they can do the job and if we can work together.** A good interview is a conversation, not an interrogation."

---

## 13. What is ACID?

ACID is a set of four properties that guarantee database transactions are processed reliably. Every relational database (PostgreSQL, MySQL, Oracle) implements ACID. Without it, your data becomes inconsistent under concurrent access or failures.

**A — Atomicity (all or nothing)**

A transaction is indivisible. Either ALL operations within a transaction succeed, or NONE of them do. There is no partial state.

Example: transferring $100 from Account A to Account B requires two operations:
1. Subtract $100 from Account A
2. Add $100 to Account B

If the system crashes after step 1 but before step 2 — atomicity guarantees that step 1 is rolled back. The money doesn't vanish.

```java
@Transactional
public void transfer(Long fromId, Long toId, BigDecimal amount) {
    Account from = accountRepository.findById(fromId).orElseThrow();
    Account to = accountRepository.findById(toId).orElseThrow();

    from.setBalance(from.getBalance().subtract(amount)); // step 1
    to.setBalance(to.getBalance().add(amount));           // step 2
    // If exception is thrown here — BOTH steps are rolled back
}
```

**C — Consistency (valid state to valid state)**

A transaction brings the database from one valid state to another valid state. All rules (constraints, foreign keys, triggers, validations) are enforced. A transaction that violates any rule is rolled back entirely.

Example: if a `balance` column has a constraint `CHECK (balance >= 0)`, a transaction that would make the balance negative is rejected. The database never enters an invalid state.

**I — Isolation (transactions don't interfere)**

Concurrent transactions execute as if they were running one after another. One transaction cannot see the intermediate (uncommitted) state of another.

Example: two users check the last available seat on a flight at the same time. Without isolation, both see "1 seat available" and both book it — overbooking. With isolation, the second transaction waits or is rejected.

Isolation levels (from least to most strict):
| Level | Dirty Read | Non-Repeatable Read | Phantom Read |
|---|---|---|---|
| READ UNCOMMITTED | Yes | Yes | Yes |
| READ COMMITTED | No | Yes | Yes |
| REPEATABLE READ | No | No | Yes |
| SERIALIZABLE | No | No | No |

PostgreSQL default is READ COMMITTED. Most applications use this. SERIALIZABLE is safest but slowest — use only when needed (financial calculations, inventory).

**D — Durability (committed = permanent)**

Once a transaction is committed, it survives any subsequent failure — power outage, crash, disk failure (with replication). The data is written to non-volatile storage (disk) before the commit is acknowledged.

This is why databases use Write-Ahead Logging (WAL) — changes are written to a log file on disk BEFORE being applied to the actual data. If the system crashes, the database replays the WAL on startup to recover committed transactions.

**Summary:**

| Property | Guarantees | What happens without it |
|---|---|---|
| Atomicity | All or nothing | Partial operations — money disappears |
| Consistency | Rules always enforced | Invalid data in database |
| Isolation | No interference between transactions | Overbooking, double spending |
| Durability | Committed data survives crashes | Data loss after restart |

---

## 14. What is SOLID?

SOLID is a set of five design principles for writing maintainable, flexible, and testable object-oriented code. Following SOLID prevents the codebase from becoming a fragile mess where every change breaks something else.

**S — Single Responsibility Principle (SRP)**

A class should have only **one reason to change**. It should do one thing and do it well.

```java
// WRONG: OrderService does everything — business logic, email, PDF generation
public class OrderService {
    public void createOrder(Order order) {
        // validate order
        // save to database
        // send confirmation email
        // generate PDF invoice
        // update inventory
    }
}

// RIGHT: each class has one responsibility
public class OrderService {
    public void createOrder(Order order) { /* validate + save */ }
}
public class OrderNotificationService {
    public void sendConfirmation(Order order) { /* email */ }
}
public class InvoiceService {
    public void generateInvoice(Order order) { /* PDF */ }
}
public class InventoryService {
    public void updateStock(Order order) { /* inventory */ }
}
```

Why it matters: when the email template changes, you only modify `OrderNotificationService`. `OrderService` is untouched — no risk of breaking order creation logic.

**O — Open/Closed Principle (OCP)**

A class should be **open for extension but closed for modification**. You can add new behavior without changing existing code.

```java
// WRONG: adding a new payment method requires modifying existing code
public class PaymentProcessor {
    public void process(Payment payment) {
        if (payment.getType() == PaymentType.CREDIT_CARD) {
            // process credit card
        } else if (payment.getType() == PaymentType.PAYPAL) {
            // process PayPal
        }
        // Adding Bitcoin? Modify this class. Risk breaking existing payments.
    }
}

// RIGHT: new payment methods are added by implementing an interface
public interface PaymentHandler {
    boolean supports(PaymentType type);
    void process(Payment payment);
}

public class CreditCardHandler implements PaymentHandler { ... }
public class PayPalHandler implements PaymentHandler { ... }
public class BitcoinHandler implements PaymentHandler { ... } // NEW — no existing code changed

public class PaymentProcessor {
    private final List<PaymentHandler> handlers;

    public void process(Payment payment) {
        handlers.stream()
            .filter(h -> h.supports(payment.getType()))
            .findFirst()
            .orElseThrow()
            .process(payment);
    }
}
```

**L — Liskov Substitution Principle (LSP)**

Subclasses must be substitutable for their parent class without breaking the program. If code works with a parent type, it must work with any child type.

```java
// WRONG: Square violates expectations of Rectangle
public class Rectangle {
    protected int width, height;
    public void setWidth(int w) { this.width = w; }
    public void setHeight(int h) { this.height = h; }
    public int getArea() { return width * height; }
}

public class Square extends Rectangle {
    @Override
    public void setWidth(int w) { this.width = w; this.height = w; } // surprise!
    @Override
    public void setHeight(int h) { this.width = h; this.height = h; } // surprise!
}

// This code works with Rectangle but breaks with Square:
Rectangle rect = new Square();
rect.setWidth(5);
rect.setHeight(10);
rect.getArea(); // Expected 50, got 100 — broken!

// RIGHT: don't make Square extend Rectangle. Use a Shape interface instead.
public interface Shape {
    int getArea();
}
public class Rectangle implements Shape { ... }
public class Square implements Shape { ... }
```

**I — Interface Segregation Principle (ISP)**

Don't force classes to implement methods they don't use. Many small, focused interfaces are better than one fat interface.

```java
// WRONG: one fat interface
public interface Worker {
    void code();
    void test();
    void design();
    void managePeople();
}

// A developer is forced to implement managePeople() — makes no sense
public class Developer implements Worker {
    public void code() { /* OK */ }
    public void test() { /* OK */ }
    public void design() { /* OK */ }
    public void managePeople() { /* ??? I'm a developer */ }
}

// RIGHT: split into focused interfaces
public interface Coder { void code(); }
public interface Tester { void test(); }
public interface Designer { void design(); }
public interface Manager { void managePeople(); }

public class Developer implements Coder, Tester { ... }
public class TeamLead implements Coder, Manager { ... }
```

**D — Dependency Inversion Principle (DIP)**

High-level modules should not depend on low-level modules. Both should depend on **abstractions** (interfaces).

```java
// WRONG: OrderService depends directly on MySQLRepository
public class OrderService {
    private final MySQLOrderRepository repo; // coupled to MySQL
    // What if we switch to PostgreSQL? Change OrderService.
}

// RIGHT: OrderService depends on an interface
public class OrderService {
    private final OrderRepository repo; // interface — doesn't know or care about the database
}

public interface OrderRepository {
    void save(Order order);
}

public class MySQLOrderRepository implements OrderRepository { ... }
public class PostgresOrderRepository implements OrderRepository { ... }
public class InMemoryOrderRepository implements OrderRepository { ... } // for tests
```

This is the principle that enables Dependency Injection. Spring's `@Autowired` injects the concrete implementation at runtime — your business logic never references it directly.

**Summary:**

| Principle | One-line rule | Violation symptom |
|---|---|---|
| **S** — Single Responsibility | One class = one reason to change | God classes with 1000+ lines |
| **O** — Open/Closed | Add behavior without modifying existing code | Giant if/else or switch blocks |
| **L** — Liskov Substitution | Subclass works wherever parent works | Unexpected behavior after inheritance |
| **I** — Interface Segregation | Small focused interfaces | Classes with empty/throwing method implementations |
| **D** — Dependency Inversion | Depend on abstractions, not implementations | Can't test without a real database |

---

## 15. Database Locks — Optimistic vs Pessimistic

### Optimistic Lock

Assumption: **conflicts are rare**. Don't lock the row upfront. Instead, check at save time whether someone changed the data while we were working with it. Uses a `@Version` column.

```java
@Entity
public class Product {
    @Id
    private Long id;
    private String name;
    private int stock;

    @Version  // JPA auto-increments on every UPDATE
    private Long version;
}
```

```sql
-- Thread 1 reads product (version = 1), Thread 2 also reads (version = 1)
-- Thread 1 updates — success, version becomes 2
UPDATE product SET stock = 9, version = 2 WHERE id = 1 AND version = 1; -- OK
-- Thread 2 tries to update — FAIL, version is no longer 1
UPDATE product SET stock = 8, version = 2 WHERE id = 1 AND version = 1; -- 0 rows → OptimisticLockException
```

### Pessimistic Lock

Assumption: **conflicts are frequent**. Lock the row immediately on read. Other threads wait.

```java
public interface ProductRepository extends JpaRepository<Product, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Product p WHERE p.id = :id")
    Optional<Product> findByIdWithLock(@Param("id") Long id);
}
```

Generates `SELECT ... FOR UPDATE` — row is locked until transaction commits.

| | Optimistic | Pessimistic |
|---|---|---|
| Conflicts | Rare (< 5%) | Frequent |
| Blocking | None — check at save | Yes — SELECT FOR UPDATE |
| Performance | Higher | Lower (threads wait) |
| Deadlock risk | None | Yes |
| Retry logic | Needed (OptimisticLockException) | Not needed |
| Use case | User profile update | Money transfer, last seat booking |

---

## 16. @Transactional and readOnly = true

`@Transactional(readOnly = true)` tells Spring and Hibernate to optimize for reads:

1. **Disables dirty checking** — Hibernate skips checking every entity for changes. Significant CPU/memory savings on large result sets.
2. **Skips flush** — even if you accidentally modify an entity, it won't be written to DB.
3. **JDBC read-only hint** — `connection.setReadOnly(true)`. PostgreSQL can route the query to a **replica** instead of primary.
4. **No snapshot stored** — Hibernate doesn't keep the original copy for comparison. Less memory.

```java
@Transactional(readOnly = true)   // reads — optimized
public List<Order> getOrders() { return orderRepository.findAll(); }

@Transactional                     // writes — default
public void updateStatus(Long id, Status s) { ... }
```

### Propagation types

| Propagation | Behavior |
|---|---|
| `REQUIRED` (default) | Join existing or create new |
| `REQUIRES_NEW` | Always create new, suspend current |
| `SUPPORTS` | Join if exists, run without if not |
| `MANDATORY` | Join if exists, throw if not |
| `NESTED` | Savepoint within current transaction |

---

## 17. @Async — Asynchronous Execution in Spring

`@Async` runs a method in a **separate thread**. The call returns immediately.

```java
@Configuration
@EnableAsync
public class AsyncConfig {
    @Bean(name = "emailExecutor")
    public Executor emailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(5);
        executor.setMaxPoolSize(10);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("email-");
        executor.initialize();
        return executor;
    }
}

@Service
public class NotificationService {
    @Async("emailExecutor")
    public void sendEmail(String to, String subject, String body) {
        emailClient.send(to, subject, body); // runs in background
    }

    @Async("emailExecutor")
    public CompletableFuture<Report> generateReport(ReportRequest req) {
        return CompletableFuture.completedFuture(heavyCalculation(req));
    }
}
```

**Pitfalls:**
- Calling `@Async` from the **same class** — doesn't work (bypasses proxy)
- `@Async` without `@EnableAsync` — runs synchronously, no error
- `@Async` without custom executor — creates new thread per call (no pool)
- Exception in `@Async void` — silently swallowed

---

## 18. Future vs CompletableFuture

**Future (Java 5)** — basic, blocking:
```java
Future<String> future = executor.submit(() -> callApi());
String result = future.get(); // BLOCKS until done. No chaining. No error handling.
```

**CompletableFuture (Java 8)** — full async:
```java
CompletableFuture<String> cf = CompletableFuture
    .supplyAsync(() -> callApi())
    .thenApply(response -> parse(response))
    .exceptionally(ex -> "fallback");

// Combine multiple
CompletableFuture<User> user = CompletableFuture.supplyAsync(() -> getUser(id));
CompletableFuture<List<Order>> orders = CompletableFuture.supplyAsync(() -> getOrders(id));
CompletableFuture.allOf(user, orders).join(); // wait for both

// Parallel dashboard: max(200ms, 300ms, 150ms) = 300ms instead of 650ms sequential
```

| | Future | CompletableFuture |
|---|---|---|
| Chaining | No | `thenApply`, `thenCompose`, `thenAccept` |
| Combining | No | `allOf`, `anyOf`, `thenCombine` |
| Error handling | try-catch around `get()` | `exceptionally`, `handle` |
| Blocking | `get()` only way | Has non-blocking callbacks |
| Create completed | No | `CompletableFuture.completedFuture(val)` |

**Rule: always use `CompletableFuture`.** `Future` only when working with legacy APIs.

---

## 19. ExecutorService — Thread Pool Management

### Pool types

```java
ExecutorService fixed = Executors.newFixedThreadPool(10);      // predictable
ExecutorService cached = Executors.newCachedThreadPool();       // dangerous — unbounded threads
ExecutorService single = Executors.newSingleThreadExecutor();   // sequential
ScheduledExecutorService sched = Executors.newScheduledThreadPool(5); // periodic tasks
ExecutorService virtual = Executors.newVirtualThreadPerTaskExecutor(); // Java 21+
```

### Spring ThreadPoolTaskExecutor (production)

```java
@Bean(name = "orderExecutor")
public Executor orderExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(5);        // always alive
    executor.setMaxPoolSize(20);        // under load
    executor.setQueueCapacity(100);     // buffer before rejection
    executor.setThreadNamePrefix("order-");
    executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
    executor.initialize();
    return executor;
}
```

### How the pool works

```
Task arrives → Core Pool (5 threads) → all busy?
    → Queue (100 slots) → full?
        → Expand to Max Pool (20 threads) → all busy AND queue full?
            → RejectedExecutionHandler:
               CallerRunsPolicy — caller thread executes the task (backpressure)
               AbortPolicy — throws RejectedExecutionException
               DiscardPolicy — silently drops the task
               DiscardOldest — drops oldest queued task
```

| Pool type | Threads | Queue | Use when |
|---|---|---|---|
| `newFixedThreadPool(n)` | Fixed n | Unbounded | Predictable load |
| `newCachedThreadPool()` | 0 → unlimited | None | Short tasks. Careful! |
| `newSingleThreadExecutor()` | 1 | Unbounded | Sequential processing |
| `ThreadPoolTaskExecutor` (Spring) | core → max | Bounded | Production — full control |

**Rule:** in production never use `Executors.newCachedThreadPool()` or unbounded queues. Always `ThreadPoolTaskExecutor` with bounded `queueCapacity` and proper `RejectedExecutionHandler`.
