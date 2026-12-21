# AgentWorks MCP Hub

A self-hosted control plane for AI agents. It sits between your agents and the tools they use, so you decide what an agent is allowed to do.

## Why

An AI agent that can send emails, change spreadsheets or create invoices is useful, but also risky. A wrong answer or a prompt-injection attack can turn into a wrong action. Most teams write permissions, logging and safety checks from scratch, or skip them.

MCP Hub gives you one place to handle that:

- **Register tools.** Connect MCP servers (yours or community ones) and the hub discovers their tools.
- **Control access.** Each agent sees only the tools you allowlist. Every tool has a risk level, and a tool whose definition changes later is automatically pulled back for review.
- **Keep a trace.** Every run records which tool was called, with which input, and what came back, with secrets redacted.
- **Approve risky actions.** Sensitive tools pause the agent until a person approves the exact action.

## Who it is for

Small businesses that want AI to do real work without losing control of money or customer communication, and developers who do not want to rebuild permissions and audit trails for every agent. Everything runs on your own server, so your data and API keys stay with you.

## Status

Backend API only. Registry, agents with tool allowlists, traced runs and approvals work today. Run analytics and a web UI are on the roadmap below.

The backend of an open-source, self-hosted control plane for AI agents. It registers MCP servers, keeps a catalog of the
tools they offer, and runs agents that may use selected tools. Every run leaves a trace, and risky tool calls wait for the
approval of a person.

| Phase | Content | Status |
|---|---|---|
| 1. Registry | Register MCP servers, discover their tools, tool catalog | done |
| 2. Agents | Risk levels, agents with a tool allowlist, runs with a trace | done |
| 3. Approval | Human approval before a sensitive tool runs | done |
| 4. Run analytics | Evaluate the recorded traces | planned |
| 5. UI | Web interface | planned |
| 6. Hub as MCP server | Offer the approved tools through one MCP endpoint | planned |

Built with Java 21, Spring Boot 4, Spring AI, the MCP Java SDK, PostgreSQL 18 and Flyway.

## Quickstart

You need JDK 21, Docker and PowerShell 7.

1. Create the local configuration and edit the Postgres password in it:

   ```powershell
   Copy-Item .env.example .env
   notepad .env
   ```

2. Generate the two keys and put them into `.env` as `MCPHUB_ADMIN_API_KEY` and `MCPHUB_SECRET_KEY`. Run this once for
   each key:

   ```powershell
   [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
   ```

3. Start the application. It starts Postgres from `compose.yaml` and creates the tables:

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

