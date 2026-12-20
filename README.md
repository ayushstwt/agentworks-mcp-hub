# AgentWorks MCP Hub

The backend of an open-source, self-hosted control plane for AI agents. It registers MCP servers and keeps a catalog of
the tools they offer. Later phases will run agents on top of that catalog, with tool permissions and human approval.

| Phase | Content | Status |
|---|---|---|
| 1. Registry | Register MCP servers, discover their tools, tool catalog | done |
| 2. Agents | Define and run agents that use catalog tools | planned |
| 3. Policy and approval | Tool permissions, human approval before a tool runs | planned |
| 4. Traces | Record what every run did | planned |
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

- A server is saved even if it cannot be reached. Check `status` and `lastError` in the response.
- `PUT` keeps the stored secret if `authSecret` is left out, and removes header and secret if `authHeaderName` is left
  out. It does not connect. If the connection settings changed, the status goes back to `NEVER_CHECKED` until you
  refresh.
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
| `INTERNAL_ERROR` | 500 | Unexpected error |

Set `MCPHUB_DOCS_PUBLIC=true` to get Swagger UI at `/swagger-ui.html`. The documentation is then readable without a key.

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
| `MCPHUB_REGISTRY_READ_TIMEOUT` | `mcphub.registry.read-timeout` | `10s` | Time to answer one MCP request |
| `MCPHUB_REGISTRY_DISCOVERY_TIMEOUT` | `mcphub.registry.discovery-timeout` | `30s` | Time for a whole check |
| `MCPHUB_REGISTRY_MAX_TOOL_PAGES` | `mcphub.registry.max-tool-pages` | `20` | Tool list pages read per check |
| `MCPHUB_REGISTRY_MAX_TOOLS_PER_SERVER` | `mcphub.registry.max-tools-per-server` | `500` | Tools read per check |
| `MCPHUB_REGISTRY_MAX_RESPONSE_SIZE` | `mcphub.registry.max-response-size` | `2MB` | Size of one MCP response |
| `MCPHUB_REGISTRY_MAX_DESCRIPTION_LENGTH` | `mcphub.registry.max-description-length` | `4000` | Longer tool descriptions are cut and marked |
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
- A stored secret is sent to whatever address its server has. If you change the base URL, replace the secret as well
  unless the new address may know it. With an `http://` URL the secret travels unencrypted.
- The MCP SDK can log text it receives from remote servers, which could contain a credential. Its loggers are switched
  off in `application.yaml`. Keep it that way in production.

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
never executes or interprets them. It only removes NUL characters and copies of the server's own credential. In later
phases this text will be shown to AI models, so a malicious server could use it to try to influence an agent. Only
register servers you trust.
