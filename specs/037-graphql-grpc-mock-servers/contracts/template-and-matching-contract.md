# Multi-Protocol Matching & Template Expression Contract (`037-graphql-grpc-mock-servers`)

## 1. GraphQL Request Parsing & Matching Precedence

### Accepted HTTP Request Formats (at `graphql.endpoint`, default `/graphql`)
1. `POST` with `Content-Type: application/json`:
   - Single object: `{ "query": "...", "operationName": "...", "variables": { ... } }`
   - Batch array: `[ { "query": "...", ... }, ... ]` → evaluates each operation sequentially and returns matching JSON array.
2. `POST` with `Content-Type: application/graphql`: raw body string treated as `query`.
3. `GET` with query parameters: `?query=...&operationName=...&variables=<url-encoded-json>`.

### Operation Identification
1. Parse the GraphQL document with `GraphQlDocumentParser` to discover all operation definitions (`query` / `mutation`), their explicit names, and root selection field names.
2. If `operationName` is provided in the request envelope, locate that named operation (determining its `operationType`).
3. If `operationName` is omitted:
   - If the document defines **multiple** named operations → return a GraphQL error (`"Must provide operation name if query contains multiple operations."`).
   - If the document defines **one** named operation → use its name and type.
   - If the document defines an **anonymous** operation (e.g., `{ user(id: "1") { name } }`) → use its first root selection field name (`"user"`) and type (`"query"`).
4. **Automatic Introspection**: If the query selects `__schema` or `__type` and `graphql.schema` / `graphql.schemaFile` is configured, and no explicit user mock operation matches that operation name/root field, answer automatically from the compiled SDL schema.

### Operation Specificity Scoring
Among enabled `graphql.operations` whose `operationType` (`query` / `mutation` / `*`) and `operationName` (exact or `*`) match:
1. Exact `operationType` beats `*` (+1000).
2. Exact `operationName` beats `*` (+500).
3. Matched `match.variables` predicates (+10 per matched predicate; if any declared predicate fails, candidate is rejected).
4. Matched `match.headers` predicates (+5 per matched predicate; case-insensitive header name; if any fails, candidate is rejected).
5. Tie-breaker: earliest declaration order in YAML.

## 2. gRPC Request Decoding & Matching Precedence

### Unary Call Handling
1. Incoming gRPC full method name `package.Service/Method` is looked up in `AtomicReference<CompiledGrpcMockTable>`.
2. If the method does not exist in compiled `.proto` descriptors or has no enabled mock rule matching the call → respond with `Status.UNIMPLEMENTED` (`"No mock configured for <Service>/<Method>"`) and record as `isMatched = false` in `MockTrafficBuffer`.
3. Decode incoming `DynamicMessage` to canonical JSON (`JsonFormat.printer().preservingProtoFieldNames().includingDefaultValueFields()`? Note: omit default values on empty optional fields or include standard JSON fields so `req.body.<field>` works naturally for populated fields!).
4. Among enabled `grpc.methods` matching `service` + `method`:
   - Evaluate `match.body` dotted JSON predicates (+10 each; any mismatch disqualifies).
   - Evaluate `match.metadata` case-insensitive predicates (+5 each; any mismatch disqualifies).
   - Highest score wins; ties broken by declaration order.
5. Render `response.body`, `response.headers`, `response.trailers`, and `response.statusMessage` through `MockTemplateRenderer`.
6. If `response.status == "OK"`, parse rendered JSON into `DynamicMessage` using `JsonFormat.parser().usingTypeRegistry(typeRegistry)` (strict on invalid field types; on parse failure return `Status.INTERNAL` with clear diagnostic message and record warning).
7. If `response.status != "OK"`, return `Status.fromCode(code).withDescription(renderedStatusMessage)` with rendered `trailers` attached.

## 3. Template Context Extensions (`MockTemplateRenderer`)

Precedence remains identical across all protocols:
`req.*` > `mock.variables` > `bound/active environment non-secret variables` > `user dynamic variables` > `built-in & Faker tokens` (`$...`).

### GraphQL `req.*` Tokens
- `{{req.operationName}}` — resolved operation name or root field name
- `{{req.operationType}}` — `"query"` or `"mutation"`
- `{{req.query}}` — raw GraphQL query document string
- `{{req.variables.<dotted.path>}}` — lookup into GraphQL `variables` JSON object (supports nested keys & array indices)
- `{{req.headers.<name>}}` — case-insensitive HTTP request header
- `{{req.method}}`, `{{req.path}}` — underlying HTTP method and endpoint path

### gRPC `req.*` Tokens
- `{{req.service}}` — fully qualified service name (`users.UserService`)
- `{{req.method}}` — RPC method name (`GetUser`)
- `{{req.body}}` — full JSON-decoded incoming protobuf message
- `{{req.body.<dotted.path>}}` — nested field lookup (supports snake_case and camelCase protobuf field names + repeated array indices)
- `{{req.metadata.<key>}}` — case-insensitive incoming gRPC call metadata value

All tokens support `| default: <literal>` fallback and strictly honor the zero-secret-exfiltration blocklist (`secret: true` and `_secret.*` never resolve).
