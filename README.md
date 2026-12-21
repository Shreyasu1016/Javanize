# Java Modernizer

A deterministic, rule-based Java source modernizer for upgrading Java 8-era code to Java 11, 17, 21, 22, 23, 24 or 25 — built entirely with **Java 25, Spring Boot 3 and JavaParser**.

Every rewrite is a local AST transformation. There is **no AI, no LLM and no external API call** anywhere in the stack: the backend never makes outbound requests, and the browser loads every asset (CodeMirror 5, themes, add-ons, CSS, JS, favicon) from the application itself. The result is a single runnable JAR that serves both the web UI and the JSON API from the same origin.

- **Safe by default** — a rule only rewrites code when the transformation can be proven behavior-preserving; otherwise it leaves the code untouched and explains why in a warning.
- **Transparent** — every response lists each change with the rule id, rule name, original line number and a description, plus warnings and structured errors.
- **Version-gated** — rules whose syntax needs a newer Java release are skipped automatically when the selected target is older.
- **Offline-ready UI** — two CodeMirror editors, 24 toggleable rules grouped by Java version, 8 built-in old-style examples, a before/after line diff with a line-count comparison, light/dark themes, upload/copy/download, and a responsive layout.

---

## Table of contents

1. [Quick start](#quick-start)
2. [Docker](#docker)
3. [Deployment](#deployment)
   - [Render](#render-recommended)
   - [Fly.io](#flyio)
   - [VPS with systemd](#vps-with-systemd)
   - [GitHub Actions CI](#github-actions-ci)
4. [Configuration](#configuration)
5. [API reference](#api-reference)
6. [Rules](#rules)
   - [Rule overview](#rule-overview)
   - [Before/after examples](#beforeafter-examples)
7. [Java 25 support and printing strategy](#java-25-support-and-printing-strategy)
8. [Safety model and known limitations](#safety-model-and-known-limitations)
9. [Architecture](#architecture)
10. [Testing](#testing)

---

## Quick start

### Prerequisites

- **JDK 25 or newer** (the project compiles with `--release 25`; a JDK is needed to run the compile tests, which use `javax.tools.JavaCompiler`).
- Nothing else — the Maven Wrapper (`mvnw` / `mvnw.cmd`) downloads Maven 3.9.16 on first use. Alternatively use Maven 3.9+ if you already have it.

### Run locally

```bash
# Linux / macOS
./mvnw spring-boot:run

# Windows (PowerShell / cmd)
mvnw.cmd spring-boot:run
```

Open <http://localhost:8080>.

### Build the runnable JAR

```bash
./mvnw clean package          # runs all 231 tests and builds target/java-modernizer.jar
java -jar target/java-modernizer.jar
```

To listen on another port, set `PORT` (or pass `--server.port=9090`):

```bash
PORT=9090 java -jar target/java-modernizer.jar
```

### Pinned versions

| Component | Version |
|---|---|
| Java | 25 |
| Spring Boot | 3.5.16 (`spring-boot-starter-web`, `-thymeleaf`, `-validation`, `-actuator`) |
| JavaParser | `javaparser-core` 3.29.0 |
| CodeMirror | `org.webjars:codemirror` 5.62.2 (served from `/webjars/codemirror/5.62.2/...`) |
| Maven Wrapper | 3.3.4, bootstrapping Maven 3.9.16 |

---

## Docker

The `Dockerfile` is a multi-stage build:

1. `maven:3.9-eclipse-temurin-25` compiles and packages the application.
2. `eclipse-temurin:25-jre-alpine` runs the fat JAR as a non-root user (`app`) with `-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError`, a `HEALTHCHECK` against `/health`, and `PORT` defaulting to `8080`.

```bash
docker build -t java-modernizer:1.0.0 .
docker run --rm -p 8080:8080 -e PORT=8080 java-modernizer:1.0.0
```

Or with Docker Compose (includes a memory limit, environment defaults and a health check):

```bash
docker compose up --build
```

The app listens on `0.0.0.0` and reads the platform-injected `PORT` variable via `server.port=${PORT:8080}`.

> **Note:** the image was not built on the development machine used to write this project (no Docker daemon available there). The included GitHub Actions workflow builds the image and smoke-tests `/health` and `POST /convert` inside the running container on every push.

---

## Deployment

### Render (recommended)

The repository contains a Render Blueprint, [`render.yaml`](render.yaml), configured for a free-plan Docker web service with health check `/health`.

**Blueprint (one click):**

1. Push the project to GitHub/GitLab.
2. In the Render dashboard choose **New → Blueprint** and select the repository. Render reads `render.yaml`, builds the `Dockerfile`, and injects `PORT` automatically.
3. After the first deploy, open `https://<service-name>.onrender.com`.

**Manual setup:**

1. **New → Web Service** → connect the repository.
2. Language/Runtime: **Docker**; Dockerfile path: `./Dockerfile`.
3. Health check path: `/health`.
4. Optional environment variables: `JAVA_OPTS`, `APP_RATE_LIMIT_CAPACITY`, `APP_RATE_LIMIT_WINDOW_SECONDS` (see [Configuration](#configuration)).
5. Deploy. Do **not** set `PORT` manually — Render injects it and the app picks it up.

Free-tier notes: services spin down after inactivity, so the first request after a pause can take tens of seconds (cold start); the instance has limited RAM (the JVM is capped at 75% via `MaxRAMPercentage`) and an ephemeral filesystem (the app keeps no files). The rate limiter is in-memory and resets on restart.

### Fly.io

[`fly.toml`](fly.toml) is provided with an HTTP service on internal port 8080, a `/health` check, and 512 MB shared-CPU machines.

```bash
fly auth login
fly launch --copy-config --no-deploy     # choose a unique app name, keep the existing fly.toml
fly deploy
fly open
```

`fly launch` may rewrite `app` in `fly.toml` to an available name. The app does not need a Fly volume or database.

### VPS with systemd

The unit file is at [`deploy/java-modernizer.service`](deploy/java-modernizer.service) (non-root user, read-only filesystem hardening, automatic restart, `PORT=8080`).

```bash
# On a machine with JDK 25 and Maven (or copy the JAR from your build machine)
mvn -B clean package
sudo useradd --system --home-dir /opt/java-modernizer --shell /usr/sbin/nologin javamodernizer
sudo install -d -o javamodernizer -g javamodernizer /opt/java-modernizer
sudo install -o javamodernizer -g javamodernizer -m 0644 target/java-modernizer.jar /opt/java-modernizer/java-modernizer.jar
sudo cp deploy/java-modernizer.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now java-modernizer
curl http://127.0.0.1:8080/health
```

Optional overrides (for example a different port or rate-limit capacity) can be placed in `/etc/java-modernizer.env`:

```ini
PORT=9090
APP_RATE_LIMIT_CAPACITY=60
```

Put nginx or Caddy in front for TLS and proxy `X-Forwarded-For`; the rate limiter reads the first address in that header when `app.rate-limit.trust-forwarded-headers=true`.

### GitHub Actions CI

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs on pushes to `main`, pull requests and manual dispatch:

- **test** — sets up Temurin JDK 25, runs `mvn -B verify` (unit, integration and compile tests), uploads Surefire reports and the runnable JAR.
- **docker** — builds the image, starts the container, waits for `/health`, and smoke-tests `POST /convert` before stopping the container.

---

## Configuration

Defaults live in [`src/main/resources/application.properties`](src/main/resources/application.properties) and can be overridden with environment variables (Spring Boot relaxed binding).

| Property | Env variable | Default | Purpose |
|---|---|---|---|
| `server.port` | `PORT` | `8080` | HTTP port; platforms inject `PORT` |
| `app.conversion.max-input-bytes` | `APP_CONVERSION_MAX_INPUT_BYTES` | `102400` | Maximum `code` size in UTF-8 bytes (100 KB); larger requests get HTTP 413 |
| `app.project.max-total-bytes` | `APP_PROJECT_MAX_TOTAL_BYTES` | `1048576` | Maximum summed UTF-8 size of all `code` fields in `POST /convert-project` (1 MB); larger requests get HTTP 413 |
| `app.project.max-files` | `APP_PROJECT_MAX_FILES` | `200` | Maximum number of file entries in one `POST /convert-project` request |
| `app.rate-limit.enabled` | `APP_RATE_LIMIT_ENABLED` | `true` | Enable the in-memory per-IP limiter for the conversion endpoints |
| `app.rate-limit.capacity` | `APP_RATE_LIMIT_CAPACITY` | `30` | Requests allowed per window per client IP |
| `app.rate-limit.window-seconds` | `APP_RATE_LIMIT_WINDOW_SECONDS` | `60` | Fixed window length in seconds |
| `app.rate-limit.trust-forwarded-headers` | `APP_RATE_LIMIT_TRUST_FORWARDED_HEADERS` | `true` | Use the first `X-Forwarded-For` address as the client key (intended behind Render/Fly/nginx; disable if clients can reach the app directly) |
| `JAVA_OPTS` (Docker) | `JAVA_OPTS` | `-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError` | JVM flags used by the container entrypoint and systemd unit |

Other production defaults: gzip compression for text responses, no stack traces or exception messages in error responses, Actuator exposing only `health`, INFO logging to stdout, and long-lived cache headers for static assets.

---

## API reference

### `POST /convert`

Converts one Java source file. Request and response are JSON (`Content-Type: application/json`).

**Request**

```json
{
  "code": "class Demo { Runnable r = new Runnable() { public void run() {} }; }",
  "targetVersion": 21,
  "enabledRules": ["anonymous-to-lambda", "diamond-operator"]
}
```

| Field | Type | Required | Notes |
|---|---|---|---|
| `code` | string | yes | Java source, non-blank, at most 102,400 UTF-8 bytes |
| `targetVersion` | integer | yes | One of `8`, `11`, `17`, `21`, `22`, `23`, `24`, `25` |
| `enabledRules` | string[] | no | Rule ids to run. Omit or send `null` to run every rule compatible with `targetVersion`; send `[]` to run none. Unknown ids produce HTTP 400 listing the valid ids |

**Response**

```json
{
  "convertedCode": "class Demo { Runnable r = () -> {}; }",
  "changes": [
    {
      "rule": "anonymous-to-lambda",
      "ruleName": "Anonymous class → lambda",
      "line": 1,
      "description": "Replaced anonymous Runnable implementation with a lambda expression"
    }
  ],
  "warnings": [],
  "errors": []
}
```

| Field | Notes |
|---|---|
| `convertedCode` | Converted source, or `""` when `errors` is non-empty |
| `changes[]` | `rule` (id), `ruleName`, `line` (1-based line in the **original** input), `description` |
| `warnings[]` | `rule`, `ruleName`, `line`, `message` — constructs left unchanged for safety, or suggestions (the `java-time` rule only emits warnings) |
| `errors[]` | `message`, `line`, `column` (`line`/`column` are `null` when not tied to a location) |

**Status codes**

| Status | When | Body |
|---|---|---|
| `200` | Conversion succeeded | `convertedCode` + `changes` + `warnings`, empty `errors` |
| `200` | Source could not be parsed | `convertedCode: ""`, `errors` with parser message and line/column — no stack trace |
| `400` | Missing/blank `code`, missing or unsupported `targetVersion`, unknown rule id, null entry in `enabledRules`, malformed JSON, empty body | `ConvertResponse` shape with one `errors` entry |
| `413` | `code` exceeds 102,400 UTF-8 bytes | `ConvertResponse` shape |
| `415` | `Content-Type` is not `application/json` | `ConvertResponse` shape |
| `429` | Per-IP rate limit exceeded | `ConvertResponse` shape, plus `Retry-After`, `X-RateLimit-Limit`, `X-RateLimit-Remaining` |
| `500` | Unexpected server error | `ConvertResponse` shape with a generic message (details are logged server-side only) |

All error responses use the same `{ convertedCode, changes, warnings, errors }` shape.

**Example**

```bash
curl -s http://localhost:8080/convert \
  -H 'Content-Type: application/json' \
  -d '{
    "code": "import java.util.*;\nclass Demo {\n  List<String> names = new ArrayList<String>();\n  String csv(String a, String b) { return a + \", \" + b; }\n}",
    "targetVersion": 21
  }'
```

Rate limiting details: applies to `POST /convert` and `POST /convert-project`; fixed window keyed by client IP (`X-Forwarded-For` first entry when trusted, otherwise the socket address); counters are per JVM instance and reset on restart.

### `POST /convert-project`

Converts several Java source files in one request. Every file is converted independently with the same rules and target version; one file failing (parse error, blank source, unexpected rule failure) never aborts the batch.

**Request**

```json
{
  "files": [
    { "path": "src/main/java/com/example/Order.java", "code": "package com.example;\nclass Order { ... }" },
    { "path": "src/main/java/com/example/OrderService.java", "code": "package com.example;\nclass OrderService { ... }" }
  ],
  "targetVersion": 25,
  "enabledRules": ["anonymous-to-lambda", "collection-factory"]
}
```

| Field | Type | Required | Notes |
|---|---|---|---|
| `files` | array | yes | At least one `{path, code}` entry; paths must be non-blank and unique |
| `files[].path` | string | yes | Opaque relative path, preserved in the response, at most 512 characters |
| `files[].code` | string | yes | Java source text; a missing/blank value becomes a per-file error |
| `targetVersion` | integer | yes | One of `8`, `11`, `17`, `21`, `22`, `23`, `24`, `25` |
| `enabledRules` | string[] | no | Same semantics as `POST /convert` |

**Response**

```json
{
  "files": [
    {
      "path": "src/main/java/com/example/Order.java",
      "convertedCode": "...",
      "changes": [],
      "warnings": [],
      "errors": []
    }
  ],
  "summary": {
    "fileCount": 2,
    "convertedFileCount": 1,
    "failedFileCount": 1,
    "totalChanges": 3,
    "totalWarnings": 0,
    "totalErrors": 1
  }
}
```

`files[]` keeps the request order. A failed file has `convertedCode: ""` and a populated `errors` list; `summary` aggregates the per-file counters.

**Limits and errors**

- Total input is limited to **1,048,576 bytes (1 MB)** across all `code` fields (HTTP 413 beyond that) and at most 200 files per request (HTTP 400). Both are configurable (see [Configuration](#configuration)).
- Per-IP rate limiting applies to this endpoint as well, with the same headers as `POST /convert`.
- Invalid target versions, unknown rule ids, duplicate paths, an empty file list and malformed JSON use the same `{ convertedCode, changes, warnings, errors }` error shape as `POST /convert` (HTTP 400).

### `GET /health`

```json
{
  "status": "UP",
  "application": "java-modernizer",
  "version": "1.0.0",
  "rules": 24,
  "timestamp": 1797788955501
}
```

### `GET /actuator/health`

Spring Boot Actuator health endpoint (`{"status":"UP"}`), used by platforms and container orchestrators.

### Pages

- `GET /` — the single-page UI.
- Unknown browser paths return a friendly HTML error page; unknown `/api/**` paths return the JSON error shape.

---

## Rules

Rules run in a fixed deterministic order (shown by the execution order column) and are skipped when the rule id is not enabled or when `targetVersion` is below the rule's minimum version. Rules only rewrite code when the result is provably equivalent; otherwise they warn and leave the code unchanged.

### Rule overview

| # | Rule id | Name | Min target | What it does |
|---|---|---|---|---|
| 1 | `anonymous-to-lambda` | Anonymous class → lambda | 8 | Anonymous classes implementing a single-abstract-method interface become lambdas |
| 2 | `lambda-to-method-reference` | Lambda → method reference | 8 | Lambdas that only forward parameters become `Type::method`, `expr::method` or `Type::new` |
| 3 | `diamond-operator` | Diamond operator | 8 | `new ArrayList<String>()` becomes `new ArrayList<>()` when declared and created type arguments match |
| 4 | `try-with-resources` | Try-with-resources | 8 | `try { ... } finally { resource.close(); }` becomes try-with-resources |
| 5 | `enhanced-for` | Index loop → enhanced for | 8 | Index-based loops over arrays/`List` where the index is only used for element access become for-each |
| 6 | `iterator-for-each` | Iterator loop → for-each / `removeIf` | 8 | Manual `Iterator` loops become for-each, or `removeIf(...)` for pure removal loops |
| 7 | `collection-factory` | Immutable collection factories | 9 | `Collections.unmodifiableList/Set/Map(Arrays.asList(...))`, `empty*`, `singleton*` become `List.of` / `Set.of` / `Map.of` / `Map.ofEntries` |
| 8 | `stream-pipeline` | Filter/map/collect → Stream API | 8 | Accumulation loops that filter and/or map into a new collection become `stream().filter(...).map(...).collect(Collectors.toList())` |
| 9 | `text-block` | Text blocks | 15 | Multi-line concatenations of string literals become text blocks with the exact same runtime value |
| 10 | `string-join-formatted` | `String.join` / `formatted()` | 8 | Separator-interleaved concatenations become `String.join(...)`; literal-led concatenations and `String.format(...)` become `formatted(...)` on Java 15+ |
| 11 | `switch-expression` | Switch expression (arrow syntax) | 14 | Classic switches become arrow switches; assignments/returns over all arms become switch expressions |
| 12 | `instanceof-pattern` | Pattern matching for `instanceof` | 16 | `instanceof` followed by a cast becomes a pattern variable (including negated guard clauses) |
| 13 | `record-class` | Data class → record | 16 | Immutable data classes with a plain canonical constructor become records, keeping existing methods |
| 14 | `multi-catch` | Multi-catch | 8 | Consecutive catch clauses with identical bodies and provably unrelated types are merged |
| 15 | `var-local` | Local variable type inference (`var`) | 10 | Obvious local variable, for-each and try-with-resources types become `var` |
| 16 | `java-time` | Legacy date/time → `java.time` (suggestion) | 8 | Flags `Date`, `Calendar`, `SimpleDateFormat`, `DateFormat`, `TimeZone` and `java.sql` date/time usage with `java.time` suggestions; never rewrites code |
| 17 | `module-imports` | Module imports (`import module`) | 25 | Groups of `java.base` wildcard imports become a single `import module java.base;` |
| 18 | `io-methods` | Console I/O (`IO.println` / `IO.readln`) | 25 | `System.out.println/print` become `IO.println/print`; chained console reads become `IO.readln()` (a preceding prompt is folded in) |
| 19 | `unnamed-variables` | Unnamed variables (`_`) | 22 | Unused catch, for-each, try-with-resources, lambda, local and pattern variables become `_` |
| 20 | `sequenced-collections` | Sequenced collections | 21 | `list.get(0)` → `getFirst()`, `list.get(list.size()-1)` → `getLast()`, `remove(...)` → `removeLast()`, reverse index loops → `reversed()` |
| 21 | `markdown-doc-comments` | Markdown doc comments (`///`) | 23 | Plain-text Javadoc becomes `///` Markdown doc comments; HTML and tags are skipped with a warning |
| 22 | `flexible-constructor` | Flexible constructor bodies (suggestion) | 25 | Suggests moving static validation helpers out of `super(...)`/`this(...)` arguments (JEP 513); never rewrites |
| 23 | `scoped-value` | `ThreadLocal` → `ScopedValue` (suggestion) | 25 | Flags `ThreadLocal` usage and points at `ScopedValue` (JEP 506); never rewrites |
| 24 | `compact-source-file` | Compact source file | 25 | A single-file program loses its class wrapper and gets an instance `main()` (JEP 512) |

### Before/after examples

The snippets below show representative conversions (long lines in some outputs are wrapped here for readability; the actual output is produced by the lexical-preserving printer).

#### 1. `anonymous-to-lambda`

```java
// Before
Runnable r = new Runnable() {
    @Override
    public void run() {
        System.out.println("hi");
    }
};

// After
Runnable r = () -> System.out.println("hi");
```

#### 2. `lambda-to-method-reference`

```java
// Before
names.forEach(s -> System.out.println(s));
Function<String, Integer> f = s -> s.length();
Supplier<List<String>> factory = () -> new ArrayList<>();

// After
names.forEach(System.out::println);
Function<String, Integer> f = String::length;
Supplier<List<String>> factory = ArrayList::new;
```

#### 3. `diamond-operator`

```java
// Before
List<String> names = new ArrayList<String>();
Map<String, Integer> counts = new HashMap<String, Integer>();

// After
List<String> names = new ArrayList<>();
Map<String, Integer> counts = new HashMap<>();
```

Left unchanged (with a warning) when the created type arguments differ from the declared ones, and skipped for anonymous class bodies where diamond is illegal before Java 9.

#### 4. `try-with-resources`

```java
// Before
BufferedReader reader = new BufferedReader(new FileReader(path));
try {
    return reader.readLine();
} finally {
    reader.close();
}

// After
try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
    return reader.readLine();
}
```

#### 5. `enhanced-for`

```java
// Before
for (int i = 0; i < values.length; i++) {
    total += values[i];
}

// After
for (int item : values) {
    total += item;
}
```

#### 6. `iterator-for-each`

```java
// Before
Iterator<String> it = names.iterator();
while (it.hasNext()) {
    String name = it.next();
    if (name.isEmpty()) {
        it.remove();
    }
}

// After
names.removeIf((String name) -> name.isEmpty());
```

Plain iteration loops (`hasNext()` + `next()` without `remove()`) become `for (String name : names) { ... }`. Loops that use the iterator after the loop, use it for more than `next()`/`remove()`, or remove from a custom `Iterable` that cannot be proven to support `removeIf` are left alone with a warning.

#### 7. `collection-factory`

```java
// Before
List<String> a = Collections.unmodifiableList(Arrays.asList("x", "y", "z"));
Set<String> b = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("a", "b")));
Map<String, Integer> c = Collections.unmodifiableMap(new HashMap<>() {{
    put("one", 1);
    put("two", 2);
}});

// After
List<String> a = List.of("x", "y", "z");
Set<String> b = Set.of("a", "b");
Map<String, Integer> c = Map.of("one", 1, "two", 2);
```

Also handles `Collections.emptyList/Set/Map()` and `singleton/singletonList/singletonMap(...)`, uses `Map.ofEntries(Map.entry(...))` for maps with more than 10 pairs, adds missing `java.util` imports, and skips (with warnings) elements that may be `null`, duplicate constant keys/elements, and ordered/sorted/concurrent backing collections whose iteration order matters.

#### 8. `stream-pipeline`

```java
// Before
List<String> result = new ArrayList<>();
for (String name : names) {
    if (name.startsWith("A")) {
        result.add(name.toUpperCase());
    }
}

// After (shown wrapped; actual output is a single line)
List<String> result = names.stream()
        .filter((String name) -> name.startsWith("A"))
        .map((String name) -> name.toUpperCase())
        .collect(Collectors.toList());
```

A `continue` guard becomes a `filter` too. Plain copy loops are skipped; loops that modify the source, reassign the loop variable or capture non-effectively-final locals are skipped with warnings.

#### 9. `text-block`

```java
// Before
return "{\n"
        + "  \"name\": \"Ada\",\n"
        + "  \"role\": \"engineer\"\n"
        + "}";

// After (exact runtime value, including no trailing newline thanks to the \ continuation)
return """
        {
          "name": "Ada",
          "role": "engineer"
        }\
        """;
```

Only all-literal multi-line concatenations are converted; trailing spaces, tabs, backslashes and quotes are preserved or escaped so the runtime string is identical (verified by tests that execute the converted method).

#### 10. `string-join-formatted`

```java
// Before
String csv(String a, String b, String c) {
    return a + ", " + b + ", " + c;
}
String greet(String name, int age) {
    return "Hello " + name + ", you are " + age;
}
String oldFormat(String name, int age) {
    return String.format("Hello %s, age %d", name, age);
}

// After (target 17/21)
String csv(String a, String b, String c) {
    return String.join(", ", a, b, c);
}
String greet(String name, int age) {
    return "Hello %s, you are %s".formatted(name, age);
}
String oldFormat(String name, int age) {
    return "Hello %s, age %d".formatted(name, age);
}
```

On targets 8 and 11 only `String.join` applies; `formatted(...)` and the `String.format(...)` rewrite require target 15+. Literal `%` signs are escaped as `%%` so the runtime output is unchanged.

#### 11. `switch-expression`

```java
// Before
String result;
switch (day) {
    case 1:
        result = "Mon";
        break;
    case 2:
    case 3:
        result = "Tue/Wed";
        break;
    default:
        result = "Other";
}

// After
String result = switch (day) {
    case 1 -> "Mon";
    case 2 -> "Tue/Wed";
    case 3 -> "Tue/Wed";
    default -> "Other";
};
```

Returning switches become `return switch (...) { ... };`; plain statement switches become arrow switches. Switches with fall-through, shared local variables or non-exhaustive assignments are left unchanged (with warnings where applicable).

#### 12. `instanceof-pattern`

```java
// Before
if (obj instanceof String) {
    String s = (String) obj;
    return s.length();
}

// After
if (obj instanceof String s) {
    return s.length();
}
```

Negated guard clauses are supported too:

```java
// Before
if (!(obj instanceof Integer)) {
    return -1;
}
Integer i = (Integer) obj;
return i;

// After
if (!(obj instanceof Integer i)) {
    return -1;
}
return i;
```

#### 13. `record-class`

```java
// Before
static class Point {
    private final int x;
    private final int y;

    Point(int x, int y) {
        this.x = x;
        this.y = y;
    }

    int getX() { return x; }
    int getY() { return y; }
}

// After
static record Point(int x, int y) {
    int getX() { return x; }
    int getY() { return y; }
}
```

A warning is emitted when the original class did not declare `equals`/`hashCode`/`toString`, because the record now generates value-based versions. Non-static inner classes, mutable fields, extra constructors, non-canonical constructors and accessor-name clashes are skipped (with warnings for near misses).

#### 14. `multi-catch`

```java
// Before
try {
    load();
} catch (IOException e) {
    System.out.println("failed");
} catch (SQLException e) {
    System.out.println("failed");
}

// After
try {
    load();
} catch (IOException | SQLException e) {
    System.out.println("failed");
}
```

Only consecutive clauses with identical bodies (modulo the parameter name) whose exception types are provably unrelated according to a curated JDK exception hierarchy table are merged. Unknown exception types produce a warning and are left unchanged; catch parameters that are reassigned are skipped.

#### 15. `var-local`

```java
// Before
String greeting = "hi";
int count = 42;
final double ratio = 1.5;
StringBuilder sb = new StringBuilder();

// After (target 10+)
var greeting = "hi";
var count = 42;
final var ratio = 1.5;
var sb = new StringBuilder();
```

Only initializers whose type is obvious are converted (literals, `new` expressions with explicit type arguments, etc.); lambdas, diamond constructors, `null`, array initializers and similar ambiguous cases keep their explicit type.

#### 16. `java-time` (suggestion only)

```java
// Before and after (never rewritten)
Date now() {
    return new Date();
}

SimpleDateFormat format() {
    return new SimpleDateFormat("yyyy-MM-dd");
}
```

Warnings (one per usage, each with the original line):

```text
Legacy return type uses 'Date' (line 6); consider java.time.Instant (for timestamps) or
java.time.LocalDate / ZonedDateTime (for dates) instead. Left unchanged automatically:
java.time has different mutability, time zone and formatting semantics, so migrate this manually.
Legacy object creation uses 'SimpleDateFormat' (line 7); consider java.time.format.DateTimeFormatter
(which is immutable and thread-safe) instead. Left unchanged automatically: ...
```

The rule flags `Date`, `Calendar`, `GregorianCalendar`, `SimpleDateFormat`, `DateFormat`, `TimeZone` and `java.sql.Date`/`Time`/`Timestamp` in return types, parameters, fields, variables, object creation and static factory calls. It never changes code because `java.time` differs in mutability, time-zone handling and formatting semantics.

#### 17. `module-imports`

```java
// Before
import java.util.*;
import java.io.*;
import java.util.stream.*;

// After (target 25)
import module java.base;
```

Only fires for two or more wildcard imports from `java.base` packages, and only when no other wildcard/module import could become ambiguous, no used simple name exists in two `java.base` packages (`Proxy`, `FileSystem`, `Certificate`, ...), and none of the replaced imports carries a comment.

#### 18. `io-methods`

```java
// Before
System.out.println("Hello, World!");
System.out.print("Name: ");
String name = new Scanner(System.in).nextLine();

// After (target 25)
IO.println("Hello, World!");
String name = IO.readln("Name: ");
```

`System.err` and `printf`/`format` calls are left unchanged with a warning. A `println`/`print` argument is only rewritten when it is provably not a `char[]`, because `PrintStream.println(char[])` prints the characters while `IO.println(Object)` prints the array identity.

#### 19. `unnamed-variables`

```java
// Before
for (String name : names) { System.out.println("item"); }
try { ... } catch (IllegalStateException ex) { ... }
BiFunction<String, String, Integer> f = (String a, String b) -> a.length();
if (o instanceof Point(int x, int y)) { return x; }

// After (target 22)
for (String _ : names) { System.out.println("item"); }
try { ... } catch (IllegalStateException _) { ... }
BiFunction<String, String, Integer> f = (String a, String _) -> a.length();
if (o instanceof Point(int x, int _)) { return x; }
```

A variable is renamed only when its name never appears in the scope where it is visible. Untyped lambda parameters are left alone: JavaParser's lexical-preserving printer appends the new name instead of replacing the old one for implicitly typed parameters.

#### 20. `sequenced-collections`

```java
// Before
String first = list.get(0);
String last = list.get(list.size() - 1);
list.remove(list.size() - 1);
for (int i = list.size() - 1; i >= 0; i--) {
    out.append(list.get(i));
}

// After (target 21)
String first = list.getFirst();
String last = list.getLast();
list.removeLast();
for (var item : list.reversed()) {
    out.append(item);
}
```

The receiver must be a variable whose declared type is a known `List` in the same file; the loop rewrite also requires the index to be used only for `list.get(i)` and the body to leave the list untouched.

#### 21. `markdown-doc-comments`

```java
// Before
/**
 * Returns the total.
 */
int total() { ... }

// After (target 23)
/// Returns the total.
int total() { ... }
```

HTML tags, inline tags (`{@code ...}`) and block tags (`@param ...`) keep the Javadoc comment unchanged and produce a warning.

#### 22. `flexible-constructor` (suggestion only)

```java
// Before (never rewritten, only a warning)
Sub(int x) {
    super(check(x));
}
private static int check(int x) {
    if (x < 0) throw new IllegalArgumentException();
    return x;
}

// Suggested rewrite, done by hand (Java 25, JEP 513)
Sub(int x) {
    if (x < 0) throw new IllegalArgumentException();
    super(x);
}
```

#### 23. `scoped-value` (suggestion only)

```java
// Before (never rewritten, only a warning)
private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();
// Suggestion: java.lang.ScopedValue (JEP 506) for immutable, bounded context.
```

#### 24. `compact-source-file`

```java
// Before
import java.util.*;
public class Main {
    public static void main(String[] args) {
        System.out.println("Hello, World!");
    }
}

// After (target 25, together with io-methods and module-imports)
void main() {
    IO.println("Hello, World!");
}
```

The `String[] args` parameter is kept only when `args` is used. The rule skips (and warns) for a package declaration, inheritance, generics, explicit constructors, nested types, initializer blocks, annotations, a class name referenced elsewhere in the file, a `main` that is called from other members, and wildcard imports from outside `java.base`.

---

## Java 25 support and printing strategy

JavaParser 3.29.0 fully parses Java 25 syntax when configured with `LanguageLevel.JAVA_25` (the engine's setting): compact source files (represented as a synthetic `$COMPACT_CLASS` type that printers emit without the class wrapper), module imports, flexible constructor bodies, unnamed variables and patterns, and Markdown doc comments. Its lexical-preserving printer (LPP) also prints those constructs, so **no custom Java 25 printer was needed for the per-node rules**; the rules replace whole nodes (for example a complete `instanceof` expression or constructor) where LPP cannot rewrite a child reliably.

The one rule that restructures the whole file, `compact-source-file`, generates the compact source as text (pretty-printed members plus preserved imports/comments) and hands it to the engine through `RuleContext.setOutputOverride(...)`. The engine uses that text instead of the LPP output for the final result, and the rule validates that the generated source parses at `JAVA_25` before applying it. It is the last rule in the chain.

---

## Safety model and known limitations

### How safety is enforced

- **AST-only rewriting** with JavaParser; no regex-based source edits. Output is printed with `LexicalPreservingPrinter`, so untouched code keeps its original formatting and comments (the exception is `compact-source-file`, which regenerates the whole file as explained above).
- **Conservative preconditions.** Each rule matches only shapes it can reason about without a full type solver. When a precondition is not met it leaves the node untouched and records a warning describing why. Examples: iterator loops used after the loop, `removeIf` on custom `Iterable`s, non-effectively-final captures, duplicate map keys, `null` elements, ordered backing collections, related exception types, accessor-name clashes in records, fall-through switches.
- **Rule isolation and rollback.** If a rule throws at runtime, the engine re-parses the last known-good output, discards that rule's partial edits and records a warning instead of failing the request.
- **Version gating.** Rules are skipped when `targetVersion` is below their minimum version; the UI mirrors this by disabling incompatible rule checkboxes.
- **Compile verification in tests.** Converted output for a kitchen-sink legacy file is compiled in-memory with `javax.tools.JavaCompiler --release 8/11/17/21/22/23/25` depending on the target, and runtime behavior is compared before/after for representative rewrites.
- **No external calls.** No HTTP client, no telemetry, no CDN. CodeMirror is served from the bundled WebJar.

### Known limitations

- **Single-file analysis.** The engine parses one compilation unit at a time and does not resolve symbols from other files or libraries. Rules that would need full type information fall back to local, conservative heuristics and skip when unsure.
- **Cosmetic formatting of replaced nodes.** Because `LexicalPreservingPrinter` preserves surrounding tokens, some inserted constructs are printed compactly: for example, switch expressions are emitted as `switch(day) {` (no space before `(`) with the closing `};` indented under the last arm, and a merged multi-catch clause can leave a trailing space after `}`. The output is valid Java and compiles at the target release, as verified by the test suite.
- **`java-time` never rewrites code.** It is intentionally a suggestion/warning-only rule.
- **Records change equality semantics.** Converting a class without explicit `equals`/`hashCode`/`toString` to a record changes those semantics; the rule warns about it so you can review call sites.
- **In-memory rate limiter.** Counters are per JVM instance and reset on restart; horizontally scaled deployments would need a shared store. `X-Forwarded-For` is trusted by default for platform proxies — set `APP_RATE_LIMIT_TRUST_FORWARDED_HEADERS=false` if clients can reach the app directly and spoof the header.
- **Input limit.** `code` is limited to 102,400 UTF-8 bytes (HTTP 413 beyond that). The UI refuses to load larger files client-side with a clear message.
- **`String.join` / `formatted()` heuristics.** Pure literal concatenations are left for the text-block rule (Java 15+) or untouched on older targets. Non-string operands mixed into a concatenation are not rewritten because string conversion semantics could differ.
- **`compact-source-file` assumptions.** The tool sees one file and no file name, so it assumes the class name matches the source file name and that nothing outside the file references the class (the in-file reference check cannot see other compilation units). It also refuses classes with nested types, annotations, initializer blocks, constructors or inheritance.
- **`io-methods` edge cases.** `System.out.println(char[])` and a `char[]` expression whose type cannot be proven are left unchanged (the `PrintStream` overload prints characters, `IO.println(Object)` prints the identity). Replacing `new Scanner(System.in)` with `IO.readln()` also removes Scanner's read-ahead buffering, which only matters when several readers share `System.in`.
- **`sequenced-collections` exception types.** On an empty list, `get(size()-1)` throws `IndexOutOfBoundsException` while `getLast()` throws `NoSuchElementException`; the rewrite is only applied to reads/removals of the last element as requested.
- **Java 22–24 targets.** They are accepted by the API and UI, but no rule requires 22–24 beyond `unnamed-variables` (22) and `markdown-doc-comments` (23); Java 25-only rules stay gated.
- **Development environment notes.** The project was developed and tested on a machine with JDK 25 and no Docker daemon: `mvnw clean package` compiles with `--release 25` and runs all tests (including `--release 8/11/17/21/22/23/25` compile checks), while the container build itself is exercised by the GitHub Actions workflow rather than locally. The first `mvnw` run requires network access to download Maven 3.9.16 and dependencies.

---

## Architecture

```text
Browser (offline UI: Thymeleaf + vanilla JS + CodeMirror 5 WebJar)
   │  POST /convert, POST /convert-project  (JSON, same origin)
   ▼
RateLimitFilter (per-IP fixed window, in-memory)
   ▼
ConvertController ──► ConversionService (validation, status mapping)
                          │
                          ▼
                   TransformationEngine
                     ├─ JavaParser parse (Java 25 grammar, comments + tokens)
                     ├─ LexicalPreservingPrinter.setup
                     ├─ for each enabled, version-compatible rule in order:
                     │     Rule.apply(RuleContext)  ──►  AST rewrite + ChangeRecord / WarningRecord
                     │     (on exception: rollback to last good source + warning)
                     └─ print with LexicalPreservingPrinter
                        (or the text a rule generated via RuleContext.setOutputOverride)
   ▼
ConvertResponse { convertedCode, changes[], warnings[], errors[] }
```

All errors pass through a global `@ControllerAdvice`: API paths receive the `ConvertResponse` JSON shape, browser page requests receive a friendly `error.html` page. Nothing is logged with stack traces to clients.

### Project layout

```text
java-modernizer/
├── pom.xml
├── mvnw, mvnw.cmd, .mvn/wrapper/maven-wrapper.properties
├── Dockerfile
├── .dockerignore
├── docker-compose.yml
├── render.yaml
├── fly.toml
├── deploy/
│   └── java-modernizer.service
├── .github/workflows/ci.yml
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/com/javamodernizer/
    │   │   ├── JavaModernizerApplication.java
    │   │   ├── api/
    │   │   │   ├── ApiException.java
    │   │   │   ├── ConvertController.java
    │   │   │   ├── GlobalExceptionHandler.java
    │   │   │   ├── HealthController.java
    │   │   │   └── dto/ (convert + convert-project request/response types, HealthResponse)
    │   │   ├── config/RateLimitFilter.java
    │   │   ├── engine/
    │   │   │   ├── AstUtils.java
    │   │   │   ├── ChangeRecord.java
    │   │   │   ├── ConversionError.java
    │   │   │   ├── ConversionOutcome.java
    │   │   │   ├── JavaParserCompat.java
    │   │   │   ├── Rule.java
    │   │   │   ├── RuleContext.java
    │   │   │   ├── RuleRegistry.java
    │   │   │   ├── TransformationEngine.java
    │   │   │   └── WarningRecord.java
    │   │   ├── rules/ (24 Rule implementations + RuleSupport + JavaBaseModule)
    │   │   ├── service/ (ConversionService, ProjectConversionService)
    │   │   └── web/PageController.java
    │   └── resources/
    │       ├── application.properties
    │       ├── templates/ (index.html, error.html)
    │       └── static/ (css/app.css, js/app.js, favicon.svg)
    └── test/java/com/javamodernizer/
        ├── support/RuleTestSupport.java
        ├── engine/TransformationEngineTest.java
        ├── rules/ (one test class per rule)
        └── api/ (ConvertApiIntegrationTest, ConvertedOutputCompilationTest)
```

`JavaParserCompat` installs a small reflective compatibility patch for JavaParser 3.29.0's lexical-preserving printer so `instanceof` pattern variables (`obj instanceof String s`) are printed correctly.

---

## Testing

```bash
./mvnw test          # all tests
./mvnw clean package # tests + runnable JAR
```

The suite contains **231 tests** across 28 test classes:

- **Engine tests** (`TransformationEngineTest`) — parsing, rule ordering, enable/disable, version gating, rollback on rule failure, change/warning reporting.
- **Per-rule unit tests** (24 classes) — before/after samples, compile checks of converted output, runtime behavior checks for value-sensitive rules (text blocks, `String.join`, `formatted()`, sequenced collections), and skip/warn cases for constructs that are not provably safe.
- **API integration tests** (`ConvertApiIntegrationTest`, `ConvertProjectApiIntegrationTest`, MockMvc + full Spring context) — successful conversion and change records, version gating, empty/omitted rule lists, suggestion-only warnings, parse failure as HTTP 200 with line/column errors, 413 for oversized input (and acceptance at exactly 100 KB), 400 for invalid versions/blank code/unknown rules/null entries/malformed JSON, 415 for wrong content type, 405 for wrong method, 429 with `Retry-After` and `X-RateLimit-*` headers plus per-IP isolation, a Java 25 compact-source-file conversion, `/health`, `/actuator/health`, the offline UI page, HTML/JSON error pages, and the multi-file endpoint (two-file conversion, per-file parse-error isolation, 1 MB total limit, duplicate paths, shared request validation).
- **Converted-output compilation tests** (`ConvertedOutputCompilationTest`) — sends a comprehensive legacy file through `POST /convert` for targets 8, 11, 17, 21 and 25, compiles every result in memory with `javax.tools.JavaCompiler --release <target>`, asserts the expected rules fired or stayed gated, executes a converted program to confirm identical runtime output, and proves that the output for targets 8–21 is byte-identical with the 16 original rules and with all 24 rules.

The tests use JUnit 5, MockMvc and the JDK's built-in compiler; no mocking library is required.