4. Register a server and look at its tools:

   ```powershell
   $headers = @{ 'X-Admin-Key' = '<your admin key>' }
   $server = @{
       name           = 'Weather tools'
       slug           = 'weather'
       baseUrl        = 'https://mcp.example.com'
       endpointPath   = '/mcp'
       authHeaderName = 'Authorization'
       authSecret     = 'Bearer <token for that server>'
   } | ConvertTo-Json

   Invoke-RestMethod http://localhost:8080/api/v1/mcp-servers -Method Post -Headers $headers -ContentType application/json -Body $server
   Invoke-RestMethod http://localhost:8080/api/v1/tools -Headers $headers
   ```

   Leave out `authHeaderName` and `authSecret` if the server needs no credentials. For a server on your own machine or
   network, add its host to `MCPHUB_REGISTRY_ALLOWED_HOSTS` first (see [Addresses](#addresses-ssrf)).

5. To run agents, set `GROQ_API_KEY` and `GROQ_MODEL` in `.env` and restart. Then decide that a tool is safe, create an
   agent, give it the tool and ask it something. `10` and `1` stand for the ids of the tool and the agent:

   ```powershell
   $api = 'http://localhost:8080/api/v1'
   $json = @{ Headers = $headers; ContentType = 'application/json' }
   $agent = @{ name = 'Weather'; slug = 'weather-agent'; systemPrompt = 'You answer questions about the weather.' }

   Invoke-RestMethod "$api/tools/10/risk" -Method Put @json -Body '{"riskLevel": "SAFE"}'
   Invoke-RestMethod "$api/agents" -Method Post @json -Body ($agent | ConvertTo-Json)
   Invoke-RestMethod "$api/agents/1/tools" -Method Put @json -Body '{"toolIds": [10]}'
   Invoke-RestMethod "$api/agents/1/runs" -Method Post @json -Body '{"message": "Will it rain in Pune today?"}'
   ```

6. A tool that should not run without you is `SENSITIVE`. If the agent wants to use it, the run comes back with
   `AWAITING_APPROVAL`. Look at the approval, decide, and read the result (`7` and `100` stand for the ids of the
   approval and the run):

   ```powershell
   Invoke-RestMethod "$api/tools/11/risk" -Method Put @json -Body '{"riskLevel": "SENSITIVE"}'
   Invoke-RestMethod "$api/agents/1/tools" -Method Put @json -Body '{"toolIds": [10, 11]}'
   Invoke-RestMethod "$api/approvals?status=PENDING" -Headers $headers
   Invoke-RestMethod "$api/approvals/7" -Headers $headers
   Invoke-RestMethod "$api/approvals/7/decision" -Method Post @json -Body '{"decision": "APPROVE"}'
   Invoke-RestMethod "$api/runs/100" -Headers $headers
   ```

Run the tests (they need Docker, but neither `.env` nor any keys):

```powershell
.\mvnw.cmd clean verify
```

## API

All endpoints need the `X-Admin-Key` header, except `GET /actuator/health`.

| Endpoint | Purpose |
|---|---|
| `POST /api/v1/mcp-servers` | Register a server and read its tools |
| `GET /api/v1/mcp-servers` | List servers (`page`, `size`) |
| `GET /api/v1/mcp-servers/{id}` | Get a server |
| `PUT /api/v1/mcp-servers/{id}` | Replace its settings |
| `DELETE /api/v1/mcp-servers/{id}` | Delete the server, its tools and its stored secret |
| `POST /api/v1/mcp-servers/{id}/refresh` | Read its tools again |
| `GET /api/v1/mcp-servers/{id}/tools` | Tools of one server (`page`, `size`) |
| `GET /api/v1/tools` | Tools of all servers (`serverId`, `name`, `page`, `size`) |
| `PUT /api/v1/tools/{toolId}/risk` | Set the risk level of a tool |
| `POST /api/v1/agents` | Create an agent |
| `GET /api/v1/agents` | List agents (`page`, `size`) |
| `GET /api/v1/agents/{id}` | Get an agent |
| `PUT /api/v1/agents/{id}` | Replace its settings, but not its tools |
| `DELETE /api/v1/agents/{id}` | Delete the agent; its runs can still be read by their id |
| `PUT /api/v1/agents/{id}/tools` | Replace the list of tools it may use |
| `POST /api/v1/agents/{id}/runs` | Run the agent and wait until it answers or needs an approval |
| `GET /api/v1/agents/{id}/runs` | Its runs, newest first (`page`, `size`) |
| `GET /api/v1/runs/{runId}` | One run with all its steps and approvals |
| `POST /api/v1/runs/{runId}/cancel` | Cancel a run that waits for approval |
| `GET /api/v1/approvals` | Approvals, newest first (`status`, `agentId`, `page`, `size`) |
| `GET /api/v1/approvals/{id}` | One approval with everything needed to decide |
| `POST /api/v1/approvals/{id}/decision` | `{"decision": "APPROVE"}` or `"DENY"`, with an optional `reason` |

- A server is saved even if it cannot be reached. Check `status` and `lastError` in the response.
- `PUT` on a server keeps the stored secret if `authSecret` is left out. But if `baseUrl`, `endpointPath` or
  `authHeaderName` changes, a secret that is not sent again is deleted (`authSecretSet` is then false), so that it never
  goes to a destination it was not meant for. Without `authHeaderName`, header and secret are removed.
- `PUT` does not connect. If the connection settings changed, the status goes back to `NEVER_CHECKED` until you refresh.
- `discoveryComplete` is false if a limit, a timeout or an error kept the hub from reading all tools. Such a check adds
  and updates tools, but never removes any.
- Only the Streamable HTTP transport and the MCP specification up to 2025-11-25 (`"protocol": "LEGACY"`) are supported.

Errors have the same shape as successful responses, with a stable `errorCode`:

| Code | Status | Meaning |
|---|---|---|
| `E001`, `E002` | 404 | Unknown resource, unknown server |
| `E003` | 409 | Name or slug already used |
| `E004` | 401 | Admin key missing or wrong |
| `E005` | 400 | Invalid values, listed per field in `errors` |
| `E006` | 400 | Malformed request |
| `E007` | 400 | Invalid server URL |
| `E008` | 400 | Server address not allowed |
| `E009` | 400 | MCP protocol not supported |
| `E010` | 403 | Not allowed |
| `E011` | 409 | Changed by another request in the meantime |
| `E012`, `E013`, `E014` | 405, 406, 415 | Wrong method, response type or content type |
| `E015`, `E017`, `E018` | 404 | Unknown agent, tool, run |
| `E016` | 409 | Agent slug already used |
| `E019` | 409 | Tools that an agent cannot have; `errors` has the tool id in `field` and the reason in `message` |
| `E020` | 409 | The agent is disabled (or, for a paused run, deleted) |
| `E021` | 429 | Too many runs at the same time |
| `E022` | 503 | Model provider not available, or no key or model configured |
| `E023` | 429 | Rate limit of the model provider |
| `E024` | 502 | The model provider rejected the request or gave no usable reply |
| `E025` | 502 | An MCP server of the agent could not be used |
| `E026` | 500 | The run was interrupted, for example by a restart |
| `E027` | 404 | Unknown approval |
| `E028` | 409 | The approval was already decided or cancelled |
| `E029` | 409 | The approval expired. Also the code of the run that waited for it |
| `E030` | 429 | Too many approvals are pending |
| `E031` | 409 | The run is not waiting for an approval |
| `E032` | 500 | The state of the paused run is too large or cannot be read |
| `INTERNAL_ERROR` | 500 | Unexpected error |

Once a run has started, the answer is always 201. A later problem is in `errorCode` of the run, not in the HTTP status.

Set `MCPHUB_DOCS_PUBLIC=true` to get Swagger UI at `/swagger-ui.html`. The documentation is then readable without a key.

## Agents

### Risk levels

Every tool has a risk level, which only an admin sets:

| Level | Meaning |
|---|---|
| `UNCLASSIFIED` | Default. Nobody has looked at the tool yet. Cannot be used. |
| `SAFE` | Can be given to an agent, which then uses it without asking. |
| `SENSITIVE` | Can be given to an agent. Every single call waits for an [approval](#approvals). |

A server could get a harmless tool approved and change it later (a "rug pull"). The hub therefore keeps a hash of each
tool's full description, input schema and behaviour hints (read-only, destructive, idempotent, open-world). If the hash
changes, the tool goes back to `UNCLASSIFIED` and is taken away from every agent. This is checked:

- when the server is refreshed; `resetTools` in the response lists the tools,
- at the start of every run; the changed tool is withheld and appears in the trace as `DENIED`.

The same happens to all tools of a server if its base URL, endpoint path or header name changes. A tool that is set back
to `UNCLASSIFIED` is also taken away from all agents; changing between `SAFE` and `SENSITIVE` keeps it. After an upgrade
from phase 1, refresh each server once before you classify its tools.

### Runs

A run connects to the servers of the agent's tools, then repeats: ask the model, decide about each tool call it wants,
execute the allowed ones, and give the results back. It ends with an answer or at a limit:

| Status | Meaning |
|---|---|
| `COMPLETED` | The model answered |
| `MAX_STEPS_REACHED` | The limit on model calls or on tool calls was reached. Tool calls in the last reply were not executed |
| `TIMED_OUT` | The time was up |
| `FAILED` | See `errorCode` |
| `AWAITING_APPROVAL` | Paused. Goes on when all of `pendingApprovalIds` are decided |
| `CANCELLED` | Cancelled while it was paused |
| `RUNNING` | Not over yet |

- The model only sees the tools on the agent's list, named `serverSlug.toolName`. A call of anything else is not
  executed and is recorded as `DENIED`. The provider may reject such a reply itself; the run then fails with `E024`.
- The fixed rules about untrusted tool results are added to every system prompt.
- The limit on concurrent runs counts per process. Two instances of the hub allow twice as many.
- A run that a crash or restart cut off stays `RUNNING`. At startup and at every `MCPHUB_RUNS_SWEEP_INTERVAL`, the hub
  marks runs as `FAILED` with `E026` if they have been running for longer than `MCPHUB_RUNS_STALE_AFTER`.
- **A tool call that a timeout or a crash cut off may be half done, and it is never repeated.** It may still finish on the
  remote server. The hub cannot undo or even notice that, so check the remote side before you start such a run again.
- `MCPHUB_RUNS_TOOL_TIMEOUT` limits each tool call. The MCP client has one timeout for all its requests, so within a run
  this setting also applies to reading the tool list, which as a whole must finish in
  `MCPHUB_REGISTRY_DISCOVERY_TIMEOUT`. Connecting still uses `MCPHUB_REGISTRY_READ_TIMEOUT`.
- Disabling or deleting an agent also stops its runs: the next tool call is refused and the run fails with `E020`.

### Traces

Each model call and tool call is saved as soon as it is over, so an interrupted run still has the steps until then. A
step has its type, tool, arguments, result, outcome (`SUCCESS`, `ERROR`, `DENIED`) and duration; the run has the
message, the answer and the number of tokens.

- Only the visible text of the model is kept, never its reasoning.
- Texts are redacted and then cut to `MCPHUB_RUNS_MAX_TOOL_RESULT_CHARS`.
- With `MCPHUB_RUNS_STORE_CONTENT=false` only metadata is stored: tool names, outcomes, durations and token counts. The
  answer is then only part of the response that started the run.

## Approvals

When a reply of the model contains a call of a `SENSITIVE` tool, nothing of that reply is executed, not even the calls of
`SAFE` tools in it. The hub creates one approval per sensitive call, saves the conversation, closes all connections and
frees the slot. The run can wait for as long as `MCPHUB_APPROVALS_EXPIRY`, also across a restart of the hub.

```
             reply needs approval                all decided, slot free
  RUNNING ──────────────────────> AWAITING_APPROVAL ──────────────────> RUNNING ──> COMPLETED, FAILED, ...
     │                              │            │                         │
     │ too many pending (E030)      │ expired    │ cancelled               │ needs another approval:
     │ state too large (E032)       │ (E029)     │                         │ AWAITING_APPROVAL again
     v                              v            v                         v
   FAILED                         FAILED     CANCELLED

  PENDING ──> APPROVED ──> executed once
     │            └──────> DENIED by the hub, if something changed in the meantime
     ├──> DENIED     by an admin
     ├──> EXPIRED    nobody decided in time
     └──> CANCELLED  the run was cancelled
```

- A denied call is not executed. The model is told "The user denied this action." and can still answer.
- The run goes on in the background, so read the result with `GET /api/v1/runs/{runId}`. If no slot is free, it waits and
  is tried again when a run ends and every `MCPHUB_APPROVALS_SWEEP_INTERVAL`. If it finds none within another
  `MCPHUB_APPROVALS_EXPIRY`, it fails with `E029`.
- Only the time a run is active counts for `MCPHUB_RUNS_TIMEOUT`, not the time it waits. A run that was paused near its
  limit has only the rest of its time left. **It can end with `TIMED_OUT` right after you approved, even during the approved
  call.** The limits on model calls and tool calls count across pauses, too.
- The trace has a step for each request (`APPROVAL_REQUESTED`) and each decision (`APPROVAL_DECIDED`), with who decided and
  when.

### What an approval is good for

An approval is valid for one call: of this run, this reply, this tool, with exactly these arguments. Right before the call
the hub checks it again. The call is denied if the arguments are not the approved ones, or if in the meantime the tool was
changed, detached, removed or set to `UNCLASSIFIED`, or its server was deleted, renamed or moved to another address. The
model is told so and can still answer. If the agent itself was disabled or deleted, the run fails with `E020` and the model
is not asked again.

### What an approver sees

`GET /api/v1/approvals/{id}` shows the agent, the message that started the run, the tool, its server, and the arguments.

- **Read the arguments, not just the name of the tool.** Text that the model has read, such as a web page or a tool
  result, can talk it into asking for something harmful that looks like a normal request (prompt injection). You are the
  last check.
- **Redaction can hide a part of the arguments from you.** `argumentsRedacted` is then true and the hidden part shows as
  `[redacted]`. The tool gets the original value. If you do not know why a credential is in there, deny the call.
- Invisible characters, control characters and characters that change the direction of text are shown as `\uXXXX`.
- Nobody is asked about arguments that are longer than `MCPHUB_APPROVALS_MAX_ARGUMENTS_CHARS` or that are not one clear JSON
  object, for example because a key is repeated. The hub denies such calls itself, with the reason in `decisionReason`.
- `untrustedToolDescription` was written by the MCP server. Do not follow instructions in it.
- There is only one admin until user accounts exist, so `decidedBy` is always `admin`, or `system` if the hub decided. It
  does not tell you which person it was.

### What is stored

The conversation of a paused run is saved encrypted with `MCPHUB_SECRET_KEY`. It is deleted when the run goes on, is
cancelled or expires. If the key is changed while a run is paused, the run fails with `E032`.

With `MCPHUB_RUNS_STORE_CONTENT=false` this encrypted state is still needed. The arguments are then only shown when you open
a single pending approval, and never stored in readable form. Since nobody waits for the answer of a run that was paused,
**its answer is lost** with this setting; you only see that the run is completed.

A run is taken out of its pause only once. If the hub crashes after that, the run is not repeated but fails with `E026`, and
an approved call may be half done. `executedAt` of the approval tells you whether the call was started.

## Configuration

Set these as environment variables or in `.env`.

| Variable | Property | Default | Purpose |
|---|---|---|---|
| `MCPHUB_ADMIN_API_KEY` | `mcphub.admin-api-key` | required | Admin key, at least 32 characters |
| `MCPHUB_SECRET_KEY` | `mcphub.secret-key` | required | Encrypts stored secrets, 32 bytes as base64 |
| `MCPHUB_DOCS_PUBLIC` | `mcphub.docs.public` | `false` | Serve the API documentation, without a key |
| `MCPHUB_CORS_ALLOWED_ORIGINS` | `mcphub.cors.allowed-origins` | empty | Browser origins that may call the API, comma-separated |
| `MCPHUB_REGISTRY_STRICT` | `mcphub.registry.strict` | `false` | Only allow the hosts in the next setting |
| `MCPHUB_REGISTRY_ALLOWED_HOSTS` | `mcphub.registry.allowed-hosts` | empty | Trusted hosts, comma-separated, without port |
| `MCPHUB_REGISTRY_CONNECT_TIMEOUT` | `mcphub.registry.connect-timeout` | `5s` | Time to open a connection |
| `MCPHUB_REGISTRY_READ_TIMEOUT` | `mcphub.registry.read-timeout` | `10s` | Time to answer one MCP request, except in a run after connecting |
| `MCPHUB_REGISTRY_DISCOVERY_TIMEOUT` | `mcphub.registry.discovery-timeout` | `30s` | Time for a whole check |
| `MCPHUB_REGISTRY_MAX_TOOL_PAGES` | `mcphub.registry.max-tool-pages` | `20` | Tool list pages read per check |
| `MCPHUB_REGISTRY_MAX_TOOLS_PER_SERVER` | `mcphub.registry.max-tools-per-server` | `500` | Tools read per check |
| `MCPHUB_REGISTRY_MAX_RESPONSE_SIZE` | `mcphub.registry.max-response-size` | `2MB` | Size of one MCP response |
| `MCPHUB_REGISTRY_MAX_DESCRIPTION_LENGTH` | `mcphub.registry.max-description-length` | `4000` | Longer tool descriptions are cut and marked |
| `GROQ_API_KEY` | `spring.ai.openai.api-key` | empty | Key of the model provider. Without it the hub starts, but runs fail with `E022` |
| `GROQ_MODEL` | `spring.ai.openai.chat.model` | empty | Model for agents that do not name one |
| `MCPHUB_RUNS_MAX_STEPS` | `mcphub.runs.max-steps` | `8` | Model calls per run, at most 25. An agent can only lower it |
| `MCPHUB_RUNS_MAX_TOOL_CALLS` | `mcphub.runs.max-tool-calls` | `50` | Tool calls per run, at most 200 |
| `MCPHUB_RUNS_TIMEOUT` | `mcphub.runs.timeout` | `120s` | Active time for a whole run, at most 10 minutes |
| `MCPHUB_RUNS_TOOL_TIMEOUT` | `mcphub.runs.tool-timeout` | `30s` | Time for one tool call, at most 5 minutes |
| `MCPHUB_RUNS_MAX_CONCURRENT` | `mcphub.runs.max-concurrent` | `4` | Runs at the same time per process, at most 32 |
| `MCPHUB_RUNS_MAX_TOOL_RESULT_CHARS` | `mcphub.runs.max-tool-result-chars` | `8000` | Longer tool results are cut for the model and the trace, at most 100000 |
| `MCPHUB_RUNS_MAX_MESSAGE_CHARS` | `mcphub.runs.max-message-chars` | `8000` | Length of the message to an agent, at most 32000 |
| `MCPHUB_RUNS_STORE_CONTENT` | `mcphub.runs.store-content` | `true` | Whether traces contain texts |
| `MCPHUB_RUNS_STALE_AFTER` | `mcphub.runs.stale-after` | `15m` | Time after which a `RUNNING` run counts as interrupted. Must be longer than the timeout |
| `MCPHUB_RUNS_SWEEP_INTERVAL` | `mcphub.runs.sweep-interval` | `1m` | How often interrupted runs are looked for |
| `MCPHUB_APPROVALS_EXPIRY` | `mcphub.approvals.expiry` | `30m` | Time to decide, at most 24 hours |
| `MCPHUB_APPROVALS_MAX_PENDING` | `mcphub.approvals.max-pending` | `100` | Pending approvals of all agents together |
| `MCPHUB_APPROVALS_MAX_PENDING_PER_AGENT` | `mcphub.approvals.max-pending-per-agent` | `20` | Pending approvals per agent |
| `MCPHUB_APPROVALS_MAX_ARGUMENTS_CHARS` | `mcphub.approvals.max-arguments-chars` | `4000` | Longer arguments are denied without asking, at most 32000 |
| `MCPHUB_APPROVALS_MAX_STATE_CHARS` | `mcphub.approvals.max-state-chars` | `2000000` | Size of the saved conversation of a paused run |
| `MCPHUB_APPROVALS_SWEEP_INTERVAL` | `mcphub.approvals.sweep-interval` | `1m` | How often expired approvals and waiting runs are looked for |
| `POSTGRES_HOST`, `POSTGRES_PORT` | | `localhost`, `5432` | Database address |
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | | required | Database name and login |

## Security

### Keys

- The application refuses to start without a valid admin key and secret key. This check happens before it touches Docker
  or the database.
- The admin key gives full access. There is no limit on failed attempts yet, so use a long random key and do not expose
  the hub to the internet. Put it behind HTTPS if it is used over a network.
- Secrets for MCP servers are encrypted with AES-256-GCM and never returned by the API. If `MCPHUB_SECRET_KEY` is lost or
  changed, they cannot be read any more and have to be set again.
- With an `http://` URL the secret of a server travels unencrypted.
- The libraries for MCP, Spring AI and the model provider can log prompts, replies, tool results and credentials. Their
  loggers are switched off in `application.yaml`. Hibernate and parts of Spring MVC would do so at `DEBUG` and are kept at
  `INFO`. Leave these settings as they are in production.
- `OPENAI_LOG=debug` makes the provider's library write whole requests and replies to the console. It ignores the
  settings above, so do not set it where real data is used.

### Addresses (SSRF)

The hub connects to URLs that are given to it, so it limits where they may lead:

- **Default mode** allows public addresses. Loopback and private addresses only work for hosts in
  `MCPHUB_REGISTRY_ALLOWED_HOSTS`.
- **Strict mode** (`MCPHUB_REGISTRY_STRICT=true`) allows nothing but those hosts. Use it wherever you can.
- Link-local and cloud metadata addresses are blocked in both modes, even for listed hosts.
- Redirects are not followed and no proxy is used.

The address is looked up and checked when a server is registered and again before every request. One gap remains: Java's
HTTP client looks the host up itself when it connects and cannot be tied to the address that was checked. An attacker who
controls the DNS of a host could change the answer between the two lookups (DNS rebinding). Java's DNS cache makes this
harder but does not rule it out. If that matters to you, use strict mode and also restrict the hub's outgoing traffic
with a firewall.

### Tool descriptions are untrusted

Names, titles, descriptions and schemas are written by the MCP servers. The hub stores them within its length limits and
never executes or interprets them. It only removes NUL characters and copies of the server's own credential. The
descriptions and schemas of an agent's tools are shown to the model, so a malicious server could use them to influence
the agent. Read them before you classify a tool, and only register servers you trust.

### What agents can and cannot do

- **Tool results are untrusted.** A web page or file that a tool returns can contain instructions to the model. The
  system prompt says to ignore them, but no prompt can guarantee that. The real protection is the allowlist: whatever a
  result says, the model cannot reach a tool that the agent does not have.
- **`SAFE` tools run without asking anyone.** Use `SENSITIVE` for everything that sends, changes, deletes or pays, and see
  [what an approver sees](#what-an-approver-sees).
- **`SAFE` is a human judgement.** The hub does not check what a tool really does, and a server can change the behaviour
  of a tool without changing its description. Behaviour hints are claims of the server, too.
- **Data flows between tools.** An agent with one tool that reads private data and another that sends data out can be
  talked into combining them. Keep such tools in different agents.
- **The provider sees the content.** System prompt, message, tool definitions and tool results are sent to Groq.

### Redaction

Before a text is stored, returned or given back to the model, the hub removes its own keys, the stored MCP secrets, the
provider key and common kinds of credentials such as bearer tokens, API keys and private keys. This works for exact
copies and known patterns. A secret that is encoded, for example as base64, or split into parts is not recognized.

### Other model providers

The environment variable `SPRING_AI_OPENAI_BASE_URL` selects another provider with an OpenAI-compatible API. Groq accepts
the dot in `serverSlug.toolName`; other providers may reject it.
