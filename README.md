# AgentWorks MCP Hub

A self-hosted control plane that sits between your AI agents and the tools they use, so you decide what an agent may do.

[![CI](https://github.com/ayushstwt/agentworks-mcp-hub/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/ayushstwt/agentworks-mcp-hub/actions/workflows/ci.yml)
[![Java 21](https://img.shields.io/badge/Java-21-blue)](https://adoptium.net/temurin/releases/?version=21)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue)](LICENSE)

## Why

An AI agent that can send emails, change spreadsheets or create invoices is useful, but also risky. A wrong answer or a
prompt-injection attack can turn into a wrong action. Most teams write permissions, logging and safety checks from
scratch, or skip them. MCP Hub gives you one place to handle that.

**Who it is for:** small businesses that want AI to do real work without losing control of money or customer
communication, and developers who do not want to rebuild permissions and audit trails for every agent. It runs on your own
server and stores its data there. What an agent works on is sent to the model provider and to the tools it uses.

**Status:** backend API. The registry, agents, traced runs, the human approval flow and run analytics work today. An
optional [web UI](https://github.com/ayushstwt/agentworks-mcp-hub-web) for approvals and runs has a repository of its own.

## Features

- **Tool registry.** Connect MCP servers, and the hub discovers their tools.
- **Access control.** Each agent only sees the tools you put on its list. Every tool has a risk level, and a tool whose
  definition changes later is pulled back for review.
- **Human approval.** A sensitive tool pauses the run until a person approves the exact call. The pause survives a restart.
- **Traces.** Every run records which tool was called, with which input, and what came back, with secrets redacted.
- **Analytics.** Success rates, durations, tokens, tool errors and approval times, per day, tool and agent.
- **Retention.** Finished runs can be deleted after a number of days. Off by default.
- **Protected secrets.** Credentials of MCP servers are encrypted and never returned.
- **Guarded connections.** Internal addresses are blocked unless you allow them (SSRF protection).
- **Limits** on steps, tool calls, time, text sizes and parallel runs.

Built with Java 21, Spring Boot 4, Spring AI, the MCP Java SDK, PostgreSQL 18 and Flyway.

## Architecture

```mermaid
flowchart LR
    client["API client"] -->|X-Admin-Key| filter
    subgraph hub["MCP Hub"]
        filter["Security filter"]
        registry["Registry<br/>servers, tools, risk levels"]
        engine["Run engine"]
        gate{"Approval gate"}
        pause["Run pauses until<br/>an admin decides"]
        guard["MCP connector<br/>with address check"]
        filter --> registry
        filter --> engine
        filter -->|decision| pause
        engine -->|"tool call"| gate
        gate -->|SENSITIVE| pause
        pause -->|approved| gate
        gate -->|"SAFE or approved"| guard
        registry -->|"discover tools"| guard
        engine -->|"check definitions"| guard
    end
    engine -->|"prompt, tools, results"| groq["Groq"]
    guard --> servers["MCP servers"]
    registry --> db[("PostgreSQL")]
    engine -->|traces| db
    pause -->|"encrypted state"| db
```

## Quickstart

You need Docker, PowerShell 7 and a [Groq API key](https://console.groq.com/keys). This starts the hub together with a small
demo MCP server. Run all commands in the same window, in the folder of this repository.

1. Create the configuration. This fills in random keys, a database password and the address of the demo server:

   ```powershell
   if (-not (Test-Path .env)) { Copy-Item .env.example .env }
   function New-Key { [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)) }
   (Get-Content .env) `
       -replace '^MCPHUB_ADMIN_API_KEY=$', "MCPHUB_ADMIN_API_KEY=$(New-Key)" `
       -replace '^MCPHUB_SECRET_KEY=$', "MCPHUB_SECRET_KEY=$(New-Key)" `
       -replace '^POSTGRES_PASSWORD=change-me$', "POSTGRES_PASSWORD=$([guid]::NewGuid().ToString('N'))" `
       -replace '^MCPHUB_REGISTRY_ALLOWED_HOSTS=$', 'MCPHUB_REGISTRY_ALLOWED_HOSTS=demo-mcp' | Set-Content .env
   ```

   Then open `.env` and set `GROQ_API_KEY` and `GROQ_MODEL`. The model has to support tool calls, for example
   `openai/gpt-oss-120b`.

2. Build and start everything. The first build downloads a lot and takes a few minutes:

   ```powershell
   docker compose -f compose.full.yaml --profile demo up --build --detach --wait
   ```

3. Register the demo server. The hub reads its tools, which are all `UNCLASSIFIED` at first:

   ```powershell
   $api = 'http://localhost:8080/api/v1'
   $key = ((Get-Content .env) -match '^MCPHUB_ADMIN_API_KEY=')[0].Split('=', 2)[1]
   $json = @{ Headers = @{ 'X-Admin-Key' = $key }; ContentType = 'application/json' }

   $body = @{ name = 'Demo tools'; slug = 'demo'; baseUrl = 'http://demo-mcp:8090' } | ConvertTo-Json
   $server = (Invoke-RestMethod "$api/mcp-servers" -Method Post @json -Body $body).data
   $tools = (Invoke-RestMethod "$api/mcp-servers/$($server.id)/tools" @json).data
   $tools | Format-Table id, name, riskLevel, description
   ```

4. Read what the tools say about themselves, then classify them. `add` may run without asking, `send_email` needs an
   approval:

   ```powershell
   $add = $tools | Where-Object name -eq 'add'
   $mail = $tools | Where-Object name -eq 'send_email'
   $add, $mail | Format-List qualifiedName, description, @{ n = 'schema'; e = { $_.inputSchema | ConvertTo-Json -Depth 9 } }

   $body = @{ riskLevel = 'SAFE'; definitionHash = $add.definitionHash } | ConvertTo-Json
   Invoke-RestMethod "$api/tools/$($add.id)/risk" -Method Put @json -Body $body
   $body = @{ riskLevel = 'SENSITIVE'; definitionHash = $mail.definitionHash } | ConvertTo-Json
   Invoke-RestMethod "$api/tools/$($mail.id)/risk" -Method Put @json -Body $body
   ```

   The `definitionHash` says which definition you have read. If the server changed the tool in the meantime, the hub answers
   409 (`E035`) and changes nothing, so that nobody classifies a definition unread. Read the tool again and decide again.

5. Create an agent and give it the two tools:

   ```powershell
   $body = @{
       name         = 'Assistant'
       slug         = 'assistant'
       systemPrompt = 'You are a helpful assistant. Use the add tool to calculate and the send_email tool to send emails.'
   } | ConvertTo-Json
   $agent = (Invoke-RestMethod "$api/agents" -Method Post @json -Body $body).data
   $body = @{ toolIds = @($add.id, $mail.id) } | ConvertTo-Json
   Invoke-RestMethod "$api/agents/$($agent.id)/tools" -Method Put @json -Body $body
   ```

6. Run it. The status is `AWAITING_APPROVAL`, and no email was sent yet:

   ```powershell
   $body = @{ message = 'Add 2 and 3, then email the result to test@example.com' } | ConvertTo-Json
   $run = (Invoke-RestMethod "$api/agents/$($agent.id)/runs" -Method Post @json -Body $body).data
   $run | Format-List id, status, pendingApprovalIds
   ```

7. Read what the agent wants to do, then approve it:

   ```powershell
   $approval = (Invoke-RestMethod "$api/approvals/$($run.pendingApprovalIds[0])" @json).data
   $approval | Format-List toolName, arguments, runInputMessage
   Invoke-RestMethod "$api/approvals/$($approval.id)/decision" -Method Post @json -Body '{"decision": "APPROVE"}'
   ```

8. The run goes on in the background. After a few seconds, look at the result, the trace and the email:

   ```powershell
   $run = (Invoke-RestMethod "$api/runs/$($run.id)" @json).data
   $run | Format-List status, finalAnswer
   $run.steps | Format-Table seq, type, toolName, outcome, durationMs, arguments, result
   docker compose -f compose.full.yaml exec demo-mcp cat /data/emails.jsonl
   ```

**The demo server is for trying things out, not for production.** It has no access control and sends no real email:
`send_email` only writes a line to a file in its own volume. It holds no secrets and cannot be reached from outside the
Docker network.

To stop, run the first command. The data is kept, also of paused runs. The second one **deletes all data**:

```powershell
docker compose -f compose.full.yaml --profile demo down
docker compose -f compose.full.yaml --profile demo down --volumes
```

To add a server of your own, use its address as `baseUrl` and, if it needs credentials, `authHeaderName` and `authSecret`,
for example `Authorization` and `Bearer <token>`.

### Troubleshooting

| Problem | Cause |
|---|---|
| Registering fails with `E008` | The host is internal and not in `MCPHUB_REGISTRY_ALLOWED_HOSTS`. The demo needs `demo-mcp` there. After changing `.env`, repeat step 2 |
| `set ... in .env` | A required variable is missing or empty |
| A value in `.env` has no effect | The same variable is set in your shell, which wins. Remove it with `Remove-Item Env:NAME` |
| `E004` | The admin key is wrong. Often the case above |
| The server has a `lastError` | It was saved but could not be read. Fix the cause, then `POST /api/v1/mcp-servers/{id}/refresh` |
| The hub does not get healthy after a new `POSTGRES_PASSWORD` | Postgres keeps the password from its first start. Change it there, or delete the data |
| Port 8080 is in use | Set `MCPHUB_PORT` in `.env` and use that port in `$api` |
| The run fails with `E022` to `E024` | See [API](#api): model, key or limits at the provider |

For anything else, look at `docker compose -f compose.full.yaml logs app`.

## API

"Admin" means that the request needs the admin key in the `X-Admin-Key` header. Every other path is refused.

| Endpoint | Who | Purpose |
|---|---|---|
| `POST /api/v1/mcp-servers` | Admin | Register a server and read its tools |
| `GET /api/v1/mcp-servers` | Admin | List servers (`page`, `size`) |
| `GET /api/v1/mcp-servers/{id}` | Admin | Get a server |
| `PUT /api/v1/mcp-servers/{id}` | Admin | Replace its settings |
| `DELETE /api/v1/mcp-servers/{id}` | Admin | Delete the server, its tools and its stored secret |
| `POST /api/v1/mcp-servers/{id}/refresh` | Admin | Read its tools again |
| `GET /api/v1/mcp-servers/{id}/tools` | Admin | Tools of one server (`page`, `size`) |
| `GET /api/v1/tools` | Admin | Tools of all servers (`serverId`, `name`, `includeRemoved`, `page`, `size`) |
| `PUT /api/v1/tools/{toolId}/risk` | Admin | Set the [risk level](#risk-levels) of a tool: `riskLevel` and the `definitionHash` that was reviewed |
| `POST /api/v1/agents` | Admin | Create an agent |
| `GET /api/v1/agents` | Admin | List agents (`page`, `size`) |
| `GET /api/v1/agents/{id}` | Admin | Get an agent |
| `PUT /api/v1/agents/{id}` | Admin | Replace its settings, but not its tools |
| `DELETE /api/v1/agents/{id}` | Admin | Delete the agent; its runs can still be read by their id |
| `PUT /api/v1/agents/{id}/tools` | Admin | Replace the list of tools it may use |
| `POST /api/v1/agents/{id}/runs` | Admin | Run the agent and wait until it answers or needs an approval |
| `GET /api/v1/agents/{id}/runs` | Admin | Its runs, newest first (`page`, `size`) |
| `GET /api/v1/runs` | Admin | Runs of all agents, newest first (`status`, `agentId`, `from`, `to`, `page`, `size`) |
| `GET /api/v1/runs/{runId}` | Admin | One run with all its steps and approvals |
| `POST /api/v1/runs/{runId}/cancel` | Admin | Cancel a run that waits for approval |
| `GET /api/v1/approvals` | Admin | Approvals, newest first (`status`, `agentId`, `sort`, `page`, `size`) |
| `GET /api/v1/approvals/{id}` | Admin | One approval with everything needed to decide |
| `POST /api/v1/approvals/{id}/decision` | Admin | `{"decision": "APPROVE"}` or `"DENY"`, with an optional `reason` |
| `GET /api/v1/analytics/summary` | Admin | Totals of all runs in a range of days (`from`, `to`) |
| `GET /api/v1/analytics/daily` | Admin | The same range, day by day (`from`, `to`) |
| `GET /api/v1/analytics/tools` | Admin | Per tool, most calls first (`from`, `to`, `limit`) |
| `GET /api/v1/analytics/agents` | Admin | Per agent, most runs first (`from`, `to`, `limit`) |
| `GET /api/v1/retention/preview` | Admin | What [retention](#retention) would delete now (`days`). Deletes nothing |
| `GET /api/v1/limits` | Admin | The configured limits for messages, steps and date ranges, and the highest possible ones |
| `GET /actuator/health` | Anyone | Whether the hub and its database are up |
| `GET /swagger-ui.html`, `GET /v3/api-docs` | Anyone, if switched on | API documentation, off by default |

- A server is saved even if it cannot be reached. Check `status` and `lastError` in the response.
- `PUT` on a server keeps the stored secret if `authSecret` is left out. But if `baseUrl`, `endpointPath` or
  `authHeaderName` changes, a secret that is not sent again is deleted (`authSecretSet` is then false), so that it never
  goes to a destination it was not meant for. Without `authHeaderName`, header and secret are removed.
- `PUT` does not connect. If the connection settings changed, the status goes back to `NEVER_CHECKED` until you refresh.
- `discoveryComplete` is false if a limit, a timeout or an error kept the hub from reading all tools. Such a check adds
  and updates tools, but never removes any.
- Only the Streamable HTTP transport and the MCP specification up to 2025-11-25 (`"protocol": "LEGACY"`) are supported.
- `GET /api/v1/tools` leaves out tools that their server no longer offers. With `includeRemoved=true` it has them too, with the
  time in `removedAt`. Tools of deleted servers are never listed.
- `GET /api/v1/runs` also has the runs of deleted agents. `from` and `to` are the UTC days on which a run started, both
  included. Give both or neither; the range can have up to `MCPHUB_ANALYTICS_MAX_RANGE_DAYS` days. Without them you get the
  runs of all time.
- `sort` of the approvals is `requestedAt` (newest first) or `expiresAt` (earliest expiry first). To see what is urgent, use
  `status=PENDING&sort=expiresAt`. Without the status, approvals that expired long ago come first.
- An invalid `sort` of the approvals or `days` of the retention preview is refused with `E005`. Earlier versions ignored both.
- Lists of runs and approvals have the `agentName`, also of deleted agents.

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
| `E033` | 503 | An analytics query took longer than `MCPHUB_ANALYTICS_QUERY_TIMEOUT`. Try a shorter range |
| `E034` | 503 | The retention preview took longer than `MCPHUB_ANALYTICS_QUERY_TIMEOUT`. Try again later |
| `E035` | 409 | The tool's definition is not the one that was reviewed, or the server has to be refreshed first. Nothing was changed |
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
to `UNCLASSIFIED` is also taken away from all agents; changing between `SAFE` and `SENSITIVE` keeps it.

When the hub takes a level away, it notes that in `resetAt` and `resetReason` of the tool until somebody classifies it again:
`DEFINITION_CHANGED`, `DEFINITION_CHANGED_AT_RUN_START` or `DESTINATION_CHANGED`. Resets by versions without these fields are
not known. `resetTools` also lists changed tools that had no level to lose.

A classification only counts for the definition that was reviewed. Every tool comes with its hash as `definitionHash`, and
`PUT /api/v1/tools/{toolId}/risk` requires it, for `UNCLASSIFIED` too. If the tool has another hash by now, the answer is 409 with
`E035` and nothing is changed.

- A tool can be without a hash: after a change of the server's address, or if it was found by a version without risk levels. It
  gives `E035` until its server is refreshed.
- **Show the tool to a person before you send its hash.** A script that reads the hash and sends it right back defeats the purpose,
  and the hub cannot detect that.
- The hash proves that the definition is unchanged, not that all of it was seen. The API does not show the behaviour hints yet,
  nor the end of a description that was cut (`descriptionTruncated`).
- The title is not part of the hash, on purpose. Admins see it, but models never do, and adding it would reset every tool on
  upgrade. A new title alone is therefore not noticed.

**Upgrading:** `definitionHash` is a breaking change for clients that classify tools. They get `E005` until they send it. This
includes the [web UI](https://github.com/ayushstwt/agentworks-mcp-hub-web): upgrade the hub first and the UI right after. In
between, the UI cannot classify tools.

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
- If the connection to a server fails, connecting and reading its tool list are repeated up to
  `MCPHUB_REGISTRY_READ_RETRIES` times. Both only read. A tool call is never repeated, see above.
  The hub recognizes a lost connection by the type of the error, or by its text where Java reports only a general error.
  Some systems translate these texts. As a fallback, a general error without a cause also counts if it came before the
  first byte of the answer.
- When the hub is stopped, it waits up to `MCPHUB_SHUTDOWN_TIMEOUT` for runs that a client is waiting for. A run that takes
  longer is cut off and later fails with `E026`. A run that goes on after an approval has no waiting client and is cut off
  at once. Paused runs are not affected, because their state is in the database.
- Disabling or deleting an agent also stops its runs: the next tool call is refused and the run fails with `E020`.

### Traces

Each model call and tool call is saved as soon as it is over, so an interrupted run still has the steps until then. A
step has its type, tool, arguments, result, outcome (`SUCCESS`, `ERROR`, `DENIED`) and duration; the run has the
message, the answer and the number of tokens.

- Only the visible text of the model is kept, never its reasoning.
- `approvalId` of a step is the approval that it requested, or that the hub denied without asking anyone. It is `null` for all
  other steps. That includes the later decision about a request (`APPROVAL_DECIDED`), because the trace does not record which
  approval it was for, and any step that does not clearly fit its approval. `approvals` of the run has all decisions.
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

## Analytics

Four read-only endpoints calculate numbers from the stored runs. They never return texts: no messages, answers, arguments,
results, prompts or reasons. `MCPHUB_RUNS_STORE_CONTENT=false` does not change any number.

```powershell
(Invoke-RestMethod "$api/analytics/summary?from=2026-01-09&to=2026-01-15" @json).data
(Invoke-RestMethod "$api/analytics/daily" @json).data | Format-Table
(Invoke-RestMethod "$api/analytics/tools?limit=10" @json).data | Format-Table
(Invoke-RestMethod "$api/analytics/agents" @json).data | Format-Table
```

`$api` and `$json` are from the [Quickstart](#quickstart).

- `from` and `to` are UTC days like `2026-01-15`, and both are included. Give both or neither. Without them you get the last
  7 days including today, or fewer if `MCPHUB_ANALYTICS_MAX_RANGE_DAYS` is lower. An invalid range is refused with `E005`.
- **A run counts on the UTC day it started**, together with all its steps and approvals, even if they came later.
- `limit` is 20 by default and at most 100. Tools with the same number of calls are sorted by name, agents with the same
  number of runs by id.
- Rates go from 0 to 1. Rates, averages and percentiles are `null` if there is nothing to calculate them from. Percentiles
  are interpolated between the two nearest values.

### Run numbers

A run is *finished* in every status except `RUNNING` and `AWAITING_APPROVAL`.

| Field | Definition |
|---|---|
| `runs`, `runsByStatus` | Runs that started in the range, by the status they have now |
| `successRate` | `COMPLETED` out of `COMPLETED`, `FAILED`, `TIMED_OUT` and `MAX_STEPS_REACHED`. `CANCELLED` is left out, because that was the choice of an admin, and so are runs that are not finished |
| `completed`, `failed` (daily) | `failed` is `FAILED`, `TIMED_OUT` and `MAX_STEPS_REACHED` together, so `completed` + `failed` is what the success rate is divided by. In `runsByStatus`, `FAILED` is only that status |
| `averageDurationMs`, `p95DurationMs` (summary) | Active time of finished runs, **without the time they waited for approvals** |
| `runsWithMeasuredDuration` | How many runs these two durations cover |
| `averageSteps` | Model calls per finished run, as in `MCPHUB_RUNS_MAX_STEPS`. Tool calls and approvals are not steps in this sense |
| `promptTokens`, `completionTokens` | Sum over all runs in the range. A lower bound, see [Known limits](#known-limits) |
| `awaitingApprovalNow` | Runs that are paused right now. **Ignores the date range** |
| `dataAvailableFrom` | When the oldest run that still exists started (UTC), `null` if there are none. **Ignores the date range** |

Days before `dataAvailableFrom` are empty, because [retention](#retention) deleted their runs (if it is on) or because
nothing ran.

The durations leave out finished runs without a reliable active time. A run that was interrupted (`E026`) was ended later by
the hub, and the time since its start or last pause is lost. An active time of 0 means that it was never recorded, for
example because the run is older than the approval flow, which introduced it. Counting either would make runs look faster
than they are.

### Tool numbers

| Field | Definition |
|---|---|
| `toolCalls`, `calls` | `TOOL_CALL` steps of the traces, including denied ones |
| `toolErrors`, `errors` | Calls that failed or were cut off by the end of the run |
| `toolDenied`, `denied` | Calls that were not executed, whoever or whatever denied them. Includes tools that were withheld when a run connected |
| `errorRate` | Errors out of the executed calls, so without denied ones |
| `averageDurationMs` (tools) | Of the executed calls |
| `neededApproval` | Approvals requested for this tool. Can be higher than `calls`, because a call whose approval expired, was cancelled or is still pending has no `TOOL_CALL` step |

Tools have the name `serverSlug.toolName` that they were called by. Names that the model made up are counted together as
`[unknown tool]`, because they are text of the model.

### Approval numbers

| Field | Definition |
|---|---|
| `requested`, `approvalsRequested` | All approvals of the runs, including calls that the hub denied without asking anyone |
| `approved`, `denied`, `pending`, `expired`, `cancelled` | By their status now. Together they are `requested` |
| `deniedByHub` | The part of `denied` that no admin decided |
| `medianWaitMs`, `p95WaitMs` | From the request to the decision, only if an admin approved or denied. Expired, cancelled and pending approvals and denials by the hub are left out |
| `approvalDenialRate` (agents) | Denied by an admin, out of what an admin approved or denied |

Deleted agents are included with their last name. Agents without runs in the range are left out.

## Retention

By default the hub keeps every run forever. Set `MCPHUB_RETENTION_RUNS_DAYS` to delete finished runs after that many days.
A period is recommended in production, because traces contain texts and the database keeps growing.

**Deleted runs cannot be brought back.** Before you switch it on:

1. Back up the database, see [Production notes](#production-notes).
2. See what a period would delete, here 90 days. This works while retention is off:

   ```powershell
   (Invoke-RestMethod "$api/retention/preview?days=90" @json).data
   ```

   `$api` and `$json` are from the [Quickstart](#quickstart).
3. Set the days and restart the hub. The first sweep comes one `MCPHUB_RETENTION_SWEEP_INTERVAL` later, so by default you
   have an hour to look at the preview without `days`, which uses the setting. If the numbers are not what you expect, set
   the days back to `0` and restart before that hour is over.

The preview deletes nothing. `days` can be 7 to 3650, as in the setting. Without `days` and with retention off, `cutoff` is
`null` and all counts are 0.

| Field | Definition |
|---|---|
| `enabled` | Whether retention is switched on, whatever `days` says |
| `runsDays` | The requested `days`, otherwise the setting. 0 means off |
| `cutoff` | 00:00 UTC of the day that is `runsDays` days ago. Runs that finished before it are due |
| `runsToDelete`, `stepsToDelete`, `approvalsToDelete` | **Everything that is due.** One sweep can delete less if its time runs out; the next one goes on |
| `oldestRunStartedAt` | When the oldest run that exists now started, whatever its status is |

**What is deleted:** runs that are `COMPLETED`, `FAILED`, `TIMED_OUT`, `MAX_STEPS_REACHED` or `CANCELLED` and finished before
the cutoff, together with their steps, their approvals and any leftover state. Their ids then return `E018` and `E027`, and
their approvals disappear from the list.

**What is never deleted:** runs that are `RUNNING` or `AWAITING_APPROVAL`, runs with a pending approval, and everything that
finished after the cutoff. Steps and approvals only go together with their run. Agents, servers and tools are not touched.

**Analytics lose the deleted runs.** There are no saved totals yet. The time a run finished decides, but analytics count it
on the day it started. So a run that started before the cutoff and finished after it stays, and the oldest days can be
partly empty. One old paused run can also make `dataAvailableFrom` much older than most of the data.

**How a sweep works.** It deletes the runs that finished first, in batches with a short transaction each, and starts no new
batch after `MCPHUB_RETENTION_MAX_TIME_PER_SWEEP`. The first sweeps on an old database can therefore take several rounds. If a
batch fails, it is undone, the sweep stops and the next one tries again. The log only contains counts.

**Several instances.** A lock in the database makes sure that only one instance deletes at a time. It is taken for each
batch and ends with it, even after a crash. An instance that finds it taken stops its sweep. A single instance needs no
setup, and neither do several. Give all of them the same settings.

**Disk space.** Autovacuum makes the space of deleted rows available again for new ones, but the files do not get smaller.
If you need the space back after a large first deletion, run `VACUUM FULL` at a quiet time. It locks each table while it
works and needs free space for a copy.

**Updating a large database.** Two updates create an index on `agent_run`, even if retention stays off: the one that brought
retention and the one that brought `GET /api/v1/runs`. Until an index is done, nothing can write to that table. This is brief,
but on a large existing database do it at a quiet time.

## Configuration

Set these as environment variables or in `.env`. If a variable is set in both places, the environment wins.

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
| `MCPHUB_REGISTRY_READ_RETRIES` | `mcphub.registry.read-retries` | `1` | Repetitions per check after a failed connection, only for connecting and reading the tool list, at most 3 |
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
| `MCPHUB_ANALYTICS_MAX_RANGE_DAYS` | `mcphub.analytics.max-range-days` | `90` | Days in one analytics request and in one date range of `GET /api/v1/runs`, at most 366 |
| `MCPHUB_ANALYTICS_QUERY_TIMEOUT` | `mcphub.analytics.query-timeout` | `10s` | Time for one analytics query, at most 5 minutes. The summary needs five queries. Also used for the retention preview |
| `MCPHUB_RETENTION_RUNS_DAYS` | `mcphub.retention.runs-days` | `0` | Days that finished runs are kept, from 7 to 3650. 0 keeps them forever |
| `MCPHUB_RETENTION_BATCH_SIZE` | `mcphub.retention.batch-size` | `200` | Runs deleted in one transaction, at most 2000 |
| `MCPHUB_RETENTION_SWEEP_INTERVAL` | `mcphub.retention.sweep-interval` | `1h` | Time between two sweeps and before the first, from 1 second to 24 hours |
| `MCPHUB_RETENTION_MAX_TIME_PER_SWEEP` | `mcphub.retention.max-time-per-sweep` | `30s` | No new batch is started after that, from 1 second to 10 minutes |
| `MCPHUB_SHUTDOWN_TIMEOUT` | `spring.lifecycle.timeout-per-shutdown-phase` | `30s` | How long a shutdown waits for running requests |
| `POSTGRES_HOST`, `POSTGRES_PORT` | | `localhost`, `5432` | Database address |
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | | required | Database name and login |

These differ or only exist with `compose.full.yaml`:

| Variable | Default | Purpose |
|---|---|---|
| `GROQ_API_KEY`, `GROQ_MODEL` | required | Without them the containers do not start |
| `POSTGRES_DB`, `POSTGRES_USER` | `mcphub` | Database name and login |
| `POSTGRES_HOST`, `POSTGRES_PORT` | ignored | The hub always uses the database container |
| `MCPHUB_PORT` | `8080` | Port on this machine, only reachable from `127.0.0.1` |
| `MCPHUB_STOP_GRACE_PERIOD` | `40s` | Time until Docker kills the hub. Keep it longer than `MCPHUB_SHUTDOWN_TIMEOUT` |
| `JDK_JAVA_OPTIONS` | `-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError` | Java options, for example for memory. Replaces the default |

## Design decisions

**Risk levels and rug pulls.** Nothing can be used until a person has classified it, so a new tool is never available by
accident. The hub remembers a hash of what was classified. Whoever classifies a tool has to send the hash of what they read, so
a change in between is refused. If a server changes the definition later, the tool falls back to `UNCLASSIFIED` and
disappears from all agents. See [Risk levels](#risk-levels).

**An approval gate with two layers.** Before anything of a model's reply is executed, the hub looks for calls that need an
approval, and pauses the whole run if there is one. Right before each call, a second check demands a permit for exactly this
call. The first layer asks the person, the second makes sure that a mistake in the first, or a change during the pause,
cannot execute something nobody approved. See [What an approval is good for](#what-an-approval-is-good-for).

**Encrypted state of paused runs.** A paused run holds no connection, thread or slot, only a row in the database, so it
survives a restart. The conversation in it can contain private data that is not redacted, because the run needs the
original to go on. It is therefore encrypted and deleted afterwards. See [What is stored](#what-is-stored).

**Redaction has limits.** It finds exact copies of known secrets and common patterns, but nothing encoded or split. It is a
safety net, not a reason to give an agent access to secrets. See [Redaction](#redaction).

**Two SSRF modes.** The default mode allows public addresses and is easy to start with. Strict mode allows only listed hosts
and is the better choice for a fixed set of servers. See [Addresses](#addresses-ssrf).

**Only reads are repeated.** After a lost connection the hub cannot know whether a tool was executed. Repeating the call
could send an email twice, so it reports a failure instead.

## Security

The repository is scanned for secrets in CI.
Private vulnerability reporting is enabled.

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

## Known limits

- There is one admin key for everything. Traces cannot tell which person approved something.
- Failed logins are not throttled.
- `GET /api/v1/runs` without a filter reads the whole table to count all runs, which takes about 25 to 50 ms with 100,000 runs.
  The page itself comes from an index. [Retention](#retention) keeps the table, and so this time, bounded.
- `MCPHUB_RUNS_MAX_CONCURRENT` counts per process, not across several instances.
- A tool call that a timeout, crash or shutdown cuts off may be half done.
- `SAFE` is a human judgement. The hub does not check what a tool really does.
- DNS rebinding is made harder but not ruled out, see [Addresses](#addresses-ssrf).
- Only Streamable HTTP and the MCP specification up to 2025-11-25 are supported.

For [analytics](#analytics):

- They only reflect data that still exists. [Retention](#retention) is off by default, and without it, queries that read
  steps get slower as the data grows. With it, the numbers of deleted runs are lost, because no totals are saved.
- Token counts come from the provider and are lower bounds: model calls that failed or were cut off add nothing, and
  an interrupted run loses the tokens since its start or last pause.
- If an admin approved a call but the hub denied it when the run went on, the approval is recorded as denied by the hub. It
  no longer counts as approved by an admin, and its wait time is lost.
- Tools that are withheld when a run connects count as denied calls, although the model never asked for them.

## Production notes

- **HTTPS.** The hub speaks plain HTTP and its port is only published on `127.0.0.1`. Put a reverse proxy with HTTPS on the
  same machine in front of it, and restrict who can reach it. Give the proxy a timeout longer than `MCPHUB_RUNS_TIMEOUT`,
  because starting a run waits for its result.
- **Admin key.** It can do everything. Do not store it in a web page, an app or anything else that others can read, and do not
  enter it on a machine or in a network you do not trust. The optional [web UI](https://github.com/ayushstwt/agentworks-mcp-hub-web) is a
  deliberate exception, because there is no weaker login yet:
  - It keeps the key in memory only, unless you check "Remember for this tab". Then the key is also in the `sessionStorage` of
    that tab, which some browsers write to the disk.
  - It is made to run on the same origin as the API, behind a reverse proxy, so `MCPHUB_CORS_ALLOWED_ORIGINS` stays empty.
  - It comes with a strict Content-Security-Policy, which your proxy has to send.
  - It forgets the key after a time without input, 15 minutes by default.

  These risks remain: a malicious browser extension or a compromised dependency of the UI can read the key, there is only one
  admin identity, and the hub does not throttle failed logins. Limit requests and access in the proxy.
- **Database.** `compose.full.yaml` does not publish its port. Keep it that way.
- **Secrets in containers.** They are not in the image, but anyone with access to Docker on the machine can read the
  environment of a container with `docker inspect`. Limit that access. Docker secrets are on the [roadmap](#roadmap).
- **Rotating keys.** Change `MCPHUB_ADMIN_API_KEY` and restart at any time. After a change of `MCPHUB_SECRET_KEY` the secrets
  of all MCP servers have to be set again, and paused runs fail with `E032`.
- **Backups.** Back up the volume `mcphub_postgres-data`, for example with `pg_dump`, and keep `MCPHUB_SECRET_KEY` in a
  different place. Without the key, the stored secrets are lost.
- **Retention.** Set `MCPHUB_RETENTION_RUNS_DAYS`, otherwise all runs and their texts are kept forever. Back up first and
  look at the preview, see [Retention](#retention).
- **Addresses.** Use strict mode with the hosts you need, and do not use the `demo` profile.
- **Shutdown.** To let long runs finish, raise `MCPHUB_SHUTDOWN_TIMEOUT` and `MCPHUB_STOP_GRACE_PERIOD` together. See
  [Runs](#runs) for what is cut off.

## Development

To run the hub from source you need JDK 21 and Docker. Fill in `.env` as in the [Quickstart](#quickstart); the Groq values may
stay empty until you run an agent. This starts Postgres from `compose.yaml` and creates the tables:

```powershell
.\mvnw.cmd spring-boot:run
```

Its database is separate from the one of `compose.full.yaml`. A server on your own machine needs its host in
`MCPHUB_REGISTRY_ALLOWED_HOSTS`, for example `localhost`.

### Tests

They need Docker, but neither `.env` nor any keys. The second command tests the demo server, which has a build of its own:

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd -f demo/mcp-server/pom.xml clean verify
```

See [CONTRIBUTING.md](CONTRIBUTING.md) for how to contribute and [SECURITY.md](SECURITY.md) for how to report a
vulnerability.

## Roadmap

| Phase | Content | Status |
|---|---|---|
| 1. Registry | Register MCP servers, discover their tools, tool catalog | done |
| 2. Agents | Risk levels, agents with a tool allowlist, runs with a trace | done |
| 3. Approval | Human approval before a sensitive tool runs | done |
| 4. Packaging | Docker, CI and release polish | done |
| 5. Run analytics | Numbers per day, tool and agent from the recorded traces | done |
| 6. Retention | Delete old runs after a set time | done |
| 7. Web UI | [Web interface](https://github.com/ayushstwt/agentworks-mcp-hub-web) for approvals and runs, in a repository of its own | first version |

Later: saved totals for deleted runs, the hub as an MCP server that offers the approved tools through one endpoint, user accounts
with approvers per user,
public widget tokens or similar hardening, and Docker secrets.

## License

[Apache License 2.0](LICENSE)
